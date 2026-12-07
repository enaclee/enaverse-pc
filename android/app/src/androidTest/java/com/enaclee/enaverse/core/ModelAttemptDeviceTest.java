package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ModelAttemptDeviceTest {
    @Test public void firstStatusIsImmutableAndTransitionsPersist(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="attempt-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=System.currentTimeMillis()/Market.MIN*Market.MIN,now=t+1000;
        ModelInputIdentity a=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now);
        ModelInputIdentity b=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now+1);
        try{
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                ModelAttemptJournal.Event e=new ModelAttemptJournal.Event("FORECAST",id,"QUOTE_UNAVAILABLE","forecast-legacy",now,t,now+1,70,30,null);
                j.append(Collections.singletonList(e),a);j.append(Collections.singletonList(e),b);
                TrainingMembership m=TrainingMembership.create(Collections.singletonList(t-10*Market.MIN),Collections.singletonList(t-5*Market.MIN),Collections.singletonList(t-10*Market.MIN),Collections.singletonList(t-5*Market.MIN),Collections.emptyList());
                j.append(Collections.singletonList(new ModelAttemptJournal.Event("FORECAST",id,"PUBLISHED","forecast-legacy",now,t,now+2,70,30,TestStrings.repeat('a',64),m)),a);
                try(android.database.Cursor cursor=j.getReadableDatabase().rawQuery("SELECT payload FROM membership WHERE sha=?",new String[]{m.sha256})){assertTrue(cursor.moveToFirst());assertEquals(m.payload,cursor.getString(0));}
            }
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                String r=j.report(id,now+10);assertTrue(r.contains("QUOTE_UNAVAILABLE: 1"));assertTrue(r.contains("PUBLISHED: 1"));assertTrue(r.contains(a.sha256));assertFalse(r.contains(b.sha256));
            }
        }finally{c.deleteDatabase(name);}
    }
    @Test public void filteredStatusHistoryIsObservedNotScheduled()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="attempt-history-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=System.currentTimeMillis()/Market.MIN*Market.MIN,now=t+1000;
        ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now);
        try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
            List<ModelAttemptJournal.Event> events=Arrays.asList(
                new ModelAttemptJournal.Event("FORECAST",id,"QUOTE_UNAVAILABLE","forecast-legacy",now,t,now+1,70,30,null),
                new ModelAttemptJournal.Event("FORECAST",id,"PUBLISHED","forecast-legacy",now,t,now+2,70,30,TestStrings.repeat('a',64)),
                new ModelAttemptJournal.Event("CSCALP",id,"INSTRUMENT_BLOCKED","cscalp-knn-v1-own",now,t,now+3,0,0,null),
                new ModelAttemptJournal.Event("FORECAST","linear:ETHUSDT","QUOTE_UNAVAILABLE","forecast-legacy",now,t,now+4,0,0,null),
                new ModelAttemptJournal.Event("FORECAST",id,"JOURNAL_REJECTED","forecast-legacy",now,t,now+20,0,0,null));
            j.append(events,input);j.append(events,input);
            org.json.JSONObject all=j.statusHistory(id,"",7,"","",now+10);
            assertEquals(3,all.getLong("total_observed_status_rows"));assertEquals(3,all.getJSONArray("rows").length());
            org.json.JSONObject denied=j.statusHistory(id,"FORECAST",1,"","NOT_PUBLISHED",now+10);
            assertEquals(1,denied.getLong("total_observed_status_rows"));assertEquals("QUOTE_UNAVAILABLE",denied.getJSONArray("rows").getJSONObject(0).getString("status"));
            assertEquals(1,j.statusHistory(id,"CSCALP",1,"","INSTRUMENT_BLOCKED",now+10).getLong("total_observed_status_rows"));
            assertEquals(0,j.statusHistory(id,"FORECAST",1,"","JOURNAL_REJECTED",now+10).getLong("total_observed_status_rows"));
            assertEquals(1,j.statusHistory(id,"FORECAST",1,"","JOURNAL_REJECTED",now+30).getLong("total_observed_status_rows"));
            assertEquals(0,j.statusHistory(id,"",1,"","NO_SUCH_STATUS",now+30).getLong("total_observed_status_rows"));
            String build=com.enaclee.enaverse.BuildConfig.SOURCE_SHA;
            assertEquals(4,j.statusHistory(id,"",7,build,"",now+30).getLong("total_observed_status_rows"));
            String other=TestStrings.repeat('a',40).equals(build)?TestStrings.repeat('b',40):TestStrings.repeat('a',40);
            assertEquals(0,j.statusHistory(id,"",7,other,"",now+30).getLong("total_observed_status_rows"));
            assertTrue(all.getString("limitations").contains("Missing rows are unknown"));
            try{j.statusHistory(id,"FORECAST",1,"","' OR 1=1",now+10);fail();}catch(IllegalArgumentException expected){}
        }finally{c.deleteDatabase(name);}
    }
    @Test public void v2UpgradeRetainsRowsAndIndexesObservedTime()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="attempt-upgrade-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=System.currentTimeMillis()/Market.MIN*Market.MIN,now=t+1000;
        ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now);
        try{
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                j.append(Collections.singletonList(new ModelAttemptJournal.Event("FORECAST",id,"QUOTE_UNAVAILABLE","forecast-legacy",now,t,now+1,70,30,null)),input);
                android.database.sqlite.SQLiteDatabase d=j.getWritableDatabase();
                d.execSQL("DROP INDEX attempts_market_observed");d.setVersion(2);
            }
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                assertEquals(1,j.statusHistory(id,"",7,"","",now+2).getLong("total_observed_status_rows"));
                assertEquals(3,j.getReadableDatabase().getVersion());
                try(android.database.Cursor r=j.getReadableDatabase().rawQuery("EXPLAIN QUERY PLAN SELECT count(*) FROM attempts INDEXED BY attempts_market_observed WHERE m=? AND observed>=? AND observed<=?",new String[]{id,"0",Long.toString(now+2)})){
                    boolean indexed=false;StringBuilder plan=new StringBuilder();while(r.moveToNext()){plan.append(r.getString(3)).append("\n");indexed|=r.getString(3).contains("attempts_market_observed");}assertTrue(plan.toString(),indexed);
                }
            }
        }finally{c.deleteDatabase(name);}
    }
}
