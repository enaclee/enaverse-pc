package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Executed trades only. One instance per category:symbol. Bounded in-memory footprint. */
public final class OrderFlow {
    private static final int CANDLES=120,LEVELS=128,IDS=16384,SAMPLE=512,MARKERS=6;
    private static final double STEP=.0005;
    private final NavigableMap<Long,Minute> minutes=new TreeMap<>();
    private final LinkedHashMap<String,Long> ids=new LinkedHashMap<>();
    private final double[] sample=new double[SAMPLE];
    private int count=0,cursor=0;private double threshold=Double.NaN;
    private long start=0,partialUntil=0,last=0;
    private static final class Cell{double buy,sell;}
    private static final class Minute{
        double buy,sell,block,base;int n;boolean partial,footprintPartial;
        final TreeMap<Integer,Cell> levels=new TreeMap<>();
        final List<Marker> markers=new ArrayList<>();
    }
    public static final class Marker{
        public final long time;public final double price,notional,threshold;public final boolean buy;
        Marker(long t,double p,double v,double q,boolean b){time=t;price=p;notional=v;threshold=q;buy=b;}
    }
    public static final class Candle{
        public final long t;public final double buy,sell,block,base;public final int count;public final boolean partial,aggregatePartial,footprintPartial;
        public final List<Marker> markers;public final double[] prices,buys,sells;
        Candle(long t,Minute m,boolean partial){
            this.t=t;buy=m.buy;sell=m.sell;block=m.block;base=m.base;count=m.n;this.aggregatePartial=partial;this.footprintPartial=partial||m.footprintPartial;this.partial=aggregatePartial||footprintPartial;
            markers=Collections.unmodifiableList(new ArrayList<>(m.markers));
            prices=new double[m.levels.size()];buys=new double[prices.length];sells=new double[prices.length];
            int i=0;for(Map.Entry<Integer,Cell> e:m.levels.entrySet()){prices[i]=Math.exp((e.getKey()+.5)*STEP);buys[i]=e.getValue().buy;sells[i]=e.getValue().sell;i++;}
        }
        public double delta(){return buy-sell;}
        public double imbalance(){return buy+sell>0?delta()/(buy+sell):Double.NaN;}
    }
    public void reset(long now){minutes.clear();ids.clear();count=cursor=0;threshold=Double.NaN;start=last=0;partialUntil=now+MIN;}
    public boolean add(long t,double price,double size,boolean buy,String id,boolean block,long now){
        double v=price*size;
        if(t<=0||t>now+2000||now-t>2*MIN||!positive(price)||!positive(size)||!positive(v)||id==null||id.isEmpty()||ids.containsKey(id))return false;
        long bucket=t-t%MIN;
        if(start==0)start=t;
        if(t<last){Minute old=minutes.get(bucket);if(old!=null)old.partial=true;}
        last=Math.max(last,t);ids.put(id,t);
        while(ids.size()>IDS){Iterator<Map.Entry<String,Long>> it=ids.entrySet().iterator();long removed=it.next().getValue();it.remove();if(now-removed<=2*MIN){partialUntil=Math.max(partialUntil,now+2*MIN);for(Minute affected:minutes.tailMap(now-3*MIN,true).values())affected.partial=true;}}
        Minute m=minutes.computeIfAbsent(bucket,k->new Minute());if(t<last||bucket<partialUntil)m.partial=true;
        m.base+=size;if(block)m.block+=v;
        else{
            m.n++;if(buy)m.buy+=v;else m.sell+=v;
            int k=(int)Math.floor(Math.log(price)/STEP);
            Cell cell=m.levels.get(k);
            if(cell==null&&m.levels.size()<LEVELS){cell=new Cell();m.levels.put(k,cell);}
            if(cell!=null){if(buy)cell.buy+=v;else cell.sell+=v;}else m.footprintPartial=true;
            // Classification uses only previous observations. Threshold refreshed every 32 accepted regular trades.
            if(Double.isFinite(threshold)&&v>threshold){
                m.markers.add(new Marker(t,price,v,threshold,buy));
                m.markers.sort((a,b)->Double.compare(b.notional,a.notional));if(m.markers.size()>MARKERS)m.markers.remove(MARKERS);
            }
            sample[cursor++%SAMPLE]=v;if(count<SAMPLE)count++;
            if(count>=128&&(count==128||cursor%32==0)){double[] a=Arrays.copyOf(sample,count);Arrays.sort(a);threshold=a[(int)Math.ceil(.99*count)-1];}
            if(cursor>=SAMPLE*10000)cursor%=SAMPLE;
        }
        while(minutes.size()>CANDLES)minutes.pollFirstEntry();
        return true;
    }
    public List<Candle> snapshot(long now){return snapshot(now,null);}
    public List<Candle> snapshot(long now,NavigableMap<Long,Bar> bars){
        List<Candle> out=new ArrayList<>();
        for(Map.Entry<Long,Minute> e:minutes.tailMap(now-CANDLES*MIN,true).entrySet()){
            long t=e.getKey();Minute m=e.getValue();Bar b=bars==null?null:bars.get(t);boolean mismatch=b==null||Math.abs(m.base-b.v)>Math.max(1e-8,b.v*.01);out.add(new Candle(t,m,m.partial||t<start||t+2*MIN>now||mismatch));
        }return Collections.unmodifiableList(out);
    }
    /** Lightweight settled summaries; no price-level array copies during shared research. */
    public static final class Sample{
        public final long t;public final double buy,sell,block,base;public final int count;
        Sample(long t,Minute m){this.t=t;buy=m.buy;sell=m.sell;block=m.block;base=m.base;count=m.n;}
        double imbalance(){return buy+sell>0?(buy-sell)/(buy+sell):Double.NaN;}
    }
    public List<Sample> settled(long now,NavigableMap<Long,Bar> bars){
        List<Sample> out=new ArrayList<>();
        for(Map.Entry<Long,Minute> e:minutes.tailMap(now-CANDLES*MIN,true).entrySet()){
            long t=e.getKey();Minute m=e.getValue();Bar b=bars.get(t);
            if(!m.partial&&!m.footprintPartial&&t>=start&&t+2*MIN<=now&&b!=null&&Math.abs(m.base-b.v)<=Math.max(1e-8,b.v*.01))out.add(new Sample(t,m));
        }return Collections.unmodifiableList(out);
    }
    public static double settledCorrelation(List<Sample> a,List<Sample> b){
        Map<Long,Sample> peer=new HashMap<>();for(Sample s:b)peer.put(s.t,s);
        double sx=0,sy=0,sxx=0,syy=0,sxy=0;int n=0;
        for(Sample s:a){Sample d=peer.get(s.t);if(d==null)continue;double x=s.imbalance(),y=d.imbalance();if(!Double.isFinite(x)||!Double.isFinite(y))continue;n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;}
        double den=Math.sqrt(Math.max(0,(n*sxx-sx*sx)*(n*syy-sy*sy)));return n>=20&&den>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/den)):Double.NaN;
    }
    public double threshold(){return threshold;}
    public int thresholdSamples(){return count;}
    public static double nextReturnCorrelation(List<Candle> flow,NavigableMap<Long,Bar> bars,long now){
        double sx=0,sy=0,sxx=0,syy=0,sxy=0;int n=0;
        for(Candle c:flow){if(c.partial||c.t+3*MIN>now)continue;Bar a=bars.get(c.t+MIN),b=bars.get(c.t+2*MIN);if(a==null||b==null)continue;double x=c.imbalance(),y=bps(b.c,a.c);if(!Double.isFinite(x)||!Double.isFinite(y))continue;n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;}
        double den=Math.sqrt(Math.max(0,(n*sxx-sx*sx)*(n*syy-sy*sy)));return n>=30&&den>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/den)):Double.NaN;
    }
    /** Descriptive same-minute normalized executed-flow correlation, never a causal or trading signal. */
    public static double correlation(List<Candle> a,List<Candle> b,long now){
        Map<Long,Candle> peer=new HashMap<>();for(Candle c:b)if(!c.partial&&c.t+MIN<=now)peer.put(c.t,c);
        double sx=0,sy=0,sxx=0,syy=0,sxy=0;int n=0;
        for(Candle c:a){Candle d=peer.get(c.t);if(c.partial||d==null||c.t+MIN>now)continue;double x=c.imbalance(),y=d.imbalance();if(!Double.isFinite(x)||!Double.isFinite(y))continue;n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;}
        double den=Math.sqrt(Math.max(0,(n*sxx-sx*sx)*(n*syy-sy*sy)));return n>=20&&den>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/den)):Double.NaN;
    }
}
