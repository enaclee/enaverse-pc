package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Display-only OHLC. Seconds are observed executed trades, never interpolated from minute bars. */
public final class ChartSeries {
    public static final int[] INTERVALS={1,5,15,30,60,180,300,900,1800,3600,14400};
    public static boolean valid(int sec){for(int i:INTERVALS)if(i==sec)return true;return false;}
    public static final class Candle{
        public final long t;public final double o,h,l,c;public final boolean partial,conflict;
        /** Regular trade notional for sub-minute candles only. Missing sides must not be inferred from OHLC. */
        public final double buyNotional,sellNotional;
        Candle(long t,double o,double h,double l,double c,boolean partial){this(t,o,h,l,c,partial,false);}
        Candle(long t,double o,double h,double l,double c,boolean partial,boolean conflict){
            this(t,o,h,l,c,partial,conflict,Double.NaN,Double.NaN);
        }
        private Candle(long t,double o,double h,double l,double c,boolean partial,boolean conflict,double buy,double sell){
            this.conflict=conflict;this.t=t;this.o=o;this.h=h;this.l=l;this.c=c;this.partial=partial;
            buyNotional=buy;sellNotional=sell;
        }
    }
    private static class Bucket{
        long first,last;double o,h,l,c,buy,sell;int n;boolean partial;
        Bucket(long t,double o,double h,double l,double c){first=last=t;this.o=o;this.h=h;this.l=l;this.c=c;n=1;}
        void add(long t,double o,double h,double l,double c){if(t<first){first=t;this.o=o;}if(t>=last){last=t;this.c=c;}this.h=Math.max(this.h,h);this.l=Math.min(this.l,l);n++;}
    }
    private final NavigableMap<Long,Bucket> seconds=new TreeMap<>();
    private long observedSince=0;
    public void reset(){seconds.clear();observedSince=0;}
    /** Keep completed display buckets on reconnect. Never splice a partial second. */
    public void interrupt(long now){
        seconds.tailMap(now-now%1000,true).clear();
        observedSince=now;
    }
    /** Public trades can arrive between kline updates. This overlay is display only.
     * Exchange-confirmed candles always win. It is never inserted into storage. */
    public List<Candle> liveMinute(List<Candle> bars,long now,long matched){
        long start=now-now%MIN;
        Candle last=bars.isEmpty()?null:bars.get(bars.size()-1);
        if(last!=null&&(last.t>start||last.t==start&&!last.partial))return bars;
        Candle current=last!=null&&last.t==start?last:null;
        double open=current==null?Double.NaN:current.o,high=current==null?0:current.h;
        double low=current==null?Double.POSITIVE_INFINITY:current.l,close=current==null?Double.NaN:current.c;
        long at=current==null?0:matched;
        boolean changed=false;
        for(Bucket tick:seconds.tailMap(start,true).values()){
            if(tick.last>now||tick.last<=at)continue;
            if(!positive(open))open=tick.o;
            high=Math.max(high,tick.h);low=Math.min(low,tick.l);close=tick.c;at=tick.last;changed=true;
        }
        if(!changed)return bars;
        List<Candle> result=new ArrayList<>(bars);
        if(current!=null)result.remove(result.size()-1);
        else if(result.size()>=1200)result.remove(0);
        result.add(new Candle(start,open,high,low,close,true));
        return Collections.unmodifiableList(result);
    }
    public void trade(long t,double price,long now){record(t,price,Double.NaN,false,now);}
    /** Called after OrderFlow accepted an ID and excluded blocks in Engine. */
    public void trade(long t,double price,double size,boolean buy,long now){
        double notional=price*size;
        if(positive(notional))record(t,price,notional,buy,now);
    }
    private void record(long t,double price,double notional,boolean buy,long now){
        if(t<=0||t>now+2000||now-t>120000||!positive(price))return;
        if(observedSince==0)observedSince=now;
        long key=t-t%1000;Bucket b=seconds.get(key);
        if(b==null){b=new Bucket(t,price,price,price,price);seconds.put(key,b);}else b.add(t,price,price,price,price);
        if(buy)b.buy+=notional;else b.sell+=notional;
        seconds.headMap(now-1800000,false).clear();while(seconds.size()>1800)seconds.pollFirstEntry();
    }
    public List<Candle> seconds(int sec,long now){
        if(!valid(sec)||sec>=60)throw new IllegalArgumentException("interval");
        long width=sec*1000L;TreeMap<Long,Bucket> out=new TreeMap<>();
        for(Map.Entry<Long,Bucket> e:seconds.tailMap(now-1800000,true).entrySet()){
            Bucket b=e.getValue();long t=e.getKey()-e.getKey()%width;Bucket a=out.get(t);
            if(a==null){a=new Bucket(e.getKey(),b.o,b.h,b.l,b.c);out.put(t,a);}else a.add(e.getKey(),b.o,b.h,b.l,b.c);
            a.buy+=b.buy;a.sell+=b.sell;
        }
        List<Candle> result=new ArrayList<>();for(Map.Entry<Long,Bucket> e:out.entrySet()){
            long t=e.getKey();Bucket b=e.getValue();result.add(new Candle(t,b.o,b.h,b.l,b.c,t<Math.max(observedSince,now-1800000)||t+width>now,false,b.buy,b.sell));
        }return bounded(result,1200);
    }
    public static List<Candle> minutes(NavigableMap<Long,Bar> bars,Bar forming,int sec,long now){
        return minutes(bars,forming,sec,now,Collections.emptyNavigableSet());
    }
    public static List<Candle> minutes(NavigableMap<Long,Bar> bars,Bar forming,int sec,long now,NavigableSet<Long> conflicts){
        if(!valid(sec)||sec<60)throw new IllegalArgumentException("interval");
        long width=sec*1000L;int expected=sec/60;TreeMap<Long,Bucket> out=new TreeMap<>();
        long cutoff=bars.isEmpty()?0:Math.max(0,bars.lastKey()-1201L*width);for(Bar b:bars.tailMap(cutoff,true).values()){if(b.t+MIN>now)continue;put(out,b,width,false);}
        if(forming!=null&&forming.t<=now&&forming.t+MIN>now&&!bars.containsKey(forming.t))put(out,forming,width,true);
        List<Candle> result=new ArrayList<>();
        for(Map.Entry<Long,Bucket> e:out.entrySet()){long t=e.getKey();Bucket b=e.getValue();boolean complete=b.n==expected&&b.first==t&&b.last==t+width-MIN&&!b.partial;
            Long first=conflicts.ceiling(t);boolean conflict=first!=null&&first<t+width;
            result.add(new Candle(t,b.o,b.h,b.l,b.c,!complete||t+width>now||conflict,conflict));
        }return bounded(result,1200);
    }
    private static void put(Map<Long,Bucket> out,Bar b,long width,boolean partial){
        long t=b.t-b.t%width;Bucket a=out.get(t);if(a==null){a=new Bucket(b.t,b.o,b.h,b.l,b.c);out.put(t,a);}else a.add(b.t,b.o,b.h,b.l,b.c);a.partial|=partial;
    }
    private static List<Candle> bounded(List<Candle> a,int cap){return Collections.unmodifiableList(new ArrayList<>(a.subList(Math.max(0,a.size()-cap),a.size())));}
}
