package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Realized close-to-close return RMS by previous close price bin. Not traded volume or order-book liquidity. */
public final class PriceActivity {
    private static final double STEP=.0025;
    private static class Bin{int n;double sq,sum,volume;void add(double r,double v){n++;sq+=r*r;sum+=r;volume+=v;}}
    public static final class Result{
        public final double[] prices,rms,mean;public final int[] count;public final double vwapTypical;public final int observations;
        Result(double[] p,double[] r,double[] m,int[] n,double v,int o){prices=p;rms=r;mean=m;count=n;vwapTypical=v;observations=o;}
    }
    public static Result compute(List<Bar> bars){
        if(bars.size()<2)return null;TreeMap<Integer,Bin> bins=new TreeMap<>();int n=0;double pv=0,vol=0;
        for(int i=1;i<bars.size();i++){Bar a=bars.get(i-1),b=bars.get(i);if(b.t-a.t!=MIN)continue;double r=bps(b.c,a.c);int k=(int)Math.floor(Math.log(a.c)/STEP);bins.computeIfAbsent(k,x->new Bin()).add(r,b.v);n++;pv+=(b.h+b.l+b.c)/3*b.v;vol+=b.v;}
        if(n==0)return null;double[] prices=new double[bins.size()],rms=new double[bins.size()],mean=new double[bins.size()];int[] count=new int[bins.size()];int i=0;
        for(Map.Entry<Integer,Bin> x:bins.entrySet()){Bin b=x.getValue();prices[i]=Math.exp((x.getKey()+.5)*STEP);rms[i]=Math.sqrt(b.sq/b.n);mean[i]=b.sum/b.n;count[i]=b.n;i++;}
        return new Result(prices,rms,mean,count,vol>0?pv/vol:Double.NaN,n);
    }
}
