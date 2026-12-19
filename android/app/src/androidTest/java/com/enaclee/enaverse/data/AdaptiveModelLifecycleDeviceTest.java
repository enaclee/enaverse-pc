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
