package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class ScenarioGuardTest{
    @Test public void risingMarketInvalidatesDownwardPath(){
        long o=1800000000000L,now=o+20000;double[] lo={98,97,96,95,94},mid={99,98,97,96,95},hi={101,101,101,101,101};
        assertEquals(ScenarioGuard.State.CURRENT,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,99.8,100,0),true));
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,103,103.1,0),true));
        assertEquals(ScenarioGuard.State.EXPIRED,ScenarioGuard.assess(o,o+60000,100,lo,mid,hi,new Market.Quote(o+60000,o+60000,100,100.1,0),true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,null,true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,100,100.1,0),false));
        assertEquals(99,mid[0],0);
    }
}
