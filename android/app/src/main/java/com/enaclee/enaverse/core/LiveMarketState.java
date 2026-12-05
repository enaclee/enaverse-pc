package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Descriptive intraminute state, never a forecast or model input. Engine monitor owns writes. */
public final class LiveMarketState{
    private static final int CAP=64;
    private static final long FRESH=2000,GAP=3000;
    public enum Direction{UNAVAILABLE,UP,DOWN,WITHIN_SPREAD}
    private static final class Sample{
        final long at,elapsed;final Quote q;
        Sample(long at,long elapsed,Quote q){this.at=at;this.elapsed=elapsed;this.q=q;}
    }
    private final Sample[] samples=new Sample[CAP];
    private final long[] seconds=new long[CAP],counts=new long[CAP];
    private final double[] buys=new double[CAP],sells=new double[CAP];
    private Sample last;
    private long tradeClock=-1,tradeElapsed=-1;
    private static int slot(long sec){return (int)Math.floorMod(sec,(long)CAP);}
    private static boolean fresh(Quote q,long now,long elapsed){return q!=null&&q.publishedAt<=now&&q.age(now,elapsed)<=FRESH;}
    private static boolean clockJump(long now,long elapsed,long before,long beforeElapsed){
        return now<before||elapsed<beforeElapsed||Math.abs((now-before)-(elapsed-beforeElapsed))>GAP;
    }
    public void resetQuotes(){Arrays.fill(samples,null);last=null;}
    private void resetTrades(){Arrays.fill(seconds,0);Arrays.fill(counts,0);Arrays.fill(buys,0);Arrays.fill(sells,0);tradeClock=tradeElapsed=-1;}
    public void reset(){resetQuotes();resetTrades();}
    /** Actual preferred applied quotes only; no repeated cached quote treated as new observation. */
    public void quote(Quote q,long now,long elapsed){
        if(now<=0||elapsed<0)return;
        if(last!=null&&clockJump(now,elapsed,last.at,last.elapsed))resetQuotes();
        if(!fresh(q,now,elapsed)||last!=null&&(q==last.q||q.publishedAt<last.q.publishedAt))return;
        last=new Sample(now,elapsed,q);samples[slot(now/1000)]=last;
    }
    /** Accepted regular trades; event UTC bucket, notional price times native quantity. */
    public void trade(long t,double price,double quantity,boolean buy,long now,long elapsed){
        if(now<=0||elapsed<0||t<=0||t>now||now-t>=30000||!positive(price)||!positive(quantity)||!positive(price*quantity))return;
        if(tradeClock>=0&&clockJump(now,elapsed,tradeClock,tradeElapsed))resetTrades();
        tradeClock=now;tradeElapsed=elapsed;
        long sec=t/1000;int i=slot(sec);
        if(seconds[i]!=sec){seconds[i]=sec;counts[i]=0;buys[i]=sells[i]=0;}
        if(buy)buys[i]+=price*quantity;else sells[i]+=price*quantity;counts[i]++;
    }
    public static final class Window{
        public final int seconds;public final Direction direction;
        public final long from,to,tradeCount;public final double changeBps,buyNotional,sellNotional;
        public final boolean tradeObserved;
        Window(int s,Direction d,long from,long to,double bps,long n,double b,double sell,boolean seen){
            seconds=s;direction=d;this.from=from;this.to=to;changeBps=bps;tradeCount=n;buyNotional=b;sellNotional=sell;tradeObserved=seen;
        }
    }
    public static final class Snapshot{
        public final long at;public final boolean freshQuote;public final List<Window> windows;
        Snapshot(long at,boolean fresh,List<Window> w){this.at=at;freshQuote=fresh;windows=Collections.unmodifiableList(w);}
        public Window window(int s){for(Window w:windows)if(w.seconds==s)return w;throw new IllegalArgumentException("window");}
    }
    public Snapshot snapshot(Quote q,long now,long elapsed,boolean blocked){
        boolean usable=!blocked&&fresh(q,now,elapsed)&&last!=null&&q==last.q&&now>=last.at&&elapsed>=last.elapsed&&now-last.at<=FRESH&&elapsed-last.elapsed<=FRESH;
        List<Window> result=new ArrayList<>(3);
        for(int window:new int[]{5,15,30}){
            Direction direction=Direction.UNAVAILABLE;long from=0,to=0;double change=Double.NaN;
            if(usable){
                long target=last.at-window*1000L;Sample anchor=null;
                for(Sample s:samples)if(s!=null&&s.at<=target&&target-s.at<=FRESH&&(anchor==null||s.at>anchor.at))anchor=s;
                if(anchor!=null){
                    long prev=anchor.at;boolean continuous=true;
                    for(long sec=anchor.at/1000+1;sec<=last.at/1000;sec++){
                        Sample s=samples[slot(sec)];if(s==null||s.at/1000!=sec)continue;
                        if(s.at-prev>GAP){continuous=false;break;}prev=s.at;
                    }
                    if(continuous&&last.at-prev<=GAP&&!clockJump(last.at,last.elapsed,anchor.at,anchor.elapsed)){
                        from=anchor.at;to=last.at;change=bps(q.mid(),anchor.q.mid());
                        direction=q.bid>anchor.q.ask?Direction.UP:q.ask<anchor.q.bid?Direction.DOWN:Direction.WITHIN_SPREAD;
                    }
                }
            }
            long n=0;double b=0,s=0;long end=now/1000;
            boolean seen=!blocked&&tradeClock>=0&&now>=tradeClock&&elapsed>=tradeElapsed&&now-tradeClock<=30000&&elapsed-tradeElapsed<=30000&&!clockJump(now,elapsed,tradeClock,tradeElapsed);
            if(seen)for(long sec=end-window;sec<end;sec++){int i=slot(sec);if(seconds[i]==sec){n+=counts[i];b+=buys[i];s+=sells[i];}}
            seen=seen&&n>0&&Double.isFinite(b)&&Double.isFinite(s);
            result.add(new Window(window,direction,from,to,change,seen?n:0,seen?b:Double.NaN,seen?s:Double.NaN,seen));
        }
        return new Snapshot(now,usable,result);
    }
}
