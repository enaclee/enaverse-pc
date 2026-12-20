package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.enaclee.enaverse.core.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
@RunWith(AndroidJUnit4.class)
public class ProjectionDeviceTest {
    @Test public void candleBodiesAreOpaqueAndTicksShowDirectionInBothThemes(){
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            MarketChart chart=new MarketChart(context);
            Bitmap bmp=Bitmap.createBitmap(90,80,Bitmap.Config.ARGB_8888);
            try{
                Canvas c=new Canvas(bmp);
                for(boolean dark:new boolean[]{true,false}){
                    chart.update(null,dark);bmp.eraseColor(Color.GRAY);
                    int body=dark?Color.BLACK:Color.WHITE,edge=dark?Color.WHITE:Color.BLACK;
                    chart.drawPriceBar(c,22,6,74,60,20,20,2,false,false);
                    chart.drawPriceBar(c,67,6,74,20,60,20,2,false,false);
                    for(int x:new int[]{22,67}){
                        int expected=x==22?edge:body;
                        assertEquals(expected,bmp.getPixel(x,40));assertEquals(expected,bmp.getPixel(x+6,30));
                        assertEquals(edge,bmp.getPixel(x-9,40));assertEquals(edge,bmp.getPixel(x+8,40));
                    }
                    assertEquals(edge,bmp.getPixel(10,60));assertEquals(edge,bmp.getPixel(34,20));
                    assertEquals(edge,bmp.getPixel(55,20));assertEquals(edge,bmp.getPixel(79,60));
                    assertEquals(Color.GRAY,bmp.getPixel(10,20));assertEquals(Color.GRAY,bmp.getPixel(79,20));
                }
            }finally{bmp.recycle();}
        });
    }
    @Test public void readyEstimatePaintsPortraitFutureAreaAndStaleInputRemovesIt() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        long now=System.currentTimeMillis();AutoScalp model=new AutoScalp();AutoScalp.Frame frame=null;
        for(int i=0;i<=600;i++){long at=now-(600-i)*5000L;frame=model.step(at,new AutoScalp.Sample(at,99.99,100.01,.8,.8,LiveMarketState.Direction.UP),100,false,null,f->new Market.Quote(at,at,99.99,100.01,0));}
        AutoScalp.Sample sample=new AutoScalp.Sample(now,99.99,100.01,.8,.8,LiveMarketState.Direction.UP);
        AutoScalpDisplay ready=AutoScalpDisplay.select(frame,sample,now,"");assertNotNull(ready.forecast);
        AutoScalpDisplay stale=AutoScalpDisplay.select(frame,sample,now+3000,"Нет свежих данных");assertNull(stale.forecast);
        Market.Bar[] history=new Market.Bar[900];
        long referenceAt=now/Market.MIN*Market.MIN;
        for(int i=0;i<history.length;i++){
            double close=100+Math.sin((history.length-i-1)*.4)*.3;
            history[i]=new Market.Bar(referenceAt-(history.length-i)*Market.MIN,close,close+.2,close-.2,close,2);
        }
        MinuteLab.Result ref=MinuteLab.train(history,java.util.Collections.emptySet(),referenceAt+1000);
        assertNotNull(ref);
        AutoScalpDisplay waiting=AutoScalpDisplay.select(null,sample,now,"");
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            MarketChart chart=new MarketChart(context);chart.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY));chart.layout(0,0,360,480);
            float pane=MarketChart.projectionWidth(280,1,true);assertTrue(pane>=64);assertEquals(0,MarketChart.projectionWidth(280,1,false),0);
            long minute=now/Market.MIN*Market.MIN;ChartViewport.Time time=new ChartViewport.Time(ChartViewport.LIVE,minute-60*Market.MIN,minute,Market.MIN,40,8,210);
            ChartViewport.Price price=new ChartViewport.Price(100,2);
            Bitmap image=Bitmap.createBitmap(360,480,Bitmap.Config.ARGB_8888);
            try{
                chart.drawAutoScalp(new Canvas(image),ready,null,now,8f,210f,280f,50f,440f,1f,time,price);
                assertTrue("Actual forecast endpoint must paint in the future area",accentPixels(image,210,280)>0);
                image.eraseColor(Color.TRANSPARENT);chart.drawAutoScalp(new Canvas(image),stale,null,now+3000,8f,210f,280f,50f,440f,1f,time,price);
                assertEquals("A stale forecast must not remain painted",0,accentPixels(image,210,280));
                int background=image.getPixel(240,245);
                image.eraseColor(Color.TRANSPARENT);
                chart.drawAutoScalp(new Canvas(image),waiting,ref,referenceAt+2000,8f,210f,280f,50f,440f,1f,time,price);
                assertNotEquals("Historical range should be visible",background,image.getPixel(240,245));
                assertEquals("Historical range must not paint an endpoint",0,accentPixels(image,210,280));
                assertEquals("M1_REFERENCE_NO_FRAME",chart.renderMetrics().getString("auto_draw_state"));
                image.eraseColor(Color.TRANSPARENT);
                chart.drawAutoScalp(new Canvas(image),waiting,ref,ref.target,8f,210f,280f,50f,440f,1f,time,price);
                assertEquals(background,image.getPixel(240,245));
                assertEquals("NO_FRAME",chart.renderMetrics().getString("auto_draw_state"));
            }catch(Exception e){throw new AssertionError(e);}finally{image.recycle();}
        });
    }
    private static int accentPixels(Bitmap image,int left,int right){int n=0,color=DesignSystem.accent(true);for(int y=239;y<251;y++)for(int x=right-14;x<right-2;x++)if(image.getPixel(x,y)==color)n++;return n;}
}
