package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ActualCohortPlanTest{
    @Test public void fixedExtendedScheduleCoversAtLeastTwentyTwelveHourBlocks(){
        long now=1800000000000L;ActualCohortPlan p=ActualCohortPlan.create("linear:BTCUSDT","a".repeat(40),now);
        assertEquals(672,p.slots);assertEquals(30*MIN,p.step);assertEquals(14*24*60*MIN,p.end-p.start);
        assertTrue(p.start>now);assertTrue(p.slot(p.start));assertFalse(p.slot(p.start+MIN));assertFalse(p.slot(p.end));
        java.util.Set<Long> blocks=new java.util.HashSet<>();int n=0;for(long o=p.start;o<p.end;o+=p.step){assertTrue(p.slot(o));blocks.add(o/(12*60*MIN));n++;}
        assertEquals(p.slots,n);assertTrue(blocks.size()>=20);
        try{new ActualCohortPlan(p.market,p.build,p.protocol,p.registered,p.start,p.end+MIN);fail();}catch(IllegalArgumentException expected){}
    }
}
