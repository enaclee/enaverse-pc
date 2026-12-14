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
        assertEquals("Ф",p.group.code());assertEquals(100,p.group.price(),0);
        List<OrderFlow.Marker> entries=small.members(flow.snapshot(T+MIN),p);
        assertEquals(3,entries.size());assertEquals(900,entries.stream().mapToDouble(m->m.notional).sum(),0);
        assertTrue(detail(entries,p.group,false).contains("900.00 USDT"));
        assertTrue(ExecutionMap.summary(flow.snapshot(T+MIN),T,MIN,T+MIN,1,false).contains("Ф 4   Ю 1"));
        Frame large=frame(flow,T,3,900,1,T+MIN);
        assertEquals(4,large.groups);assertEquals(small.sum,large.sum,0);
        assertEquals(5,large.trades);
        Frame filter=frame(flow,T,10,240,5,T+MIN);
        assertEquals(1,filter.trades);assertEquals(500,filter.sum,0);assertEquals("Ю",filter.points.get(0).group.code());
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
                assertTrue(p.x+p.radius<=570.001&&p.x-p.radius>=570.-570./n-.001);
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
    @Test public void groupedPriceIsVolumeWeightedAndTapReadsTheDrawnSnapshot(){
        OrderFlow flow=warmed();add(flow,2500,100.001,2,true);add(flow,2400,100,3,true);
        List<OrderFlow.Candle> snap=flow.snapshot(T+MIN);
        Frame f=frame(flow,T,10,240,1,T+MIN);
        Point point=f.points.get(0);
        assertEquals(2,point.group.count());assertEquals(100.0004,point.group.price(),1e-8);
        assertEquals(T+2450,point.group.time());
        add(flow,3100,100,2,true);
        List<OrderFlow.Marker> list=f.members(snap,point);
        assertEquals(2,list.size());assertEquals(T+2400,list.get(0).time);assertEquals(T+2500,list.get(1).time);
        assertEquals(3,frame(flow,T,10,240,1,T+MIN).trades);
        assertTrue(detail(list,point.group,true).contains("неполным"));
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
