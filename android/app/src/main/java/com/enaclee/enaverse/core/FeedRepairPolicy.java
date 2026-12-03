package com.enaclee.enaverse.core;
import java.util.*;
/** Round-robin repair attempts with monotonic per-topic cooldown. Never creates market data. */
public final class FeedRepairPolicy {
    public static final long COOLDOWN_MS=120000;
    private final Map<String,Long> attempted=new HashMap<>();
    private int cursor;
    public void reset(){attempted.clear();cursor=0;}
    /** Ordered active topics, eligible subset (stale, no outstanding subscription). */
    public List<String> select(List<String> active,Set<String> eligible,long elapsed,int budget){
        if(elapsed<0||budget<1||budget>2||active.size()>64||new HashSet<>(active).size()!=active.size())throw new IllegalArgumentException("repair bounds");
        attempted.keySet().retainAll(active);
        List<String> result=new ArrayList<>(budget);
        if(active.isEmpty()){cursor=0;return result;}
        cursor=Math.floorMod(cursor,active.size());
        for(int visited=0;visited<active.size()&&result.size()<budget;visited++){
            String key=active.get(cursor);cursor=(cursor+1)%active.size();
            if(!eligible.contains(key))continue;
            Long last=attempted.get(key);
            if(last!=null&&(elapsed<last||elapsed-last<COOLDOWN_MS))continue;
            attempted.put(key,elapsed);result.add(key);
        }
        return result;
    }
}
