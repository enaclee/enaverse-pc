package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class StreamCandleTest {
    private static final long T=1800000000000L;
    @Test public void provisionalMinuteUsesLatestMatchedTradeOnly(){
        ChartSeries series=new ChartSeries();
        series.trade(T+700,101,2,true,T+701);
        series.trade(T+300,99,3,false,T+706);
        List<ChartSeries.Candle> first=series.liveMinute(Collections.emptyList(),T+800,0);
        assertEquals(1,first.size());assertEquals(99,first.get(0).o,0);assertEquals(101,first.get(0).c,0);
        assertTrue(first.get(0).partial);
        Market.Bar k=new Market.Bar(T,97,102,96,98,20);
        List<ChartSeries.Candle> ws=ChartSeries.minutes(new TreeMap<>(),k,60,T+1500);
        assertSame(ws,series.liveMinute(ws,T+1500,T+1100));
        series.trade(T+1300,103,1,true,T+1400);
        ChartSeries.Candle update=series.liveMinute(ws,T+1500,T+1100).get(0);
        assertEquals(97,update.o,0);assertEquals(103,update.h,0);assertEquals(96,update.l,0);assertEquals(103,update.c,0);
        assertEquals(98,ws.get(0).c,0);
        assertSame(ws,series.liveMinute(ws,T+MIN,T+1100));
    }
    @Test public void interruptionsRetainCompletedSecondsAndNeverSynthesizeMissingOnes(){
        ChartSeries series=new ChartSeries();
        series.trade(T+900,100,2,true,T+900);series.trade(T+1020,98,1,false,T+1020);
        series.interrupt(T+1480);series.trade(T+5400,102,3,true,T+5400);
        List<ChartSeries.Candle> rows=series.seconds(1,T+6200);
        assertEquals(2,rows.size());assertEquals(T,rows.get(0).t);assertEquals(T+5000,rows.get(1).t);
    }
}
