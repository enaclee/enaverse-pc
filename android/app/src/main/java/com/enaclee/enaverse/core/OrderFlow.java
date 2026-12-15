package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Executed trades only. One instance per category:symbol. Bounded in-memory footprint. */
public final class OrderFlow {
    private static final int CANDLES=120,LEVELS=128,IDS=16384,SAMPLE=512;
    public static final int MARKERS=128;
    public static final double LOG_PRICE_STEP=.0005;
    private static final double STEP=LOG_PRICE_STEP;
    private final NavigableMap<Long,Minute> minutes=new TreeMap<>();
    private final LinkedHashMap<String,Long> ids=new LinkedHashMap<>();
    private final double[] sample=new double[SAMPLE];
    private int count=0,cursor=0;private double threshold=Double.NaN;
    // Exact recent ID window. Once full, do not accept ambiguous late arrivals.
    private long evictedThrough=-1,ambiguousDrops,uncertainUntil;
    public long ambiguousDrops(){return ambiguousDrops;}
    public boolean tradesUncertain(long now){return now<uncertainUntil;}
    private long start=0,partialUntil=0,last=0,coverageStart=0;
    private long accepted,duplicates,invalid,tooOld,tooFuture,reordered,activeIdEvictions,resets;
    private static final class Cell{double buy,sell;}
    private static final class Minute{
        double buy,sell,block,base;int n;boolean partial,footprintPartial;
        final TreeMap<Integer,Cell> levels=new TreeMap<>();
        final List<Marker> markers=new ArrayList<>();
        int markerDrops;
        // Bound memory independently of the trade rate. Protect up to 16 prints from
        // each side so one busy side cannot evict the other one from the display.
        void addMarker(Marker incoming){
            if(markers.size()<MARKERS){markers.add(incoming);return;}
            markerDrops++;
            int same=0;
            for(Marker old:markers)if(old.buy==incoming.buy)same++;
            int smallest=-1;
            for(int i=0;i<markers.size();i++){
                Marker old=markers.get(i);
                if(old.buy!=incoming.buy&&MARKERS-same<=16)continue;
                if(old.buy==incoming.buy&&same<16)continue;
                if(smallest==-1||old.notional<markers.get(smallest).notional)smallest=i;
            }
            if(smallest>=0&&(same<16||incoming.notional>markers.get(smallest).notional))
                markers.set(smallest,incoming);
        }
    }
    public static final class Marker{
        public final long time;public final double price,notional,threshold;public final boolean buy;
        Marker(long t,double p,double v,double q,boolean b){time=t;price=p;notional=v;threshold=q;buy=b;}
    }
    public static final class Candle{
        public final long t;public final double buy,sell,block,base;public final int count;public final boolean partial,aggregatePartial,footprintPartial;
        public final List<Marker> markers;public final int markerDrops;public final double[] prices,buys,sells;
        Candle(long t,Minute m,boolean partial){
            this.t=t;buy=m.buy;sell=m.sell;block=m.block;base=m.base;count=m.n;this.aggregatePartial=partial;this.footprintPartial=partial||m.footprintPartial;this.partial=aggregatePartial||footprintPartial;
            markerDrops=m.markerDrops;markers=Collections.unmodifiableList(new ArrayList<>(m.markers));
            prices=new double[m.levels.size()];buys=new double[prices.length];sells=new double[prices.length];
            int i=0;for(Map.Entry<Integer,Cell> e:m.levels.entrySet()){prices[i]=Math.exp((e.getKey()+.5)*STEP);buys[i]=e.getValue().buy;sells[i]=e.getValue().sell;i++;}
        }
        public double delta(){return buy-sell;}
        public double imbalance(){return buy+sell>0?delta()/(buy+sell):Double.NaN;}
    }
    public void reset(long now){resets++;coverageStart=now;minutes.clear();ids.clear();evictedThrough=-1;uncertainUntil=0;count=cursor=0;threshold=Double.NaN;start=last=0;partialUntil=now+MIN;}
    public boolean add(long t,double price,double size,boolean buy,String id,boolean block,long now){
        double v=price*size;
        if(t<=0||!positive(price)||!positive(size)||!positive(v)||id==null||id.isEmpty()){invalid++;return false;}
        if(t>now+2000){tooFuture++;return false;}
        if(now-t>2*MIN){tooOld++;return false;}
        if(ids.containsKey(id)){duplicates++;return false;}
        if(t<=evictedThrough){
            ambiguousDrops++;
            if(t+31000>now)uncertainUntil=Math.max(uncertainUntil,t+31000);
            Minute affected=minutes.get(t-t%MIN);if(affected!=null)affected.partial=true;
            return false;
        }
        accepted++;if(coverageStart==0)coverageStart=t;
        long bucket=t-t%MIN;
        if(start==0)start=t;
        if(t<last){reordered++;Minute old=minutes.get(bucket);if(old!=null)old.partial=true;}
        last=Math.max(last,t);ids.put(id,t);
        while(ids.size()>IDS){Iterator<Map.Entry<String,Long>> it=ids.entrySet().iterator();long removed=it.next().getValue();it.remove();evictedThrough=Math.max(evictedThrough,removed);if(now-removed<=2*MIN){activeIdEvictions++;partialUntil=Math.max(partialUntil,now+2*MIN);for(Minute affected:minutes.tailMap(now-3*MIN,true).values())affected.partial=true;}}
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
                m.addMarker(new Marker(t,price,v,threshold,buy));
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
    /** Exclusive classification for matured UTC buckets. No-trade bars without observations
     * are not treated as verified zero flow. Counters survive reconnect; coverage is current segment only. */
    public enum CoverageState { RECONCILED, MISSING_BAR, NO_TRADE_OBSERVATION, ZERO_VOLUME_UNOBSERVED, PARTIAL_SESSION, PARTIAL_FOOTPRINT, VOLUME_MISMATCH }
    private CoverageState coverageState(long t,Minute m,Bar b){
        if(b==null)return CoverageState.MISSING_BAR;
        if(m==null)return b.v==0?CoverageState.ZERO_VOLUME_UNOBSERVED:CoverageState.NO_TRADE_OBSERVATION;
        if(m.partial||t<start)return CoverageState.PARTIAL_SESSION;
        if(m.footprintPartial)return CoverageState.PARTIAL_FOOTPRINT;
        if(Math.abs(m.base-b.v)>Math.max(1e-8,b.v*.01))return CoverageState.VOLUME_MISMATCH;
        return CoverageState.RECONCILED;
    }
    public static final class Coverage{
        public final long from,to,accepted,duplicates,invalid,tooOld,tooFuture,reordered,activeIdEvictions,resets;
        private final EnumMap<CoverageState,Integer> counts;
        Coverage(long from,long to,EnumMap<CoverageState,Integer> counts,OrderFlow f){
            this.from=from;this.to=to;this.counts=new EnumMap<>(counts);accepted=f.accepted;duplicates=f.duplicates;invalid=f.invalid;tooOld=f.tooOld;tooFuture=f.tooFuture;reordered=f.reordered;activeIdEvictions=f.activeIdEvictions;resets=f.resets;
        }
        public int count(CoverageState s){return counts.getOrDefault(s,0);}
        public int expected(){return (int)((to-from)/MIN);}
        public String report(){
            StringBuilder s=new StringBuilder("Flow segment mature=").append(expected()).append(" [").append(from).append(',').append(to).append(") UTC-ms");
            for(CoverageState state:CoverageState.values())s.append(" ").append(state).append('=').append(count(state));
            return s.append(" | engine-session accepted=").append(accepted).append(" duplicate=").append(duplicates).append(" invalid=").append(invalid).append(" late=").append(tooOld).append(" future=").append(tooFuture).append(" reordered=").append(reordered).append(" activeIdEvictions=").append(activeIdEvictions).append(" resets=").append(resets).toString();
        }
    }
    /** Null denotes an unobservable bucket outside the retained uninterrupted segment.
     * Same reconciliation predicate as settled(); never reconstructs missing trade data. */
    public CoverageState matureState(long t,long now,NavigableMap<Long,Bar> bars){
        if(t<=0||t%MIN!=0||t>now-2*MIN||t<now-CANDLES*MIN||coverageStart<=0||t<coverageStart)return null;
        return coverageState(t,minutes.get(t),bars.get(t));
    }
    public Coverage coverage(long now,NavigableMap<Long,Bar> bars){
        long end=Math.max(0,now/MIN*MIN-MIN);
        long floor=Math.max(0,((Math.max(0,now-CANDLES*MIN)+MIN-1)/MIN)*MIN);
        long from=coverageStart<=0?end:Math.min(end,Math.max(floor,((coverageStart+MIN-1)/MIN)*MIN));
        EnumMap<CoverageState,Integer> counts=new EnumMap<>(CoverageState.class);
        for(long t=from;t<end;t+=MIN)counts.merge(coverageState(t,minutes.get(t),bars.get(t)),1,Integer::sum);
        return new Coverage(from,end,counts,this);
    }
    /** First observed archive candidate for recent matured minutes. Partial bins remain partial;
     * historical data without actual trades is never reconstructed. The price bins are logarithmic. */
    public static final class ArchiveMinute{
        public final Candle candle;public final CoverageState state;public final double barVolume;
        ArchiveMinute(Candle c,CoverageState s,double v){candle=c;state=s;barVolume=v;}
    }
    public List<ArchiveMinute> archiveMinutes(long now,NavigableMap<Long,Bar> bars){
        List<ArchiveMinute> out=new ArrayList<>();long end=now-2*MIN;
        if(end<=0)return out;
        for(Map.Entry<Long,Minute> e:minutes.subMap(Math.max(0,now-6*MIN),true,end,true).entrySet()){
            long t=e.getKey();Minute m=e.getValue();Bar b=bars.get(t);CoverageState state=coverageState(t,m,b);
            boolean partial=m.partial||t<start||b==null||Math.abs(m.base-b.v)>Math.max(1e-8,b.v*.01);
            out.add(new ArchiveMinute(new Candle(t,m,partial),state,b==null?Double.NaN:b.v));
        }
        return Collections.unmodifiableList(out);
    }
    public List<Sample> settled(long now,NavigableMap<Long,Bar> bars){
        List<Sample> out=new ArrayList<>();
        for(Map.Entry<Long,Minute> e:minutes.tailMap(now-CANDLES*MIN,true).entrySet()){
            long t=e.getKey();Minute m=e.getValue();Bar b=bars.get(t);
            if(t+2*MIN<=now&&coverageState(t,m,b)==CoverageState.RECONCILED)out.add(new Sample(t,m));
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
