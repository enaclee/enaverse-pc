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
            j.getWritableDatabase().execSQL("INSERT INTO plan(id,m,build,registered,start,end) VALUES(1,?,?,?,?,?)",new Object[]{id,com.enaclee.enaverse.BuildConfig.SOURCE_SHA,registered,start,end});
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,start,1,2,2,.8,.2,0,0,mid,lo,hi);
            TrainingMembership m=TrainingMembership.create(Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.singletonList(start-20*MIN),Collections.singletonList(start-10*MIN),Collections.emptyList());
            java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");field.setAccessible(true);field.set(f,m);
            Market.Bar anchor=new Market.Bar(start-MIN,100,100,100,100,1);store.write(id,Collections.singletonList(anchor));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,anchor.t,"WS_CONFIRMED",start,start+1});
            ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,store.load(id)),start+2000);
            assertTrue(store.forecastWithEvidence(id,f,start+5000,100,start+2000,input));
            String output=ModelInputIdentity.output(100,lo,mid,hi);
            j.getWritableDatabase().execSQL("INSERT INTO observations VALUES(?,?,?,?,?,?,?,?,?,?,?)",new Object[]{start,"FORECAST","forecast-legacy","PUBLISHED",start+2000,start,start+5000,start+6000,input.sha256,m.sha256,output});
            Market.Bar y=new Market.Bar(start,101,101,101,101,1);store.write(id,Collections.singletonList(y));
            store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,y.t,"WS_CONFIRMED",start+MIN,start+MIN+1});
            j.seal(store);byte[] before=j.exportEvidence();JSONObject result=new JSONObject(new String(before,java.nio.charset.StandardCharsets.UTF_8).split("\\n")[1]);
            assertEquals(288,result.getJSONArray("slots").length());JSONArray metrics=result.getJSONObject("metrics").getJSONArray("forecast-legacy");
            assertEquals(1,metrics.getJSONObject(0).getInt("scored"));assertEquals(1,metrics.getJSONObject(4).getInt("issued"));assertEquals(0,metrics.getJSONObject(4).getInt("scored"));
            assertEquals(0,result.getJSONObject("metrics").getJSONArray("cscalp-knn-v1-peer").getJSONObject(0).getInt("issued"));
            JSONObject audit=CohortAudit.verify(result);assertEquals("CONSISTENT",audit.getString("state"));assertFalse(audit.getBoolean("promotion_allowed"));
            assertEquals(287,audit.getJSONObject("state_counts").getInt("FORECAST:UNOBSERVED"));
            JSONObject wrong=new JSONObject(result.toString());wrong.getJSONObject("metrics").getJSONArray("forecast-legacy").getJSONObject(0).put("mae",999d);
            try{CohortAudit.verify(wrong);fail("Altered MAE accepted");}catch(IllegalArgumentException expected){}
            wrong=new JSONObject(result.toString());wrong.getJSONArray("slots").getJSONObject(0).getJSONObject("FORECAST").getJSONArray("points").getJSONObject(0).put("target_available",start+1000);
            try{CohortAudit.verify(wrong);fail("Future leakage accepted");}catch(IllegalArgumentException expected){}
            wrong=new JSONObject(result.toString());wrong.getJSONArray("slots").remove(1);
            try{CohortAudit.verify(wrong);fail("Missing denominator slot accepted");}catch(IllegalArgumentException expected){}
            store.getWritableDatabase().execSQL("DELETE FROM forecast_points");j.seal(store);assertArrayEquals(before,j.exportEvidence());
            try(ActualModelCohort again=new ActualModelCohort(c,name)){assertArrayEquals(before,again.exportEvidence());}
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
    @Test public void migrationRetainsOriginalSchedule()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-v1-"+UUID.randomUUID()+".db";
        long registered=System.currentTimeMillis()-3*24*60*MIN,start=ProspectivePlan.startAfter(registered);
        android.database.sqlite.SQLiteDatabase raw=c.openOrCreateDatabase(name,Context.MODE_PRIVATE,null);
        try{
            raw.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL)");
            raw.execSQL("INSERT INTO plan VALUES(1,?,?,?,?,?)",new Object[]{"linear:BTCUSDT",com.enaclee.enaverse.BuildConfig.SOURCE_SHA,registered,start,start+288*5*MIN});
            raw.setVersion(1);
        }finally{raw.close();}
        try(ActualModelCohort j=new ActualModelCohort(c,name)){
            ActualCohortPlan p=j.plan();assertEquals(ActualCohortPlan.LEGACY,p.protocol);assertEquals(288,p.slots);assertEquals(5*MIN,p.step);assertEquals(start,p.start);
        }finally{c.deleteDatabase(name);}
    }
    @Test public void cannotSealOrReplaceFuturePlan()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="actual-new-"+UUID.randomUUID()+".db",market="market-"+UUID.randomUUID()+".db";
        try(Store store=new Store(c,market);ActualModelCohort j=new ActualModelCohort(c,name)){
            j.register("linear:BTCUSDT");assertEquals(672,j.plan().slots);assertEquals(14*24*60*MIN,j.plan().end-j.plan().start);try{j.register("spot:BTCUSDT");fail();}catch(IllegalStateException expected){}
            try{j.seal(store);fail();}catch(IllegalStateException expected){}
            try{j.exportEvidence();fail();}catch(IllegalStateException expected){}
        }finally{c.deleteDatabase(name);c.deleteDatabase(market);}
    }
}
