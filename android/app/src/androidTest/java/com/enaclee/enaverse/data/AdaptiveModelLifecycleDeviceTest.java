package com.enaclee.enaverse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.core.*;
import org.json.JSONObject;
import org.junit.Test;
import java.io.*;
import java.util.UUID;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Local-only historical fixture: checks registry admission/replay, never market evidence. */
public class AdaptiveModelLifecycleDeviceTest {
    private static void request(SQLiteDatabase db,String id,String market,long through,long created,String reason) {
        ContentValues v=new ContentValues();
        v.put("id",id);v.put("market",market);v.put("horizon",1);v.put("created",created);v.put("after_end",through);
        v.put("reason",reason);v.put("state","PENDING");db.insertOrThrow("retrain_requests",null,v);
    }

    private static String reason(long created)throws Exception{
        AdaptiveStudyWindow w=new AdaptiveStudyWindow(created-MIN,created);
        return new JSONObject().put("version",AdaptiveStudyWindow.VERSION)
            .put("trigger",new JSONObject().put("kind","FIXTURE").put("source_sha",new String(new char[64]).replace('\0','d')))
            .put("start",w.start).put("train_end",w.trainEnd).put("validation_end",w.validationEnd).put("end",w.end).toString();
    }

    private static String state(SQLiteDatabase db,String id){
        return android.database.DatabaseUtils.stringForQuery(db,"SELECT state FROM retrain_requests WHERE id=?",new String[]{id});
    }

    @Test public void blockedPredecessorsDoNotFreezeOrStarveReadyWork()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="queue-"+UUID.randomUUID()+".db",storeName="queue-bars-"+UUID.randomUUID()+".db",market="linear:L06QUEUE";
        File dir=new File(c.getCacheDir(),"queue-"+UUID.randomUUID());
        long now=System.currentTimeMillis()/MIN*MIN,old=now-90000*MIN,qual=old+21000*MIN,
            shadow=qual+21000*MIN,ready=shadow+21000*MIN;
        try{
            try(ModelLifecycle l=new ModelLifecycle(c,name);Store store=new Store(c,storeName)){
                SQLiteDatabase db=l.getWritableDatabase();
                db.execSQL("INSERT INTO candidates(id,market,horizon,build,created,train_start,validation_end,protocol,state) "+
                    "VALUES('existing-candidate',?,1,'test-build',?,?,?,'{}','FAILED')",new Object[]{market,old,old+MIN,old+60*MIN});
                db.execSQL("INSERT INTO qualifications(candidate,start,end,state) VALUES('existing-candidate',?,?,'RESERVED')",
                    new Object[]{qual+10*MIN,qual+100*MIN});
                db.execSQL("INSERT INTO cohorts(id,candidate,registered,start,end,state,revision) "+
                    "VALUES('shadow','existing-candidate',?,?,?,'SEALED',0)",new Object[]{shadow,shadow+10*MIN,shadow+100*MIN});
                // This other horizon's OOS lookback begins exactly at validationEnd.
                // SQLite TEXT-bound arguments must not turn adjacency into an overlap.
                db.execSQL("INSERT INTO candidates(id,market,horizon,build,created,train_start,validation_end,protocol,state) "+
                    "VALUES('future-candidate',?,5,'test-build',?,?,?,'{}','OOS_PENDING')",new Object[]{market,ready,old+MIN,old+60*MIN});
                db.execSQL("INSERT INTO qualifications(candidate,start,end,state) VALUES('future-candidate',?,?,'RESERVED')",
                    new Object[]{ready+(16129+6)*MIN,ready+20000*MIN});
                request(db,"malformed",market,old-2*MIN,old-MIN,"{}");
                request(db,"train",market,old-MIN,old,reason(old));
                request(db,"oos",market,qual-MIN,qual,reason(qual));
                request(db,"shadow",market,shadow-MIN,shadow,reason(shadow));
                request(db,"ready",market,ready-MIN,ready,reason(ready));
                request(db,"waiting",market,now-MIN,now,reason(now));
                assertNull(l.nextAutomaticStudy(market)); // manual work is never adopted
                assertTrue(l.executeRetrain(store,dir,market).contains("INSUFFICIENT_TRAIN"));
                assertEquals("BLOCKED_INVALID_REQUEST",state(db,"malformed"));
                assertEquals("BLOCKED_TRAIN_OVERLAP",state(db,"train"));
                assertEquals("BLOCKED_OOS_OVERLAP",state(db,"oos"));
                assertEquals("BLOCKED_SHADOW_OVERLAP",state(db,"shadow"));
                assertEquals("COMPLETED",state(db,"ready"));
                assertEquals("PENDING",state(db,"waiting"));
                assertEquals(1,dir.listFiles().length);
                assertEquals(new AdaptiveStudyWindow(ready-MIN,ready).start,DatasetArchive.open(dir,dir.list()[0]).dataset.start);
                try{l.trainFresh(null,dir,market,1);fail("Overlapping explicit study was frozen");}
                catch(IOException expected){assertEquals("BLOCKED_TRAIN_OVERLAP",expected.getMessage());}
                assertEquals(reason(old),android.database.DatabaseUtils.stringForQuery(db,
                    "SELECT reason FROM retrain_requests WHERE id='train'",null));
                // Simulate process loss after the immutable archive was published, before commit.
                db.execSQL("UPDATE candidates SET state='TRAINING' WHERE id=(SELECT candidate FROM retrain_requests WHERE id='ready')");
                db.execSQL("UPDATE retrain_requests SET state='RUNNING' WHERE id='ready'");
            }
            try(ModelLifecycle l=new ModelLifecycle(c,name)){
                l.recoverInterrupted();l.recoverInterrupted();
                SQLiteDatabase db=l.getReadableDatabase();
                assertEquals("FAILED",state(db,"ready"));
                assertEquals("waiting",l.pendingRetrain(market).id);
                // A waiting-only pass never calls Store, never re-freezes and writes no duplicate events.
                assertTrue(l.executeRetrain(null,dir,market).contains("ожидаем"));
                assertEquals(4,android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM events WHERE kind='RETRAIN_BLOCKED'",null));
                assertEquals(1,dir.listFiles().length);assertNull(l.champion(market,1).id);
            }
        }finally{
            c.deleteDatabase(name);c.deleteDatabase(storeName);
            File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();
        }
    }

    @Test public void directClaimAlsoChecksScheduleAndReplayBindsTrigger() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="adaptive-fixture-"+UUID.randomUUID()+".db",market="linear:L06FIXTURE";
        File dir=new File(c.getCacheDir(),"adaptive-fixture-"+UUID.randomUUID());
        long created=(System.currentTimeMillis()/MIN-20500)*MIN+137,through=created-100*MIN;
        AdaptiveStudyWindow w=new AdaptiveStudyWindow(through,created);
        JSONObject reason=new JSONObject().put("version",AdaptiveStudyWindow.VERSION)
            .put("trigger",new JSONObject().put("kind","TEST_ONLY").put("source_sha",new String(new char[64]).replace('\0','a')))
            .put("start",w.start).put("train_end",w.trainEnd).put("validation_end",w.validationEnd).put("end",w.end);
        ResearchDataset fixture=LifecycleStudyDeviceTest.fixture(w.start,false,false,true);
        ResearchDataset ds=new ResearchDataset(market,w.start,w.end,w.end,w.trainEnd,w.validationEnd,6,1,1,30000,fixture.rows());
        ResearchDataset wrong=new ResearchDataset(market,w.start,w.end,w.end,w.trainEnd-MIN,w.validationEnd,6,1,1,30000,fixture.rows());
        try {
            DatasetArchive.Verified full=DatasetArchive.open(dir,DatasetArchive.save(dir,ds).getName());
            DatasetArchive.Verified bad=DatasetArchive.open(dir,DatasetArchive.save(dir,wrong).getName());
            try(ModelLifecycle l=new ModelLifecycle(c,name)){
                SQLiteDatabase db=l.getWritableDatabase();
                request(db,"legacy",market,through,created,"[]");
                try{l.train(full,"legacy");fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("re-arm"));}
                request(db,"adaptive",market,through,created,reason.toString());
                try{l.train(bad,"adaptive");fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("frozen adaptive"));}
                l.train(full,"adaptive");
            }
            try(ModelLifecycle l=new ModelLifecycle(c,name)){
                assertTrue(l.verifyLatestTraining(dir,market,1).contains("Локальная воспроизводимость подтверждена"));
                assertEquals(0,l.champion(market,1).revision);assertNull(l.champion(market,1).id);
                reason.getJSONObject("trigger").put("kind","CHANGED_AFTER_FIT");
                l.getWritableDatabase().execSQL("UPDATE retrain_requests SET reason=? WHERE id='adaptive'",new Object[]{reason.toString()});
                try{l.verifyLatestTraining(dir,market,1);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("Adaptive request replay mismatch"));}
            }
        }finally{
            c.deleteDatabase(name);File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();
        }
    }
}
