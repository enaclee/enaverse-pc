package com.enaclee.enaverse.core;
import java.util.*;
/** Actual matched trades, not candle volume distributed artificially. Bounded rolling window. */
public final class VolumeProfile {
    private static final long WINDOW=3600000;
    private static final int CAP=12000;
    private static final double STEP=0.0005;
    private static class Trade {final long t;final int bin;final double size;final boolean buy;final String id;Trade(long t,int bin,double size,boolean buy,String id){this.t=t;this.bin=bin;this.size=size;this.buy=buy;this.id=id;}}
    private final Deque<Trade> trades=new ArrayDeque<>();private final Set<String> ids=new HashSet<>();
    private final TreeMap<Integer,Double> bins=new TreeMap<>();
    private double buy=0,sell=0;private long last=0,truncatedUntil=0,started=0;
    public void reset(){trades.clear();ids.clear();bins.clear();buy=sell=0;last=truncatedUntil=started=0;}
    public void add(long t,double p,double v,boolean isBuy,String id,long now){
        if(t<=0||t>now+2000||now-t>WINDOW||!Market.positive(p)||!Market.positive(v)||id==null||id.isEmpty()||ids.contains(id))return;
        if(t<last){truncatedUntil=Math.max(truncatedUntil,now+WINDOW);return;}
        if(started==0)started=t;last=t;expire(now);
        int bin=(int)Math.floor(Math.log(p)/STEP);Trade x=new Trade(t,bin,v,isBuy,id);
        trades.addLast(x);ids.add(id);bins.merge(bin,v,Double::sum);if(isBuy)buy+=v;else sell+=v;
        while(trades.size()>CAP){truncatedUntil=Math.max(truncatedUntil,trades.peekFirst().t+WINDOW);remove();}
    }
    private void remove(){Trade x=trades.removeFirst();ids.remove(x.id);bins.computeIfPresent(x.bin,(k,v)->v-x.size<=1e-10?null:v-x.size);if(x.buy)buy-=x.size;else sell-=x.size;}
    private void expire(long now){while(!trades.isEmpty()&&now-trades.peekFirst().t>WINDOW)remove();}
    public static final class Result {
        public final double poc,val,vah,flow;public final double[] prices,volumes;public final int count;public final boolean partial;
        Result(double poc,double val,double vah,double flow,double[] p,double[] v,int n,boolean partial){this.poc=poc;this.val=val;this.vah=vah;this.flow=flow;prices=p;volumes=v;count=n;this.partial=partial;}
    }
    public Result result(long now){
        expire(now);if(bins.isEmpty())return null;
        int n=bins.size(),peak=0,i=0;double[] p=new double[n],v=new double[n];double total=0;
        for(Map.Entry<Integer,Double> e:bins.entrySet()){p[i]=Math.exp((e.getKey()+.5)*STEP);v[i]=e.getValue();total+=v[i];if(v[i]>v[peak])peak=i;i++;}
        int lo=peak,hi=peak;double covered=v[peak];
        while(covered<.7*total&&(lo>0||hi<n-1)){if(hi==n-1||(lo>0&&v[lo-1]>=v[hi+1]))covered+=v[--lo];else covered+=v[++hi];}
        return new Result(p[peak],p[lo],p[hi],(buy-sell)/Math.max(1e-12,buy+sell),p,v,trades.size(),now-started<WINDOW||now<truncatedUntil);
    }
}
