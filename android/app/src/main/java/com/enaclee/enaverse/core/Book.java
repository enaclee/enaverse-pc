package com.enaclee.enaverse.core;
import java.util.*;
/** Bybit depth-50 snapshot/delta. No assumed contiguous u; require monotonicity and a fresh snapshot after disconnect. */
public final class Book {
    private final NavigableMap<Double,Double> bids=new TreeMap<>(Collections.reverseOrder()), asks=new TreeMap<>();
    private boolean ready=false;private long update=-1,lastSequence=0,lastPublished=0,resetAt=0;private Market.Quote lastQuote;private boolean matchingClock;private Depth depth;
    private final long[] seconds=new long[60];private final double[] ofi=new double[60],normalized=new double[60];private final int[] counts=new int[60];private long flowStart=0,lastEvent=0;
    public void reset(){ready=false;update=-1;lastSequence=lastPublished=resetAt=0;lastQuote=null;matchingClock=false;depth=null;bids.clear();asks.clear();clearFlow(0);}
    public void resetForRepair(){reset();resetAt=-1;}
    private void clearFlow(long start){Arrays.fill(seconds,-1);Arrays.fill(counts,0);Arrays.fill(ofi,0);Arrays.fill(normalized,0);flowStart=start;lastEvent=0;}
    public Market.Quote apply(boolean snapshot,long u,long event,long receive,double[][] b,double[][] a){
        return apply(snapshot,u,0,event,0,receive,0,b,a);
    }
    public Market.Quote apply(boolean snapshot,long u,long seq,long published,long matching,long receive,long elapsed,double[][] b,double[][] a){
        if(u<=0||seq<0){resetForRepair();throw new IllegalArgumentException("book update");}
        if(snapshot){
            if(ready&&published<lastPublished)return null;
            long restart=resetAt<0?published:resetAt;
            if(ready&&(u<update||seq>0&&lastSequence>0&&seq<lastSequence))restart=published;
            reset();resetAt=restart;
        }else{
            if(!ready||u<=update)return null;
            // A newer change cannot be discarded and followed by more deltas on that book.
            if(published<lastPublished||seq>0&&lastSequence>0&&seq<lastSequence){
                resetForRepair();
                throw new IllegalArgumentException("L50 ordering lost; snapshot required");
            }
        }
        long event=matching>0?matching:published;boolean usesMatching=matching>0;
        Depth previousDepth=depth;
        double pb=ready?bids.firstKey():0,pa=ready?asks.firstKey():0,qb=ready?bids.firstEntry().getValue():0,qa=ready?asks.firstEntry().getValue():0;
        try{
            change(bids,b);change(asks,a);
            while(bids.size()>50)bids.pollLastEntry();while(asks.size()>50)asks.pollLastEntry();
            if(bids.isEmpty()||asks.isEmpty())throw new IllegalArgumentException("empty book");
            double bs=bids.values().stream().mapToDouble(Double::doubleValue).sum(),as=asks.values().stream().mapToDouble(Double::doubleValue).sum();
            Market.Quote q=new Market.Quote(published,matching,receive,elapsed,seq,u,resetAt,bids.firstKey(),asks.firstKey(),(bs-as)/(bs+as),50);
            if(flowStart==0)flowStart=event;
            if(ready&&matchingClock==usesMatching&&q.fresh(receive,elapsed)&&receive-event<=Market.Quote.TTL_MS&&event>=lastEvent&&event-lastEvent<=Market.Quote.TTL_MS){double nb=bids.firstEntry().getValue(),na=asks.firstEntry().getValue();double change=(q.bid>=pb?nb:0)-(q.bid<=pb?qb:0)-(q.ask<=pa?na:0)+(q.ask>=pa?qa:0);double depth=(qb+qa+nb+na)/4;long sec=event/1000;int slot=(int)(sec%60);if(seconds[slot]!=sec){seconds[slot]=sec;counts[slot]=0;ofi[slot]=normalized[slot]=0;}ofi[slot]+=change;normalized[slot]+=change/depth;counts[slot]++;}
            else if(ready)clearFlow(event);
            depth=new Depth(bs,as,bids.size(),asks.size(),previousDepth!=null&&q.fresh(receive,elapsed)&&receive-previousDepth.received<=Market.Quote.TTL_MS&&receive>=previousDepth.received?bs+as-previousDepth.bidSize-previousDepth.askSize:Double.NaN,receive,published);
            lastEvent=event;matchingClock=usesMatching;lastPublished=published;if(seq>0)lastSequence=seq;lastQuote=q;ready=true;update=u;return q;
        }catch(RuntimeException e){resetForRepair();throw e;}
    }
    /** Actual bounded L50 state at the last accepted update, not synthetic depth history.
     * Each call returns detached copies. Caller owns the existing Engine synchronization. */
    public static final class Levels {
        public final Market.Quote quote;
        public final double[][] bids,asks;
        Levels(Market.Quote q,double[][] b,double[][] a){quote=q;bids=b;asks=a;}
    }
    private static double[][] copyLevels(NavigableMap<Double,Double> levels){
        double[][] out=new double[levels.size()][2];int i=0;
        for(Map.Entry<Double,Double> row:levels.entrySet()){out[i][0]=row.getKey();out[i++][1]=row.getValue();}
        return out;
    }
    public Levels levels(long now,long elapsed){
        return ready&&lastQuote!=null&&lastQuote.fresh(now,elapsed)?new Levels(lastQuote,copyLevels(bids),copyLevels(asks)):null;
    }
    /** The Engine owner reads this under its monitor. Only scalar results escape. */
    public DepthImpact.Result impact(long now,long elapsed,Market.Quote visible,boolean enabled){
        return DepthImpact.assess(ready?lastQuote:null,visible,bids,asks,now,elapsed,enabled);
    }
    public static final class Depth {
        public final double bidSize,askSize,change;public final int bids,asks;public final long received,published;
        Depth(double b,double a,int bn,int an,double c,long r,long p){bidSize=b;askSize=a;bids=bn;asks=an;change=c;received=r;published=p;}
    }
    public Depth depth(long now,long elapsed){return ready&&lastQuote!=null&&lastQuote.fresh(now,elapsed)?depth:null;}
    public static final class Flow {public final double ofi,normalizedMean;public final int count;public final boolean partial;Flow(double v,double n,int c,boolean p){ofi=v;normalizedMean=n;count=c;partial=p;}}
    public Flow flow(long now){return flow(now,-1);}
    public Flow flow(long now,long elapsed){if(!ready||lastQuote==null||!lastQuote.fresh(now,elapsed)||lastEvent==0||now-lastEvent>5000||now<lastEvent)return null;long sec=now/1000;double sum=0,norm=0;int n=0;for(int i=0;i<60;i++)if(seconds[i]>=sec-59&&seconds[i]<=sec){sum+=ofi[i];norm+=normalized[i];n+=counts[i];}return n==0?null:new Flow(sum,norm/n,n,now-flowStart<60000);}
    private static void change(Map<Double,Double> side,double[][] changes){
        for(double[] row:changes){if(row.length!=2||!Market.positive(row[0])||!Double.isFinite(row[1])||row[1]<0)throw new IllegalArgumentException("book level");if(row[1]==0)side.remove(row[0]);else side.put(row[0],row[1]);}
    }
}
