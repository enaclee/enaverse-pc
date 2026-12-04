package com.enaclee.enaverse.core;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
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
    private static View find(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View x=find(g.getChildAt(i),label);if(x!=null)return x;}}
        return null;
    }
    private static void screenshot(Instrumentation i,String name)throws Exception{
        i.waitForIdleSync();Bitmap b=i.getUiAutomation().takeScreenshot();assertNotNull(b);File dir=i.getTargetContext().getExternalFilesDir("workspace-screens");assertNotNull(dir);if(!dir.exists())assertTrue(dir.mkdirs());
        try(OutputStream o=new FileOutputStream(new File(dir,name+".png"))){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,o));}finally{b.recycle();}
    }
    @Test public void actualWorkspacesKeepChartAndOfflineStates()throws Exception{
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();Context c=inst.getTargetContext();
        MainActivity activity=(MainActivity)inst.startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            View root=activity.findViewById(android.R.id.content),chart=root.findViewWithTag("market-chart");
            assertNotNull(chart);
            inst.runOnMainSync(()->{View market=find(root,"Рынок");assertNotNull(market);market.performClick();assertTrue(chart.isShown());});
            screenshot(inst,"market-offline");
            inst.runOnMainSync(()->{View research=find(root,"Исследования");assertNotNull(research);research.performClick();assertFalse(chart.isShown());assertTrue(root.findViewWithTag("panel-RESEARCH").isShown());});
            screenshot(inst,"research");
            inst.runOnMainSync(()->{find(root,"История").performClick();assertTrue(root.findViewWithTag("panel-HISTORY").isShown());assertFalse(root.findViewWithTag("panel-RESEARCH").isShown());});
            screenshot(inst,"history");
            inst.runOnMainSync(()->{find(root,"Настройки и резервные копии").performClick();assertTrue(root.findViewWithTag("panel-SETTINGS").isShown());find(root,"Рынок").performClick();assertSame(chart,root.findViewWithTag("market-chart"));assertTrue(chart.isShown());});
        }finally{inst.runOnMainSync(activity::finish);inst.waitForIdleSync();}
        assertEquals("Нет данных",MarketPresentation.freshness(false,false,false));assertTrue(MarketPresentation.freshness(false,true,false).contains("последнее закрытие"));assertTrue(MarketPresentation.freshness(true,true,false).contains("устарела"));assertTrue(MarketPresentation.evidence(true,false).contains("не опубликованный"));assertTrue(MarketPresentation.evidence(true,true).contains("не подтверждена"));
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
            assertEquals(0,s.historyPage(id,"forecast-legacy",5,7,"a".repeat(40),0,System.currentTimeMillis()).getJSONArray("rows").length());
            assertEquals(0,s.historyPage(id,"forecast-legacy",1,7,"",0,System.currentTimeMillis()).getJSONArray("rows").length());
            s.writeObserved(id,Collections.singletonList(new Market.Bar(origin-MIN,999,999,999,999,1)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals("CONFLICT_QUARANTINED",s.historyPage(id,"forecast-legacy",5,7,"",0,System.currentTimeMillis()).getJSONArray("rows").getJSONObject(0).getString("state"));
        }finally{c.deleteDatabase(db);}
    }
}
