package com.enaclee.enaverse.core;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.ui.AnalyticsPanel;
import com.enaclee.enaverse.ui.MarketChart;
import com.enaclee.enaverse.ui.MarketPulse;
import com.enaclee.enaverse.ui.MicrostructureChart;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Isolated observations. Includes chart-to-panel publication when the candle view is offscreen. */
public class PanelPaletteDeviceTest {
    private static void layOut(View target,int width,int height){
        target.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        target.layout(0,0,width,height);
    }
    private static void check(View target,int width,int height,boolean dark){
        layOut(target,width,height);
        Bitmap bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try{
            target.draw(new Canvas(bmp));
            int[] row=new int[width];
            int hi=0,lo=255;
            for(int y=0;y<height;y+=2){
                bmp.getPixels(row,0,width,0,y,width,1);
                for(int rgb:row){
                    int red=Color.red(rgb),green=Color.green(rgb),blue=Color.blue(rgb);
                    hi=Math.max(hi,red);lo=Math.min(lo,red);
                    // The shell is neutral, but analytical execution colours are intentional.
                    if(dark&&red!=green&&green!=blue){
                        assertTrue("Unexpected blue-dominant pixel in "+target.getClass().getName(),blue<=Math.max(red,green)+2);
                    }
                }
            }
            assertTrue("Panel should paint more than its background",hi-lo>48);
        }finally{bmp.recycle();}
    }

    @Test public void secondaryPlotsKeepExecutionColorsAndIndependentWidths()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context c=inst.getTargetContext();
        String db="isolated-panels-"+UUID.randomUUID()+".db",evidence=db+".evidence",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),last=now-now%MIN-MIN;
        try(Engine engine=new Engine(c,db,evidence)){
            List<Market.Bar> rows=new ArrayList<>();
            for(int i=38;i>=0;i--)rows.add(new Market.Bar(last-i*MIN,100,101,99,100+i*.01,1));
            engine.backfill(id,rows,now,0);engine.requestRegime(id);
            long elapsed=android.os.SystemClock.elapsedRealtime();
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.book(id,true,1,1,now,0,now,elapsed,
                new double[][]{{99.9,1},{99.8,2}},new double[][]{{100.1,2},{100.2,3}}));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,last+1000,100,.4,true,"buy",false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,last+2000,100,.6,false,"sell",false,now));
            Engine.View view=engine.view(id,now,60);
            AtomicReference<Throwable> failure=new AtomicReference<>();
            inst.runOnMainSync(()->{
                try{
                    float d=c.getResources().getDisplayMetrics().density;
                    int width=Math.round(300*d),height=Math.round(220*d);
                    MarketChart chart=new MarketChart(c);layOut(chart,width,0);
                    MarketPulse pulse=new MarketPulse(c);pulse.deltaMode(true);pulse.standalone(true);
                    List<AnalyticsPanel> panels=new ArrayList<>();
                    for(AnalyticsPanel.Mode mode:AnalyticsPanel.Mode.values())if(mode!=AnalyticsPanel.Mode.NONE){
                        AnalyticsPanel panel=new AnalyticsPanel(c);panel.mode(mode);panel.standalone(true);panels.add(panel);
                    }
                    chart.onPanelFrame(frame->{pulse.update(frame);for(AnalyticsPanel panel:panels)panel.update(frame);});
                    chart.update(view,true);chart.refreshOffscreenPanels();
                    assertNotNull(pulse.displayedTime());assertEquals(id,pulse.displayedMarket());
                    check(pulse,width,height,true);
                    for(AnalyticsPanel panel:panels)check(panel,width,height,true);
                    for(MicrostructureChart.Mode mode:MicrostructureChart.Mode.values()){
                        MicrostructureChart plot=new MicrostructureChart(c,mode);
                        plot.update(view,true,null);check(plot,width,height,true);assertTrue(plot.displayedObservations()>0);
                        plot.update(view,false,null);check(plot,width,height,false);assertTrue(plot.displayedObservations()>0);
                        plot.update(null,true,null);assertEquals(0,plot.displayedObservations());
                    }
                }catch(Throwable error){failure.set(error);}
            });
            if(failure.get()!=null)throw new AssertionError(failure.get());
        }finally{
            for(String name:new String[]{db,evidence,db+".regime",db+".prospective",db+".attempts",db+".scenario-events",db+".actual-cohort"})c.deleteDatabase(name);
        }
    }
}
