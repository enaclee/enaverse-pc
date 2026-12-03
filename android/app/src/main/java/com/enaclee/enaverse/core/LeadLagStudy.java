package com.enaclee.enaverse.core;
import java.util.NavigableMap;
import static com.enaclee.enaverse.core.Market.*;
/** Fixed peer, train-selected lag, disjoint holdout; descriptive hypotheses, never causation. */
public final class LeadLagStudy {
    private static final int W=120, MAX_LAG=3, MIN_PAIRS=80;
    private LeadLagStudy(){}
    private static final class Corr {
        int n;double mx,my,sx,sy,sxy;
        void add(double x,double y){n++;double dx=x-mx,dy=y-my;mx+=dx/n;my+=dy/n;sx+=dx*(x-mx);sy+=dy*(y-my);sxy+=dx*(y-my);}
        double value(){double den=Math.sqrt(sx*sy);return n<MIN_PAIRS||!(den>0)||!Double.isFinite(den)?Double.NaN:Math.max(-1,Math.min(1,sxy/den));}
    }
    private static final class Fit {
        final int lag,n;final double r,zero;
        Fit(int lag,int n,double r,double zero){this.lag=lag;this.n=n;this.r=r;this.zero=zero;}
        double gain(){return Math.abs(r)-Math.abs(zero);}
        boolean valid(){return Double.isFinite(r)&&Double.isFinite(zero);}
        boolean support(){return valid()&&Math.abs(r)>=.35&&gain()>=.10;}
    }
    private static Fit fit(NavigableMap<Long,Bar> a,NavigableMap<Long,Bar> b,long end,int lag){
        Corr lead=new Corr(),zero=new Corr();for(int i=0;i<W;i++){long t=end-i*MIN;double x=CrossMarket.ret(a,t,1),y=CrossMarket.ret(b,t,1),p=CrossMarket.ret(a,t-Math.max(0,lag)*MIN,1),q=CrossMarket.ret(b,t+Math.min(0,lag)*MIN,1);if(Double.isFinite(x)&&Double.isFinite(y)&&Double.isFinite(p)&&Double.isFinite(q)){lead.add(p,q);zero.add(x,y);}}
        return new Fit(lag,lead.n,lead.value(),zero.value());
    }
    public static final class Result {
        public final String state;public final int lag,trainPairs,testPairs;public final long end;public final double trainR,trainZero,testR,testZero;
        Result(String state,long end,Fit train,Fit test){this.state=state;this.end=end;lag=train==null?0:train.lag;trainPairs=train==null?0:train.n;testPairs=test==null?0:test.n;trainR=train==null?Double.NaN:train.r;trainZero=train==null?Double.NaN:train.zero;testR=test==null?Double.NaN:test.r;testZero=test==null?Double.NaN:test.zero;}
    }
    public static Result compute(NavigableMap<Long,Bar> a,NavigableMap<Long,Bar> b,long now){
        if(a==null||b==null||a.isEmpty()||b.isEmpty())return new Result("NO_PEER_HISTORY",0,null,null);
        long end=Math.min(a.lastKey(),b.lastKey());if(now<end+MIN||now-end-MIN>2*MIN)return new Result("STALE_OR_OPEN",end,null,null);
        long trainEnd=end-(W+MAX_LAG+1L)*MIN;Fit best=null;boolean valid=false;
        for(int magnitude=1;magnitude<=MAX_LAG;magnitude++)for(int lag:new int[]{magnitude,-magnitude}){Fit f=fit(a,b,trainEnd,lag);valid|=f.valid();if(f.support()&&(best==null||f.gain()>best.gain()+1e-12))best=f;}
        if(best==null)return new Result(valid?"NO_TRAIN_CANDIDATE":"INSUFFICIENT_TRAIN",end,null,null);
        Fit test=fit(a,b,end,best.lag);String state=!test.valid()?"INSUFFICIENT_HOLDOUT":test.support()&&Math.signum(best.r)==Math.signum(test.r)?"HISTORICAL_HYPOTHESIS_SUPPORTED":"NOT_REPLICATED";
        return new Result(state,end,best,test);
    }
    public static String report(Result r,String peer){if(r==null)return "Гипотеза lead/lag: ожидание";return String.format(java.util.Locale.US,"Гипотеза lead/lag с %s: %s · лаг=%dм · train r=%.3f / zero=%.3f (n=%d) · holdout r=%.3f / zero=%.3f (n=%d) · не причинность и не сигнал",peer,r.state,r.lag,r.trainR,r.trainZero,r.trainPairs,r.testR,r.testZero,r.testPairs);}
}
