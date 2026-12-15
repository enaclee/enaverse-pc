package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.Market;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PanelPaletteTest {
    private static int androidFreeGreen(int c){return ((c>>>8)&255)-((c>>>16)&255);}
    @Test public void neutralNightRetainsTwoDistinctSidesAndSelectedText(){
        int[] tokens={DesignSystem.background(true),DesignSystem.surface(true),DesignSystem.border(true),
            DesignSystem.grid(true),DesignSystem.accent(true),DesignSystem.amber(true),DesignSystem.ink(true),DesignSystem.muted(true),
            DesignSystem.selectedFill(true),DesignSystem.selectedInk(true)};
        for(int color:tokens){
            assertEquals(255,color>>>24);
            assertEquals(color&255,(color>>>8)&255);
            assertEquals(color&255,(color>>>16)&255);
            assertEquals(color,DesignSystem.neutral(color,true));
        }
        assertEquals(0xff000000,DesignSystem.background(true));
        assertTrue((DesignSystem.selectedFill(true)&255)-(DesignSystem.selectedInk(true)&255)>180);
        assertEquals(DesignSystem.execution(true,true),DesignSystem.buy(true));
        assertEquals(DesignSystem.execution(true,false),DesignSystem.sell(true));
        assertTrue(androidFreeGreen(DesignSystem.buy(true))>0);
        assertTrue(androidFreeGreen(DesignSystem.sell(true))<0);
        int overlay=0x663c87de,neutral=DesignSystem.neutral(overlay,true);
        assertEquals(overlay>>>24,neutral>>>24);
        assertEquals(neutral,DesignSystem.neutral(neutral,true));
        assertEquals(overlay,DesignSystem.neutral(overlay,false));
        int b=DesignSystem.buy(false),s=DesignSystem.sell(false);
        assertTrue(((b>>>8)&255)>((b>>>16)&255));
        assertTrue(((s>>>16)&255)>((s>>>8)&255));
    }

    @Test public void detachedPanelUsesTheFullWidthWithoutMovingAnyCandleInTime(){
        long to=1800000000000L;
        for(long width:new long[]{1000,5000,60000,300000,14400000}){
            for(double count:new double[]{3,12.3409,55,299.999,300}){
                ChartViewport.Time chart=new ChartViewport.Time(to-1243,to-600000,to,width,count,8,189);
                for(float inset:new float[]{8,56}){
                    ChartViewport.Time panel=DesignSystem.panelTime(chart,360,1,inset);
                    assertEquals(chart.start,panel.start);
                    assertEquals(chart.end,panel.end);
                    assertEquals(chart.width,panel.width);
                    assertEquals(360-inset,panel.right,0);
                    assertTrue(panel.right>chart.right);
                    long ts=chart.end-chart.width;
                    assertEquals(ts,panel.time(panel.x(ts)),Math.max(1,panel.span/5000000L));
                }
            }
        }
        assertNull(DesignSystem.panelTime(null,320,1,8));
    }

    @Test public void disputedMinuteBreaksMomentumEvenInsideACompleteThreeMinuteCandle(){
        long start=1800000000000L;
        start-=start%(3*Market.MIN);
        for(int seconds:new int[]{60,180}){
            int minutes=seconds/60;
            long width=seconds*1000L,now=start+43*width;
            NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
            for(int i=0;i<43*minutes;i++){
                long at=start+i*Market.MIN;
                bars.put(at,new Market.Bar(at,100,102,99,100+i*.01,1));
            }
            NavigableSet<Long> disputed=new TreeSet<>();
            disputed.add(start+21*width+(minutes-1)*Market.MIN);
            List<ChartSeries.Candle> candles=ChartSeries.minutes(bars,null,seconds,now,disputed);
            assertTrue(candles.get(21).conflict);
            List<MomentumSeries.Point> rows=MomentumSeries.capture(candles,width,now,start,now);
            assertEquals(2,rows.size());
            assertEquals(start+21*width,rows.get(0).at);
            assertEquals(now,rows.get(1).at);
            assertEquals(1,MomentumSeries.capture(candles,width,now-1,start,now).size());
        }
    }
}
