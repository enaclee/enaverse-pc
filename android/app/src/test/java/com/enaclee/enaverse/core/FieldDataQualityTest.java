package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
public class FieldDataQualityTest {
    private static final long T=1800000000000L;
    private static Bar bar(long t,double v){return new Bar(t,100,100,100,100,v);}
    @Test public void matureBucketsHaveExclusiveDenominator(){
        OrderFlow f=new OrderFlow();NavigableMap<Long,Bar> h=new TreeMap<>();
        assertTrue(f.add(T,100,2,true,"a",false,T));h.put(T,bar(T,2));
        h.put(T+MIN,bar(T+MIN,3));h.put(T+2*MIN,bar(T+2*MIN,0));
        assertTrue(f.add(T+4*MIN,100,1,true,"b",false,T+4*MIN));h.put(T+4*MIN,bar(T+4*MIN,5));
        OrderFlow.Coverage c=f.coverage(T+6*MIN,h);
        assertEquals(5,c.expected());assertEquals(1,c.count(OrderFlow.CoverageState.RECONCILED));
        assertEquals(1,c.count(OrderFlow.CoverageState.NO_TRADE_OBSERVATION));assertEquals(1,c.count(OrderFlow.CoverageState.ZERO_VOLUME_UNOBSERVED));
        assertEquals(1,c.count(OrderFlow.CoverageState.MISSING_BAR));assertEquals(1,c.count(OrderFlow.CoverageState.VOLUME_MISMATCH));
        assertEquals(1,f.settled(T+6*MIN,h).size());
    }
    @Test public void rejectsAndReconnectAreMeasuredWithoutChangingGate(){
        OrderFlow f=new OrderFlow();NavigableMap<Long,Bar> h=new TreeMap<>();
        assertTrue(f.add(T,100,1,true,"a",false,T));assertFalse(f.add(T,100,1,true,"a",false,T));
        assertFalse(f.add(T,0,1,true,"invalid",false,T));assertFalse(f.add(T,100,1,true,"late",false,T+3*MIN));
        assertFalse(f.add(T+3000,100,1,true,"future",false,T));
        f.reset(T+MIN);assertTrue(f.add(T+MIN,100,1,true,"b",false,T+MIN));h.put(T+MIN,bar(T+MIN,1));
        OrderFlow.Coverage c=f.coverage(T+3*MIN,h);assertEquals(1,c.expected());assertEquals(1,c.count(OrderFlow.CoverageState.PARTIAL_SESSION));
        assertEquals(2,c.accepted);assertEquals(1,c.duplicates);assertEquals(1,c.invalid);assertEquals(1,c.tooOld);assertEquals(1,c.tooFuture);assertEquals(1,c.resets);
        assertTrue(f.settled(T+3*MIN,h).isEmpty());
    }
    @Test public void latestInteriorGapIsBoundedAndNotExtrapolated(){
        NavigableMap<Long,Bar> h=new TreeMap<>();h.put(T,bar(T,1));assertNull(HistoryGap.latest(h,T+100*MIN,0,0));
        h.put(T+3*MIN,bar(T+3*MIN,1));HistoryPlan p=HistoryGap.latest(h,T+4*MIN,0,0);
        assertEquals(T+MIN,p.floor);assertEquals(T+3*MIN,p.end);assertEquals(2,p.totalMinutes());
        h.put(T+2000*MIN,bar(T+2000*MIN,1));p=HistoryGap.latest(h,T+2001*MIN,0,0);
        assertEquals(1000,p.totalMinutes());assertEquals(T+1000*MIN,p.floor);
        p=HistoryGap.latest(h,T+2001*MIN,T+1999*MIN+1,0);assertNull(p);
        p=HistoryGap.latest(h,T+2001*MIN,0,T+4*MIN);assertEquals(T+MIN,p.floor);
    }
}
