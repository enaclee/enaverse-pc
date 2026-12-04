package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class RegressionFamilyDeviceTest{
    private ResearchDataset fixture(double change){
        long t=1800000000000L;List<ResearchDataset.Row> r=new ArrayList<>();
        for(int i=0;i<1200;i++){long o=t+i*MIN;double p=100+(i>=960?change:0);r.add(new ResearchDataset.Row(new Market.Bar(o,p,p,p,p,1),"WS_CONFIRMED",o+MIN,o+MIN,0));}
        return new ResearchDataset("linear:BTCUSDT",t,t+1200*MIN,t+1201*MIN,t+720*MIN,t+960*MIN,31,5,5,0,r);
    }
    @Test public void fixedOptimizersAndAblationAreCausal()throws Exception{
        String hash=TestStrings.repeat('a',64);JSONObject a=RegressionFamilyStudy.evaluate(fixture(0),hash),b=RegressionFamilyStudy.evaluate(fixture(200),hash);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("issued")>0);assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        JSONObject m=a.getJSONObject("metrics");for(String name:new String[]{"persistence","train-median","ridge-fixed","huber-fixed","quantile-fixed","ridge-plus-volatility"})assertEquals(0,m.getJSONObject(name).getDouble("mae"),1e-10);
        JSONObject d=a.getJSONObject("direction");assertEquals(d.getInt("n"),d.getInt("correct"));assertTrue(d.getInt("n")>0);
    }
}
