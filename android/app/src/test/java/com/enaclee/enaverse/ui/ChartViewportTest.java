package com.enaclee.enaverse.ui;
import org.junit.Test;
import static org.junit.Assert.*;
public class ChartViewportTest{
    static final long T=1800000000000L,W=60000;
    @Test public void stableTimeSpanDespiteSparseHistory(){
        ChartViewport.Time a=new ChartViewport.Time(ChartViewport.LIVE,T,T+2*W,W,55,8,308);
        assertEquals(55*W,a.span);assertEquals(T+3*W,a.end);
        assertEquals(T+W,a.bucket(a.x(T+W+W/2)));assertEquals(T+W,a.time(a.x(T+W)),2);
    }
    @Test public void zoomKeepsFocusAndPanCanReturnLive(){
        long newest=T+500*W;ChartViewport.Time a=new ChartViewport.Time(T+200*W,T,newest,W,60,8,308);
        float focus=158;long target=a.time(focus),anchor=a.zoomAnchor(30,focus,T,newest);
        ChartViewport.Time b=new ChartViewport.Time(anchor,T,newest,W,30,8,308);
        assertEquals(target,b.time(focus),2);assertEquals(ChartViewport.LIVE,b.panAnchor(-100000,T,newest));
        assertEquals(T,b.panAnchor(100000,T,newest));
    }
    @Test public void priceZoomAndPanDoNotDependOnTimeOrAnalog(){
        ChartViewport.Price p=ChartViewport.Price.auto(99,101,1);
        ChartViewport.Price z=p.zoom(.5,70,10,110);
        assertEquals(p.value(70,10,110),z.value(70,10,110),1e-8);
        assertEquals(p.extent/2,z.extent,1e-8);
        assertEquals(z.center+z.extent*.2,z.pan(20,10,110).center,1e-8);
        assertEquals(100,p.center,0);
    }
    @Test public void emptyPaneNeverReservesSpace(){
        assertEquals(0,ChartViewport.scenarioWidth(600,1,false),0);
        assertEquals(0,ChartViewport.scenarioWidth(240,1,true),0);
        assertTrue(ChartViewport.scenarioWidth(290,1,true)>0);
        assertTrue(ChartViewport.scenarioWidth(400,1,true)>=100);
        assertTrue(ChartViewport.scenarioWidth(1000,1,true)<=190);
    }
}
