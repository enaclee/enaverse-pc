package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
public class ClosedContextTest{
    static final long T=1800000000000L;
    static NavigableMap<Long,Bar> bars(){
        NavigableMap<Long,Bar> a=new TreeMap<>();for(int i=0;i<60;i++)a.put(T+i*MIN,new Bar(T+i*MIN,100+i,102+i,99+i,101+i,1));return a;
    }
    @Test public void onlyCompletedAlignedBins(){
        NavigableMap<Long,Bar> a=bars();long now=T+60*MIN+30000;
        a.put(T+60*MIN,new Bar(T+60*MIN,160,1000,1,1,5));
        List<MarketContext.ClosedFrame> f=MarketContext.current(a,now);
        assertEquals(4,f.size());for(MarketContext.ClosedFrame r:f){assertEquals(T+60*MIN,r.end);assertEquals(r.minutes,r.observed);assertEquals(MarketContext.Direction.UP,r.direction);assertTrue(r.efficiency>0&&r.efficiency<=1);}
        assertEquals(bps(160,100),f.get(3).changeBps,1e-8);
    }
    @Test public void gapNeverFallsBackToOldBin(){
        NavigableMap<Long,Bar> a=bars();a.remove(T+58*MIN);
        List<MarketContext.ClosedFrame> f=MarketContext.current(a,T+60*MIN);
        assertEquals(MarketContext.Direction.UP,f.get(0).direction);
        for(int i=1;i<4;i++){assertEquals(MarketContext.Direction.UNAVAILABLE,f.get(i).direction);assertTrue(Double.isNaN(f.get(i).changeBps));}
        f=MarketContext.current(a,T+61*MIN);assertEquals(MarketContext.Direction.UNAVAILABLE,f.get(0).direction);
    }
}
