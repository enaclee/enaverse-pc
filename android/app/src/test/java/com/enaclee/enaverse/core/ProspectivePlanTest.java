package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ProspectivePlanTest {
    @Test public void fixedScheduleAndCausalPrediction(){
        long r=1800000000000L,start=ProspectivePlan.startAfter(r);
        ProspectivePlan p=new ProspectivePlan("linear:BTCUSDT","a".repeat(40),r,start,start+288*5*MIN);
        assertFalse(p.slot(start-MIN));assertFalse(p.slot(p.end));assertFalse(p.slot(start+MIN));
        assertFalse(p.window(start,start+4999));assertTrue(p.window(start,start+5000));assertTrue(p.window(start,start+30000));assertFalse(p.window(start,start+30001));
        ReplayWindow.Builder b=new ReplayWindow.Builder(p.market,start+5000,2);
        b.add(new ReplayWindow.Observation(new Market.Bar(start-2*MIN,100,100,100,100,1),"WS_CONFIRMED",start-MIN,start-MIN+1),0);
        b.add(new ReplayWindow.Observation(new Market.Bar(start-MIN,101,101,101,101,1),"WS_CONFIRMED",start,start+1),0);
        ProspectivePlan.Prediction result=p.predict(b.finish());assertNotNull(result);assertEquals(start,result.origin);
        assertEquals(5*Math.log(1.01)*10000,result.logBps,1e-8);
        assertNull(p.predict(new ReplayWindow.Builder(p.market,start+5000,2).finish()));
    }
}
