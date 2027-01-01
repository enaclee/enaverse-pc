package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
import static com.enaclee.enaverse.ui.ExecutionMap.*;

public class ExecutionMapTest {
    private static final long T=1800000000000L;
    private static OrderFlow warmed(){
        OrderFlow flow=new OrderFlow();
        for(int i=0;i<128;i++)assertTrue(flow.add(T-MIN+i,100,1,true,"warm"+i,false,T));
        return flow;
    }
    private static void add(OrderFlow flow,long at,double price,double quantity,boolean buy){
        assertTrue(flow.add(T+at,price,quantity,buy,"m"+at,false,T+at));
    }
    private static List<ChartSeries.Candle> bars(){
        NavigableMap<Long,Market.Bar> map=new TreeMap<>();
        for(long t=T;t<=T+MIN;t+=MIN)map.put(t,new Market.Bar(t,99,102,98,101,20));
        return ChartSeries.minutes(map,null,60,T+3*MIN);
    }
    private static Frame frame(OrderFlow flow,long last,int count,int width,int filter,long cutoff){
        ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,last,MIN,count,0,width);
        return layout(flow.snapshot(cutoff),bars(),tv,new ChartViewport.Price(100,4),0,300,1,cutoff,filter,-1);
    }
    @Test public void aggregatedAmountNeverChangesIndividualClassOrNetsSides(){
        OrderFlow flow=warmed();
        add(flow,1000,100,2,true);add(flow,1100,100,3,true);add(flow,1200,100,2,false);
        add(flow,1300,100,5,true);add(flow,40000,100,4,true);
        Frame small=frame(flow,T,10,240,1,T+MIN);
        assertEquals(5,small.trades);assertEquals(3,small.groups);assertEquals(1600,small.sum,0);
        Point p=small.points.get(0);
        assertTrue(p.group.buy);assertEquals(3,p.group.count());assertEquals(900,p.group.sum(),0);
        assertEquals("К",p.group.code());assertEquals(100,p.group.price(),0);
        assertEquals(T+40000,p.group.time());assertFalse(small.detailed);
        List<OrderFlow.Marker> entries=small.members(flow.snapshot(T+MIN),p);
        assertEquals(3,entries.size());assertEquals(900,entries.stream().mapToDouble(m->m.notional).sum(),0);
        assertTrue(detail(entries,p.group,false).contains("900.00 USDT"));
        assertTrue(ExecutionMap.summary(flow.snapshot(T+MIN),T,MIN,T+MIN,1,false).contains("К 4   К+ 1"));
        assertTrue(KEY.contains("физическое или юридическое лицо"));
        Frame large=frame(flow,T,3,900,1,T+MIN);
        assertTrue(large.detailed);assertEquals(5,large.groups);assertEquals(small.sum,large.sum,0);
        assertEquals(5,large.trades);
        Frame filter=frame(flow,T,10,240,5,T+MIN);
        assertEquals(1,filter.trades);assertEquals(500,filter.sum,0);assertEquals("К+",filter.points.get(0).group.code());
    }
    @Test public void twoSidesAtSamePriceKeepExactYAndBothRemainSelectable(){
        OrderFlow flow=warmed();
        add(flow,3128,100,25,true);add(flow,3129,100,2,false);
        for(int n:new int[]{8,55,70}){
            Frame f=frame(flow,T,n,570,1,T+MIN);
            assertEquals(2,f.points.size());
            Point a=f.points.get(0),b=f.points.get(1);
            assertEquals(150,a.y,.001);assertEquals(a.y,b.y,.001);
            assertTrue(Math.abs(a.x-b.x)>=a.radius+b.radius);assertNotEquals(a.group.buy,b.group.buy);
            for(Point p:f.points){
                assertSame(p,f.nearest(p.x,p.y,5));assertEquals(1,f.members(flow.snapshot(T+MIN),p).size());
                assertTrue(p.x<=570.001&&p.x>=570.-570./n-.001);
                assertTrue(p.anchorX<=570.001&&p.anchorX>=570.-570./n-.001);
            }
            assertNull(f.nearest(0,0,5));
        }
    }
    @Test public void filteredCutoffAndExactBucketsNeverBorrowMissingOrFutureTrades(){
        OrderFlow flow=warmed();
        add(flow,100,100,1,true);add(flow,200,100,1.1,true);add(flow,999,100,2,true);
        assertFalse(flow.add(T+999,100,2,true,"m999",false,T+999));
        assertTrue(flow.add(T+1500,100,40,true,"block",true,T+1500));
        add(flow,MIN,100,2,true);
        assertEquals(0,frame(flow,T,4,480,1,T+199).trades);
        assertEquals(2,frame(flow,T,4,480,1,T+MIN).trades);
        assertEquals(1,frame(flow,T,4,480,2,T+MIN).trades);
        Frame together=frame(flow,T+MIN,10,250,1,T+MIN);
        assertEquals(3,together.trades);assertEquals(2,together.groups);
        ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,T+MIN,MIN,10,0,250);
        Frame missing=layout(flow.snapshot(T+MIN),Collections.emptyList(),tv,new ChartViewport.Price(100,4),0,300,1,T+MIN,1,-1);
        assertEquals(0,missing.trades);assertTrue(missing.points.isEmpty());
        flow.reset(T+MIN);assertEquals(0,frame(flow,T+MIN,10,250,1,T+MIN).trades);
    }
    @Test public void nearbyPricesNeverCreateAnUntradedPriceAndTapReadsTheDrawnSnapshot(){
        OrderFlow flow=warmed();add(flow,2500,100.001,2,true);add(flow,2400,100,3,true);
        List<OrderFlow.Candle> snap=flow.snapshot(T+MIN);
        Frame f=frame(flow,T,10,240,1,T+MIN);
        assertEquals(2,f.groups);assertEquals(2,f.points.size());
        Point point=f.points.get(0),other=f.points.get(1);
        assertEquals(1,point.group.count());assertEquals(100,point.group.price(),0);
        assertEquals(T+2400,point.group.time());assertEquals(100.001,other.group.price(),0);
        assertEquals(T+2500,other.group.time());assertTrue(other.y<point.y);
        add(flow,3100,100,2,true);
        List<OrderFlow.Marker> list=f.members(snap,point);
        assertEquals(1,list.size());assertEquals(T+2400,list.get(0).time);
        assertEquals(3,frame(flow,T,10,240,1,T+MIN).trades);
        assertTrue(detail(list,point.group,true).contains("неполным"));
    }
    @Test public void zoomSplitsMillisecondsAndNeverMovesTheTradeAnchorToTheCandleEdge(){
        OrderFlow flow=warmed();
        add(flow,0,100,2,true);add(flow,1,100,3,true);
        add(flow,30000,100,2,true);add(flow,59999,100,4,true);
        List<OrderFlow.Candle> snap=flow.snapshot(T+MIN);
        assertEquals(1,frame(flow,T,40,700,1,T+MIN).groups);
        for(float density:new float[]{1,2.5f}){
            ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,3,10*density,880*density);
            ChartViewport.Price pv=new ChartViewport.Price(100,1);
            Frame f=layout(snap,bars(),tv,pv,10,410,density,T+MIN,1,-1);
            assertTrue(f.detailed);assertEquals(4,f.points.size());assertEquals(4,f.groups);
            for(Point p:f.points){
                assertEquals(1,p.group.count());
                OrderFlow.Marker m=f.members(snap,p).get(0);
                assertEquals(tv.x(m.time),p.anchorX,0);assertEquals(pv.y(m.price,10,410),p.y,0);
                if(m.time>=T+30000)assertEquals(p.anchorX,p.x,0);
                assertSame(p,f.nearest(p.x,p.y,5));
            }
        }
    }
    @Test public void currentRegularTradeWinsOverOlderLargerMarksAtTheDisplayLimit(){
        OrderFlow flow=warmed();
        for(int i=1;i<=12;i++)add(flow,i,100+i*.1,5,true);
        add(flow,1700,100,1.1,false);
        Frame first=frame(flow,T,3,40,1,T+1699);
        assertEquals(12,first.trades);assertTrue(first.points.size()<=5);
        Frame next=frame(flow,T,3,40,1,T+1700);
        assertEquals(13,next.trades);assertEquals(T+1700,next.points.get(0).group.time());
        assertFalse(next.points.get(0).group.buy);assertEquals(12,frame(flow,T,3,40,2,T+1700).trades);
    }
    @Test public void warmupAndThresholdRefreshUseOnlyPriorRegularTrades(){
        OrderFlow flow=new OrderFlow();
        for(int i=1;i<=127;i++)add(flow,i,100,1,true);
        assertTrue(flow.add(T+128,100,1000,true,"block",true,T+128));
        assertFalse(Double.isFinite(flow.threshold()));
        add(flow,129,100,1,true);
        assertEquals(100,flow.threshold(),0);
        add(flow,130,100,1,true);   // exactly P99
        add(flow,131,100,1.5,true);
        add(flow,132,100,2,true);
        add(flow,133,100,5,false);
        assertEquals(3,frame(flow,T,3,720,1,T+133).trades);
        assertEquals(2,frame(flow,T,3,720,2,T+133).trades);
        assertEquals(1,frame(flow,T,3,720,5,T+133).trades);
        for(int i=134;i<=161;i++)add(flow,i,100,6,true);
        assertEquals(600,flow.threshold(),0);
        add(flow,162,100,5,false);
        Frame frame=frame(flow,T,3,720,5,T+162);
        // The 32nd regular trade used the old P99. Earlier K+ marks stay K+.
        assertEquals(29,frame.trades);assertEquals(500+28*600,frame.sum,0);
    }
    @Test public void manualPriceScaleClipsOnlyTheOffscreenTradesAndDoesNotClampPrices(){
        OrderFlow flow=warmed();
        add(flow,15000,99,2,true);add(flow,30000,100,2,false);add(flow,45000,101,2,true);
        ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,3,0,900);
        Frame frame=layout(flow.snapshot(T+MIN),bars(),tv,new ChartViewport.Price(100.5,1),10,310,1,T+MIN,1,-1);
        assertEquals(3,frame.trades);assertEquals(2,frame.points.size());
        for(Point p:frame.points){
            assertTrue(p.group.price()==100||p.group.price()==101);
            assertEquals(p.group.price()==101?10:310,p.y,0);
        }
    }
    @Test public void identicalMillisecondsKeepSidesAndClassesSeparateOnSubminuteCandles(){
        OrderFlow flow=warmed();ChartSeries series=new ChartSeries();
        long at=T+4200;
        for(int i=0;i<4;i++){
            boolean buy=i!=3;double qty=i==2?5:2;
            assertTrue(flow.add(at,100,qty,buy,"simultaneous-"+i,false,at));
            series.trade(at,100,qty,buy,at);
        }
        ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,T+4000,1000,3,0,900);
        List<OrderFlow.Candle> snap=flow.snapshot(at);
        Frame f=layout(snap,series.seconds(1,at),tv,new ChartViewport.Price(100,2),0,100,1,at,1,-1);
        assertEquals(4,f.trades);assertEquals(3,f.groups);assertEquals(3,f.points.size());
        for(Point p:f.points){
            assertEquals(at,p.group.time());assertEquals(T+4000,p.group.bar);
            assertEquals(tv.x(at),p.anchorX,0);assertEquals(50,p.y,0);
            assertEquals(p.group.buy&&!p.group.large?2:1,f.members(snap,p).size());
        }
    }
    @Test public void boundedRetentionProtectsRareSideAndDoesNotReduceTotalTurnover(){
        OrderFlow flow=warmed();add(flow,500,100,1.2,false);
        double total=0;
        for(int i=0;i<200;i++){add(flow,1000+i,100,i+2,true);total+=(i+2)*100.;}
        OrderFlow.Candle c=flow.snapshot(T+MIN).get(1);
        assertEquals(128,c.markers.size());assertEquals(73,c.markerDrops);
        assertEquals(1,c.markers.stream().filter(m->!m.buy).count());
        assertEquals(201,c.count);assertEquals(total,c.buy,.001);assertEquals(120,c.sell,0);
        Frame f=frame(flow,T,10,240,1,T+MIN);
        assertEquals(73,f.dropped);assertEquals(128,f.trades);
        assertTrue(f.sum<total+120);
        assertEquals(f.sum,c.markers.stream().mapToDouble(m->m.notional).sum(),.001);
    }
}
