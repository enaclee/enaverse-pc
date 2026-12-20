package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ActualCohortDeviceTest {
    @Test public void allSlotsRetainedAndSealSurvivesReopen()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-"+UUID.randomUUID()+".db",market="market-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long registered=System.currentTimeMillis()-3*24*60*MIN,start=ProspectivePlan.startAfter(registered),end=start+288*5*MIN;
        try(Store store=new Store(c,market);ActualModelCohort j=new ActualModelCohort(c,name)){
            j.getWritableDatabase().execSQL("INSERT INTO cohort_plan(id,m,build,registered,start,end) VALUES(1,?,?,?,?,?)",new Object[]{id,com.enaclee.enaverse.BuildConfig.SOURCE_SHA,registered,start,end});
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,start,1,2,2,.8,.2,0,0,mid,lo,hi);
            TrainingMembership m=TrainingMembership.create(Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.emptyList());
            java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");field.setAccessible(true);field.set(f,m);
            Market.Bar anchor=new Market.Bar(start-MIN,100,100,100,100,1);store.write(id,Collections.singletonList(anchor));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,anchor.t,"WS_CONFIRMED",start,start+1});
            ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,store.load(id)),start+2000);
            assertTrue(store.forecastWithEvidence(id,f,start+5000,100,start+2000,input));
            String output=ModelInputIdentity.output(100,lo,mid,hi);
            j.getWritableDatabase().execSQL("INSERT INTO cohort_observations VALUES(1,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{start,"FORECAST","forecast-legacy","PUBLISHED",start+2000,start,start+5000,start+6000,input.sha256,m.sha256,output});
            Market.Bar y=new Market.Bar(start,101,101,101,101,1);store.write(id,Collections.singletonList(y));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,y.t,"WS_CONFIRMED",start+MIN,start+MIN+1});
            assertFalse(j.contradictionMemory(id,System.currentTimeMillis()).available);
            // h2: wrong direction AND outside the interval. h1 is still a hit, h3..h5 have no eligible label.
            Market.Bar miss=new Market.Bar(start+MIN,98,98,98,98,1);store.write(id,Collections.singletonList(miss));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,miss.t,"WS_CONFIRMED",start+2*MIN,start+2*MIN+1});
            j.seal(store);byte[] before=j.exportEvidence();JSONObject result=new JSONObject(new String(before,java.nio.charset.StandardCharsets.UTF_8).split("\\n")[1]);
            assertEquals(288,result.getJSONArray("slots").length());JSONArray metrics=result.getJSONObject("metrics").getJSONArray("forecast-legacy");
            assertEquals(1,metrics.getJSONObject(0).getInt("scored"));assertEquals(1,metrics.getJSONObject(4).getInt("issued"));assertEquals(0,metrics.getJSONObject(4).getInt("scored"));
            assertEquals(0,result.getJSONObject("metrics").getJSONArray("cscalp-knn-v1-peer").getJSONObject(0).getInt("issued"));
            long sealedAt=result.getLong("sealed_at");
            assertFalse(j.contradictionMemory(id,sealedAt-1).available);
            assertFalse(j.contradictionMemory("spot:BTCUSDT",sealedAt).available);
            ContradictionMemory.Index memory=j.contradictionMemory(id,sealedAt);
            assertTrue(memory.available);assertEquals(end,memory.windowEnd);assertEquals(sealedAt,memory.sealedAt);
            assertTrue(memory.sealedAt>=memory.cutoff);assertTrue(memory.cutoff>memory.windowEnd);
            assertEquals(2,memory.scored);assertEquals(1,memory.episodes.size());assertEquals(1,memory.distinctContradictionOrigins);
            ContradictionMemory.Episode e=memory.episodes.get(0);
            assertEquals(2,e.horizon);assertEquals(start,e.origin);assertEquals(3,e.reasons);
            assertEquals("forecast-legacy",e.model);assertEquals(start+2*MIN+1,e.available);
            assertEquals(input.sha256,e.inputSha);assertEquals(m.sha256,e.trainingSha);assertEquals(output,e.outputSha);
            assertEquals(98d,e.targetPrice,0);assertTrue(memory.sourceSha.matches("[0-9a-f]{64}"));
            try{memory.episodes.clear();fail("Mutable evidence list");}catch(UnsupportedOperationException expected){}
            // L05 -> L06: one real, correctly linked failure may request FUTURE research only.
            String lifeName="adaptive-trigger-"+UUID.randomUUID()+".db";
            try(ModelLifecycle life=new ModelLifecycle(c,lifeName)){
                life.queueContradictionStudy(j,id,1);assertNull(life.pendingRetrain(id)); // this horizon hit
                life.queueContradictionStudy(j,id,2);ModelLifecycle.Retrain request=life.pendingRetrain(id);
                assertNotNull(request);assertEquals(2,request.horizon);assertEquals(sealedAt,request.afterEnd);
                assertTrue(request.created>=sealedAt);assertFalse(request.ready(sealedAt));
                JSONObject reason=new JSONObject(request.reason),trigger=reason.getJSONObject("trigger");
                assertTrue(reason.getLong("start")>=request.created);
                assertEquals(memory.sourceSha,trigger.getString("source_sha"));
                assertEquals(1,trigger.getInt("distinct_origins"));assertEquals(1,trigger.getInt("episodes"));
                life.queueContradictionStudy(j,id,2);assertEquals(request.id,life.pendingRetrain(id).id);
                try(android.database.Cursor count=life.getReadableDatabase().rawQuery("SELECT count(*) FROM retrain_requests",null)){
                    assertTrue(count.moveToFirst());assertEquals(1,count.getInt(0));
                }
                assertEquals(0,life.champion(id,2).revision);assertNull(life.champion(id,2).id);
                assertArrayEquals(before,j.exportEvidence());
            }finally{c.deleteDatabase(lifeName);}
            JSONObject audit=CohortAudit.verify(result);assertEquals("CONSISTENT",audit.getString("state"));assertFalse(audit.getBoolean("promotion_allowed"));
            assertEquals(287,audit.getJSONObject("state_counts").getInt("FORECAST:UNOBSERVED"));
            JSONObject wrong=new JSONObject(result.toString());wrong.getJSONObject("metrics").getJSONArray("forecast-legacy").getJSONObject(0).put("mae",999d);
            try{CohortAudit.verify(wrong);fail("Altered MAE accepted");}catch(IllegalArgumentException expected){}
            wrong=new JSONObject(result.toString());wrong.getJSONArray("slots").getJSONObject(0).getJSONObject("FORECAST").getJSONArray("points").getJSONObject(0).put("target_available",start+1000);
            try{CohortAudit.verify(wrong);fail("Future leakage accepted");}catch(IllegalArgumentException expected){}
            wrong=new JSONObject(result.toString());wrong.getJSONArray("slots").remove(1);
            try{CohortAudit.verify(wrong);fail("Missing denominator slot accepted");}catch(IllegalArgumentException expected){}
            store.getWritableDatabase().execSQL("DELETE FROM forecast_points");j.seal(store);assertArrayEquals(before,j.exportEvidence());
            try(ActualModelCohort again=new ActualModelCohort(c,name)){
                assertArrayEquals(before,again.exportEvidence());assertEquals(memory.sourceSha,again.contradictionMemory(id,sealedAt).sourceSha);
                assertEquals(1,again.contradictionMemory(id,sealedAt).episodes.size());
                again.getWritableDatabase().execSQL("UPDATE cohort_seal SET sha='broken' WHERE id=1");
                try{again.contradictionMemory(id,sealedAt);fail("Corrupt seal accepted");}catch(java.io.IOException expected){}
            }
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    @Test public void commonOriginsExcludeUnmatchedAndDisputedEvidence()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-"+UUID.randomUUID()+".db",market="market-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long registered=System.currentTimeMillis()-3*24*60*MIN,start=ProspectivePlan.startAfter(registered),end=start+288*5*MIN;
        try(Store store=new Store(c,market);ActualModelCohort j=new ActualModelCohort(c,name)){
            j.getWritableDatabase().execSQL("INSERT INTO cohort_plan(id,m,build,registered,start,end) VALUES(1,?,?,?,?,?)",new Object[]{id,com.enaclee.enaverse.BuildConfig.SOURCE_SHA,registered,start,end});
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,start,1,2,2,.8,.2,0,0,mid,lo,hi);
            TrainingMembership m=TrainingMembership.create(Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.emptyList());
            java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");field.setAccessible(true);field.set(f,m);
            Market.Bar anchor=new Market.Bar(start-MIN,100,100,100,100,1);store.write(id,Collections.singletonList(anchor));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,anchor.t,"WS_CONFIRMED",start,start+1});
            ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,store.load(id)),start+2000);
            assertTrue(store.forecastWithEvidence(id,f,start+5000,100,start+2000,input));
            String output=ModelInputIdentity.output(100,lo,mid,hi);
            j.getWritableDatabase().execSQL("INSERT INTO cohort_observations VALUES(1,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{start,"FORECAST","forecast-legacy","PUBLISHED",start+2000,start,start+5000,start+6000,input.sha256,m.sha256,output});
            double[] scalpMid={102,103,104,105,106},scalpHi={103,104,105,106,107};
            ScalpStudy.Result scalp=new ScalpStudy.Result("HISTORICAL_SCREEN_PASSED",start,100,300,100,32,false,true,1,2,2,.8,.7,.3,
                new double[][]{scalpMid.clone()},lo,scalpMid,scalpHi,ScalpStructure.compute(new TreeMap<>()));
            java.lang.reflect.Field scalpMembership=ScalpStudy.Result.class.getDeclaredField("membership");
            scalpMembership.setAccessible(true);scalpMembership.set(scalp,m);
            List<ScalpStudy.HorizonScore> horizons=new ArrayList<>();
            for(int h=1;h<=5;h++)horizons.add(new ScalpStudy.HorizonScore(h,100,100,400,400,80,40,30));
            java.lang.reflect.Field horizonScores=ScalpStudy.Result.class.getDeclaredField("horizonScores");
            horizonScores.setAccessible(true);horizonScores.set(scalp,horizons);
            assertTrue(store.scalpForecastWithEvidence(id,scalp,start+5000,start+2000,input));
            String scalpOutput=ModelInputIdentity.output(100,lo,scalpMid,scalpHi);
            j.getWritableDatabase().execSQL("INSERT INTO cohort_observations VALUES(1,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{start,"CSCALP","cscalp-knn-v1-own","PUBLISHED",start+2000,start,start+5000,start+6000,input.sha256,m.sha256,scalpOutput});
            Market.Bar y=new Market.Bar(start,101,101,101,101,1);store.write(id,Collections.singletonList(y));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,y.t,"WS_CONFIRMED",start+MIN,start+MIN+1});
            long onlyForecast=start+10*MIN;
            Market.Bar laterAnchor=new Market.Bar(onlyForecast-MIN,100,100,100,100,1);
            store.write(id,Collections.singletonList(laterAnchor));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,laterAnchor.t,"WS_CONFIRMED",onlyForecast,onlyForecast+1});
            Forecast.Result extra=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,onlyForecast,1,2,2,.8,.2,0,0,mid,lo,hi);
            field.set(extra,m);
            ModelInputIdentity extraInput=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,store.load(id)),onlyForecast+2000);
            assertTrue(store.forecastWithEvidence(id,extra,onlyForecast+5000,100,onlyForecast+2000,extraInput));
            j.getWritableDatabase().execSQL("INSERT INTO cohort_observations VALUES(1,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{onlyForecast,"FORECAST","forecast-legacy","PUBLISHED",onlyForecast+2000,onlyForecast,onlyForecast+5000,onlyForecast+6000,extraInput.sha256,m.sha256,output});
            store.write(id,Collections.singletonList(new Market.Bar(onlyForecast,103,103,103,103,1)));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,onlyForecast,"WS_CONFIRMED",onlyForecast+MIN,onlyForecast+MIN+1});
            j.seal(store);byte[] before=j.exportEvidence();JSONObject result=new JSONObject(new String(before,java.nio.charset.StandardCharsets.UTF_8).split("\\n")[1]);
            assertEquals(288,result.getJSONArray("slots").length());
            JSONArray forecast=result.getJSONObject("metrics").getJSONArray("forecast-legacy");
            assertEquals(2,forecast.getJSONObject(0).getInt("scored"));
            JSONObject paired=CohortAudit.verify(result).getJSONObject("paired");
            assertFalse(paired.getBoolean("promotion_allowed"));
            JSONObject groups=paired.getJSONObject("groups");
            JSONObject h1=groups.getJSONArray("cscalp-selected").getJSONObject(0);
            JSONObject h2=groups.getJSONArray("cscalp-selected").getJSONObject(1);
            assertEquals(288,h1.getInt("scheduled"));assertEquals(1,h1.getInt("both_anchor_verified"));assertEquals(1,h1.getInt("matched_scored"));
            assertEquals(0,h1.getDouble("forecast_mae"),1e-8);
            assertEquals(10000*Math.log(102d/101d),h1.getDouble("cscalp_mae"),1e-8);
            assertEquals(10000*Math.log(101d/100d),h1.getDouble("persistence_mae"),1e-8);
            assertEquals(1,h1.getInt("forecast_lower_loss"));assertEquals(0,h2.getInt("matched_scored"));assertTrue(h2.isNull("forecast_mae"));
            assertEquals(1,groups.getJSONArray("cscalp-knn-v1-own").getJSONObject(0).getInt("matched_scored"));
            assertEquals(0,groups.getJSONArray("cscalp-knn-v1-peer").getJSONObject(0).getInt("matched_scored"));
            JSONObject altered=new JSONObject(result.toString());
            altered.getJSONArray("slots").getJSONObject(0).getJSONObject("CSCALP").getJSONArray("points").getJSONObject(0)
                .put("target_available",start+MIN+2);
            JSONObject separate=CohortAudit.verify(altered);
            assertEquals("CONSISTENT",separate.getString("state"));
            JSONObject rejected=separate.getJSONObject("paired").getJSONObject("groups").getJSONArray("cscalp-selected").getJSONObject(0);
            assertEquals(1,rejected.getInt("target_mismatch"));assertEquals(0,rejected.getInt("matched_scored"));
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    @Test public void migrationRetainsOriginalSchedule()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-v1-"+UUID.randomUUID()+".db";
        long registered=System.currentTimeMillis()-3*24*60*MIN,start=ProspectivePlan.startAfter(registered);
        android.database.sqlite.SQLiteDatabase raw=c.openOrCreateDatabase(name,Context.MODE_PRIVATE,null);
        try{
            raw.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL)");
            raw.execSQL("INSERT INTO plan VALUES(1,?,?,?,?,?)",new Object[]{"linear:BTCUSDT",com.enaclee.enaverse.BuildConfig.SOURCE_SHA,registered,start,start+288*5*MIN});
            legacyTables(raw);
            raw.execSQL("INSERT INTO observations VALUES(?,?,?,?,?,?,?,?,NULL,NULL,NULL)",new Object[]{start,"FORECAST","forecast-legacy","SKIPPED",start,start,start,start});
            raw.setVersion(1);
        }finally{raw.close();}
        try(ActualModelCohort j=new ActualModelCohort(c,name)){
            ActualCohortPlan p=j.plan();assertEquals(ActualCohortPlan.LEGACY,p.protocol);assertEquals(288,p.slots);assertEquals(5*MIN,p.step);assertEquals(start,p.start);
            assertEquals(1,p.id);assertEquals(1,j.observedSlots(p.id));assertFalse(p.automatic);assertTrue(j.manualPlans().containsKey(p.market));
        }finally{c.deleteDatabase(name);}
    }
    @Test public void cannotSealOrReplaceFuturePlan()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-new-"+UUID.randomUUID()+".db",market="market-"+UUID.randomUUID()+".db";
        try(Store store=new Store(c,market);ActualModelCohort j=new ActualModelCohort(c,name)){
            j.register("linear:BTCUSDT");assertEquals(672,j.plan().slots);assertEquals(14*24*60*MIN,j.plan().end-j.plan().start);try{j.register("linear:BTCUSDT");fail();}catch(IllegalStateException expected){}
            try{j.seal(store);fail();}catch(IllegalStateException expected){}
            try{j.exportEvidence();fail();}catch(IllegalStateException expected){}
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    private static final String BTC="linear:BTCUSDT",ETH="linear:ETHUSDT";
    private static final long NOW=1800000000000L;
    private static String fixtureName(){return "series-test-"+UUID.randomUUID()+".db";}
    private static void legacyTables(android.database.sqlite.SQLiteDatabase d){
        d.execSQL("CREATE TABLE observations(origin INTEGER NOT NULL,family TEXT NOT NULL,model TEXT NOT NULL,status TEXT NOT NULL,calculation INTEGER NOT NULL,attempt_origin INTEGER NOT NULL,created INTEGER NOT NULL,confirmed INTEGER NOT NULL,input_sha TEXT,training_sha TEXT,output_sha TEXT,PRIMARY KEY(origin,family,status)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE seal(id INTEGER PRIMARY KEY CHECK(id=1),payload BLOB NOT NULL,sha TEXT NOT NULL)");
    }
    private static JSONObject evidence(byte[] file)throws Exception{
        return new JSONObject(new String(file,java.nio.charset.StandardCharsets.UTF_8).split("\n")[1]);
    }
    @Test public void independentMarketsAndRepeatedSeriesSurviveRestart()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name=fixtureName(),market=fixtureName();
        try(Store store=new Store(c,market)){
            ActualCohortPlan btc,eth,second;
            try(ActualModelCohort j=CohortFixture.open(c,name,NOW)){
                btc=j.register(BTC);
                eth=j.registerAutomatic(ETH);
                assertNotEquals(btc.id,eth.id);
                assertEquals(2,j.activePlans().size());assertEquals(Collections.singleton(BTC),j.manualPlans().keySet());
                try{j.registerAutomatic(BTC);fail("Overlapping registration");}catch(IllegalStateException expected){}
            }
            long cutoff=btc.end+ProspectiveEvaluation.GRACE+MIN;
            byte[] original;
            try(ActualModelCohort j=CohortFixture.open(c,name,cutoff)){
                assertTrue(btc.sameRegistration(j.activePlans().get(BTC)));
                assertTrue(eth.sameRegistration(j.activePlans().get(ETH)));
                j.seal(store,btc.id);original=j.exportEvidence(btc.id);
                assertEquals(Collections.singleton(ETH),j.activePlans().keySet());
                j.seal(store,eth.id);
                assertEquals(ETH,evidence(j.exportEvidence(eth.id)).getString("market"));
                assertTrue(evidence(j.exportEvidence(eth.id)).getBoolean("automatic"));
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,cutoff-1)){
                try{j.register(BTC);fail("A clock rollback predates the prior seal");}catch(IllegalStateException expected){}
                assertEquals(1,j.history(BTC).size());
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,cutoff+1)){
                second=j.registerAutomatic(BTC);assertTrue(second.id>eth.id);
                assertEquals(second.id,j.plan(BTC).id);
                assertEquals(2,j.history(BTC).size());assertEquals(btc.id,j.history(BTC).get(1).id);
                assertEquals(1,j.history(ETH).size());assertTrue(j.manualPlans().isEmpty());
                assertEquals(Arrays.asList(btc.id,eth.id),j.sealedIds());
                assertEquals(btc.start,j.contradictionMemory(BTC,cutoff).windowStart);
                assertFalse(j.contradictionMemory(btc.id,ETH,cutoff).available);
                assertFalse(j.contradictionMemory(second.id,BTC,cutoff+1).available);
                assertArrayEquals(original,j.exportEvidence(btc.id));
                try{j.exportEvidence(second.id);fail("Unsealed series exported");}catch(IllegalStateException expected){}
            }
            long nextCutoff=second.end+ProspectiveEvaluation.GRACE;
            try(ActualModelCohort j=CohortFixture.open(c,name,nextCutoff)){
                assertTrue(second.sameRegistration(j.activePlans().get(BTC)));
                j.seal(store,second.id);
                assertEquals(btc.start,j.contradictionMemory(BTC,nextCutoff-1).windowStart);
                assertEquals(second.start,j.contradictionMemory(BTC,nextCutoff).windowStart);
                assertEquals(btc.start,j.contradictionMemory(btc.id,BTC,nextCutoff).windowStart);
                assertEquals(3,j.sealedIds().size());
                j.seal(store,btc.id);assertArrayEquals(original,j.exportEvidence(btc.id));
                assertTrue(j.activePlans().isEmpty());
            }
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    private static ModelAttemptJournal.Event attempt(String market,String status,long slot,long delay){
        return new ModelAttemptJournal.Event("FORECAST",market,status,"forecast-legacy",slot,slot,slot+delay,0,0,null);
    }
    @Test public void observationsAreScopedBySeries()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name=fixtureName(),market=fixtureName();
        try(Store store=new Store(c,market)){
            ActualCohortPlan btc,eth;
            try(ActualModelCohort j=CohortFixture.open(c,name,NOW)){btc=j.register(BTC);eth=j.register(ETH);}
            try(ActualModelCohort j=CohortFixture.open(c,name,btc.start+1500)){
                ModelAttemptJournal.Event event=attempt(BTC,"SKIPPED",btc.start,20);
                j.observe(eth,event,null);
                j.observe(new ActualCohortPlan(eth.id,BTC,btc.build,btc.protocol,btc.registered,btc.start,btc.end),event,null);
                assertEquals(0,j.observedSlots(eth.id));
                j.observe(btc,event,null);j.observe(btc,event,null);
                j.observe(eth,attempt(ETH,"SKIPPED",eth.start,100),null);
                j.observe(eth,attempt(ETH,"WAITING",eth.start,110),null);
                assertEquals(1,j.observedSlots(btc.id));assertEquals(1,j.observedSlots(eth.id));
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,btc.start+btc.step+30001)){
                j.observe(btc,attempt(BTC,"SKIPPED",btc.start+btc.step,20),null);assertEquals(1,j.observedSlots(btc.id));
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,btc.end+ProspectiveEvaluation.GRACE)){
                for(ActualCohortPlan p:Arrays.asList(btc,eth)){
                    j.seal(store,p.id);
                    JSONObject root=evidence(j.exportEvidence(p.id));
                    assertEquals(p.id,root.getLong("series_id"));assertEquals(p.market,root.getString("market"));
                    assertEquals(671,CohortAudit.verify(root).getJSONObject("state_counts").getInt("FORECAST:UNOBSERVED"));
                    JSONArray events=root.getJSONArray("slots").getJSONObject(0).getJSONObject("FORECAST").getJSONArray("observations");
                    assertEquals(p==btc?1:2,events.length());
                    assertEquals(p.start+(p==btc?20:100),events.getJSONObject(0).getLong("created"));
                }
                // A valid digest belonging to another market must not turn into evidence for this id.
                j.getWritableDatabase().execSQL("UPDATE cohort_seal SET payload=(SELECT payload FROM cohort_seal WHERE id=2),sha=(SELECT sha FROM cohort_seal WHERE id=2) WHERE id=1");
                try{j.exportEvidence(btc.id);fail("Cross-market seal accepted");}catch(java.io.IOException expected){}
                assertEquals(ETH,evidence(j.exportEvidence(eth.id)).getString("market"));
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,eth.start+eth.step+100)){
                j.observe(eth,attempt(ETH,"SKIPPED",eth.start+eth.step,20),null);
                assertEquals(1,j.observedSlots(eth.id));
            }
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    @Test public void migrationPreservesClosedEvidence()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name=fixtureName(),seed=fixtureName(),market=fixtureName();
        try(Store store=new Store(c,market)){
            ActualCohortPlan p;
            try(ActualModelCohort j=CohortFixture.open(c,seed,NOW)){p=j.register(BTC);}
            long cutoff=p.end+ProspectiveEvaluation.GRACE;
            JSONObject legacy;
            try(ActualModelCohort j=CohortFixture.open(c,seed,cutoff)){
                j.seal(store,p.id);legacy=evidence(j.exportEvidence(p.id));
                legacy.remove("series_id");legacy.remove("automatic");CohortAudit.verify(legacy);
            }
            byte[] bytes=legacy.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
            java.io.ByteArrayOutputStream packed=new java.io.ByteArrayOutputStream();
            try(java.util.zip.GZIPOutputStream gzip=new java.util.zip.GZIPOutputStream(packed)){gzip.write(bytes);}
            StringBuilder sha=new StringBuilder();
            for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(bytes))sha.append(String.format(Locale.ROOT,"%02x",b&255));
            byte[] expected=("ENAVERSE-ACTUAL-COHORT-1\n"+legacy+"\nSHA256 "+sha+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try(android.database.sqlite.SQLiteDatabase raw=c.openOrCreateDatabase(name,Context.MODE_PRIVATE,null)){
                raw.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,protocol TEXT NOT NULL DEFAULT 'actual-24h-v1')");
                legacyTables(raw);raw.setVersion(2);
                raw.execSQL("INSERT INTO plan VALUES(1,?,?,?,?,?,?)",new Object[]{BTC,p.build,p.registered,p.start,p.end,p.protocol});
                raw.execSQL("INSERT INTO seal VALUES(1,?,?)",new Object[]{packed.toByteArray(),sha.toString()});
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,cutoff+1)){
                assertTrue(j.isSealed(1));assertTrue(j.activePlans().isEmpty());
                assertFalse(j.contradictionMemory(BTC,cutoff-1).available);
                assertEquals(sha.toString(),j.contradictionMemory(BTC,cutoff).sourceSha);
                assertArrayEquals(expected,j.exportEvidence(1));
                j.register(ETH);j.register(BTC);
            }
            try(ActualModelCohort j=CohortFixture.open(c,name,cutoff+2)){
                assertEquals(2,j.activePlans().size());assertArrayEquals(expected,j.exportEvidence(1));
                try(android.database.Cursor row=j.getReadableDatabase().rawQuery("SELECT payload,sha FROM seal WHERE id=1",null)){
                    assertTrue(row.moveToFirst());assertArrayEquals(packed.toByteArray(),row.getBlob(0));assertEquals(sha.toString(),row.getString(1));
                }
            }
        }finally{c.deleteDatabase(name);c.deleteDatabase(seed);c.deleteDatabase(market);}
    }
}
