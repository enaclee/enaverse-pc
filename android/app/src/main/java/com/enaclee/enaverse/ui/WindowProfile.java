package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.ChartEvidence;
/** Executed notional in observed price bins; never distribute candle volume. */
public final class WindowProfile{
    private WindowProfile(){}
    public static final class Result{
        public final double[] prices,volumes;public final double poc,val,vah,max,total;public final int observed,partial,expected;
        Result(double[] p,double[] v,double poc,double val,double vah,double max,double total,int n,int partial,int expected){prices=p;volumes=v;this.poc=poc;this.val=val;this.vah=vah;this.max=max;this.total=total;observed=n;this.partial=partial;this.expected=expected;}
    }
    public static Result capture(List<OrderFlow.Candle> flow,ChartEvidence evidence,ChartViewport.Time tv){
        if(tv==null||tv.span>120*Market.MIN||tv.span<Market.MIN)return null;
        TreeMap<Long,ChartEvidence.Minute> archived=new TreeMap<>();if(evidence!=null)for(ChartEvidence.Minute m:evidence.minutes)if(inside(m.t,tv)&&!m.bins.isEmpty())archived.put(m.t,m);
        TreeMap<Long,OrderFlow.Candle> live=new TreeMap<>();for(OrderFlow.Candle m:flow)if(inside(m.t,tv)&&m.prices.length>0){
            ChartEvidence.Minute old=archived.get(m.t);if(old!=null&&!old.partial&&m.footprintPartial)continue;archived.remove(m.t);live.put(m.t,m);
        }
        TreeMap<Double,Double> bins=new TreeMap<>();int partial=0;
        for(ChartEvidence.Minute m:archived.values()){if(m.partial)partial++;for(ChartEvidence.Bin b:m.bins)add(bins,b.price,b.buy+b.sell);}
        for(OrderFlow.Candle m:live.values()){if(m.footprintPartial)partial++;for(int i=0;i<m.prices.length;i++)add(bins,m.prices[i],m.buys[i]+m.sells[i]);}
        int n=bins.size();if(n==0)return null;
        double[] p=new double[n],v=new double[n];int i=0,peak=0;double sum=0;
        for(Map.Entry<Double,Double> b:bins.entrySet()){p[i]=b.getKey();v[i]=b.getValue();sum+=v[i];if(v[i]>v[peak])peak=i;i++;}
        if(!Double.isFinite(sum)||sum<=0)return null;
        int lo=peak,hi=peak;double covered=v[peak];
        while(covered<.7*sum&&(lo>0||hi<n-1)){if(hi==n-1||(lo>0&&v[lo-1]>=v[hi+1]))covered+=v[--lo];else covered+=v[++hi];}
        int expected=(int)Math.max(0,Math.floorDiv(tv.end,Market.MIN)-Math.floorDiv(tv.start+Market.MIN-1,Market.MIN));
        return new Result(p,v,p[peak],p[lo]*Math.exp(-OrderFlow.LOG_PRICE_STEP/2),p[hi]*Math.exp(OrderFlow.LOG_PRICE_STEP/2),v[peak],sum,archived.size()+live.size(),partial,expected);
    }
    private static boolean inside(long t,ChartViewport.Time tv){return t>=tv.start&&t+Market.MIN<=tv.end;}
    private static void add(Map<Double,Double> bins,double p,double v){if(Double.isFinite(p)&&p>0&&Double.isFinite(v)&&v>0)bins.merge(p,v,Double::sum);}
}
