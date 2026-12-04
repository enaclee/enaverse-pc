package com.enaclee.enaverse.core;
import static com.enaclee.enaverse.core.Market.MIN;
/** Fixed single cohort: no fitting, no configurable schedule after registration. */
public final class ProspectivePlan {
    public static final String VERSION="prospective-m1-momentum-v1";
    public static final int HORIZON=5, LOOKBACK=2, SLOTS=288;
    public static final long STEP=HORIZON*MIN;
    public final String market,build;public final long registered,start,end;
    public ProspectivePlan(String market,String build,long registered,long start,long end){
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||build==null||!build.matches("[0-9a-f]{40}")||registered<=0||start!=startAfter(registered)||end!=start+SLOTS*STEP)throw new IllegalArgumentException("Invalid prospective plan");
        this.market=market;this.build=build;this.registered=registered;this.start=start;this.end=end;
    }
    public static long startAfter(long now){return (now/STEP+2)*STEP;}
    public boolean slot(long origin){return origin>=start&&origin<end&&origin%STEP==0;}
    public boolean window(long origin,long now){return slot(origin)&&now>=origin+5000&&now<=origin+30000;}
    public static final class Prediction {
        public final long origin,decision;public final double anchor,logBps;public final String hash;
        private Prediction(long o,long d,double a,double r,String h){origin=o;decision=d;anchor=a;logBps=r;hash=h;}
    }
    public Prediction predict(ReplayWindow frame){
        if(!market.equals(frame.market)||frame.minutes!=LOOKBACK||!window(frame.end,frame.decision)||frame.contiguousTail()!=LOOKBACK)return null;
        java.util.NavigableMap<Long,Market.Bar> bars=frame.eligible();
        double a=bars.lastEntry().getValue().c,b=bars.firstEntry().getValue().c;
        return new Prediction(frame.end,frame.decision,a,HORIZON*(Math.log(a)-Math.log(b))*10000,frame.inputSha256);
    }
}
