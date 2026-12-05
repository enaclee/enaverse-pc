package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;
/** One immutable first-inspection classification per matured UTC minute since instrument activation.
 * Counts survive reconnects in this engine session; no replay, no exchange completeness assertion.
 * Owner: Engine monitor. Bounded work even after long sleep or a wall-clock jump. */
public final class FlowCoverageLedger {
    private static final long MAX_SCAN=120;
    private final long from;
    private long next,lastNow,unknown,blocked,clockRegressions;
    private final EnumMap<OrderFlow.CoverageState,Long> counts=new EnumMap<>(OrderFlow.CoverageState.class);
    public FlowCoverageLedger(long activated){
        if(activated<=0)throw new IllegalArgumentException("Invalid activation time");
        from=((activated-1)/MIN+1)*MIN;next=from;lastNow=activated;
    }
    public void advance(long now,OrderFlow flow,NavigableMap<Long,Market.Bar> bars,boolean ingressBlocked){
        if(now<=0)throw new IllegalArgumentException("Invalid observation time");
        if(now<lastNow){clockRegressions++;return;}
        lastNow=now;
        long end=Math.max(0,now/MIN*MIN-MIN);
        if(end<=next)return;
        long scan=Math.max(next,end-MAX_SCAN*MIN);
        unknown+=(scan-next)/MIN;
        for(long t=scan;t<end;t+=MIN){
            if(ingressBlocked){blocked++;continue;}
            OrderFlow.CoverageState state=flow.matureState(t,now,bars);
            if(state==null)unknown++;else counts.merge(state,1L,Long::sum);
        }
        next=end;
    }
    public long from(){return from;}
    public long through(){return next;}
    public long expected(){return (next-from)/MIN;}
    public long count(OrderFlow.CoverageState s){return counts.getOrDefault(s,0L);}
    public long unknown(){return unknown;}
    public long blocked(){return blocked;}
    public long clockRegressions(){return clockRegressions;}
    public String summary(){return "Flow session first inspection: "+expected()+" mature · reconciled="+count(OrderFlow.CoverageState.RECONCILED)+" · unobservable="+unknown+" · ingress_blocked="+blocked+" · clock_regressions="+clockRegressions;}
}
