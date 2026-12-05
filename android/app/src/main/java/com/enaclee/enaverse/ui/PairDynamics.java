package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.data.SampledIndicators;
/** Descriptive paired samples, no causal or trading claim. Lag is one sampled minute only. */
public final class PairDynamics{
    private PairDynamics(){}
    public static final class Point{
        public final long at;public final double spotBps,perpBps,basis;
        Point(long at,double s,double p,double b){this.at=at;spotBps=s;perpBps=p;basis=b;}
    }
    public static final class Result{
        public final List<Point> points;public final int lagPairs;public final double spotLeads,perpLeads;
        Result(List<Point> p,int n,double s,double l){points=Collections.unmodifiableList(p);lagPairs=n;spotLeads=s;perpLeads=l;}
    }
    private static final class Correlation{
        int n;double sx,sy,sxx,syy,sxy;
        void add(double x,double y){n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;}
        double result(){double d=(n*sxx-sx*sx)*(n*syy-sy*sy);return n>=20&&d>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/Math.sqrt(d))):Double.NaN;}
    }
    public static Result capture(List<SampledIndicators.Point> all,long start,long end){
        List<Point> out=new ArrayList<>();SampledIndicators.Point first=null,prev=null;double prevS=Double.NaN,prevP=Double.NaN;
        Correlation sp=new Correlation(),ps=new Correlation();
        for(SampledIndicators.Point a:all){
            if(a.at<start||a.at>=end||!Market.positive(a.spotMid)||!Market.positive(a.perpMid)||!Double.isFinite(a.value))continue;
            if(first==null)first=a;
            out.add(new Point(a.at,10000*(Math.log(a.spotMid)-Math.log(first.spotMid)),10000*(Math.log(a.perpMid)-Math.log(first.perpMid)),a.value));
            if(prev!=null&&a.bucket==prev.bucket+Market.MIN&&Math.abs(a.at-prev.at-Market.MIN)<=5000){
                double ds=Math.log(a.spotMid)-Math.log(prev.spotMid),dp=Math.log(a.perpMid)-Math.log(prev.perpMid);
                if(Double.isFinite(prevS)&&Double.isFinite(prevP)){sp.add(prevS,dp);ps.add(prevP,ds);}
                prevS=ds;prevP=dp;
            }else prevS=prevP=Double.NaN;
            prev=a;
        }
        return new Result(out,sp.n,sp.result(),ps.result());
    }
}
