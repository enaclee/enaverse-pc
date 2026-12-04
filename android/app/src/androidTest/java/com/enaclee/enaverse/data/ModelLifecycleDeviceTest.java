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
                try{l.selectResearchChampion(ds.market,1,0,true);fail();}catch(IOException expected){}
                try{other.selectResearchChampion(ds.market,1,1,true);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("revision"));}
                try{l.rollbackResearchChampion(ds.market,1,0,true);fail();}catch(IOException expected){}
                assertEquals(0,other.champion(ds.market,1).revision);
                assertTrue(l.promotionStatus(ds.market,1).contains("PROMOTION_BLOCKED"));
            }
        }finally{c.deleteDatabase(name);if(dir.isDirectory()){File[] fs=dir.listFiles();if(fs!=null)for(File f:fs)f.delete();dir.delete();}}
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
