package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Archived microstructure experiment. Labels start no earlier than actual database availability. */
public final class FlowResearch {
    public static final class Observation{
        public final long minute,availableAt;public final double buy,sell;
        public Observation(long t,long a,double b,double s){minute=t;availableAt=a;buy=b;sell=s;}
    }
    private static final class Pair{
        final long origin;final double x,y;
        Pair(long o,double x,double y){origin=o;this.x=x;this.y=y;}
    }
    public static final class Result{
        public final int train,test;public final double mae,zeroMae,meanMae,beta;public final boolean passed;
        Result(int tr,int te,double e,double z,double b,double beta,boolean p){train=tr;test=te;mae=e;zeroMae=z;meanMae=b;this.beta=beta;passed=p;}
    }
    public static long origin(Observation o){
        if(o.minute<=0||o.minute%MIN!=0||o.availableAt<o.minute+2*MIN||o.availableAt>o.minute+4*MIN||!Double.isFinite(o.buy)||!Double.isFinite(o.sell)||o.buy<0||o.sell<0||o.buy+o.sell<=0)return -1;
        return o.availableAt+(MIN-o.availableAt%MIN)%MIN;
    }
    public static Result compute(List<Observation> rows,NavigableMap<Long,Bar> history,long now){
        // Multiple summaries might be archived at one instant: keep at most one, the latest observed minute.
        TreeMap<Long,Observation> unique=new TreeMap<>();
        for(Observation row:rows){long at=origin(row);if(at<0||at+MIN>now)continue;Observation old=unique.get(at);if(old==null||old.minute<row.minute)unique.put(at,row);}
        List<Pair> pairs=new ArrayList<>();
        for(Map.Entry<Long,Observation> e:unique.entrySet()){
            long at=e.getKey();Bar a=history.get(at-MIN),b=history.get(at);if(a==null||b==null)continue;Observation o=e.getValue();
            double x=(o.buy-o.sell)/(o.buy+o.sell),y=bps(b.c,a.c);if(Double.isFinite(x)&&Double.isFinite(y))pairs.add(new Pair(at,x,y));
        }
        int cut=(int)(pairs.size()*.7);if(cut<40||pairs.size()-cut<20)return new Result(cut,pairs.size()-cut,Double.NaN,Double.NaN,Double.NaN,Double.NaN,false);
        double sx=0,sy=0,sxx=0,sxy=0;
        for(int i=0;i<cut;i++){Pair q=pairs.get(i);sx+=q.x;sy+=q.y;sxx+=q.x*q.x;sxy+=q.x*q.y;}
        double mean=sy/cut,var=sxx-sx*sx/cut;
        if(var<1e-8)return new Result(cut,pairs.size()-cut,Double.NaN,Double.NaN,Double.NaN,Double.NaN,false);
        double beta=(sxy-sx*sy/cut)/var,intercept=mean-beta*sx/cut,e=0,z=0,b=0;int test=0;
        long lastTrain=pairs.get(cut-1).origin;
        for(int i=cut;i<pairs.size();i++){Pair q=pairs.get(i);if(q.origin<=lastTrain+MIN)continue;e+=Math.abs(q.y-intercept-beta*q.x);z+=Math.abs(q.y);b+=Math.abs(q.y-mean);test++;}
        if(test<20)return new Result(cut,test,Double.NaN,Double.NaN,Double.NaN,beta,false);
        e/=test;z/=test;b/=test;return new Result(cut,test,e,z,b,beta,z>0&&b>0&&e<.95*Math.min(z,b));
    }
}
