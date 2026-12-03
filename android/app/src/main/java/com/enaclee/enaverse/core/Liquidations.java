package com.enaclee.enaverse.core;
import java.util.*;
/** Public forced liquidation feed, side is position side, price is bankruptcy price (not fill). */
public final class Liquidations {
    private static final long WINDOW=300000;private static final int CAP=4096;
    private static final class Event{long t;double v;boolean longs;Event(long t,double v,boolean l){this.t=t;this.v=v;longs=l;}}
    private final Deque<Event> events=new ArrayDeque<>();private long start=0,partialUntil=0;
    private double longs=0,shorts=0;
    public void reset(){events.clear();start=partialUntil=0;longs=shorts=0;}
    public void ready(long now){if(start==0)start=now;}
    public boolean add(long t,String side,double size,double price,long now){
        if(t<=0||t>now+2000||now-t>WINDOW||!Market.positive(size)||!Market.positive(price)||(!"Buy".equals(side)&&!"Sell".equals(side)))return false;
        if(!events.isEmpty()&&t<events.peekLast().t){partialUntil=Math.max(partialUntil,now+WINDOW);return false;}
        double v=size*price;if(!Market.positive(v))return false;ready(now);
        boolean l="Buy".equals(side);events.addLast(new Event(t,v,l));if(l)longs+=v;else shorts+=v;
        expire(now);while(events.size()>CAP){partialUntil=Math.max(partialUntil,events.peekFirst().t+WINDOW);remove();}return true;
    }
    private void remove(){Event e=events.removeFirst();if(e.longs)longs-=e.v;else shorts-=e.v;}
    private void expire(long now){while(!events.isEmpty()&&now-events.peekFirst().t>WINDOW)remove();}
    public static final class Result{public final double longs,shorts;public final int count;public final boolean partial;Result(double l,double s,int n,boolean p){longs=l;shorts=s;count=n;partial=p;}}
    public Result result(long now){if(start==0)return null;expire(now);return new Result(Math.max(0,longs),Math.max(0,shorts),events.size(),now-start<WINDOW||now<partialUntil);}
}
