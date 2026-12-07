package com.enaclee.enaverse.core;
import android.content.Context;
import android.database.Cursor;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class AtomicProvenanceDeviceTest {
    private static long count(Store s,String table){try(Cursor c=s.getReadableDatabase().rawQuery("SELECT count(*) FROM "+table,null)){c.moveToFirst();return c.getLong(0);}}
    @Test public void missingEvidenceRollsBackBothFamiliesAndLegacyRemainsUnknown(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="atomic-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long o=(System.currentTimeMillis()/Market.MIN-10)*Market.MIN;
        double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
        Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,o,1,2,2,.8,.2,0,0,mid,lo,hi);
        ScalpStudy.Result r=new ScalpStudy.Result("HISTORICAL_SCREEN_PASSED",o,100,300,100,32,true,true,1,2,2,.8,.7,.3,new double[][]{mid.clone()},lo,mid,hi,ScalpStructure.compute(new TreeMap<>()));
        try(Store s=new Store(c,name)){
            s.write(id,Collections.singletonList(new Market.Bar(o-Market.MIN,100,100,100,100,1)));
            assertFalse(s.forecastWithEvidence(id,f,o+100,100,o,null));assertFalse(s.scalpForecastWithEvidence(id,r,o+100,o,null));
            for(String table:new String[]{"forecasts","forecast_points","scalp_points","prediction_provenance","prediction_membership"})assertEquals(table,0,count(s,table));
            assertTrue(s.forecast(id,f,o+100,100));assertTrue(s.scalpForecast(id,r,o+100));
            assertEquals(0,count(s,"prediction_provenance"));
        }finally{c.deleteDatabase(name);}
    }
    @Test public void v6MigrationRetainsLegacyAndV7EvidenceRoundTrips()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="proof-"+UUID.randomUUID()+".db",copy="proof-copy-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long o=(System.currentTimeMillis()/Market.MIN-10)*Market.MIN;
        try{
            try(Store s=new Store(c,name)){
                s.write(id,Collections.singletonList(new Market.Bar(o-Market.MIN,100,100,100,100,1)));
                s.getWritableDatabase().execSQL("DROP TABLE prediction_provenance");s.getWritableDatabase().execSQL("DROP TABLE prediction_membership");s.getWritableDatabase().setVersion(6);
            }
            try(Store s=new Store(c,name);Store target=new Store(c,copy)){
                assertEquals(7,s.getWritableDatabase().getVersion());assertEquals(1,count(s,"bars"));assertEquals(0,count(s,"prediction_provenance"));
                double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
                Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,o,1,2,2,.8,.2,0,0,mid,lo,hi);
                TrainingMembership m=TrainingMembership.create(Collections.singletonList(o-20*Market.MIN),Collections.singletonList(o-10*Market.MIN),Collections.singletonList(o-20*Market.MIN),Collections.singletonList(o-10*Market.MIN),Collections.emptyList());
                java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");field.setAccessible(true);field.set(f,m);
                ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,s.load(id)),o);
                assertTrue(s.forecastWithEvidence(id,f,o+100,100,o,input));assertEquals(1,count(s,"prediction_provenance"));assertEquals(1,count(s,"prediction_membership"));
                assertFalse(s.forecastWithEvidence(id,f,o+200,100,o,input));assertEquals(1,count(s,"prediction_provenance"));
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                long n=ResearchBackup.exportTo(s.getWritableDatabase(),out);assertEquals(n,ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(out.toByteArray())));
                assertEquals(1,count(target,"prediction_provenance"));assertEquals(1,count(target,"prediction_membership"));
                assertTrue(target.researchIntegrity().contains("PROVENANCE_LOCAL_INTEGRITY_CHECKED"));
                assertTrue(target.cohortCapacity(System.currentTimeMillis()).contains("INSUFFICIENT_CAPACITY_HISTORY"));
                target.getWritableDatabase().execSQL("UPDATE prediction_membership SET payload='invalid'");
                try{target.researchIntegrity();fail();}catch(java.io.IOException expected){}
            }
        }finally{c.deleteDatabase(name);c.deleteDatabase(copy);}
    }
    @Test public void publicationBeyondFormerCountQuotaStillCommitsAtomically()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="proof-growth-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long o=(System.currentTimeMillis()/Market.MIN-10)*Market.MIN;
        try(Store s=new Store(c,name)){
            s.write(id,Collections.singletonList(new Market.Bar(o-Market.MIN,100,100,100,100,1)));
            // Deliberately synthetic unrelated rows; exercise lifetime count only, not provenance integrity.
            s.getWritableDatabase().execSQL("WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<100000) INSERT INTO prediction_provenance SELECT 'spot:BTCUSDT',i,'FORECAST','fixture','fixture',i,i,'fixture','fixture','fixture',1,1,1,1 FROM n");
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",1,1,1,o,1,2,2,.8,.2,0,0,mid,lo,hi);
            TrainingMembership m=TrainingMembership.create(Collections.singletonList(o-20*Market.MIN),Collections.singletonList(o-10*Market.MIN),Collections.singletonList(o-20*Market.MIN),Collections.singletonList(o-10*Market.MIN),Collections.emptyList());
            java.lang.reflect.Field field=Forecast.Result.class.getDeclaredField("membership");field.setAccessible(true);field.set(f,m);
            ModelInputIdentity input=ModelInputIdentity.capture(Collections.emptyMap(),Collections.singletonMap(id,s.load(id)),o);
            assertTrue(s.forecastWithEvidence(id,f,o+100,100,o,input));
            assertEquals(100001,count(s,"prediction_provenance"));assertEquals(1,count(s,"prediction_membership"));assertEquals(5,count(s,"forecast_points"));
            assertFalse(s.forecastWithEvidence(id,f,o+200,100,o,input));assertEquals(100001,count(s,"prediction_provenance"));
        }finally{c.deleteDatabase(name);}
    }
}
