package com.enaclee.enaverse.core;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;

/**
 * One per market, confined to the Engine monitor. Watch target times, not every tick.
 * A snapshot arms all possible horizons before the decision leaves the monitor. If
 * multiple lanes share a target they see the same first accepted feed observation.
 */
public final class TargetQuotes {
    public static final String POLICY="first-eligible-quote-v1";
    public static final long MAX_TRANSIT_MS=2_000;
    static final int CAP=64;
    private final TreeMap<Long,Market.Quote> watched=new TreeMap<>();

    public interface Batch {
        Market.Quote first(AutoScalp.Forecast forecast);
        // Replay may only recreate a lane actually issued by the recorded session.
        default boolean issued(int horizon){return true;}
    }
    static final Batch EMPTY=f->null;

    /** Publication and reception are both exchange/wall epochs. Never infer either from poll time. */
    public static boolean eligible(Market.Quote q,long target,long observedAt){
        return q!=null&&target>0&&q.publishedAt>=target&&q.publishedAt<=q.received
            &&q.received<=observedAt&&q.received-target<=AutoScalp.MAX_LATE
            &&q.received-q.publishedAt<=MAX_TRANSIT_MS&&q.ask>q.bid;
    }

    /** Called only for a newly applied, selected book update in a confirmed feed generation.
     * Preserve delivery order even when different depths have identical timestamps. */
    void offer(Market.Quote q,long now,long elapsed){
        if(watched.isEmpty()||q==null||watched.firstKey()>q.publishedAt||q.age(now,elapsed)>MAX_TRANSIT_MS)return;
        for(Map.Entry<Long,Market.Quote> e:watched.entrySet()){
            long target=e.getKey();
            if(target>q.publishedAt)break;
            if(e.getValue()==null&&eligible(q,target,now))e.setValue(q);
        }
    }

    Batch snapshot(long now){
        Map<Long,Market.Quote> due=new HashMap<>();
        Iterator<Map.Entry<Long,Market.Quote>> it=watched.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<Long,Market.Quote> e=it.next();
            long target=e.getKey();
            if(target>now)break;
            Market.Quote first=e.getValue();
            if(first!=null&&eligible(first,target,now))due.put(target,first);
            if(first!=null||now-target>AutoScalp.MAX_LATE)it.remove();
        }
        // Never evict an already armed target and substitute a later quote for it.
        for(int h:AutoScalp.HORIZONS)if(watched.size()<CAP)watched.putIfAbsent(now+h*1000L,null);
        return due.isEmpty()?EMPTY:f->due.get(f.target);
    }

    void clear(){watched.clear();}
}
