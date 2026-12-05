package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class FlowSeriesTest{
    @Test public void gapAndPartialBreakCvdWithoutZeroFill(){
        long t=1800000000000L;OrderFlow flow=new OrderFlow();NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        for(int i:new int[]{0,1,3,4,5}){
            long at=t+i*MIN;assertTrue(flow.add(at,100,1,i!=1,"t"+i,false,at));
            if(i!=4)bars.put(at,new Market.Bar(at,100,100,100,100,1));
        }
        long now=t+8*MIN;ChartViewport.Time time=new ChartViewport.Time(Long.MAX_VALUE,t,t+7*MIN,MIN,8,0,400);
        List<FlowSeries.Point> rows=FlowSeries.capture(flow.snapshot(now,bars),null,time);
        assertEquals(5,rows.size());assertEquals(100,rows.get(0).cvd,0);assertEquals(0,rows.get(1).cvd,0);
        assertTrue(rows.get(2).segmentStart);assertEquals(100,rows.get(2).cvd,0);
        assertTrue(rows.get(3).partial);assertTrue(Double.isNaN(rows.get(3).cvd));assertEquals(100,rows.get(3).delta,0);
        assertTrue(rows.get(4).segmentStart);assertEquals(100,rows.get(4).cvd,0);
    }
}
