package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
import com.enaclee.enaverse.data.MultiMarketArchive;
public class MultiMarketDeviceTest {
    @Test public void fixedCatalogRoundtripAndNoFuturePeerOrTestAccess()throws Exception{
        long start=1800000000000L,end=start+1440*MIN,o=start+900*MIN;
        Map<String,List<ResearchDataset.Row>> rows=new LinkedHashMap<>();for(Market m:Market.defaults())rows.put(m.id,new ArrayList<>());
        rows.get("linear:BTCUSDT").add(row(o-MIN,100,o+1));
        rows.get("spot:BTCUSDT").add(row(o-MIN,101,o+31000));
        rows.get("spot:BTCUSDT").add(row(o,500,o+MIN+1));
        MultiMarketStudy.Dataset ds=new MultiMarketStudy.Dataset("linear:BTCUSDT",start,end,end+MIN,rows);
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();String hash=MultiMarketArchive.write(ds,out);
        MultiMarketArchive.Verified v=MultiMarketArchive.read(new java.io.ByteArrayInputStream(out.toByteArray()));
        assertEquals(hash,v.sha);assertEquals(1,v.dataset.asOf(o).get("linear:BTCUSDT").size());assertTrue(v.dataset.asOf(o).get("spot:BTCUSDT").isEmpty());
        try{v.dataset.asOf(start+1300*MIN);fail();}catch(IllegalArgumentException expected){}
        org.json.JSONObject result=MultiMarketStudy.evaluate(v.dataset,hash);
        assertTrue(result.getInt("scheduled")<=32);assertEquals(result.getInt("scheduled"),result.getJSONArray("slots").length());
        byte[] bad=out.toByteArray();bad[bad.length-1]^=1;try{MultiMarketArchive.read(new java.io.ByteArrayInputStream(bad));fail();}catch(java.io.IOException expected){}
    }
    private ResearchDataset.Row row(long t,double price,long available){return new ResearchDataset.Row(new Market.Bar(t,price,price,price,price,1),"WS_CONFIRMED",t+MIN,available,0);}
}
