package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
public class FlowCoverageLedgerTest{
    private static final long T=1800000000000L;
    private static Bar bar(long t,double v){return new Bar(t,100,100,100,100,v);}
    private static void invariant(FlowCoverageLedger l){
        long sum=l.unknown()+l.blocked();for(OrderFlow.CoverageState s:OrderFlow.CoverageState.values())sum+=l.count(s);
        assertEquals(l.expected(),sum);
    }
    @Test public void resetCannotEraseOrDoubleCountMaturedInspection(){
        FlowCoverageLedger l=new FlowCoverageLedger(T);OrderFlow f=new OrderFlow();NavigableMap<Long,Bar> b=new TreeMap<>();
        assertTrue(f.add(T,100,1,true,"a",false,T));b.put(T,bar(T,1));b.put(T+MIN,bar(T+MIN,0));
        l.advance(T+3*MIN,f,b,false);assertEquals(2,l.expected());assertEquals(1,l.count(OrderFlow.CoverageState.RECONCILED));assertEquals(1,l.count(OrderFlow.CoverageState.ZERO_VOLUME_UNOBSERVED));
        l.advance(T+3*MIN+100,f,b,false);assertEquals(2,l.expected());
        f.reset(T+3*MIN+100);l.advance(T+5*MIN,f,b,false);assertEquals(4,l.expected());assertEquals(2,l.unknown());
        assertEquals(1,l.count(OrderFlow.CoverageState.RECONCILED));invariant(l);
    }
    @Test public void longSleepIsBoundedAndClockReversalIsExplicit(){
        FlowCoverageLedger l=new FlowCoverageLedger(T+1);OrderFlow f=new OrderFlow();NavigableMap<Long,Bar> b=new TreeMap<>();
        l.advance(T+2*MIN,f,b,false);assertEquals(0,l.expected());
        l.advance(T+10000*MIN,f,b,true);assertEquals(9998,l.expected());assertEquals(9878,l.unknown());assertEquals(120,l.blocked());
        l.advance(T+9999*MIN,f,b,false);assertEquals(1,l.clockRegressions());assertEquals(9998,l.expected());invariant(l);
    }
    @Test public void firstInspectionDoesNotPretendToKnowLateHistory(){
        FlowCoverageLedger l=new FlowCoverageLedger(T);OrderFlow f=new OrderFlow();NavigableMap<Long,Bar> b=new TreeMap<>();
        f.add(T,100,1,true,"a",false,T);l.advance(T+2*MIN,f,b,false);
        b.put(T,bar(T,1));l.advance(T+2*MIN+1000,f,b,false);
        assertEquals(1,l.count(OrderFlow.CoverageState.MISSING_BAR));assertEquals(0,l.count(OrderFlow.CoverageState.RECONCILED));invariant(l);
    }
}
