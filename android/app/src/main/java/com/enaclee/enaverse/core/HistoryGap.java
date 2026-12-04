package com.enaclee.enaverse.core;
import java.util.NavigableMap;
import static com.enaclee.enaverse.core.Market.MIN;
/** Repairs only observed interior holes; no inferred bars outside the observed interval. */
public final class HistoryGap {
    private HistoryGap(){}
    public static HistoryPlan latest(NavigableMap<Long,Market.Bar> bars,long now,long launch,long delivery){
        if(bars.size()<2||now<=0||launch<0||delivery<0)return null;
        long upper=Math.min(now,delivery>0?delivery:now)/MIN*MIN;
        Long next=null;
        for(Long t:bars.descendingKeySet()){
            if(t>=upper)continue;
            if(next!=null&&next-t>MIN){
                long end=next,start=Math.max(t+MIN,end-HistoryPlan.PAGE_MINUTES*MIN);
                if(launch>0)start=Math.max(start,((launch-1)/MIN+1)*MIN);
                if(start<end)return new HistoryPlan(start,end,end);
            }
            next=t;
        }
        return null;
    }
}
