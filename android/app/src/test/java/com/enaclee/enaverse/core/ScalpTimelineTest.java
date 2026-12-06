package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class ScalpTimelineTest {
    private static AutoScalp.Sample sample(long t,double d,double q){return new AutoScalp.Sample(t,99.99,100.01,d,q,LiveMarketState.Direction.UP);}
    @Test public void actualObservationClockAndConflict(){
        AutoScalp a=new AutoScalp();long t=100000;
        AutoScalp.Frame first=a.step(t,sample(t,.8,.8),false);
        assertTrue(first.newEvents.stream().anyMatch(e->e.type==ScalpTimeline.Type.FLOW&&e.at==t));
        AutoScalp.Frame second=a.step(t+5000,sample(t+5000,.8,-.8),false);
        assertTrue(second.newEvents.stream().anyMatch(e->e.type==ScalpTimeline.Type.CONFLICT&&e.reason.equals("BOOK_TRADE_CONFLICT")&&e.at==t+5000&&e.price==100));
        assertEquals(2,first.events.size()); // immutable earlier frame
        a.breakContinuity();AutoScalp.Frame gap=a.step(t+10000,sample(t+10000,.8,.8),false);
        assertTrue(gap.newEvents.stream().anyMatch(e->e.type==ScalpTimeline.Type.GAP));
    }
    @Test public void historicalReplayDoesNotCreateLiveAnnotations(){
        AutoScalp a=new AutoScalp();long t=100000;
        for(int i=0;i<20;i++)assertTrue(a.step(t+i*5000,sample(t+i*5000,.8,.8),true).events.isEmpty());
        a.boundary();assertFalse(a.step(t+100000,sample(t+100000,.8,.8),false).events.isEmpty());
    }
    @Test public void timelineIsBoundedAndUsesOnlyFreshObservedDepth(){
        ScalpTimeline t=new ScalpTimeline();long at=100000;
        ChartTape.Level bid=new ChartTape.Level(99,2,true),ask=new ChartTape.Level(101,3,false);
        List<ScalpTimeline.Event> one=t.capture(at,sample(at,.8,.8),100,null,"COLLECTING",false,new LivePressure.Liquidity(at,bid,ask));
        assertEquals(2,one.stream().filter(e->e.type==ScalpTimeline.Type.LIQUIDITY).count());
        List<ScalpTimeline.Event> stale=t.capture(at+5000,sample(at+5000,.8,.8),100,null,"COLLECTING",true,new LivePressure.Liquidity(at,bid,ask));
        assertTrue(stale.stream().noneMatch(e->e.type==ScalpTimeline.Type.LIQUIDITY));
        for(int i=2;i<500;i++){long n=at+i*5000;t.capture(n,sample(n,.8,i%2==0?.8:-.8),100,null,"COLLECTING",true,null);}
        assertTrue(t.snapshot().size()<=ScalpTimeline.CAP);assertTrue(t.snapshot().get(0).at>=at+499*5000-ScalpTimeline.RETAIN);
    }
}
