package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class FieldIntegrityTest {
    private static final long T=1800000000000L;
    @Test public void evictedIdNeverBecomesFreshVolume(){
        OrderFlow flow=new OrderFlow();
        for(int i=0;i<16385;i++)assertTrue(flow.add(T+i/5,100,1,true,"id"+i,false,T+i/5));
        assertFalse(flow.add(T,100,1,true,"id0",false,T+3999));
        assertEquals(16385,flow.snapshot(T+4000).get(0).count);
        assertEquals(1,flow.ambiguousDrops());assertTrue(flow.tradesUncertain(T+4000));
        assertFalse(flow.tradesUncertain(T+31000));flow.reset(T+31001);
        assertTrue(flow.add(T+32000,100,1,true,"new",false,T+32000));
    }
    @Test public void leftEdgeOfRollingSecondsIsMarked(){
        ChartSeries series=new ChartSeries();
        for(long dt:new long[]{-1000,0,3000,1801500})series.trade(T+dt,dt==0?100:101,T+dt);
        for(int seconds:new int[]{5,15,30}){
            ChartSeries.Candle c=series.seconds(seconds,T+1801500).get(0);
            assertEquals(T,c.t);assertTrue(c.partial);
        }
    }
    @Test public void disputedBarMarksOnlyItsOwnAggregate(){
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        for(long t=T;t<T+600000;t+=60000)bars.put(t,new Market.Bar(t,100,101,99,100,1));
        List<ChartSeries.Candle> rows=ChartSeries.minutes(bars,null,300,T+600000,new TreeSet<>(Collections.singleton(T+300000)));
        assertFalse(rows.get(0).partial);assertFalse(rows.get(0).conflict);assertTrue(rows.get(1).conflict);assertTrue(rows.get(1).partial);
    }
    @Test public void archiveHysteresis(){
        long m=1048576;
        for(int f:new int[]{127,128,200,255})assertFalse(DeviceBudget.canArchive(f*m,false));
        assertTrue(DeviceBudget.canArchive(256*m,false));assertFalse(DeviceBudget.canArchive(300*m,true));assertTrue(DeviceBudget.canArchive(320*m,true));
    }
}
