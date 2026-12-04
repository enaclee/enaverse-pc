package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.Store;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ArchiveQueryDeviceTest {
    @Test public void databaseCursorPreservesEveryForecastHorizon()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="archive-query-"+UUID.randomUUID()+".db";long t=1800000000000L;String market="linear:BTCUSDT";
        try(Store s=new Store(c,name)){
            for(int i=0;i<5;i++)s.getWritableDatabase().execSQL("INSERT INTO forecast_points VALUES(?,?,?,?,?,?,?,?)",new Object[]{market,t,i+1,100,101,99,102,null});
            s.getWritableDatabase().execSQL("INSERT INTO forecast_points VALUES(?,?,?,?,?,?,?,?)",new Object[]{"spot:BTCUSDT",t,1,100,101,99,102,null});
            JSONObject p=s.archiveRows(market,"forecast_points",0,0,2);JSONArray rows=p.getJSONArray("rows");assertEquals(2,rows.length());assertEquals(1,rows.getJSONArray(0).getInt(1));assertTrue(rows.getJSONArray(0).isNull(6));
            p=s.archiveRows(market,"forecast_points",p.getLong("next_before_ms"),p.getInt("next_after_h"),2);assertEquals(3,p.getJSONArray("rows").getJSONArray(0).getInt(1));
            p=s.archiveRows(market,"forecast_points",p.getLong("next_before_ms"),p.getInt("next_after_h"),2);assertEquals(1,p.getJSONArray("rows").length());assertEquals(5,p.getJSONArray("rows").getJSONArray(0).getInt(1));
            try{s.archiveRows(market,"forecast_points; DROP TABLE bars",0,0,2);fail();}catch(IllegalArgumentException expected){}
            assertEquals(5,s.archiveRows(market,"forecast_points",0,0,20).getJSONArray("rows").length());
        }finally{c.deleteDatabase(name);}
    }
}
