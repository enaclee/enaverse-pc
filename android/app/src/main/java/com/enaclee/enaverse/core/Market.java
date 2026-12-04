package com.enaclee.enaverse.core;
import java.util.*;

public final class Market {
    public static final long MIN=60_000L;
    public final String asset, category, symbol, id;
    public final boolean target;public final long deliveryAt;
    public Market(String asset,String category,String symbol,boolean target){this(asset,category,symbol,target,0);}
    public Market(String asset,String category,String symbol,boolean target,long deliveryAt){
        if(!category.equals("spot")&&!category.equals("linear"))throw new IllegalArgumentException("category");
        if(!symbol.matches("[A-Z0-9-]{2,45}"))throw new IllegalArgumentException("symbol");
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
    public String peer(){return target?(asset.equals("GOLD")?"spot:XAUTUSDT":"spot:"+symbol):"";}
    public static final class Bar {
        public final long t; public final double o,h,l,c,v;
        public Bar(long t,double o,double h,double l,double c,double v){
            if(t<=0||t%MIN!=0||!positive(o)||!positive(h)||!positive(l)||!positive(c)||!Double.isFinite(v)||v<0||h<Math.max(o,c)||l>Math.min(o,c)||h<l)throw new IllegalArgumentException("bar");
            this.t=t;this.o=o;this.h=h;this.l=l;this.c=c;this.v=v;
        }
    }
    public static final class Quote {
        public final long event,received;public final double bid,ask,imbalance;public final int depth;
        public Quote(long event,long received,double bid,double ask,double imbalance){this(event,received,bid,ask,imbalance,50);}
        public Quote(long event,long received,double bid,double ask,double imbalance,int depth){
            if(event<=0||received<=0||event>received+2000||!positive(bid)||!positive(ask)||ask<bid||!Double.isFinite(imbalance)||Math.abs(imbalance)>1)throw new IllegalArgumentException("quote");
            if(depth!=1&&depth!=50)throw new IllegalArgumentException("depth");this.depth=depth;this.event=event;this.received=received;this.bid=bid;this.ask=ask;this.imbalance=imbalance;
        }
        public double mid(){return (bid+ask)/2;}
        public boolean fresh(long now){return now>=received&&now-received<=5000&&now-event>=-2000&&now-event<=5000;}
    }
    public static boolean positive(double v){return Double.isFinite(v)&&v>0;}
    public static double bps(double a,double b){return Math.log(a/b)*10000;}
}
