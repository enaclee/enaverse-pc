package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.data.ChartEvidence;
import com.enaclee.enaverse.data.MarketObservationArchive;
import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

public class CandleFlowTest {
    private static final long T=1800000000000L;
    private static Market.Bar bar(long t){return new Market.Bar(t,100,101,99,100,1);}

    @Test public void actualSidesFollowSecondCandleAcrossPanZoomAndGaps(){
        ChartSeries series=new ChartSeries();
        series.trade(T,100,2,true,T);
        series.trade(T+4999,101,3,false,T+4999);
        series.trade(T+5000,102,4,false,T+5000);
        series.trade(T+15000,103,1,true,T+15000);
        for(int sec:new int[]{1,5,15,30}){
            List<ChartSeries.Candle> rows=series.seconds(sec,T+15500);
            CandleFlow.Frame f=CandleFlow.capture(rows,sec*1000L,Collections.emptyList(),null);
            assertEquals(rows.size(),f.columns.length);assertEquals(0,f.missing);
            double buy=0,sell=0;
            for(int i=0;i<rows.size();i++){
                long open=rows.get(i).t;
                CandleFlow.Column p=f.columns[i];buy+=p.buy;sell+=p.sell;
                assertEquals(open,p.time);
                for(double scale:new double[]{4,12.25,56}){
                    ChartViewport.Time tv=new ChartViewport.Time(T+13250,T,T+15000,sec*1000L,scale,8,309);
                    assertEquals(tv.x(open+tv.width/2),p.center(tv),0);
                    assertEquals(open,tv.bucket(p.center(tv)));
                }
            }
            assertEquals(303,buy,0);assertEquals(711,sell,0);
            assertTrue(f.columns[f.columns.length-1].partial);
            if(sec==5){
                assertEquals(3,f.columns.length);assertEquals(200,f.columns[0].buy,0);
                assertEquals(303,f.columns[0].sell,0);assertEquals(408,f.columns[1].sell,0);
                assertEquals(T+15000,f.columns[2].time);
            }
        }
        series.reset();series.trade(T,100,T);
        assertEquals(1,CandleFlow.capture(series.seconds(1,T+2000),1000,Collections.emptyList(),null).missing);
    }

    @Test public void minuteBarsKeepHolesAndRejectDuplicateAndBlockVolume(){
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        OrderFlow tape=new OrderFlow();long now=T+7*MIN;
        for(int i=0;i<6;i++){
            long t=T+i*MIN;bars.put(t,bar(t));
            if(i==4)continue;
            assertTrue(tape.add(t,100,1,i%2==0,"a"+i,false,t));
            assertFalse(tape.add(t,100,1,i%2==0,"a"+i,false,t));
        }
        assertTrue(tape.add(T+5*MIN+5,100,18,false,"b",true,T+5*MIN+5));
        List<OrderFlow.Candle> snapshot=tape.snapshot(now,bars);
        CandleFlow.Frame m1=CandleFlow.capture(ChartSeries.minutes(bars,null,60,now),MIN,snapshot,null);
        assertEquals(1,m1.missing);assertNull(m1.columns[4]);assertEquals(100,m1.maximum,0);
        assertFalse(m1.columns[0].partial);assertTrue(m1.columns[5].partial);
        CandleFlow.Frame m3=CandleFlow.capture(ChartSeries.minutes(bars,null,180,now),3*MIN,snapshot,null);
        assertEquals(2,m3.columns.length);
        assertEquals(200,m3.columns[0].buy,0);assertEquals(100,m3.columns[0].sell,0);
        assertEquals(200,m3.columns[1].sell,0);assertEquals(0,m3.columns[1].buy,0);
        assertFalse(m3.columns[0].partial);assertTrue(m3.columns[1].partial);
        assertEquals(300,m3.maximum,0);
        assertEquals(6,CandleFlow.capture(ChartSeries.minutes(bars,null,60,now),MIN,Collections.emptyList(),null).missing);
    }

    @Test public void completeArchiveAndPartialLiveAreNeverDoubled()throws Exception{
        String id="spot:BTCUSDT";long now=T+4*MIN;
        JSONObject payload=new JSONObject().put("schema","footprint-log-bin-v1").put("minute_open_ms",T)
                .put("minute_close_ms",T+MIN).put("observed_at_ms",now)
                .put("bin_method","log_price_step_0.0005_center; executed trades aggregated, not exact tick prices")
                .put("buy_quote_notional",10).put("sell_quote_notional",90)
                .put("aggregate_partial",false).put("footprint_partial",false).put("coverage","RECONCILED")
                .put("bins",new JSONArray().put(new JSONArray().put(100).put(10).put(90)));
        JSONObject row=new JSONObject().put("market",id).put("kind",MarketObservationArchive.FOOTPRINT)
                .put("observed_at_ms",now).put("archive_attempt_at_ms",now).put("bucket_ms",T).put("payload",payload);
        ChartEvidence archive=ChartEvidence.parse(id,now,Collections.singletonList(row),Collections.emptyList());
        assertEquals("OK",archive.status);
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();bars.put(T,bar(T));
        List<ChartSeries.Candle> candles=ChartSeries.minutes(bars,null,60,now);
        OrderFlow tape=new OrderFlow();
        assertTrue(tape.add(T,100,.5,true,"a",false,T));
        CandleFlow.Column first=CandleFlow.capture(candles,MIN,tape.snapshot(now,bars),archive).columns[0];
        assertFalse(first.partial);assertEquals(10,first.buy,0);assertEquals(90,first.sell,0);
        assertTrue(tape.add(T+1,100,.5,false,"b",false,T+1));
        CandleFlow.Column next=CandleFlow.capture(candles,MIN,tape.snapshot(now,bars),archive).columns[0];
        assertFalse(next.partial);assertEquals(50,next.buy,0);assertEquals(50,next.sell,0);
    }

    @Test public void executionSizeRelativeToPriorThreshold(){
        assertEquals(0,CandleFlow.tier(100,100));assertEquals(0,CandleFlow.tier(100,Double.NaN));
        assertEquals(1,CandleFlow.tier(100.01,100));assertEquals(2,CandleFlow.tier(200,100));
        assertEquals(5,CandleFlow.tier(500,100));assertEquals(0,CandleFlow.tier(Double.POSITIVE_INFINITY,100));
    }

    @Test public void levelsUseOnlyConfirmedContinuousClosedMinutes(){
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        for(int i=0;i<40;i++){
            long t=T+i*MIN;bars.put(t,new Market.Bar(t,100,i==19?104:101,i==10?97:99,100,1));
        }
        long now=T+40*MIN+12000;
        Market.Bar forming=new Market.Bar(T+40*MIN,100,150,30,70,100);
        ArrayList<Market.Bar> closed=new ArrayList<>(bars.values());
        ArrayList<Market.Bar> rows=new ArrayList<>(closed);
        rows.add(forming);
        ChartLevels levels=ChartLevels.fromClosed(rows,Collections.emptySet(),now,100);
        assertNotNull(levels);assertEquals(97,levels.support,0);assertEquals(104,levels.resistance,0);
        assertEquals(T+13*MIN,levels.supportFrom);assertEquals(T+22*MIN,levels.resistanceFrom);
        assertFalse(levels.floor30);assertFalse(levels.ceiling30);
        assertNull(ChartLevels.fromClosed(closed,Collections.emptySet(),now+MIN,100));
        assertTrue(Double.isNaN(ChartLevels.fromClosed(closed,Collections.emptySet(),now,106).resistance));
        Set<Long> conflict=Collections.singleton(T+28*MIN);
        assertNull(ChartLevels.fromClosed(closed,conflict,now,100));
        assertEquals(21,ChartStudies.vwap(closed,now).size());
        assertEquals(9,ChartStudies.vwap(closed,now,conflict).size());
        bars.remove(T+35*MIN);
        assertNull(ChartLevels.fromClosed(new ArrayList<>(bars.values()),Collections.emptySet(),now,100));
    }

    @Test public void chartsCycleAndOldPreferencesRestoreValidSurfaces(){
        assertEquals(Workspace.MARKET,Workspace.restore("SETTINGS"));
        assertEquals(Workspace.CHARTS,Workspace.restore("CHARTS"));
        assertEquals(ChartKind.PRICE,ChartKind.restore("old"));
        EnumSet<ChartKind> all=EnumSet.noneOf(ChartKind.class);
        ChartKind kind=ChartKind.PRICE;
        do{
            assertTrue(all.add(kind));
            assertEquals(kind,kind.next(1).next(-1));
            kind=kind.next(1);
        }while(kind!=ChartKind.PRICE);
        assertEquals(EnumSet.allOf(ChartKind.class),all);
    }
}
