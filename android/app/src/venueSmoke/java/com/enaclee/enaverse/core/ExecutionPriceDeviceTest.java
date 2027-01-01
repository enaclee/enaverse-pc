package com.enaclee.enaverse.core;

import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import com.enaclee.enaverse.ui.ChartViewport;
import com.enaclee.enaverse.ui.MarketChart;

import org.junit.Test;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static com.enaclee.enaverse.core.FeedTelemetry.Outcome.APPLIED;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

/** Replays separate snapshots of one forming candle through the real chart, offline. */
public class ExecutionPriceDeviceTest {
    @Test public void livePinchKeepsNewFillAndTapSelectsItsExactPrice() throws Exception {
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Context context=inst.getTargetContext();
        String db="isolated-prints-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long start=System.currentTimeMillis()/MIN*MIN-MIN,buyAt=start+15000,sellAt=start+45000;
        try(Engine engine=new Engine(context,db,db+".evidence")){
            for(int i=0;i<128;i++)
                assertEquals(APPLIED,engine.trades(id,start+i,100,1,true,"warm-"+i,false,start+i));
            assertEquals(APPLIED,engine.trades(id,buyAt,100.001,2,true,"buy",false,buyAt));
            Engine.View first=engine.view(id,buyAt,60);
            assertEquals(APPLIED,engine.trades(id,sellAt,100.002,6,false,"sell",false,sellAt));
            Engine.View second=engine.view(id,sellAt,60);
            assertEquals(1,first.flow.get(0).markers.size());
            assertEquals(2,second.flow.get(0).markers.size());
            FutureTask<Void> verify=new FutureTask<>(()->{
                float d=context.getResources().getDisplayMetrics().density;
                int w=Math.round(400*d),h=Math.round(420*d);
                MarketChart chart=new MarketChart(context);
                chart.layers(true,false,false,false);
                chart.restoreViewport(ChartViewport.LIVE,12,-1);
                chart.restoreManualPrice(100.0015,.004);
                chart.onPrint(detail->{});
                chart.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                              View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
                chart.layout(0,0,w,h);
                Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                try{
                    Canvas canvas=new Canvas(image);
                    chart.update(first,true);chart.draw(canvas);
                    assertEquals(1,chart.displayedPrints());
                    long t=SystemClock.uptimeMillis();
                    touch(chart,t,0,MotionEvent.ACTION_DOWN,100*d,150*d);
                    // This pending pre-pinch frame must not overwrite the next one at ACTION_UP.
                    chart.update(first,true);
                    pinch(chart,t,15,MotionEvent.ACTION_POINTER_DOWN|1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT,100*d,220*d,150*d);
                    // Parallel motion changes the focus but not the span.
                    pinch(chart,t,22,MotionEvent.ACTION_MOVE,105*d,225*d,150*d);
                    assertEquals(12,chart.visibleBars());
                    // 200 dp is just below the 32 mm scale threshold on a 320 dpi tablet.
                    // A short pinch must already work here, even without the next move.
                    pinch(chart,t,30,MotionEvent.ACTION_MOVE,60*d,260*d,150*d);
                    assertEquals(7,chart.visibleBars()); // round(12 * 120 / 200)
                    pinch(chart,t,45,MotionEvent.ACTION_MOVE,25*d,295*d,150*d);
                    chart.update(second,true);chart.draw(canvas);
                    assertTrue(chart.isLive());
                    assertTrue(chart.visibleBars()<12);
                    assertEquals(5,chart.visibleBars()); // round(12 * 120 / 270)
                    assertEquals(.004,chart.priceExtent(),1e-10);
                    assertEquals(2,chart.displayedPrints());
                    pinch(chart,t,60,MotionEvent.ACTION_POINTER_UP|1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT,25*d,295*d,150*d);
                    touch(chart,t,75,MotionEvent.ACTION_UP,25*d,150*d);
                    assertEquals(5,chart.visibleBars());
                    chart.zoom(8);chart.draw(canvas);
                    assertEquals(2,chart.displayedPrints());
                    assertTrue(chart.renderMetrics().getBoolean("large_detailed"));
                    ChartViewport.Time time=chart.timeViewport();
                    assertEquals(start+MIN,time.end);
                    ChartViewport.Price scale=new ChartViewport.Price(100.0015,.004);
                    float top=10*d,bottom=(float)chart.renderMetrics().getDouble("volume_top_px")-16*d;
                    float buyY=scale.y(100.001,top,bottom),sellY=scale.y(100.002,top,bottom);
                    assertSide(image,time.x(buyAt),buyY,d,true);
                    assertSide(image,time.x(sellAt),sellY,d,false);
                    touch(chart,t,500,MotionEvent.ACTION_DOWN,time.x(sellAt),sellY);
                    touch(chart,t,515,MotionEvent.ACTION_UP,time.x(sellAt),sellY);
                    assertEquals(start,chart.selectedMinute());
                    assertEquals(100.002,chart.cursorPrice(),0);
                    chart.printFilter(5);chart.draw(canvas);
                    assertEquals(1,chart.displayedPrints());
                    chart.layers(false,false,false,false);chart.draw(canvas);
                    assertEquals(0,chart.displayedPrints());
                    // A vertical pinch on the plot changes price only, in either direction.
                    long vertical=t+1200;
                    int bars=chart.visibleBars();
                    touch(chart,vertical,0,MotionEvent.ACTION_DOWN,150*d,90*d);
                    pinch(chart,vertical,15,MotionEvent.ACTION_POINTER_DOWN|1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                            150*d,150*d,90*d,210*d);
                    pinch(chart,vertical,30,MotionEvent.ACTION_MOVE,150*d,150*d,50*d,250*d);
                    assertEquals(.0024,chart.priceExtent(),1e-8);
                    assertEquals(bars,chart.visibleBars());
                    pinch(chart,vertical,45,MotionEvent.ACTION_MOVE,150*d,150*d,90*d,210*d);
                    assertEquals(.004,chart.priceExtent(),1e-8);
                    assertEquals(bars,chart.visibleBars());
                    pinch(chart,vertical,60,MotionEvent.ACTION_POINTER_UP|1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT,
                            150*d,150*d,90*d,210*d);
                    touch(chart,vertical,75,MotionEvent.ACTION_UP,150*d,90*d);
                    assertFalse(chart.interacting());
                }finally{chart.releaseSnapshot();image.recycle();}
                return null;
            });
            inst.runOnMainSync(verify);
            verify.get(10,TimeUnit.SECONDS);
        }finally{
            for(String file:context.databaseList())if(file.startsWith(db))context.deleteDatabase(file);
        }
    }

    private static void assertSide(Bitmap image,float x,float y,float density,boolean buy){
        int r=(int)Math.ceil(8*density),pixels=0;
        for(int yy=Math.round(y)-r;yy<=Math.round(y)+r;yy++)
            for(int xx=Math.round(x)-r;xx<=Math.round(x)+r;xx++){
                int color=image.getPixel(xx,yy);
                int green=Color.green(color)-Color.red(color);
                if(buy?green>35:green< -35)pixels++;
            }
        assertTrue("No execution at projected time and price",pixels>5);
    }
    private static void touch(MarketChart chart,long start,long dt,int action,float x,float y){
        MotionEvent e=MotionEvent.obtain(start,start+dt,action,x,y,0);
        try{chart.onTouchEvent(e);}finally{e.recycle();}
    }
    private static void pinch(MarketChart chart,long start,long dt,int action,float x0,float x1,float y){
        pinch(chart,start,dt,action,x0,x1,y,y);
    }
    private static void pinch(MarketChart chart,long start,long dt,int action,float x0,float x1,float y0,float y1){
        MotionEvent.PointerProperties[] ids=new MotionEvent.PointerProperties[2];
        MotionEvent.PointerCoords[] xy=new MotionEvent.PointerCoords[2];
        for(int i=0;i<2;i++){
            ids[i]=new MotionEvent.PointerProperties();ids[i].id=i;ids[i].toolType=MotionEvent.TOOL_TYPE_FINGER;
            xy[i]=new MotionEvent.PointerCoords();xy[i].x=i==0?x0:x1;xy[i].y=i==0?y0:y1;xy[i].pressure=1;
        }
        MotionEvent e=MotionEvent.obtain(start,start+dt,action,2,ids,xy,0,0,1,1,0,0,android.view.InputDevice.SOURCE_TOUCHSCREEN,0);
        try{chart.onTouchEvent(e);}finally{e.recycle();}
    }
}
