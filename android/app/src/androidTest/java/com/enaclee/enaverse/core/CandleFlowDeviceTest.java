package com.enaclee.enaverse.core;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.ui.ChartViewport;
import com.enaclee.enaverse.ui.MarketChart;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Isolated fixture. Real chart renderer and ingestion path, no network or user database. */
public class CandleFlowDeviceTest {
    @Test public void lowerVolumeTracksCandleAndProfileDoesNotMoveXAxis()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context c=inst.getTargetContext();
        String db="isolated-volume-"+UUID.randomUUID()+".db",evidence=db+".evidence",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),last=now-now%MIN-MIN;
        try(Engine engine=new Engine(c,db,evidence)){
            List<Market.Bar> rows=new ArrayList<>();
            for(int i=30;i>=0;i--)rows.add(new Market.Bar(last-i*MIN,100,101,99,100,1));
            engine.backfill(id,rows,now,0);
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,last+1000,100,.4,true,"buy",false,now));
            assertEquals(FeedTelemetry.Outcome.IGNORED,engine.trades(id,last+1000,100,.4,true,"buy",false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,last+2000,100,.6,false,"sell",false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,last+3000,100,9,true,"block",true,now));
            Engine.View seconds=engine.view(id,now,5),minute=engine.view(id,now,60);
            assertEquals(1,seconds.chartCandles.size());
            assertEquals(40,seconds.chartCandles.get(0).buyNotional,1e-8);
            assertEquals(60,seconds.chartCandles.get(0).sellNotional,1e-8);
            inst.runOnMainSync(()->{
                float d=c.getResources().getDisplayMetrics().density;
                int width=Math.round(360*d),height=Math.round(396*d);
                MarketChart chart=new MarketChart(c);
                chart.layers(false,false,false,false);chart.restoreViewport(ChartViewport.LIVE,8,-1);
                chart.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
                chart.layout(0,0,width,height);
                Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                try{
                    Canvas canvas=new Canvas(image);
                    chart.update(minute,false);chart.draw(canvas);
                    ChartViewport.Time time=chart.timeViewport();assertNotNull(time);
                    float center=time.x(last+MIN/2);
                    // Both stacked sides must appear in this UTC column only.
                    assertEquals(3,sides(image,Math.round(center),d));
                    assertEquals(0,sides(image,Math.round(time.x(last-MIN/2)),d));
                    chart.layers(false,true,false,false);chart.update(minute,true);chart.draw(canvas);
                    assertEquals(center,chart.timeViewport().x(last+MIN/2),0);
                    assertEquals(1,chart.renderMetrics().getInt("volume_columns"));
                    assertEquals(7,chart.renderMetrics().getInt("volume_missing"));
                    // Execution colours remain meaningful in both themes.
                    int top=(int)Math.ceil(chart.renderMetrics().getDouble("volume_top_px"));
                    int bottom=(int)Math.floor(chart.renderMetrics().getDouble("volume_bottom_px"));
                    assertTrue(bottom>top);
                    assertEquals(3,sides(image,Math.round(center),top,bottom,d));
                    assertEquals(0,sides(image,Math.round(time.x(last-MIN/2)),top,bottom,d));
                }catch(Exception e){throw new AssertionError(e);}finally{image.recycle();}
            });
        }finally{
            for(String name:new String[]{db,evidence,db+".regime",db+".prospective",db+".attempts",db+".scenario-events",db+".actual-cohort"})c.deleteDatabase(name);
        }
    }

    private static int sides(Bitmap image,int x,float d){
        return sides(image,x,image.getHeight()-Math.round(52*d),image.getHeight(),d);
    }
    private static int sides(Bitmap image,int x,int top,int bottom,float d){
        int found=0;
        for(int y=Math.max(top,bottom-Math.round(52*d));y<bottom-Math.round(6*d);y++){
            int color=image.getPixel(x,y);
            if(Color.red(color)-Color.green(color)>35)found|=1;
            if(Color.green(color)-Color.red(color)>35)found|=2;
        }
        return found;
    }
}
