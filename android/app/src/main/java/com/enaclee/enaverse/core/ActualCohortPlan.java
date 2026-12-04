package com.enaclee.enaverse.core;
import static com.enaclee.enaverse.core.Market.MIN;

/** Fixed two supported schedules; legacy plans keep their original parameters. */
public final class ActualCohortPlan {
    public static final String LEGACY="actual-24h-v1",EXTENDED="actual-14d-v2";
    public final String market,build,protocol;
    public final long registered,start,end,step;
    public final int slots;
    public ActualCohortPlan(String market,String build,String protocol,long registered,long start,long end){
        if(!LEGACY.equals(protocol)&&!EXTENDED.equals(protocol))throw new IllegalArgumentException("Unknown cohort protocol");
        this.protocol=protocol;step=LEGACY.equals(protocol)?5*MIN:30*MIN;slots=LEGACY.equals(protocol)?288:672;
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||build==null||!build.matches("[0-9a-f]{40}")||registered<=0||start!=startAfter(registered,step)||end!=Math.addExact(start,slots*step))throw new IllegalArgumentException("Invalid cohort plan");
        this.market=market;this.build=build;this.registered=registered;this.start=start;this.end=end;
    }
    private static long startAfter(long now,long step){return Math.multiplyExact(now/step+2,step);}
    public static ActualCohortPlan create(String market,String build,long now){
        long step=30*MIN,start=startAfter(now,step);return new ActualCohortPlan(market,build,EXTENDED,now,start,Math.addExact(start,672*step));
    }
    public boolean slot(long origin){return origin>=start&&origin<end&&origin%step==0;}
}
