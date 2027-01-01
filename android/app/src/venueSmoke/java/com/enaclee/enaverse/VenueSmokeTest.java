package com.enaclee.enaverse;

import android.app.Instrumentation;
import android.content.Context;
import com.enaclee.enaverse.data.AppHealth;
import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.ui.MarketChart;
import com.enaclee.enaverse.ui.ExecutionMap;
import com.enaclee.enaverse.ui.ChartViewport;
import java.util.List;
import java.util.concurrent.FutureTask;
import android.content.Intent;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

/** One isolated test on a fresh installation. Does not populate the production APK with test data. */
public class VenueSmokeTest {
    private final Instrumentation inst=InstrumentationRegistry.getInstrumentation();
    private View find(View view,String text){
        if(!view.isShown())return null;
        if(text.equals(String.valueOf(view.getContentDescription()))||
                view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                View found=find(group.getChildAt(i),text);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private void waitFor(String what, BooleanSupplier condition){
        long limit=SystemClock.elapsedRealtime()+45000;
        AtomicBoolean ok=new AtomicBoolean();
        do {
            inst.runOnMainSync(()->ok.set(condition.getAsBoolean()));
            if(ok.get())return;
            SystemClock.sleep(350);
        }while(SystemClock.elapsedRealtime()<limit);
        Log.e("EnaverseSmoke",what);fail(what);
    }
    private void click(View root,String text){
        waitFor("No control: "+text,()->find(root,text)!=null);
        inst.runOnMainSync(()->find(root,text).performClick());
    }
    private static void collect(View v,StringBuilder b){
        if(!v.isShown())return;
        if(v instanceof TextView)b.append(((TextView)v).getText()).append(" | ");
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),b);
        }
    }
    private String record(View v,String name){
        AtomicReference<String> result=new AtomicReference<>();
        inst.runOnMainSync(()->{
            v.requestRectangleOnScreen(new Rect(0,0,v.getWidth(),Math.min(v.getHeight(),720)),true);
            StringBuilder b=new StringBuilder();collect(v,b);result.set(b.toString());
        });
        Log.i("EnaverseSmoke",name+" "+result.get());
        SystemClock.sleep(1400);
        return result.get();
    }
    private static Object field(Object owner,String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f=owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }
    /** Check the last drawn frame against the actual tape used for that draw, never the next snapshot. */
    @SuppressWarnings("unchecked")
    private int verifyLivePoints(MarketChart chart,String stage) throws Exception {
        FutureTask<Integer> verify=new FutureTask<>(()->{
            ExecutionMap.Frame frame=(ExecutionMap.Frame)field(chart,"prints");
            List<OrderFlow.Candle> flow=(List<OrderFlow.Candle>)field(chart,"drawnFlow");
            ChartViewport.Price pv=(ChartViewport.Price)field(chart,"lastPrice");
            ChartViewport.Time tv=chart.timeViewport();
            float top=(float)field(chart,"plotTop"),bottom=(float)field(chart,"plotBottom");
            int buys=0,sells=0;
            long newest=-1;
            if(frame!=null)for(ExecutionMap.Point pt:frame.points){
                ExecutionMap.Group g=pt.group;
                boolean matched=false;
                for(OrderFlow.Candle row:flow)for(OrderFlow.Marker m:row.markers){
                    if(m.time==g.time()&&Double.compare(m.price,g.price())==0&&m.buy==g.buy){
                        matched=true;
                        break;
                    }
                }
                assertTrue("Displayed execution missing from tape",matched);
                assertNotNull(pv);assertNotNull(tv);
                assertEquals(tv.x(g.time()),pt.anchorX,.01f);
                assertEquals(pv.y(g.price(),top,bottom),pt.y,.01f);
                newest=Math.max(newest,g.time());
                if(g.buy)buys++;else sells++;
            }
            Log.i("EnaverseSmoke","points "+stage+" bars="+chart.visibleBars()+" live="+chart.isLive()
                +" detail="+(frame!=null&&frame.detailed)+" inWindow="+(frame==null?0:frame.trades)
                +" verifiedBuy="+buys+" verifiedSell="+sells+" newest="+newest);
            return buys+sells;
        });
        inst.runOnMainSync(verify);
        return verify.get();
    }
    @Test public void actualLaunchLiveSwitchAndStop() throws Exception {
        Context c=inst.getTargetContext();
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        View root=activity.findViewById(android.R.id.content);
        try{
            waitFor("no chart",()->root.findViewWithTag("market-chart")!=null&&root.findViewWithTag("market-chart").isShown());
            View panel=root.findViewWithTag("venue-card");
            assertNotNull(panel);
            Switch toggle=panel.findViewWithTag("venue-switch");
            assertNotNull(toggle);
            inst.runOnMainSync(()->{
                if(!toggle.isChecked())toggle.performClick();
                activity.startForegroundService(new Intent(activity,AnalysisService.class)
                    .putExtra(AnalysisService.BACKGROUND,false).putExtra(AnalysisService.PRIMARY,"linear:BTCUSDT")
                    .putExtra(AnalysisService.COMPARE,true));
            });
            waitFor("service not running",()->find(root,"Остановить анализ")!=null);
            try { waitFor("venue sampler missing",()->find(panel,"Разница")!=null); }
            catch(AssertionError timeout){record(panel,"startup timeout");throw timeout;}
            SystemClock.sleep(9000);
            MarketChart liveChart=root.findViewWithTag("market-chart");
            verifyLivePoints(liveChart,"before");
            inst.runOnMainSync(()->{
                View zoom=find(root,"Приблизить свечи");
                if(zoom!=null)for(int i=0;i<11&&liveChart.visibleBars()>3;i++)zoom.performClick();
            });
            waitFor("zoom must retain live mode",()->liveChart.visibleBars()<=4&&liveChart.isLive());
            SystemClock.sleep(3300);
            verifyLivePoints(liveChart,"zoom");
            SystemClock.sleep(7500);
            int points=verifyLivePoints(liveChart,"next");
            // Slow tapes may need more than the first 20 s to establish a P99.
            // Report the absence of an eligible execution without manufacturing one.
            long deadline=SystemClock.elapsedRealtime()+65000;
            for(int i=1;points==0&&SystemClock.elapsedRealtime()<deadline;i++){
                SystemClock.sleep(5000);
                points=verifyLivePoints(liveChart,"follow-"+i);
            }
            if(points>0){
                SystemClock.sleep(2500);
                verifyLivePoints(liveChart,"updated");
            }else Log.i("EnaverseSmoke","no visible live prints during observation");
            String data=record(panel,"linear");
            StringBuilder visible=new StringBuilder();
            inst.runOnMainSync(()->{
                collect(root,visible);
                try{
                    Engine.View frame=(Engine.View)field(activity,"lastView");
                    if(frame!=null)Log.i("EnaverseSmoke","source spec="+frame.instrument.fetch+
                        " chartBars="+frame.bars.size()+" flow="+frame.flow.size()+" sizeReady="+Double.isFinite(frame.largeThreshold)
                        +" m1="+(frame.minuteLab!=null)+" REST "+frame.rest+" WS "+frame.error);
                }catch(ReflectiveOperationException e){throw new AssertionError(e);}
            });
            Log.i("EnaverseSmoke","main "+visible.substring(0,Math.min(380,visible.length())));
            assertTrue(data.contains("BTCUSDT")&&data.contains("Binance")&&data.contains("OKX"));
            click(panel,"Связь");assertTrue(record(panel,"links").contains("5 с"));
            click(panel,"Проверка");assertTrue(record(panel,"study").contains("Проверено"));
            click(panel,"Разница");
            for(String tag:new String[]{"FLOW","LINKS","DEPTH","SCALP","CANDLES"}){
                View v=root.findViewWithTag("market-card-"+tag);
                assertNotNull(v);assertFalse(record(v,tag).trim().isEmpty());
            }
            click(root,"BTCUSDT · спот");
            waitFor("Kraken only on spot",()->find(panel,"Kraken")!=null);
            SystemClock.sleep(5000);
            assertTrue(record(panel,"spot").contains("спот"));
            inst.runOnMainSync(toggle::performClick);
            assertTrue(record(panel,"disabled").contains("отключено"));
            inst.runOnMainSync(toggle::performClick);
            click(root,"BTCUSDT · фьючерс");
            waitFor("futures selection",()->find(panel,"Binance")!=null&&find(panel,"Kraken")==null);
            click(root,"Остановить анализ");
            waitFor("stop",()->find(root,"Запустить анализ")!=null&&find(panel,"Binance")==null);
            record(panel,"stopped");
            Log.i("EnaverseSmoke","health "+AppHealth.summary(c).replace('\n',' '));
        }finally{
            inst.runOnMainSync(()->{activity.stopService(new Intent(activity,AnalysisService.class));activity.finish();});
        }
    }
}
