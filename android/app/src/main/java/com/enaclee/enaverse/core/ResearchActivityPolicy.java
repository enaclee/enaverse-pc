package com.enaclee.enaverse.core;
import java.util.NavigableMap;
import static com.enaclee.enaverse.core.Market.MIN;
/** CPU admission only. Does not retire subscriptions, erase history or imply model quality. */
public final class ResearchActivityPolicy{
    private ResearchActivityPolicy(){}
    public enum State{ACTIVE,STALE,INSUFFICIENT_RECENT_COVERAGE,LOW_OBSERVED_ACTIVITY}
    public static State classify(NavigableMap<Long,Market.Bar> bars,long now){
        long end=now/MIN*MIN;
        if(bars.isEmpty()||bars.lastKey()>=end||bars.lastKey()<end-2*MIN)return State.STALE;
        int n=0,nonzero=0;
        for(Market.Bar b:bars.subMap(end-60*MIN,true,end,false).values()){n++;if(b.v>0)nonzero++;}
        if(n<45)return State.INSUFFICIENT_RECENT_COVERAGE;
        return nonzero<15?State.LOW_OBSERVED_ACTIVITY:State.ACTIVE;
    }
}
