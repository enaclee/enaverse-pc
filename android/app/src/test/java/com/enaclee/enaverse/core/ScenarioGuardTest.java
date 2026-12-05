package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class ScenarioGuardTest{
    @Test public void selectionCloseCannotBeRevivedButNewOriginCan(){
        ScenarioGuard.Latch l=new ScenarioGuard.Latch();long o=1800000000000L;
        l.invalidate(o,ScenarioGuard.State.SELECTION_CHANGED);assertEquals(ScenarioGuard.State.SELECTION_CHANGED,l.apply(o,ScenarioGuard.State.CURRENT));assertEquals(ScenarioGuard.State.CURRENT,l.apply(o+60000,ScenarioGuard.State.CURRENT));
    }
    @Test public void invalidationSurvivesRecoveredQuote(){
        ScenarioGuard.Latch l=new ScenarioGuard.Latch();long o=1800000000000L;
        assertEquals(ScenarioGuard.State.CURRENT,l.apply(o,ScenarioGuard.State.CURRENT));assertEquals(ScenarioGuard.State.CONFLICT,l.apply(o,ScenarioGuard.State.CONFLICT));assertEquals(ScenarioGuard.State.CONFLICT,l.apply(o,ScenarioGuard.State.CURRENT));
        long next=o+60000;l.invalidate(next,ScenarioGuard.State.SESSION_RESET);l.apply(o,ScenarioGuard.State.CONFLICT);
        assertEquals(ScenarioGuard.State.SESSION_RESET,l.apply(next,ScenarioGuard.State.CURRENT));assertEquals(ScenarioGuard.State.CURRENT,l.apply(next+60000,ScenarioGuard.State.CURRENT));
    }
    @Test public void risingMarketInvalidatesDownwardPath(){
        long o=1800000000000L,now=o+20000;double[] lo={98,97,96,95,94},mid={99,98,97,96,95},hi={101,101,101,101,101};
        assertEquals(ScenarioGuard.State.CURRENT,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,99.8,100,0),true));
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,103,103.1,0),true));
        assertEquals(ScenarioGuard.State.EXPIRED,ScenarioGuard.assess(o,o+60000,100,lo,mid,hi,new Market.Quote(o+60000,o+60000,100,100.1,0),true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,null,true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now,now,100,100.1,0),false));
        assertEquals(99,mid[0],0);
    }
    @Test public void risingAndFallingOppositeMovesInvalidateBothDirections(){
        long o=1800000000000L,now=o+20000;
        double[] downLo={98,97,96,95,94},downMid={99,98,97,96,95},downHi={101,101,101,101,101};
        double[] upLo={99,100,101,102,103},upMid={101,102,103,104,105},upHi={102,103,104,105,106};
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,downLo,downMid,downHi,new Market.Quote(now,now,103,103.1,0),true));
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,upLo,upMid,upHi,new Market.Quote(now,now,96.9,97,0),true));
        assertEquals(ScenarioGuard.State.CURRENT,ScenarioGuard.assess(o,now,100,downLo,downMid,downHi,new Market.Quote(now,now,100.3,100.5,0),true));
        // A meaningful counter-move inside the outer band still invalidates the stale direction.
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,downLo,downMid,downHi,new Market.Quote(now,now,100.7,100.9,0),true));
        assertEquals(ScenarioGuard.State.CONFLICT,ScenarioGuard.assess(o,now,100,upLo,upMid,upHi,new Market.Quote(now,now,99.1,99.3,0),true));
    }
    @Test public void refusesMalformedOrFutureScenarios(){
        long o=1800000000000L,now=o+20000;double[] lo={98,97,96,95,94},mid={99,98,97,96,95},hi={101,101,101,101,101};
        assertEquals(ScenarioGuard.State.WAITING,ScenarioGuard.assess(o,now,100,new double[]{98},mid,hi,new Market.Quote(now,now,99.8,100,0),true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now+1000,0,now,0,0,0,0,99.8,100,0,50),true));
        assertEquals(ScenarioGuard.State.NO_FRESH_DATA,ScenarioGuard.assess(o,now,100,lo,mid,hi,new Market.Quote(now-10000,now-10000,99.8,100,0),true));
    }
}
