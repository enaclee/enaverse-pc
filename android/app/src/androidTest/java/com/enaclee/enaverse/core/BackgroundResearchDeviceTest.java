package com.enaclee.enaverse.core;

import android.content.Context;
import android.database.DatabaseUtils;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ActualModelCohort;
import com.enaclee.enaverse.data.BackgroundResearch;
import com.enaclee.enaverse.data.CohortFixture;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import com.enaclee.enaverse.data.ModelLifecycle;
import com.enaclee.enaverse.data.ResearchFixture;
import com.enaclee.enaverse.data.Store;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

/** No network, production consent, market database or running service is used. */
public class BackgroundResearchDeviceTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final String prefix = "series-test-" + UUID.randomUUID();
    private final String settings = prefix+"-control.db", cohorts = prefix+"-actual.db",
            market = prefix+"-market.db", lifecycle = prefix+"-life.db";
    private static final String BTC = "linear:BTCUSDT";
    private static final List<Market> ONE = Collections.singletonList(new Market("BTC","linear","BTCUSDT",true));

    @After public void cleanup() {
        for (String db : new String[]{settings, cohorts, market, lifecycle}) app.deleteDatabase(db);
        File dir = new File(app.getCacheDir(), settings);
        File[] entries = dir.listFiles();
        if (entries != null) for (File entry : entries) entry.delete();
        dir.delete();
    }
    private BackgroundResearch scheduler() { return ResearchFixture.open(app, settings); }

    @Test public void cleanInstallExplicitGrantRotationRestartAndRevocation() throws Exception {
        List<Market> all = Market.activeDefaults();
        ActualCohortPlan first;
        try (Store store = new Store(app,market); ActualModelCohort series = new ActualModelCohort(app,cohorts);
             ModelLifecycle life = new ModelLifecycle(app,lifecycle); BackgroundResearch worker = scheduler()) {
            assertFalse(worker.readEnabled());
            assertTrue(worker.tick(store,series,life,all,0).isEmpty());
            assertNull(series.plan());
            try (BackgroundResearch ui = scheduler()) { ui.setEnabled(true); }
            assertTrue(worker.tick(store,series,life,all,1).isEmpty());
            assertTrue(worker.status().contains("экономии"));
            assertNull(series.plan());
            for (int i=1;i<=6;i++) {
                Map<String,ActualCohortPlan> plans = worker.tick(store,series,life,all,0);
                assertEquals(worker.status(),i,plans.size());
                for (ActualCohortPlan p : plans.values()) {
                    assertTrue(p.automatic);assertTrue(p.market.startsWith("linear:"));
                    assertTrue(p.start>p.registered);assertEquals(672,p.slots);
                }
            }
            first = series.plan(BTC);
            assertNotNull(first);assertTrue(worker.allows(first));
            assertTrue(worker.lastProgress().contains("0/672"));
        }
        try (Store store = new Store(app,market); ActualModelCohort series = new ActualModelCohort(app,cohorts);
             ModelLifecycle life = new ModelLifecycle(app,lifecycle); BackgroundResearch worker = scheduler();
             BackgroundResearch ui = scheduler()) {
            assertTrue(first.sameRegistration(worker.tick(store,series,life,all,0).get(BTC)));
            assertEquals(1,series.history(BTC).size());
            ActualCohortPlan manual = series.register("spot:BTCUSDT");
            ui.setEnabled(false);
            assertFalse(worker.allows(first));assertTrue(worker.allows(manual));
            assertEquals(Collections.singleton(manual.market),worker.tick(store,series,life,all,0).keySet());
            assertTrue(first.sameRegistration(series.plan(BTC)));
            ui.setEnabled(true);
            assertTrue(first.sameRegistration(worker.tick(store,series,life,all,0).get(BTC)));
            assertNull(life.pendingRetrain(BTC));assertNull(life.champion(BTC,1).id);
        }
    }

    /** Test fixture times are advanced only inside an isolated cohort helper. */
    @Test public void forecastAloneTriggersOneFutureStudyAndNextSeries() throws Exception {
        ActualCohortPlan p;
        try (ActualModelCohort old = CohortFixture.open(app,cohorts,System.currentTimeMillis()-16*1440*MIN);
             BackgroundResearch ui = scheduler()) {
            ui.setEnabled(true);
            p = old.registerAutomatic(BTC);
        }
        try (Store store = new Store(app,market); ModelLifecycle life = new ModelLifecycle(app,lifecycle)) {
            long o = p.start;
            double[] lo={99,100,101,102,103},mid={101,102,103,104,105},hi={102,103,104,105,106};
            Forecast.Result result = new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,o,1,2,2,.8,.2,0,0,mid,lo,hi);
            List<Long> train=Collections.singletonList(o-20*MIN), test=Collections.singletonList(o-10*MIN);
            TrainingMembership membership=TrainingMembership.create(train,test,train,test,Collections.emptyList());
            java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");
            field.setAccessible(true);field.set(result,membership);
            historicalBar(store,o-MIN,100);
            ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(BTC,store.load(BTC)),o+2000);
            assertTrue(store.forecastWithEvidence(BTC,result,o+5000,100,o+2000,input));
            try (ActualModelCohort recording = CohortFixture.open(app,cohorts,o+6000)) {
                recording.observe(p,new ModelAttemptJournal.Event("FORECAST",BTC,"PUBLISHED","forecast-legacy",
                        o+2000,o,o+5000,1,1,ModelInputIdentity.output(100,lo,mid,hi),membership),input);
                assertEquals(1,recording.observedSlots(p.id));
            }
            historicalBar(store,o,98); // wrong direction at +1m, no CScalp observation or later outcomes
            try (ActualModelCohort series = new ActualModelCohort(app,cohorts); BackgroundResearch worker = scheduler()) {
                worker.tick(store,series,life,ONE,0);
                assertTrue(worker.status(),series.isSealed(p.id));
                assertNull(life.nextAutomaticStudy(BTC));
                // Simulate process death directly after the L06 commit, before the review receipt.
                assertNotNull(life.queueAutomaticStudy(series.contradictionMemory(p.id,BTC,System.currentTimeMillis()),p.id,1));
            }
            try (ActualModelCohort series = new ActualModelCohort(app,cohorts); BackgroundResearch worker = scheduler()) {
                worker.tick(store,series,life,ONE,0);
                assertEquals(worker.status(),1,DatabaseUtils.queryNumEntries(worker.getReadableDatabase(),"reviews"));
                ModelLifecycle.Retrain r=life.nextAutomaticStudy(BTC);
                assertNotNull(r);assertEquals(1,r.horizon);assertFalse(r.ready(System.currentTimeMillis()));
                assertNull(life.pendingRetrain(BTC));
                assertTrue(life.executeRetrain(null,null,BTC).contains("нет ожидающих ручных"));
                JSONObject reason=new JSONObject(r.reason);
                assertEquals(p.id,reason.getJSONObject("trigger").getLong("source_plan"));
                assertTrue(reason.getLong("start")>r.created);assertTrue(r.created>=r.afterEnd);
                assertEquals(1,DatabaseUtils.queryNumEntries(life.getReadableDatabase(),"retrain_requests"));
                ActualCohortPlan next=worker.tick(store,series,life,ONE,0).get(BTC);
                assertNotNull(worker.status(),next);assertTrue(next.id>p.id);assertTrue(next.start>next.registered);
                assertTrue(series.isSealed(p.id));assertTrue(worker.status().contains("L06"));
                assertEquals(r.id,life.nextAutomaticStudy(BTC).id);
                assertNull(life.champion(BTC,1).id);assertNull(life.plan());
                assertEquals(0,DatabaseUtils.queryNumEntries(life.getReadableDatabase(),"candidates"));
            }
        }
    }

    private static void historicalBar(Store store,long t,double value) {
        store.write(BTC,Collections.singletonList(new Market.Bar(t,value,value,value,value,1)));
        store.getWritableDatabase().execSQL(
                "INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",
                new Object[]{BTC,t,"WS_CONFIRMED",t+MIN,t+MIN+1});
    }
}
