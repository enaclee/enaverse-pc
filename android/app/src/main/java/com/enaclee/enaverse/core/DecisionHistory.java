package com.enaclee.enaverse.core;

import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;

/**
 * One bounded M1 snapshot for a decision. A candle must be both canonical and
 * observed by the cut. Quarantine known conflicts even if first reported later.
 * Never backfill an Engine snapshot with a row absent when it was captured.
 */
final class DecisionHistory {
    interface Source {
        Map<Long,ResearchDataset.Row> read(String id,long start,long end);
    }

    final long at;
    final Map<String,NavigableMap<Long,Market.Bar>> bars;
    private final Map<String,NavigableMap<Long,ResearchDataset.Row>> lineage;
    private final int delay;

    static boolean eligible(ResearchDataset.Row row,long at){
        return row!=null&&row.conflict==0&&row.quality(at)==ReplayWindow.Quality.ELIGIBLE;
    }

    static boolean matches(ResearchDataset.Row row,Market.Bar b,long at){
        if(b==null||!eligible(row,at))return false;
        Market.Bar r=row.bar;
        return r==b||r.t==b.t&&Double.compare(r.o,b.o)==0&&Double.compare(r.h,b.h)==0
            &&Double.compare(r.l,b.l)==0&&Double.compare(r.c,b.c)==0&&Double.compare(r.v,b.v)==0;
    }

    static DecisionHistory forecast(long at,Map<String,NavigableMap<Long,Market.Bar>> captured,Source source){
        return new DecisionHistory(at,4500,captured.keySet(),captured,source);
    }

    static DecisionHistory scalp(long at,String own,String peer,Source source){
        return new DecisionHistory(at,ScalpStudy.MAX_BARS,Arrays.asList(own,peer),null,source);
    }

    private DecisionHistory(long at,int minutes,Collection<String> markets,
                            Map<String,NavigableMap<Long,Market.Bar>> captured,Source source){
        this.at=at;
        // Match the decision's sub-minute latency for inner examples. Publication
        // is never allowed beyond the established 30 s journal window.
        delay=(int)Math.min(at%MIN,PredictionGate.PUBLICATION_WINDOW_MS);
        long end=at/MIN*MIN,start=end-minutes*MIN;
        Map<String,NavigableMap<Long,Market.Bar>> visible=new LinkedHashMap<>();
        Map<String,NavigableMap<Long,ResearchDataset.Row>> rows=new LinkedHashMap<>();
        for(String id:markets){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            NavigableMap<Long,Market.Bar> engine=captured==null?null:Objects.requireNonNull(captured.get(id));
            TreeMap<Long,Market.Bar> h=new TreeMap<>();
            TreeMap<Long,ResearchDataset.Row> r=new TreeMap<>();
            visible.put(id,Collections.unmodifiableNavigableMap(h));
            rows.put(id,Collections.unmodifiableNavigableMap(r));
            if(engine!=null&&(engine.isEmpty()||engine.lastKey()<start||engine.firstKey()>=end))continue;
            long from=engine==null?start:Math.max(start,engine.firstKey());
            for(Map.Entry<Long,ResearchDataset.Row> entry:source.read(id,from,end).entrySet()){
                long t=entry.getKey();
                ResearchDataset.Row row=entry.getValue();
                if(t<from||t>=end||row==null||row.bar.t!=t)continue;
                Market.Bar b=engine==null?row.bar:engine.get(t);
                if(!matches(row,b,at))continue;
                h.put(t,b);
                r.put(t,row);
            }
        }
        bars=Collections.unmodifiableMap(visible);
        lineage=Collections.unmodifiableMap(rows);
    }

    HistoricalSampleGate forecastGate(String own){
        Map<String,Integer> windows=new LinkedHashMap<>();
        for(String id:bars.keySet())windows.put(id,4);
        return new HistoricalSampleGate(own,windows,lineage,bars,at,delay);
    }

    HistoricalSampleGate scalpGate(String own,String peer){
        Map<String,Integer> windows=new LinkedHashMap<>();
        windows.put(own,21);
        // Keep the existing own-only variant separate when a current peer
        // return is unavailable. A missing peer is never replaced with zero.
        long end=at/MIN*MIN-MIN;
        if(Double.isFinite(CrossMarket.ret(bars.get(peer),end,3)))windows.put(peer,4);
        return new HistoricalSampleGate(own,windows,lineage,bars,at,delay);
    }
}
