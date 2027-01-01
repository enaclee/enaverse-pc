package com.enaclee.enaverse.core;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.MainActivity;
import com.enaclee.enaverse.ui.MarketPresentation;
import com.enaclee.enaverse.data.Store;
import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class WorkspaceDeviceTest{
    private static android.content.SharedPreferences prefs(Context c){
        String cls=MainActivity.class.getName(),prefix=c.getPackageName()+".";
        return c.getSharedPreferences(cls.startsWith(prefix)?cls.substring(prefix.length()):cls,Context.MODE_PRIVATE);
    }
    private static View find(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=find(g.getChildAt(i),label);if(x!=null)return x;}}
        return null;
    }
    private static View findText(View v,String label){
        String description=v.getContentDescription()==null?"":v.getContentDescription().toString();
        String value=v instanceof TextView?((TextView)v).getText().toString():"";
        if(description.contains(label)||value.contains(label))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=findText(g.getChildAt(i),label);if(x!=null)return x;}}
        return null;
    }
    private static View findTextExact(View v,String label){
        if(v instanceof TextView&&label.contentEquals(((TextView)v).getText().toString()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=findTextExact(g.getChildAt(i),label);if(x!=null)return x;}}
        return null;
    }
    private static ScrollView scrollParent(View child){
        ViewParent p=child.getParent();
        while(p instanceof View){if(p instanceof ScrollView)return (ScrollView)p;p=((View)p).getParent();}
        return null;
    }
    private static void revealChart(View chart){
        ScrollView scroll=scrollParent(chart);assertNotNull("Chart must be inside the native workspace scroller",scroll);
        assertTrue("Chart must be measured",chart.getHeight()>0);
        // Scroll to the actual descendant, not the bottom of the workspace.
        // Coordinates in the content child are independent of the current scroll offset.
        ViewGroup content=(ViewGroup)scroll.getChildAt(0);
        Rect target=new Rect(0,0,chart.getWidth(),chart.getHeight());
        content.offsetDescendantRectToMyCoords(chart,target);
        int viewport=scroll.getHeight()-scroll.getPaddingTop()-scroll.getPaddingBottom();
        assertTrue("Workspace viewport must be measured",viewport>0);
        scroll.scrollTo(0,Math.max(0,target.top-Math.max(0,(viewport-chart.getHeight())/2)));
    }
    private static void screenshot(Instrumentation i,String name)throws Exception{
        i.waitForIdleSync();
        // Looper idle alone can precede SurfaceFlinger presenting the new layout, especially on API26.
        i.getUiAutomation().waitForIdle(300,5000);Thread.sleep(100);
        Bitmap b=i.getUiAutomation().takeScreenshot();assertNotNull(b);File dir=new File(i.getTargetContext().getFilesDir(),"workspace-screens");assertNotNull(dir);if(!dir.exists())assertTrue(dir.mkdirs());
        try(OutputStream o=new FileOutputStream(new File(dir,name+".png"))){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,o));}finally{b.recycle();}
    }
    @Test public void actualWorkspacesKeepChartAndOfflineStates()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        assertTrue(prefs(c).edit().putString("workspace","SETTINGS").putString("primaryGraph","PRICE").commit());
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            View root=activity.findViewById(android.R.id.content),chart=root.findViewWithTag("market-chart");
            assertNotNull(chart);
            inst.runOnMainSync(()->{assertNotNull(findText(root,"График рынка"));
                assertNull(findText(root,"Ассистент"));assertNull(findText(root,"Чат"));
                assertNull(findText(root,"OpenAI"));assertNull(findText(root,"OAuth"));
                assertNull(findTextExact(root,"Панель"));
                assertNull(find(root,"Настройки"));assertNull(root.findViewWithTag("panel-SETTINGS"));
                assertTrue(chart.isShown());assertFalse(root.findViewWithTag("market-footprint-chart").isShown());
                find(root,"Следующий график").performClick();
                assertFalse(chart.isShown());assertTrue(root.findViewWithTag("market-footprint-chart").isShown());
                find(root,"Следующий график").performClick();
                assertTrue(root.findViewWithTag("market-heatmap-chart").isShown());
                find(root,"Предыдущий график").performClick();
                find(root,"Предыдущий график").performClick();
                assertTrue(chart.isShown());
            });
            assertEquals(com.enaclee.enaverse.ui.Workspace.MARKET,com.enaclee.enaverse.ui.Workspace.restore("ASSISTANT"));
            try{c.getPackageManager().getActivityInfo(new android.content.ComponentName(c.getPackageName(),c.getPackageName()+".AssistantActivity"),0);fail("Retired activity still registered");}catch(android.content.pm.PackageManager.NameNotFoundException expected){}
            inst.runOnMainSync(()->{View market=find(root,"Рынок");assertNotNull(market);market.performClick();assertTrue(chart.isShown());});
            screenshot(inst,"market-offline");
            inst.runOnMainSync(()->revealChart(chart));
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{
                Rect visibleChart=new Rect();assertTrue("Native chart must be visible after scrolling",chart.getGlobalVisibleRect(visibleChart));
                assertTrue("At least half the chart must be on screen: "+visibleChart,visibleChart.height()>=chart.getHeight()/2);
            });
            screenshot(inst,"market-chart-offline");
            inst.runOnMainSync(()->{scrollParent(chart).scrollTo(0,0);View research=find(root,"Экспорт");assertNotNull(research);research.performClick();assertFalse(chart.isShown());assertTrue(root.findViewWithTag("panel-EXPORT").isShown());});
            inst.runOnMainSync(()->{assertTrue(find(root,"Сохранить ZIP").isShown());assertNull(find(root,"Дополнительные исследования"));assertNull(find(root,"История и запись событий"));assertNull(root.findViewWithTag("panel-RESEARCH"));assertNull(root.findViewWithTag("panel-HISTORY"));});
            inst.runOnMainSync(()->{
                android.widget.Switch control=root.findViewWithTag("background-research-switch");
                TextView state=root.findViewWithTag("background-research-status");
                assertNotNull(control);assertTrue(control.isShown());
                assertEquals("Фоновые исследования",control.getText().toString());
                assertNotNull(state);assertTrue(state.isShown());assertTrue(state.length()>0);
            });
            screenshot(inst,"export");
            // Real Android Back returns to market.
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);inst.waitForIdleSync();
            inst.runOnMainSync(()->{assertFalse(activity.isFinishing());assertTrue(chart.isShown());assertFalse(root.findViewWithTag("panel-EXPORT").isShown());});
            inst.runOnMainSync(()->{
                find(root,"Графики").performClick();
                for(String tag:new String[]{"market-chart","market-footprint-chart","market-heatmap-chart","market-flow-panel","market-impact-chart","market-analytics-OI","market-analytics-BASIS","market-analytics-MOMENTUM","market-analytics-PRESSURE","market-analytics-FORECAST"})
                    assertTrue(tag,root.findViewWithTag(tag).isShown());
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(()->revealChart(root.findViewWithTag("market-footprint-chart")));
            screenshot(inst,"charts");
            inst.runOnMainSync(()->{find(root,"Рынок").performClick();assertSame(chart,root.findViewWithTag("market-chart"));assertTrue(chart.isShown());});
        }finally{inst.runOnMainSync(activity::finish);inst.waitForIdleSync();}
        assertEquals("Нет данных",MarketPresentation.freshness(false,false,false));assertTrue(MarketPresentation.freshness(false,true,false).contains("последнее закрытие"));assertTrue(MarketPresentation.freshness(true,true,false).contains("устарела"));assertTrue(MarketPresentation.evidence(true,false).contains("не опубликованный"));assertTrue(MarketPresentation.evidence(true,true).contains("не подтверждена"));
    }
    @Test public void sixCryptoAssetsOnlyAndRetiredSelectionMigrates()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        // Activity.getPreferences() uses getLocalClassName(), which is the fully qualified
        // class name when the preview applicationId has a suffix.
        String cls=MainActivity.class.getName(),prefix=c.getPackageName()+".";
        String preferenceName=cls.startsWith(prefix)?cls.substring(prefix.length()):cls;
        android.content.SharedPreferences prefs=c.getSharedPreferences(preferenceName,Context.MODE_PRIVATE);
        assertTrue(prefs.edit().putString("market","linear:XAUUSDT").putBoolean("cfdMode",true).putString("workspace","MARKET").commit());
        assertTrue(c.getSharedPreferences("cfd_firebase_config",Context.MODE_PRIVATE).edit().putString("url","retired-test").commit());
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));
        try{
            View root=activity.findViewById(android.R.id.content),chart=root.findViewWithTag("market-chart");
            inst.runOnMainSync(()->{
                assertNotNull(find(root,"Торговые сессии и ликвидность"));
                assertEquals(preferenceName,activity.getLocalClassName());
                assertTrue(chart.isShown());assertEquals("linear:BTCUSDT",activity.getPreferences(Context.MODE_PRIVATE).getString("market",""));assertFalse(activity.getPreferences(Context.MODE_PRIVATE).contains("cfdMode"));
                assertFalse(c.getSharedPreferences("cfd_firebase_config",Context.MODE_PRIVATE).contains("url"));
                assertNull(findTextExact(root,"GOLD"));assertNull(root.findViewWithTag("panel-CFD"));assertNull(findText(root,"Firebase"));
                for(String asset:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE")){
                    View picker=find(root,"Выбрать актив");assertNotNull(picker);picker.performClick();
                    View btn=findTextExact(root,asset);assertNotNull(asset,btn);assertTrue(btn.isShown());btn.performClick();
                    assertFalse(btn.isShown());
                    assertTrue(chart.isShown());assertEquals("linear:"+asset+"USDT",prefs.getString("market",""));
                    View spot=find(root,asset+"USDT · спот"),linear=find(root,asset+"USDT · фьючерс");assertNotNull(spot);assertNotNull(linear);
                    assertTrue(spot.isShown());assertTrue(linear.isShown());
                    spot.performClick();assertEquals("spot:"+asset+"USDT",activity.getPreferences(Context.MODE_PRIVATE).getString("market",""));assertTrue(chart.isShown());
                    linear.performClick();assertEquals("linear:"+asset+"USDT",activity.getPreferences(Context.MODE_PRIVATE).getString("market",""));
                }
                find(root,"Выбрать актив").performClick();findTextExact(root,"BTC").performClick();assertNotNull(findText(root,"Связи рынков"));
            });
            screenshot(inst,"crypto-only");
        }finally{inst.runOnMainSync(activity::finish);inst.waitForIdleSync();}
    }
    private static void assertTouchTargets(View view,int min){
        if(!view.isShown())return;
        if(view instanceof android.widget.Button){assertTrue("Touch width: "+((TextView)view).getText()+" "+view.getWidth(),view.getWidth()>=min);assertTrue("Touch height: "+((TextView)view).getText()+" "+view.getHeight(),view.getHeight()>=min);}
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)assertTouchTargets(group.getChildAt(i),min);}
    }
    @Test public void designSystemTargetsAndTheme()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        android.content.SharedPreferences pref=prefs(c);
        boolean previous=pref.getBoolean("dark",true);String old=pref.getString("workspace","MARKET");
        pref.edit().putBoolean("dark",true).putString("workspace","MARKET").commit();
        MainActivity activity=null;
        try{
            activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));MainActivity actual=activity;
            int min=com.enaclee.enaverse.ui.DesignSystem.dp(actual,48);
            android.content.pm.ApplicationInfo appInfo=c.getApplicationInfo();
            String expectedLabel="Enaverse";
            if("com.enaclee.enaverse.studio".equals(c.getPackageName()))expectedLabel="ENAVERSE";
            if("com.enaclee.enaverse.github".equals(c.getPackageName()))expectedLabel="ENAVERSE GitHub";
            assertEquals(expectedLabel,c.getPackageManager().getApplicationLabel(appInfo).toString());
            assertTrue("Launcher icon must be explicitly installed",appInfo.icon!=0);assertEquals("ic_launcher",c.getResources().getResourceEntryName(appInfo.icon));
            android.graphics.drawable.Drawable launcher=c.getPackageManager().getApplicationIcon(appInfo);assertNotNull(launcher);
            if(android.os.Build.VERSION.SDK_INT>=26)assertTrue("Adaptive launcher icon",launcher instanceof android.graphics.drawable.AdaptiveIconDrawable);
            inst.waitForIdleSync();inst.runOnMainSync(()->assertTouchTargets(actual.findViewById(android.R.id.content),min));
            screenshot(inst,"design-dark");
            inst.runOnMainSync(()->find(actual.findViewById(android.R.id.content),"Выбрать актив").performClick());inst.waitForIdleSync();
            inst.runOnMainSync(()->{
                View root=actual.findViewById(android.R.id.content);assertTouchTargets(root,min);
                for(String symbol:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE")){
                    View btn=findTextExact(root,symbol);Rect r=new Rect();
                    assertTrue(symbol,btn.getGlobalVisibleRect(r));assertEquals(symbol,btn.getWidth(),r.width());
                }
            });
            screenshot(inst,"asset-picker");
            inst.runOnMainSync(()->find(actual.findViewById(android.R.id.content),"Скрыть активы").performClick());inst.waitForIdleSync();
            inst.runOnMainSync(()->{View v=find(actual.findViewById(android.R.id.content),"Светлая тема");assertNotNull(v);v.performClick();});inst.waitForIdleSync();
            inst.runOnMainSync(()->{View root=actual.findViewById(android.R.id.content);assertNotNull(find(root,"Тёмная тема"));assertTouchTargets(root,min);find(root,"Рынок").performClick();});inst.waitForIdleSync();
            inst.runOnMainSync(()->assertTouchTargets(actual.findViewById(android.R.id.content),min));screenshot(inst,"design-light");
            inst.runOnMainSync(()->{View root=actual.findViewById(android.R.id.content);View button=findTextExact(root,"На весь экран");assertNotNull(button);button.performClick();});
            for(int i=0;i<50&&actual.getResources().getConfiguration().orientation!=android.content.res.Configuration.ORIENTATION_LANDSCAPE;i++){Thread.sleep(100);inst.waitForIdleSync();}
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{View root=actual.findViewById(android.R.id.content);View chart=root.findViewWithTag("market-chart");assertNotNull(chart);assertTrue(chart.getWidth()>0&&chart.getHeight()>0);assertNotNull(findTextExact(root,"Расчёты ↓"));assertNotNull(find(root,"Heatmap на весь экран"));
                find(root,"Следующий график").performClick();assertTrue(root.findViewWithTag("market-footprint-chart").isShown());
                find(root,"Предыдущий график").performClick();assertTrue(chart.isShown());});
            screenshot(inst,"design-fullscreen");
        }finally{if(activity!=null){MainActivity actual=activity;inst.runOnMainSync(actual::finish);inst.waitForIdleSync();}pref.edit().putBoolean("dark",previous).putString("workspace",old).commit();}
    }
    @Test public void scalpWorkspaceOfflineAndLocalNotes()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        android.content.SharedPreferences pref=prefs(c);String old=pref.getString("workspace","MARKET");boolean oldScalp=pref.getBoolean("cscalp",false);int oldInterval=pref.getInt("interval",60);
        pref.edit().putString("workspace","SCALP").putBoolean("cscalp",true).putInt("interval",60).commit();
        MainActivity activity=null;
        try{
            activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));inst.waitForIdleSync();MainActivity actual=activity;
            final com.enaclee.enaverse.ui.MarketChart[] chart={null};
            inst.runOnMainSync(()->{
                View root=actual.findViewById(android.R.id.content);assertTrue(root.findViewWithTag("panel-CHART").isShown());
                chart[0]=(com.enaclee.enaverse.ui.MarketChart)root.findViewWithTag("market-chart");
                assertEquals(60,chart[0].interval());assertTrue("M1 must automatically enable CScalp",chart[0].isScalpMode());
                View five=findTextExact(root,"5м");assertNotNull(five);five.performClick();assertFalse(chart[0].isScalpMode());
                View one=findTextExact(root,"1м");assertNotNull(one);one.performClick();assertTrue(chart[0].isScalpMode());
                revealChart(chart[0]);
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{
                Rect visible=new Rect();assertTrue("CScalp chart must be visible after scrolling",chart[0].getGlobalVisibleRect(visible));
                assertTrue("CScalp chart must occupy a visible viewport: "+visible,visible.height()>=chart[0].getHeight()/2);
            });
            screenshot(inst,"cscalp-offline");
        }finally{if(activity!=null){MainActivity actual=activity;inst.runOnMainSync(actual::finish);inst.waitForIdleSync();}pref.edit().putString("workspace",old).putBoolean("cscalp",oldScalp).putInt("interval",oldInterval).commit();}
        Market a=null,b=null;for(Market m:Market.defaults()){if("linear:BTCUSDT".equals(m.id))a=m;if("spot:BTCUSDT".equals(m.id))b=m;}assertNotNull(a);assertNotNull(b);
        long now=System.currentTimeMillis();Engine.QuoteObservation x=new Engine.QuoteObservation(a,new Market.Quote(now-1000,now,100,102,0),now,null),y=new Engine.QuoteObservation(b,new Market.Quote(now-500,now,99,101,0),now,null);
        assertTrue(MarketPresentation.comparison(x,y).contains("100.000"));assertTrue(MarketPresentation.comparison(x,new Engine.QuoteObservation(b,null,now,null)).contains("отсутствует"));
        final String suffix=UUID.randomUUID().toString();Context isolated=new android.content.ContextWrapper(c){@Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return c.getSharedPreferences(name+"-"+suffix,mode);}};
        try{com.enaclee.enaverse.data.ObservationNotes.save(isolated,MarketPresentation.observation(x),"Проверка заметки");JSONArray rows=com.enaclee.enaverse.data.ObservationNotes.read(isolated);assertEquals(1,rows.length());assertEquals("USER_NOTE_NOT_MODEL_EVIDENCE",rows.getJSONObject(0).getString("role"));assertEquals("linear:BTCUSDT",rows.getJSONObject(0).getJSONObject("observation").getString("market"));try{com.enaclee.enaverse.data.ObservationNotes.save(isolated,MarketPresentation.observation(y),"");fail();}catch(IllegalArgumentException expected){}}
        finally{c.deleteSharedPreferences("workspace-observations-v1-"+suffix);}
    }
    @Test public void closedMinuteAgentPublishesOnceAndRejectsConflictedOrigin()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String db="isolated-m1-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long end=System.currentTimeMillis()/MIN*MIN-MIN,now=end+3000;
        try(Engine engine=new Engine(c,db,db+".evidence")){
            engine.quiesceForFinalSnapshot();
            List<Market.Bar> rows=new ArrayList<>();
            for(int i=900;i>0;i--){
                double v=100+Math.cos(i*.13);
                rows.add(new Market.Bar(end-i*MIN,v,v+.25,v-.25,v,2));
            }
            engine.backfill(id,rows,now,0);
            engine.trainNextMinute(()->now);
            assertNull(engine.view(id,now).minuteLab);
            long elapsed=android.os.SystemClock.elapsedRealtime();
            JSONObject instrument=new JSONObject().put("category","linear").put("list",new org.json.JSONArray().put(new JSONObject().put("symbol","BTCUSDT").put("baseCoin","BTC").put("quoteCoin","USDT").put("settleCoin","USDT").put("status","Trading").put("contractType","LinearPerpetual").put("priceFilter",new JSONObject().put("tickSize","0.1")).put("lotSizeFilter",new JSONObject().put("qtyStep","0.001"))));
            engine.instrumentResult(id,InstrumentRegistry.parseExact("linear","BTCUSDT",instrument,now,elapsed),InstrumentRegistry.Fetch.FOUND,now);
            engine.trainNextMinute(()->now);
            Engine.View view=engine.view(id,now);
            assertNotNull(view.minuteLab);assertEquals(519,view.minuteLab.training);
            assertNull(com.enaclee.enaverse.ui.AutoScalpDisplay.reference(view,now,elapsed));
            engine.trainNextMinute(()->now);
            assertSame(view.minuteLab,engine.view(id,now).minuteLab);
            assertTrue(engine.learningProgress().length()>=12);
            Market.Bar other=new Market.Bar(end-MIN,101,102,100,101,3);
            assertEquals(FeedTelemetry.Outcome.REJECTED,engine.candle(id,other,true,now,0));
            assertNull(engine.view(id,now).minuteLab);
            engine.trainNextMinute(()->now);
            assertNull(engine.view(id,now).minuteLab);
        }finally{for(String file:c.databaseList())if(file.startsWith(db))c.deleteDatabase(file);}
    }
    @Test public void nativeChartDrawAndGesturesOnIsolatedObservedFixture()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        String db="chart-fixture-"+UUID.randomUUID()+".db",evidence=db+".evidence";String id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),end=now/MIN*MIN;
        try(Engine engine=new Engine(c,db,evidence)){
            List<Market.Bar> rows=new ArrayList<>();
            for(int i=120;i>=1;i--){double base=100+Math.sin(i*.15);rows.add(new Market.Bar(end-i*MIN,base,base+.5,base-.5,base+.1,1));}
            engine.backfill(id,rows,now,0);
            engine.requestRegime(id);
            long elapsed=android.os.SystemClock.elapsedRealtime();
            JSONObject instrument=new JSONObject().put("category","linear").put("list",new org.json.JSONArray().put(new JSONObject().put("symbol","BTCUSDT").put("baseCoin","BTC").put("quoteCoin","USDT").put("settleCoin","USDT").put("status","Trading").put("contractType","LinearPerpetual").put("priceFilter",new JSONObject().put("tickSize","0.1")).put("lotSizeFilter",new JSONObject().put("qtyStep","0.001"))));
            engine.instrumentResult(id,InstrumentRegistry.parseExact("linear","BTCUSDT",instrument,now,elapsed),InstrumentRegistry.Fetch.FOUND,now);
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.book(id,true,1,1,now,0,now,elapsed,new double[][]{{99.9,1},{99.8,2}},new double[][]{{100.1,2},{100.2,3}}));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,end-MIN+1000,100,.4,true,"chart-buy",false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,end-MIN+2000,100,.6,false,"chart-sell",false,now));
            Engine.View view=engine.view(id,now,60);assertEquals(1,view.flow.size());assertEquals(40,view.flow.get(0).buy,1e-8);assertEquals(60,view.flow.get(0).sell,1e-8);
            assertNotNull(view);assertEquals(120,view.chartCandles.size());assertEquals(1,view.tape.minutes.size());assertEquals(1,view.tape.depth.size());
            long printAt=end-MIN+3000;
            for(int j=0;j<128;j++)assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,printAt+j,100,.1,true,"small-"+j,false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,printAt+128,100,10,true,"large-print",false,now));
            assertEquals(FeedTelemetry.Outcome.APPLIED,engine.trades(id,printAt+129,100,.8,false,"medium-print",false,now));
            Engine.View prints=engine.view(id,now,60);assertTrue(prints.flow.get(0).markers.stream().anyMatch(m->m.notional==1000&&m.price==100&&m.buy&&m.time==printAt+128));
            assertTrue(prints.flow.get(0).markers.stream().anyMatch(m->m.notional==80&&!m.buy&&m.threshold*5>m.notional));
            inst.runOnMainSync(()->{
                com.enaclee.enaverse.ui.MarketChart chart=new com.enaclee.enaverse.ui.MarketChart(c);chart.interval(60);chart.mode(true);
                com.enaclee.enaverse.ui.MarketPulse panel=new com.enaclee.enaverse.ui.MarketPulse(c);chart.onPanelFrame(panel::update);chart.update(view,false);
                drawChartFixture(chart,480,640);
                com.enaclee.enaverse.ui.ChartViewport.Time time=chart.timeViewport();assertNotNull(time);assertEquals(id,chart.viewportMarket());
                assertEquals(55*MIN,time.span);assertSame(time,panel.displayedTime());assertEquals(id,panel.displayedMarket());assertExecutionColors(panel,480,180);
                float x=time.x(end-10*MIN+MIN/2),y=chart.getHeight()/2f;long touch=android.os.SystemClock.uptimeMillis();
                motion(chart,touch,touch,android.view.MotionEvent.ACTION_DOWN,x,y);motion(chart,touch,touch+30,android.view.MotionEvent.ACTION_UP,x,y);
                assertEquals(end-10*MIN,chart.selectedMinute());assertTrue(Double.isFinite(chart.cursorPrice()));drawChartFixture(chart,480,640);assertEquals(chart.selectedMinute(),panel.displayedSelection());
                chart.zoom(2);drawChartFixture(chart,480,640);assertTrue(chart.timeViewport().span<time.span);assertTrue(chart.isLive());assertSame(chart.timeViewport(),panel.displayedTime());
                chart.restoreManualPrice(100,4);drawChartFixture(chart,640,360);assertEquals(100,chart.priceCenter(),0);assertEquals(4,chart.priceExtent(),0);
                assertEquals(id,chart.viewportMarket());assertTrue(chart.renderReport().contains("p95"));
                chart.update(view,false);drawChartFixture(chart,640,360);assertEquals(4,chart.priceExtent(),0);
                chart.footprint(true);chart.heatmap(true);chart.zoom(8);drawChartFixture(chart,640,360);assertTrue(chart.footprintGroupTicks()>0);assertTrue(chart.timeViewport().span<=30*MIN);
                com.enaclee.enaverse.ui.AnalyticsPanel analytics=new com.enaclee.enaverse.ui.AnalyticsPanel(c);chart.onPanelFrame(analytics::update);
                for(com.enaclee.enaverse.ui.AnalyticsPanel.Mode mode:com.enaclee.enaverse.ui.AnalyticsPanel.Mode.values()){analytics.mode(mode);drawChartFixture(chart,640,360);analytics.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(150,View.MeasureSpec.EXACTLY));analytics.layout(0,0,640,150);Bitmap image=Bitmap.createBitmap(640,150,Bitmap.Config.ARGB_8888);try{analytics.draw(new android.graphics.Canvas(image));}finally{image.recycle();}}
                chart.onPanelFrame(panel::update);
                for(com.enaclee.enaverse.ui.MicrostructureChart.Mode mode:com.enaclee.enaverse.ui.MicrostructureChart.Mode.values()){
                    com.enaclee.enaverse.ui.MicrostructureChart independent=new com.enaclee.enaverse.ui.MicrostructureChart(c,mode);
                    independent.update(view,true,null);
                    independent.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(420,View.MeasureSpec.EXACTLY));independent.layout(0,0,480,420);
                    Bitmap img=Bitmap.createBitmap(480,420,Bitmap.Config.ARGB_8888);
                    try{independent.draw(new android.graphics.Canvas(img));}finally{img.recycle();}
                    assertEquals(id,independent.displayedMarket());assertEquals((mode==com.enaclee.enaverse.ui.MicrostructureChart.Mode.FOOTPRINT?3:5)*MIN,independent.displayedSpan());
                    assertTrue("Real observed fixture must be rendered",independent.displayedObservations()>0);
                    if(mode==com.enaclee.enaverse.ui.MicrostructureChart.Mode.HEATMAP){
                        independent.heatWindow(60);Bitmap small=Bitmap.createBitmap(480,420,Bitmap.Config.ARGB_8888);
                        try{independent.draw(new android.graphics.Canvas(small));assertEquals(MIN,independent.displayedSpan());
                            independent.zoomHeat(2);independent.draw(new android.graphics.Canvas(small));assertEquals(30_000,independent.displayedSpan());
                            independent.resetHeat();independent.draw(new android.graphics.Canvas(small));assertEquals(5*MIN,independent.displayedSpan());
                            independent.preferredHeatWindow(180);independent.draw(new android.graphics.Canvas(small));assertEquals(3*MIN,independent.displayedSpan());
                        }finally{small.recycle();}
                    }
                    independent.update(null,true,null);assertNull(independent.displayedMarket());assertEquals(0,independent.displayedObservations());
                }
                chart.footprint(false);chart.heatmap(false);chart.resetViewport();chart.expanded(true);chart.layers(true,false,false,false);chart.update(prints,true);
                chart.indicators(true,true,true,true);drawChartFixture(chart,640,360);assertEquals("Two retained large executions",2,chart.displayedPrints());
                chart.indicators(false,false,false,false);chart.restoreViewport(Long.MAX_VALUE,8,-1);
                chart.restoreManualPrice(100,4);saveExecutionFixture(c,chart);
                chart.printFilter(5);drawChartFixture(chart,640,360);assertEquals("Filter uses recorded adaptive threshold",1,chart.displayedPrints());
                chart.indicators(false,false,false,false);chart.layers(false,false,false,false);drawChartFixture(chart,640,360);assertEquals(0,chart.displayedPrints());
                chart.resetViewport();assertTrue(chart.isLive());assertTrue(Double.isNaN(chart.priceCenter()));assertTrue(Double.isNaN(chart.cursorPrice()));assertEquals(-1,chart.selectedMinute());
                chart.update(null,true);assertNull(panel.displayedMarket());assertNull(panel.displayedTime());
            });
        }finally{for(String name:new String[]{db,evidence,db+".regime",db+".prospective",db+".attempts",db+".scenario-events",db+".actual-cohort"})c.deleteDatabase(name);}
    }
    private static void saveExecutionFixture(Context c,com.enaclee.enaverse.ui.MarketChart chart){
        int w=640,h=360;
        drawChartFixture(chart,w,h);
        Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        try{
            chart.draw(new android.graphics.Canvas(bmp));
            JSONObject counters=chart.renderMetrics();
            assertEquals(2,counters.getInt("large_visible_groups"));
            assertEquals(2,counters.getInt("large_visible_fills"));
            assertEquals(1080,counters.getDouble("large_sum_usdt"),1e-6);
            int buys=0,sells=0;
            int green=com.enaclee.enaverse.ui.DesignSystem.execution(true,true);
            int red=com.enaclee.enaverse.ui.DesignSystem.execution(true,false);
            for(int y=0;y<h;y++)for(int x=0;x<w;x++){
                int color=bmp.getPixel(x,y);
                if(color==green)buys++;
                if(color==red)sells++;
            }
            assertTrue("Filled green buy",buys>5);assertTrue("Outlined red sell",sells>3);
            File dir=new File(c.getFilesDir(),"workspace-screens");
            assertTrue(dir.isDirectory()||dir.mkdirs());
            try(FileOutputStream file=new FileOutputStream(new File(dir,"executions-fixture.png"))){
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG,100,file));
            }
        }catch(IOException|JSONException e){throw new AssertionError(e);}
        finally{bmp.recycle();}
    }
    private static void assertExecutionColors(com.enaclee.enaverse.ui.MarketPulse panel,int width,int height){
        panel.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));panel.layout(0,0,width,height);
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try{
            panel.draw(new android.graphics.Canvas(bitmap));boolean buy=false,sell=false;
            for(int y=0;y<height;y++)for(int x=0;x<width;x++){int color=bitmap.getPixel(x,y);if(android.graphics.Color.alpha(color)==0)continue;
                int r=android.graphics.Color.red(color),g=android.graphics.Color.green(color);buy|=g-r>30;sell|=r-g>30;
            }
            assertTrue("Actual fixture buy bar missing",buy);assertTrue("Actual fixture sell bar missing",sell);
        }finally{bitmap.recycle();}
    }
    private static void motion(com.enaclee.enaverse.ui.MarketChart chart,long down,long at,int action,float x,float y){
        android.view.MotionEvent event=android.view.MotionEvent.obtain(down,at,action,x,y,0);
        try{assertTrue(chart.onTouchEvent(event));}finally{event.recycle();}
    }
    private static void drawChartFixture(com.enaclee.enaverse.ui.MarketChart chart,int width,int height){
        chart.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));chart.layout(0,0,width,height);
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        try{chart.draw(new android.graphics.Canvas(bitmap));assertNotNull(chart.timeViewport());}finally{bitmap.recycle();}
    }
    @Test public void filteredJournalPreservesUnknownAndConflict()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String db="workspace-history-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),origin=(now/(5*MIN)-2)*5*MIN;double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
        try(Store s=new Store(c,db)){
            s.writeObserved(id,Collections.singletonList(new Market.Bar(origin-MIN,100,100,100,100,1)),Store.BarSource.REST_HISTORY,now,0);
            // Legacy anchor recorded now is not proven available at the historical decision.
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
            // An isolated SQLite fixture simulates a pre-lineage publication; never used in production.
            android.database.sqlite.SQLiteDatabase d=s.getWritableDatabase();
            d.execSQL("INSERT INTO forecasts(m,origin,created,path) VALUES(?,?,?,?)",new Object[]{id,origin,origin+100,"fixture"});
            d.execSQL("INSERT INTO forecast_points(m,origin,h,anchor,median,lo,hi,actual) VALUES(?,?,?,?,?,?,?,?)",new Object[]{id,origin,5,100,105,103,106,104});
            JSONObject p=s.historyPage(id,"forecast-legacy",5,7,"UNKNOWN",0,System.currentTimeMillis());
            assertEquals(1,p.getJSONArray("rows").length());assertEquals(0,p.getInt("scored"));assertTrue(p.getJSONArray("rows").getJSONObject(0).isNull("build"));assertEquals("ANCHOR_UNVERIFIED",p.getJSONArray("rows").getJSONObject(0).getString("state"));
            assertEquals(0,s.historyPage(id,"forecast-legacy",5,7,"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",0,System.currentTimeMillis()).getJSONArray("rows").length());
            assertEquals(0,s.historyPage(id,"forecast-legacy",1,7,"",0,System.currentTimeMillis()).getJSONArray("rows").length());
            s.writeObserved(id,Collections.singletonList(new Market.Bar(origin-MIN,999,999,999,999,1)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals("CONFLICT_QUARANTINED",s.historyPage(id,"forecast-legacy",5,7,"",0,System.currentTimeMillis()).getJSONArray("rows").getJSONObject(0).getString("state"));
        }finally{c.deleteDatabase(db);}
    }
}
