package com.enaclee.enaverse.core;
import java.io.*;
import java.util.*;
import java.security.*;
/** Frozen single-instrument closed-M1 source, not a trained model or sealed test result.
 * Strict samples use each bar's actual recorded availability, never retrospective candle end. */
public final class ResearchDataset {
    public static final String VERSION="observed-m1-dataset-v2";
    public static final int MAX_MINUTES=20160;
    public enum Partition { TRAIN, VALIDATION, TEST, EXCLUDED }
    public static final class Row {
        public final Market.Bar bar;
        public final String source;
        public final long received,available,conflict;
        public Row(Market.Bar b,String source,long received,long available,long conflict){
            bar=Objects.requireNonNull(b);this.source=source;this.received=received;this.available=available;this.conflict=conflict;
            if(received<0||available<0||conflict<0)throw new IllegalArgumentException("Invalid lineage");
        }
        public ReplayWindow.Quality quality(long decision){return new ReplayWindow.Observation(bar,source,received,available).quality(decision,conflict);}
    }
    public final String market;
    public final long start,end,frozen,trainEnd,validationEnd;
    public final int lookback,horizon,embargo,decisionDelayMs;
    private final NavigableMap<Long,Row> rows;
    public ResearchDataset(String market,long start,long end,long frozen,long trainEnd,long validationEnd,int lookback,int horizon,int embargo,Collection<Row> input){
        this(market,start,end,frozen,trainEnd,validationEnd,lookback,horizon,embargo,0,input);
    }
    public ResearchDataset(String market,long start,long end,long frozen,long trainEnd,long validationEnd,int lookback,int horizon,int embargo,int decisionDelayMs,Collection<Row> input){
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||start<=0||end<=start||end-start>MAX_MINUTES*Market.MIN||start%Market.MIN!=0||end%Market.MIN!=0||frozen<end||trainEnd%Market.MIN!=0||validationEnd%Market.MIN!=0||trainEnd<=start||validationEnd<=trainEnd||validationEnd>=end||lookback<1||lookback>4500||horizon<1||horizon>5||embargo<horizon||embargo>120||decisionDelayMs<0||decisionDelayMs>30000)throw new IllegalArgumentException("Invalid dataset specification");
        long needed=(long)(lookback+horizon+embargo)*Market.MIN;
        if(trainEnd-start<needed||validationEnd-trainEnd<needed||end-validationEnd<needed)throw new IllegalArgumentException("Partitions too short");
        this.market=market;this.start=start;this.end=end;this.frozen=frozen;this.trainEnd=trainEnd;this.validationEnd=validationEnd;this.lookback=lookback;this.horizon=horizon;this.embargo=embargo;this.decisionDelayMs=decisionDelayMs;
        TreeMap<Long,Row> copy=new TreeMap<>();
        for(Row r:input){if(r.bar.t<start||r.bar.t>=end||r.received>frozen||r.available>frozen||r.conflict>frozen||copy.put(r.bar.t,r)!=null)throw new IllegalArgumentException("Invalid dataset row");}
        rows=Collections.unmodifiableNavigableMap(copy);
    }
    public Collection<Row> rows(){return rows.values();}
    public Partition partition(long origin){
        if(origin%Market.MIN!=0||origin<start||origin>=end)return Partition.EXCLUDED;
        long lo=origin-lookback*Market.MIN,hi=origin+horizon*Market.MIN;
        if(lo>=start&&hi<=trainEnd)return Partition.TRAIN;
        if(lo>=trainEnd+embargo*Market.MIN&&hi<=validationEnd)return Partition.VALIDATION;
        if(lo>=validationEnd+embargo*Market.MIN&&hi<=end)return Partition.TEST;
        return Partition.EXCLUDED;
    }
    /** Features only, no labels. Exact minute boundary decision; no filling gaps. */
    public NavigableMap<Long,Market.Bar> inputs(long origin){
        TreeMap<Long,Market.Bar> out=new TreeMap<>();
        if(partition(origin)==Partition.EXCLUDED)return Collections.unmodifiableNavigableMap(out);
        for(long t=origin-lookback*Market.MIN;t<origin;t+=Market.MIN){
            Row r=rows.get(t);if(r==null||r.quality(origin+decisionDelayMs)!=ReplayWindow.Quality.ELIGIBLE){out.clear();break;}out.put(t,r.bar);
        }return Collections.unmodifiableNavigableMap(out);
    }
    /** Exact frozen input frame, diagnostic only until all required lookback bars are eligible. */
    public ReplayWindow frame(long origin){
        if(partition(origin)==Partition.EXCLUDED)throw new IllegalArgumentException("Decision outside allowed partition");
        ReplayWindow.Builder b=new ReplayWindow.Builder(market,origin+decisionDelayMs,lookback);
        for(Row r:rows.subMap(b.start(),true,b.end(),false).values())b.add(new ReplayWindow.Observation(r.bar,r.source,r.received,r.available),r.conflict);
        return b.finish();
    }
    public String frameReport(long origin){
        ReplayWindow f=frame(origin);StringBuilder s=new StringBuilder("REPLAY · ").append(market).append(" · ").append(partition(origin))
            .append("\nUTC origin: ").append(java.time.Instant.ofEpochMilli(origin)).append("\nРешение: ").append(java.time.Instant.ofEpochMilli(f.decision))
            .append("\nВходы: ").append(f.count(ReplayWindow.Quality.ELIGIBLE)).append(" / ").append(lookback).append("\nSHA-256 входов: ").append(f.inputSha256);
        for(ReplayWindow.Quality q:ReplayWindow.Quality.values())s.append("\n").append(q).append(": ").append(f.count(q));
        if(f.contiguousTail()==lookback){
            Market.Bar last=f.eligible().lastEntry().getValue();s.append("\nПоследняя доступная цена закрытия: ").append(last.c);
            for(int interval:new int[]{5,60,240,1440})s.append("\nКонтекст ").append(interval).append(" мин: ").append(context(origin,interval).size()).append(" полных свечей");
        }else s.append("\nНедостаточно данных для полного входного окна; модель не вызывается.");
        RegimeDetector.Snapshot regime=RegimeDetector.advance(null,RegimeDetector.observe(f,Double.NaN,false),f.decision,"REPLAY_SIMULATED_SINGLE_FRAME");
        return s.append("\nИсход прогноза не включён в Replay.\n\n").append(FeatureStore.compute(f).report()).append("\n\n").append(regime.report()).toString();
    }
    /** Complete UTC-aligned higher-timeframe bars derived only from eligible M1 inputs.
     * No partial, interpolated or future bars. Not a forecast feature registry (L04). */
    public NavigableMap<Long,Market.Bar> context(long origin,int minutes){
        if(minutes!=5&&minutes!=60&&minutes!=240&&minutes!=1440)throw new IllegalArgumentException("Invalid context interval");
        NavigableMap<Long,Market.Bar> in=inputs(origin);TreeMap<Long,Market.Bar> out=new TreeMap<>();
        long width=minutes*Market.MIN;
        if(!in.isEmpty()){
            long first=in.firstKey(),start=(first+width-1)/width*width;
            for(long t=start;t+width<=origin;t+=width){
                double o=0,h=0,l=Double.POSITIVE_INFINITY,c=0,v=0;boolean complete=true;
                for(long k=t;k<t+width;k+=Market.MIN){Market.Bar b=in.get(k);if(b==null){complete=false;break;}if(k==t)o=b.o;h=Math.max(h,b.h);l=Math.min(l,b.l);c=b.c;v+=b.v;}
                if(complete&&Double.isFinite(v))out.put(t,new Market.Bar(t,o,h,l,c,v));
            }
        }return Collections.unmodifiableNavigableMap(out);
    }
    /** Evaluation only: separately accessed label, known by freeze, never passed to inputs. */
    public Market.Bar target(long origin){
        if(partition(origin)==Partition.EXCLUDED)return null;
        Row r=rows.get(origin+(horizon-1)*Market.MIN);
        return r!=null&&r.quality(frozen)==ReplayWindow.Quality.ELIGIBLE?r.bar:null;
    }
    public Map<ReplayWindow.Quality,Integer> coverage(){
        EnumMap<ReplayWindow.Quality,Integer> out=new EnumMap<>(ReplayWindow.Quality.class);
        for(ReplayWindow.Quality q:ReplayWindow.Quality.values())out.put(q,0);
        out.put(ReplayWindow.Quality.MISSING,(int)((end-start)/Market.MIN)-rows.size());
        for(Row r:rows.values()){ReplayWindow.Quality q=r.quality(frozen);out.put(q,out.get(q)+1);}
        return Collections.unmodifiableMap(out);
    }
    /** Linear rolling count of full as-of lookbacks: no repeated window scans. */
    public Map<Partition,int[]> sampleCounts(){
        EnumMap<Partition,int[]> out=new EnumMap<>(Partition.class);for(Partition p:Partition.values())out.put(p,new int[3]);
        // A bar is usable at origins [max(close,available), min(close+(lookback-1)M, conflict-1)].
        int n=(int)((end-start)/Market.MIN);int[] diff=new int[n+2];
        for(Row r:rows.values()){
            if(r.quality(frozen)==ReplayWindow.Quality.UNKNOWN_LINEAGE||r.quality(frozen)==ReplayWindow.Quality.INVALID_LINEAGE||r.available<=0)continue;
            long lo=Math.max(r.bar.t+Market.MIN,r.available-decisionDelayMs);
            long hi=Math.min(end-Market.MIN,r.bar.t+lookback*Market.MIN);
            if(r.conflict>0)hi=Math.min(hi,r.conflict-1-decisionDelayMs);
            if(lo>hi)continue;
            int a=(int)((lo-start+Market.MIN-1)/Market.MIN),b=(int)((hi-start)/Market.MIN);
            if(a<=b){diff[a]++;diff[b+1]--;}
        }
        int good=0;
        for(int i=0;i<n;i++){
            good+=diff[i];long origin=start+i*Market.MIN;Partition p=partition(origin);int[] c=out.get(p);c[0]++;
            if(p!=Partition.EXCLUDED&&good==lookback){c[1]++;if(target(origin)!=null)c[2]++;}
        }return out;
    }
    public String report(){
        StringBuilder s=new StringBuilder("HISTORICAL_RESEARCH · ").append(VERSION).append("\n").append(market)
            .append("\nUTC: ").append(java.time.Instant.ofEpochMilli(start)).append(" — ").append(java.time.Instant.ofEpochMilli(end))
            .append("\nЗаморожено: ").append(java.time.Instant.ofEpochMilli(frozen)).append("\nLookback ").append(lookback).append(" · horizon ").append(horizon).append(" · embargo ").append(embargo).append(" · задержка решения ").append(decisionDelayMs).append(" мс");
        for(Map.Entry<ReplayWindow.Quality,Integer> e:coverage().entrySet())s.append("\n").append(e.getKey()).append(": ").append(e.getValue());
        for(Map.Entry<Partition,int[]> e:sampleCounts().entrySet()){int[] c=e.getValue();s.append("\n").append(e.getKey()).append(": ").append(c[0]).append(" границ / ").append(c[1]).append(" доступных входов / ").append(c[2]).append(" с исходом");}
        return s.append("\nСтрогая локальная доступность на момент решения. Старый REST-backfill не становится исторически доступным задним числом. Test — фиксированное разделение, не закрытый независимый OOS. Лицензия на распространение не подтверждена.").toString();
    }
}
