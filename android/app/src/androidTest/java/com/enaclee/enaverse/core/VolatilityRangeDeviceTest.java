package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class VolatilityRangeDeviceTest{
    private ResearchDataset fixture(double change){
        long t=1800000000000L;List<ResearchDataset.Row> r=new ArrayList<>();
        for(int i=0;i<1200;i++){long o=t+i*MIN;double p=100+(i>=960?change:0);r.add(new ResearchDataset.Row(new Market.Bar(o,p,p,p,p,1),"WS_CONFIRMED",o+MIN,o+MIN,0));}
        return new ResearchDataset("linear:BTCUSDT",t,t+1200*MIN,t+1201*MIN,t+720*MIN,t+960*MIN,31,5,5,0,r);
    }
    @Test public void zeroVolAndNoHitGoldenAndTestIsolation()throws Exception{
        String hash=TestStrings.repeat('a',64);JSONObject a=VolatilityRangeStudy.evaluate(fixture(0),hash),b=VolatilityRangeStudy.evaluate(fixture(100),hash);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("scored")>0);assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        assertEquals(0,a.getJSONObject("volatility").getJSONObject("volatility-ridge").getDouble("mae"),1e-10);
        JSONObject h=a.getJSONObject("range_hit");assertEquals(a.getInt("scored"),h.getJSONArray("confusion").getJSONArray(0).getInt(0));assertTrue(h.isNull("balanced_accuracy"));
    }
}
