package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ResearchActivityPolicyTest{
    @Test public void onlyRecentObservedActivityAdmitsExpensiveWork(){
        long end=1800000000000L;NavigableMap<Long,Market.Bar> rows=new TreeMap<>();
        assertEquals(ResearchActivityPolicy.State.STALE,ResearchActivityPolicy.classify(rows,end));
        for(int i=1;i<=60;i++)rows.put(end-i*MIN,new Market.Bar(end-i*MIN,100,101,99,100,i<=14?1:0));
        assertEquals(ResearchActivityPolicy.State.LOW_OBSERVED_ACTIVITY,ResearchActivityPolicy.classify(rows,end));
        rows.put(end-15*MIN,new Market.Bar(end-15*MIN,100,101,99,100,1));
        assertEquals(ResearchActivityPolicy.State.ACTIVE,ResearchActivityPolicy.classify(rows,end));
        assertEquals(ResearchActivityPolicy.State.STALE,ResearchActivityPolicy.classify(rows,end+3*MIN));
        rows.headMap(end-40*MIN,false).clear();
        assertEquals(ResearchActivityPolicy.State.INSUFFICIENT_RECENT_COVERAGE,ResearchActivityPolicy.classify(rows,end));
        assertFalse(com.enaclee.enaverse.ui.MarketChart.validatedForecastDisplay());
    }
}
