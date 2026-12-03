package com.enaclee.enaverse.core;
import android.content.Context;
import android.text.Spanned;
import android.text.style.StyleSpan;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class AssistantRuntimeDeviceTest {
    @Test public void toolsRespectScopeAndFormatMarkdown()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="runtime-"+UUID.randomUUID()+".db";
        try(AssistantMemory m=new AssistantMemory(c,name);AssistantGitHub g=new AssistantGitHub()){
            m.addTurn("A","Gold test","visible response");m.addTurn("B","Gold test","private other account");
            AssistantRuntime r=new AssistantRuntime(g,()->null,m,"A","linear:BTCUSDT");
            JSONArray defs=r.definitions();assertEquals(1,defs.length());JSONObject ns=defs.getJSONObject(0);assertEquals("namespace",ns.getString("type"));assertEquals("enaverse",ns.getString("name"));
            Set<String> expectedTools=new HashSet<>(Arrays.asList("list_files","read_file","search_code","list_markets","get_market_data","get_regime","get_features","get_calculations","list_archived_markets","query_database","replay_m1","inspect_agents","get_system_health","search_memory","check_build","propose_patch"));
            JSONArray tools=ns.getJSONArray("tools");Set<String> actualTools=new HashSet<>();
            for(int i=0;i<tools.length();i++){JSONObject tool=tools.getJSONObject(i);assertTrue(actualTools.add(tool.getString("name")));assertTrue(tool.getBoolean("strict"));assertFalse(tool.getJSONObject("parameters").getBoolean("additionalProperties"));}
            assertEquals(expectedTools,actualTools);
            String result=r.execute("enaverse","search_memory",new JSONObject().put("query","Gold"));assertTrue(result.contains("visible response"));assertFalse(result.contains("private other account"));
            try{r.execute("foreign","search_memory",new JSONObject().put("query","Gold"));fail();}catch(SecurityException expected){}
            try{r.execute("enaverse","query_database",new JSONObject().put("market","").put("table","bars").put("before_ms",0).put("after_h",0).put("limit",10));fail();}catch(IllegalStateException expected){}
            try{r.execute("enaverse","propose_patch",new JSONObject().put("path","android/app/src/main/java/Example.java"));fail();}catch(SecurityException expected){}
            try{r.execute("enaverse","replay_m1",new JSONObject().put("market","").put("decision_ms",1000000).put("minutes",10));fail();}catch(IllegalStateException expected){}
            try{r.execute("enaverse","list_archived_markets",new JSONObject().put("after","").put("limit",10));fail();}catch(IllegalStateException expected){}
            try{r.execute("enaverse","get_features",new JSONObject().put("market",""));fail();}catch(IllegalStateException expected){}
            try{r.execute("enaverse","get_regime",new JSONObject().put("market",""));fail();}catch(IllegalStateException expected){}
            try{r.execute("enaverse","unknown_tool",new JSONObject());fail();}catch(SecurityException expected){}
            CharSequence formatted=AssistantMarkdown.render("**bold** and `code`");assertEquals("bold and code",formatted.toString());assertEquals(1,((Spanned)formatted).getSpans(0,formatted.length(),StyleSpan.class).length);
        }finally{c.deleteDatabase(name);}
    }
    @Test public void databaseCursorPreservesEveryForecastHorizon()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="runtime-store-"+UUID.randomUUID()+".db";long t=1800000000000L;String market="linear:BTCUSDT";
        try(Store s=new Store(c,name)){
            for(int i=0;i<5;i++)s.getWritableDatabase().execSQL("INSERT INTO forecast_points VALUES(?,?,?,?,?,?,?,?)",new Object[]{market,t,i+1,100,101,99,102,null});
            s.getWritableDatabase().execSQL("INSERT INTO forecast_points VALUES(?,?,?,?,?,?,?,?)",new Object[]{"spot:BTCUSDT",t,1,100,101,99,102,null});
            JSONObject p=s.assistantRows(market,"forecast_points",0,0,2);JSONArray rows=p.getJSONArray("rows");assertEquals(2,rows.length());assertEquals(1,rows.getJSONArray(0).getInt(1));assertTrue(rows.getJSONArray(0).isNull(6));
            p=s.assistantRows(market,"forecast_points",p.getLong("next_before_ms"),p.getInt("next_after_h"),2);assertEquals(3,p.getJSONArray("rows").getJSONArray(0).getInt(1));
            p=s.assistantRows(market,"forecast_points",p.getLong("next_before_ms"),p.getInt("next_after_h"),2);assertEquals(1,p.getJSONArray("rows").length());assertEquals(5,p.getJSONArray("rows").getJSONArray(0).getInt(1));
            try{s.assistantRows(market,"forecast_points; DROP TABLE bars",0,0,2);fail();}catch(IllegalArgumentException expected){}
            assertEquals(5,s.assistantRows(market,"forecast_points",0,0,20).getJSONArray("rows").length());
        }finally{c.deleteDatabase(name);}
    }
}
