package com.enaclee.enaverse.data;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ModelLifecycleDeviceTest{
    @Test public void restartAndBlockedPromotionRace()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="lifecycle-"+UUID.randomUUID()+".db";
        File dir=new File(c.getCacheDir(),"lifecycle-"+UUID.randomUUID());long start=System.currentTimeMillis()/MIN*MIN-10000*MIN;
        try{
            ResearchDataset ds=LifecycleStudyDeviceTest.fixture(start,false,false,true);
            File file=DatasetArchive.save(dir,ds);DatasetArchive.Verified v=DatasetArchive.open(dir,file.getName());
            try(ModelLifecycle l=new ModelLifecycle(c,name)){
                assertTrue(l.train(v).contains("HISTORICAL_NOT_BEATEN"));assertNull(l.plan());assertEquals(0,l.champion(ds.market,1).revision);
                try{l.train(v);fail();}catch(IOException expected){}
                try{l.register(ds.market,1);fail();}catch(IOException expected){}
                try{l.selectResearchChampion(ds.market,1,0,false);fail();}catch(IOException expected){}
            }
            try(ModelLifecycle l=new ModelLifecycle(c,name);ModelLifecycle other=new ModelLifecycle(c,name)){
                assertTrue(l.history(ds.market).contains("HISTORICAL_NOT_BEATEN"));assertNull(l.champion(ds.market,1).id);
                assertTrue(l.verifyLatestTraining(dir,ds.market,1).contains("Локальная воспроизводимость подтверждена"));
                assertTrue(l.verifyLatestTraining(dir,ds.market,1).contains("VALIDATION"));
                android.database.sqlite.SQLiteDatabase db=l.getWritableDatabase();
                db.execSQL("UPDATE candidates SET build='tampered'");
                try{l.verifyLatestTraining(dir,ds.market,1);fail();}catch(IOException expected){}
                db.execSQL("UPDATE candidates SET build=?",new Object[]{com.enaclee.enaverse.BuildConfig.SOURCE_SHA});
                assertTrue(l.verifyLatestTraining(dir,ds.market,1).contains("Локальная воспроизводимость подтверждена"));
                assertTrue(l.verifyLatestTraining(dir,ds.market,2).contains("Нет сохранённой модели"));
                File unavailable=new File(dir,"not-present");try{l.verifyLatestTraining(unavailable,ds.market,1);fail();}catch(IOException expected){}
                assertNull(l.champion(ds.market,1).id);assertEquals(0,l.champion(ds.market,1).revision);
                try{l.selectResearchChampion(ds.market,1,0,true);fail();}catch(IOException expected){}
                try{other.selectResearchChampion(ds.market,1,1,true);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("revision"));}
                try{l.rollbackResearchChampion(ds.market,1,0,true);fail();}catch(IOException expected){}
                assertEquals(0,other.champion(ds.market,1).revision);
                assertTrue(l.promotionStatus(ds.market,1).contains("PROMOTION_BLOCKED"));
            }
        }finally{c.deleteDatabase(name);if(dir.isDirectory()){File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}}
    }
    @Test public void actualPointerCasAndRollbackFixture()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="lifecycle-cas-"+UUID.randomUUID()+".db";String market="linear:BTCUSDT";
        // Isolated DB fixture exercises only the transaction primitive, not an actual model approval.
        try{
            try(ModelLifecycle l=new ModelLifecycle(c,name);ModelLifecycle other=new ModelLifecycle(c,name)){
                android.database.sqlite.SQLiteDatabase db=l.getWritableDatabase();ModelLifecycle.Champion empty=l.champion(market,1);
                android.content.ContentValues a=new android.content.ContentValues();a.put("candidate","fixture-a");a.putNull("previous");a.put("revision",1L);
                db.beginTransaction();try{ModelLifecycle.writeReference(db,market,1,empty,a);db.setTransactionSuccessful();}finally{db.endTransaction();}
                ModelLifecycle.Champion first=other.champion(market,1);assertEquals("fixture-a",first.id);assertEquals(1,first.revision);
                android.content.ContentValues b=new android.content.ContentValues();b.put("candidate","fixture-b");b.put("previous","fixture-a");b.put("revision",2L);
                db.beginTransaction();try{ModelLifecycle.writeReference(db,market,1,first,b);db.setTransactionSuccessful();}finally{db.endTransaction();}
                db.beginTransaction();try{try{ModelLifecycle.writeReference(db,market,1,first,b);fail();}catch(IOException expected){}}finally{db.endTransaction();}
                ModelLifecycle.Champion second=other.champion(market,1);assertEquals("fixture-b",second.id);
                try{l.rollbackResearchChampion(market,1,second.revision,false);fail("Rollback accepted without approval");}
                catch(IOException expected){assertTrue(expected.getMessage().contains("Owner approval"));}
                try{l.rollbackResearchChampion(market,1,second.revision,true);fail("Rollback accepted without artifact evidence");}
                catch(IOException expected){assertTrue(expected.getMessage().contains("artifact unavailable"));}
                ModelLifecycle.Champion unchanged=other.champion(market,1);
                assertEquals("fixture-b",unchanged.id);assertEquals("fixture-a",unchanged.previous);assertEquals(2,unchanged.revision);
                android.content.ContentValues r=new android.content.ContentValues();r.put("candidate",second.previous);r.putNull("previous");r.put("revision",3L);
                db.beginTransaction();try{ModelLifecycle.writeReference(db,market,1,second,r);db.setTransactionSuccessful();}finally{db.endTransaction();}
            }
            try(ModelLifecycle reopened=new ModelLifecycle(c,name)){assertEquals("fixture-a",reopened.champion(market,1).id);assertEquals(3,reopened.champion(market,1).revision);}
        }finally{c.deleteDatabase(name);}
    }
    @Test public void interruptedTrainingPreservesReservation()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="lifecycle-"+UUID.randomUUID()+".db";
        File dir=new File(c.getCacheDir(),"lifecycle-"+UUID.randomUUID());
        try{
            ResearchDataset ds=LifecycleStudyDeviceTest.fixture(System.currentTimeMillis()/MIN*MIN-10000*MIN,false,false,false);File f=DatasetArchive.save(dir,ds);DatasetArchive.Verified v=DatasetArchive.open(dir,f.getName());
            try(ModelLifecycle l=new ModelLifecycle(c,name)){
                Thread.currentThread().interrupt();try{l.train(v);fail();}catch(java.util.concurrent.CancellationException expected){}finally{Thread.interrupted();}
                l.recoverInterrupted();assertTrue(l.history(ds.market).contains("FAILED"));try{l.train(v);fail();}catch(IOException expected){}
            }
        }finally{Thread.interrupted();c.deleteDatabase(name);if(dir.isDirectory()){File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}}
    }
}
