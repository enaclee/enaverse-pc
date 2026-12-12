package com.enaclee.enaverse.core;
import java.util.*;

public final class Market {
    public static final long MIN=60_000L;
    public static final String SYMBOL_PATTERN="[A-Z0-9-]{2,45}", ID_PATTERN="(spot|linear):"+SYMBOL_PATTERN;
    public static boolean validId(String id){return id!=null&&id.matches(ID_PATTERN);}
    public final String asset, category, symbol, id;
    public final boolean target;public final long deliveryAt;
    public Market(String asset,String category,String symbol,boolean target){this(asset,category,symbol,target,0);}
    public Market(String asset,String category,String symbol,boolean target,long deliveryAt){
        if(!category.equals("spot")&&!category.equals("linear"))throw new IllegalArgumentException("category");
        if(symbol==null||!symbol.matches(SYMBOL_PATTERN))throw new IllegalArgumentException("symbol");
        this.asset=asset;this.category=category;this.symbol=symbol;this.target=target;this.deliveryAt=deliveryAt;
        id=category+":"+symbol;
    }
    public static List<Market> defaults(){
        List<Market> out=new ArrayList<>();
        for(String a:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE")){
            out.add(new Market(a,"spot",a+"USDT",false));
            out.add(new Market(a,"linear",a+"USDT",true));
        }
        out.add(new Market("GOLD","spot","XAUTUSDT",false));
        out.add(new Market("GOLD","linear","XAUTUSDT",false));
        out.add(new Market("GOLD","linear","XAUUSDT",true));
        out.add(new Market("GOLD","spot","PAXGUSDT",false));
        out.add(new Market("GOLD","linear","PAXGUSDT",false));
        return out;
    }
    /** Active instruments; legacy GOLD definitions remain for archive compatibility and research fixtures. */
    public static List<Market> activeDefaults(){List<Market> out=defaults();out.removeIf(m->m.asset.equals("GOLD"));return out;}
    public String peer(){return target?(asset.equals("GOLD")?"spot:XAUTUSDT":"spot:"+symbol):"";}
    public static final class Bar {
        public final long t; public final double o,h,l,c,v;
        public Bar(long t,double o,double h,double l,double c,double v){
            if(t<=0||t%MIN!=0||!positive(o)||!positive(h)||!positive(l)||!positive(c)||!Double.isFinite(v)||v<0||h<Math.max(o,c)||l>Math.min(o,c)||h<l)throw new IllegalArgumentException("bar");
            this.t=t;this.o=o;this.h=h;this.l=l;this.c=c;this.v=v;
        }
    }
    public static final class Quote {
        /** event is the legacy alias for exchange publication time, identical for L1 and L50. */
        public final long event,publishedAt,matchingAt,received,receivedElapsed,sequence,updateId,sequenceResetAt;
        public final double bid,ask,imbalance;public final int depth;
        public static final long TTL_MS=5000;
        public Quote(long event,long received,double bid,double ask,double imbalance){this(event,received,bid,ask,imbalance,50);}
        public Quote(long event,long received,double bid,double ask,double imbalance,int depth){
            this(event,0,received,0,0,0,0,bid,ask,imbalance,depth);
        }
        public Quote(long published,long matching,long received,long elapsed,long sequence,long updateId,long resetAt,double bid,double ask,double imbalance,int depth){
            if(published<=0||received<=0||published-received>2000||matching<0||matching>0&&matching-published>2000||elapsed<0||sequence<0||updateId<0||resetAt<0||resetAt>published||!positive(bid)||!positive(ask)||ask<bid||!Double.isFinite(imbalance)||Math.abs(imbalance)>1)throw new IllegalArgumentException("quote");
            if(depth!=1&&depth!=50)throw new IllegalArgumentException("depth");
            this.depth=depth;event=publishedAt=published;matchingAt=matching;this.received=received;receivedElapsed=elapsed;this.sequence=sequence;this.updateId=updateId;sequenceResetAt=resetAt;this.bid=bid;this.ask=ask;this.imbalance=imbalance;
        }
        public double mid(){return bid+(ask-bid)/2;}
        /** Wall time guards exchange time; monotonic time guards local age even after clock correction. */
        public boolean fresh(long now){return fresh(now,-1);}
        public boolean fresh(long now,long elapsedNow){return age(now,elapsedNow)<=TTL_MS;}
        public long age(long now,long elapsedNow){
            if(now<received||publishedAt-now>2000)return Long.MAX_VALUE;
            long age=Math.max(now-received,Math.max(0,now-publishedAt));
            if(receivedElapsed>0&&elapsedNow>=0){if(elapsedNow<receivedElapsed)return Long.MAX_VALUE;age=Math.max(age,elapsedNow-receivedElapsed);}
            return age;
        }
        /** Bybit cross-sequence is comparable across depths within the same uninterrupted sequence generation.
         * After an observed reset, conservatively use publication time until subscription reset. */
        public static Quote prefer(Quote depth50,Quote depth1,long now,long elapsed){
            boolean a=depth50!=null&&depth50.fresh(now,elapsed),b=depth1!=null&&depth1.fresh(now,elapsed);
            if(!a)return b?depth1:null;if(!b)return depth50;
            if(depth50.sequence>0&&depth1.sequence>0&&depth50.sequenceResetAt==0&&depth1.sequenceResetAt==0&&depth50.sequence!=depth1.sequence)
                return depth50.sequence>depth1.sequence?depth50:depth1;
            if(depth50.sequenceResetAt==0&&depth1.sequenceResetAt==0&&depth50.bid==depth1.bid&&depth50.ask==depth1.ask&&depth50.sequence>0&&depth50.sequence==depth1.sequence)return depth50;
            return depth50.publishedAt>depth1.publishedAt?depth50:depth1;
        }
    }
    public static boolean positive(double v){return Double.isFinite(v)&&v>0;}
    public static double bps(double a,double b){return Math.log(a/b)*10000;}
}
