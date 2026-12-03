package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.Store;
import com.enaclee.enaverse.data.DatasetArchive;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class DatasetDeviceTest {
    @Test public void frozenDatasetDoesNotChangeWhenMarketArchiveChanges()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="dataset-fixture-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        File dir=new File(c.getCacheDir(),"dataset-fixture-"+UUID.randomUUID());
        long m=Market.MIN,end=(System.currentTimeMillis()/m-2)*m,start=end-60*m,origin=start+10*m;
        try(Store s=new Store(c,name)){
            List<Market.Bar> bars=new ArrayList<>();for(int i=0;i<60;i++)bars.add(new Market.Bar(start+i*m,100,101,99,100,1));
            s.write(id,bars);
            for(Market.Bar b:bars)if(b.t!=start+2*m)s.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,b.t,"WS_CONFIRMED",b.t+m,b.t+m+1});
            ResearchDataset ds=s.freezeDataset(id,start,end,start+30*m,start+45*m,3,2,2,5000);
            assertEquals(59,ds.coverage().get(ReplayWindow.Quality.ELIGIBLE).intValue());
            assertEquals(1,ds.coverage().get(ReplayWindow.Quality.UNKNOWN_LINEAGE).intValue());
            assertTrue(ds.inputs(start+3*m).isEmpty());assertEquals(3,ds.inputs(origin).size());
            String input=ds.frame(origin).inputSha256;
            File f=DatasetArchive.save(dir,ds);DatasetArchive.Verified before=DatasetArchive.open(dir,f.getName());
            assertEquals(input,before.dataset.frame(origin).inputSha256);
            long now=System.currentTimeMillis();
            s.writeObserved(id,Collections.singletonList(new Market.Bar(origin-m,101,102,100,101,1)),Store.BarSource.REST_HISTORY,now,0);
            ResearchDataset later=s.freezeDataset(id,start,end,start+30*m,start+45*m,3,2,2,5000);
            assertEquals(1,later.coverage().get(ReplayWindow.Quality.CONFLICT_KNOWN).intValue());
            assertEquals(input,later.frame(origin).inputSha256); // later conflict cannot rewrite earlier input
            DatasetArchive.Verified after=DatasetArchive.open(dir,f.getName());
            assertEquals(before.sha256,after.sha256);assertEquals(before.dataset.report(),after.dataset.report());
            assertEquals(0,after.dataset.coverage().get(ReplayWindow.Quality.CONFLICT_KNOWN).intValue());
            assertTrue(s.historyCoverage(id,start,end).contains("сохранено 60"));assertTrue(s.historyCoverage(id,start,end).contains("конфликты 1"));
            assertEquals(60,s.load(id).size());
        }finally{c.deleteDatabase(name);File[] entries=dir.listFiles();if(entries!=null)for(File f:entries)f.delete();dir.delete();}
    }
}
