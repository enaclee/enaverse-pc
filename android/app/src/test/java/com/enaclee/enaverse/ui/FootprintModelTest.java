package com.enaclee.enaverse.ui;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.core.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class FootprintModelTest {
    private static final long T=1800000000000L;
    @Test public void actualTradesAggregateOnceWithCorrectSidesAndMissingMinutes(){
        OrderFlow flow=new OrderFlow();
        assertTrue(flow.add(T+1000,100,2,true,"a",false,T+1000));
        assertTrue(flow.add(T+2000,100,1,false,"b",false,T+2000));
        assertFalse(flow.add(T+2000,100,1,false,"b",false,T+2000));
        assertTrue(flow.add(T+3000,101,3,true,"block",true,T+3000));
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();bars.put(T,new Market.Bar(T,100,101,100,101,6));
        List<OrderFlow.Candle> rows=flow.snapshot(T+3*MIN,bars);
        ChartViewport.Time tv=new ChartViewport.Time(ChartViewport.LIVE,T,T+2*MIN,MIN,8,0,400);
        FootprintModel.Frame f=FootprintModel.capture(rows,tv);
        assertEquals(FootprintModel.State.AVAILABLE,f.state);assertEquals(1,f.observedMinutes);
        assertEquals(1,f.cells.size());FootprintModel.Cell cell=f.cells.get(0);
        assertEquals(T,cell.minute);assertEquals(200,cell.buy,0);assertEquals(100,cell.sell,0);assertTrue(cell.low<=100&&cell.high>100);
        assertEquals(200,f.maxSide,0);assertEquals(1,f.partialMinutes);
    }
    @Test public void unsupportedResolutionOrMissingDataNotInvented(){
        assertEquals(FootprintModel.State.REQUIRES_M1,FootprintModel.capture(Collections.emptyList(),new ChartViewport.Time(ChartViewport.LIVE,T,T,1000,8,0,400)).state);
        assertEquals(FootprintModel.State.ZOOM_IN,FootprintModel.capture(Collections.emptyList(),new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,55,0,400)).state);
        assertEquals(FootprintModel.State.NO_OBSERVATIONS,FootprintModel.capture(Collections.emptyList(),new ChartViewport.Time(ChartViewport.LIVE,T,T,MIN,8,0,400)).state);
    }
}
