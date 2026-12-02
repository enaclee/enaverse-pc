package com.enaclee.enaverse.core;
import java.util.*;
/** Bybit depth-50 snapshot/delta. No assumed contiguous u; require monotonicity and a fresh snapshot after disconnect. */
public final class Book {
    private final NavigableMap<Double,Double> bids=new TreeMap<>(Collections.reverseOrder()), asks=new TreeMap<>();
    private boolean ready=false;private long update=-1;
    private final long[] seconds=new long[60];private final double[] ofi=new double[60],normalized=new double[60];private final int[] counts=new int[60];private long flowStart=0,lastEvent=0;
    public void reset(){ready=false;update=-1;bids.clear();asks.clear();Arrays.fill(seconds,-1);Arrays.fill(counts,0);Arrays.fill(ofi,0);Arrays.fill(normalized,0);flowStart=lastEvent=0;}
    public Market.Quote apply(boolean snapshot,long u,long event,long receive,double[][] b,double[][] a){
        if(u<=0)throw new IllegalArgumentException("book u");
        if(snapshot)reset();else if(!ready||u<=update)return null;
        double pb=ready?bids.firstKey():0,pa=ready?asks.firstKey():0,qb=ready?bids.firstEntry().getValue():0,qa=ready?asks.firstEntry().getValue():0;
        try{
            change(bids,b);change(asks,a);
            while(bids.size()>50)bids.pollLastEntry();while(asks.size()>50)asks.pollLastEntry();
            if(bids.isEmpty()||asks.isEmpty())throw new IllegalArgumentException("empty book");
            double bs=bids.values().stream().mapToDouble(Double::doubleValue).sum(),as=asks.values().stream().mapToDouble(Double::doubleValue).sum();
            Market.Quote q=new Market.Quote(event,receive,bids.firstKey(),asks.firstKey(),(bs-as)/(bs+as));
            if(flowStart==0)flowStart=event;
            if(ready&&q.fresh(receive)&&event>=lastEvent){double nb=bids.firstEntry().getValue(),na=asks.firstEntry().getValue();double change=(q.bid>=pb?nb:0)-(q.bid<=pb?qb:0)-(q.ask<=pa?na:0)+(q.ask>=pa?qa:0);double depth=(qb+qa+nb+na)/4;long sec=event/1000;int slot=(int)(sec%60);if(seconds[slot]!=sec){seconds[slot]=sec;counts[slot]=0;ofi[slot]=normalized[slot]=0;}ofi[slot]+=change;normalized[slot]+=change/depth;counts[slot]++;}
            else if(ready){Arrays.fill(seconds,-1);Arrays.fill(counts,0);Arrays.fill(ofi,0);Arrays.fill(normalized,0);flowStart=event;}
            lastEvent=event;ready=true;update=u;return q;
        }catch(RuntimeException e){reset();throw e;}
    }
    public static final class Flow {public final double ofi,normalizedMean;public final int count;public final boolean partial;Flow(double v,double n,int c,boolean p){ofi=v;normalizedMean=n;count=c;partial=p;}}
    public Flow flow(long now){if(!ready||lastEvent==0||now-lastEvent>5000||now<lastEvent)return null;long sec=now/1000;double sum=0,norm=0;int n=0;for(int i=0;i<60;i++)if(seconds[i]>=sec-59&&seconds[i]<=sec){sum+=ofi[i];norm+=normalized[i];n+=counts[i];}return n==0?null:new Flow(sum,norm/n,n,now-flowStart<60000);}
    private static void change(Map<Double,Double> side,double[][] changes){
        for(double[] row:changes){if(row.length!=2||!Market.positive(row[0])||!Double.isFinite(row[1])||row[1]<0)throw new IllegalArgumentException("book level");if(row[1]==0)side.remove(row[0]);else side.put(row[0],row[1]);}
    }
}
