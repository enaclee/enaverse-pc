package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.Store;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class FeatureDeviceTest {
    @Test public void liveFeatureCallerWorksOnIsolatedEngineWithoutNetwork()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String marketDb="feature-engine-"+UUID.randomUUID()+".db",evidenceDb="feature-evidence-"+UUID.randomUUID()+".db";
        String id="linear:BTCUSDT";long now=System.currentTimeMillis(),elapsed=android.os.SystemClock.elapsedRealtime();
        try(Engine engine=new Engine(c,marketDb,evidenceDb)){
            engine.topBook(id,1,1,now,0,now,elapsed,new double[][]{{100,3}},new double[][]{{102,1}});
            FeatureFrame result=engine.features(id);
            assertEquals("LIVE_OBSERVED_WITH_STRICT_M1",result.scope);
            assertEquals(101.5,result.get("book.l1.microprice").number,1e-10);
            assertEquals(FeatureFrame.Quality.MISSING,result.get("return.1").quality);
            assertTrue(result.values().size()>40);
            assertEquals(result.sha256,result.json().getString("feature_sha256"));assertEquals(engine.markets().size(),result.sourceHashes.size());assertTrue(result.computedAt>0);
            try{engine.features("linear:UNKNOWN");fail();}catch(IllegalArgumentException expected){}
        }finally{c.deleteDatabase(marketDb);c.deleteDatabase(evidenceDb);c.deleteDatabase(marketDb+".regime");}
    }
    @Test public void strictFeatureFrameMatchesFrozenReplayAndRejectsFutureInputs()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="features-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long m=Market.MIN,end=(System.currentTimeMillis()/m-2)*m,start=end-60*m,origin=start+30*m;
        try(Store s=new Store(c,name)){
            List<Market.Bar> bars=new ArrayList<>();
            for(int i=0;i<60;i++){double price=100*Math.exp(i*.0001);bars.add(new Market.Bar(start+i*m,price,price*1.001,price*.999,price,2));}
            s.write(id,bars);
            for(Market.Bar b:bars)s.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,b.t,"WS_CONFIRMED",b.t+m,b.t+m+1});
            ResearchDataset ds=s.freezeDataset(id,start,end,start+32*m,start+46*m,10,2,2,5000);
            ReplayWindow live=s.replayWindow(id,origin+5000,10),frozen=ds.frame(origin);
            FeatureFrame a=FeatureStore.compute(live),b=FeatureStore.compute(frozen);
            assertEquals(a.sha256,b.sha256);assertEquals(1,a.get("return.1").number,1e-8);
            assertEquals(FeatureFrame.Quality.MISSING,a.get("return.240").quality);
            assertEquals(origin+1,a.get("return.1").availableAt);
            JSONObject json=a.json();assertEquals(FeatureFrame.VERSION,json.getString("version"));assertEquals(live.inputSha256,json.getJSONObject("source_m1_hashes").getString(id));assertTrue(json.getLong("computed_at_ms")>0);
            JSONArray values=json.getJSONArray("features");boolean found=false;
            for(int i=0;i<values.length();i++){JSONObject v=values.getJSONObject(i);assertFalse(v.getString("unit").isEmpty());assertFalse(v.getString("source").isEmpty());assertFalse(v.getString("formula").isEmpty());if(v.getString("id").equals("return.240")){assertTrue(v.isNull("value"));found=true;}}
            assertTrue(found);
            long now=System.currentTimeMillis();s.writeObserved(id,Collections.singletonList(new Market.Bar(origin-m,101,102,100,101,2)),Store.BarSource.REST_HISTORY,now,0);
            assertEquals(a.sha256,FeatureStore.compute(s.replayWindow(id,origin+5000,10)).sha256);
            assertEquals(a.sha256,FeatureStore.compute(ds.frame(origin)).sha256);
        }finally{c.deleteDatabase(name);}
    }
}
