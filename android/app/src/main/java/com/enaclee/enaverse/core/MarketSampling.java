package com.enaclee.enaverse.core;

import java.util.*;

/** Oldest-due scheduling, independent of the selected UI market. Caller serializes access. */
public final class MarketSampling {
    public static final long PERIOD_MS=5000;
    private final Map<String,Long> sampled=new HashMap<>();
    private long clock=-1;

    public String next(Collection<String> markets,long elapsed){
        if(elapsed<0)throw new IllegalArgumentException("Negative monotonic clock");
        if(clock>elapsed)sampled.clear();
        clock=elapsed;sampled.keySet().retainAll(markets);
        String next=null;long oldest=Long.MAX_VALUE;
        for(String id:markets){
            long last=sampled.getOrDefault(id,-1L);
            if((last<0||elapsed-last>=PERIOD_MS)&&last<oldest){oldest=last;next=id;}
        }
        if(next!=null)sampled.put(next,elapsed);
        return next;
    }
}
