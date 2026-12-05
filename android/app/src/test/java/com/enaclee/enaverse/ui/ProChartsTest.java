package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ProChartsTest{
    static final long T=1800000000000L;static final String ID="linear:BTCUSDT";
    @Test public void actualTickGroupsAndDiagonalImbalanceDoNotDoubleCount(){
        ChartTape tape=new ChartTape();tape.select(ID);OrderFlow flow=new OrderFlow();
        assertTrue(flow.add(T,100,1,false,"s",false,T));tape.trade(ID,T,100,1,false,"1",T);
        assertTrue(flow.add(T+1,101,4,true,"b",false,T+1));tape.trade(ID,T+1,101,4,true,"1",T+1);
        assertFalse(flow.add(T+1,101,4,true,"b",false,T+1));
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();bars.put(T,new Market.Bar(T,100,101,100,101,5));
        long now=T+3*MIN;ChartViewport.Time time=new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,3,0,400);
        ChartTape.Snapshot captured=tape.snapshot(ID,now);
        FootprintModel.Frame exact=FootprintModel.capturePro(flow.snapshot(now,bars),null,captured,time,1);
        assertEquals(1,exact.tickMinutes);assertEquals(2,exact.cells.size());assertEquals(100,exact.cells.get(0).center,0);assertEquals(101,exact.cells.get(1).center,0);
        assertEquals(100,exact.cells.get(0).sell,0);assertEquals(404,exact.cells.get(1).buy,0);
        assertTrue(exact.cells.get(1).buyImbalance);assertFalse(exact.cells.get(0).sellImbalance);
        FootprintModel.Frame grouped=FootprintModel.capturePro(flow.snapshot(now,bars),null,captured,time,2);
        assertEquals(1,grouped.cells.size());assertEquals(504,grouped.cells.get(0).buy+grouped.cells.get(0).sell,0);
        assertFalse(grouped.cells.get(0).buyImbalance);
        assertEquals(0,FootprintModel.capturePro(flow.snapshot(now),null,captured,time,1).cells.stream().filter(cell->cell.buyImbalance).count());
        tape.select("spot:BTCUSDT");assertTrue(tape.snapshot(ID,now).minutes.isEmpty());
    }
    @Test public void missingTickCaptureFallsBackAndBoundsAreExplicit(){
        ChartTape tape=new ChartTape();tape.select(ID);OrderFlow flow=new OrderFlow();
        assertTrue(flow.add(T,100,1,true,"a",false,T));tape.trade(ID,T,100,1,true,"1",T);
        assertTrue(flow.add(T+1,101,1,false,"b",false,T+1));
        ChartViewport.Time time=new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,3,0,400);
        FootprintModel.Frame f=FootprintModel.capturePro(flow.snapshot(T+2*MIN),null,tape.snapshot(ID,T+2*MIN),time,1);
        assertEquals(0,f.tickMinutes);assertEquals(2,f.cells.size());assertEquals(201,f.cells.stream().mapToDouble(x->x.buy+x.sell).sum(),1e-8);
        tape.reset();
        for(int i=1;i<=ChartTape.TICKS_PER_MINUTE+1;i++)tape.trade(ID,T,i,1,true,"1",T);
        ChartTape.Minute full=tape.snapshot(ID,T+1000).minutes.get(0);assertTrue(full.partial);assertEquals(ChartTape.TICKS_PER_MINUTE,full.ticks.size());
        assertTrue(tape.snapshot(ID,T+31*MIN).minutes.isEmpty());
        assertEquals(3,ChartViewport.bars(1),0);
        assertTrue(new ChartViewport.Price(100,400).floor()>0);
    }
    @Test public void sampledBookHasRealTimestampsAndNoGapFilling(){
        ChartTape tape=new ChartTape();tape.select(ID);Book b=new Book();
        for(int i=0;i<5;i++){
            long at=T+i*2000;
            assertNotNull(b.apply(true,i+1,i+1,at,0,at,0,new double[][]{{100,1+i}},new double[][]{{101,2}}));
            tape.book(ID,b.levels(at,0),at);
        }
        ChartTape.Snapshot s=tape.snapshot(ID,T+9000);
        assertEquals(5,s.depth.size());assertEquals(T+8000,s.depth.get(4).at);
        ChartViewport.Time time=new ChartViewport.Time(ChartViewport.LIVE,T,T,1000,20,0,400);
        // Use an end after the last sample, independent of candle availability.
        time=new ChartViewport.Time(ChartViewport.LIVE,T,T+10000,1000,20,0,400);
        HeatmapModel.Frame heat=HeatmapModel.capture(null,s,time);
        assertEquals(5,heat.observed);assertEquals(5,heat.live);assertEquals(5,heat.samples.size());assertEquals(5,heat.maxQuantity,0);
        tape.resetDepth();assertTrue(tape.snapshot(ID,T+10000).depth.isEmpty());
    }
}
