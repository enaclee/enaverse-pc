package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.ui.ChartStudies;
public class ChartStudiesTest {
    @Test public void studiesAreCausalAndResetAtGap(){
        long t=1800000000000L,w=Market.MIN;List<ChartSeries.Candle> a=new ArrayList<>();
        for(int i=0;i<20;i++)a.add(new ChartSeries.Candle(t+i*w,100+i,100+i,100+i,100+i,false));
        List<ChartStudies.Point> p=ChartStudies.calculate(a,w,t+20*w);
        ChartStudies.Point last=p.get(19);
        assertEquals(109.5,last.mean,1e-10);assertEquals(109.5,last.ema,1e-10);
        assertEquals(109.5+2*Math.sqrt(33.25),last.upper,1e-10);
        assertEquals(118,last.rangeHigh,0);assertEquals(109,last.rangeLow,0);
        a.add(new ChartSeries.Candle(t+20*w,200,200,200,200,true));
        p=ChartStudies.calculate(a,w,t+20*w+1000);
        assertEquals(119,p.get(20).rangeHigh,0);assertEquals(109.5,p.get(19).mean,0);
        a.add(new ChartSeries.Candle(t+22*w,100,100,100,100,false));
        p=ChartStudies.calculate(a,w,t+23*w);
        assertTrue(Double.isNaN(p.get(p.size()-1).mean));
    }
    @Test public void approximateVwapUsesVolumeAndClosedMinutes(){
        long t=1800000000000L;List<Market.Bar> a=new ArrayList<>();
        for(int i=0;i<20;i++){double price=i==19?200:100;a.add(new Market.Bar(t+i*Market.MIN,price,price,price,price,i==19?19:1));}
        assertTrue(ChartStudies.vwap(a,t+19*Market.MIN).isEmpty());
        assertEquals(150,ChartStudies.vwap(a,t+20*Market.MIN).get(0).value,1e-10);
    }
}
