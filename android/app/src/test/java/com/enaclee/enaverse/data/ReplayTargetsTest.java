package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReplayTargetsTest {
    private static final long T=1_800_000_000_000L;
    private static JSONObject row(long at,AutoScalp.Frame f)throws Exception{
        JSONObject meta=new JSONObject().put("published",at).put("received",at).put("bid",99.99).put("ask",100.01);
        JSONObject w=new JSONObject().put("seconds",5).put("observed",true).put("trade_count",6)
            .put("from",at-5000).put("to",at).put("direction","UP");
        return new JSONObject().put("auto_scalp",LivePressureArchive.auto(f)).put("at",at)
            .put("generation",1).put("session","fixture").put("label_mid",100).put("bid",99.99).put("ask",100.01)
            .put("quote_meta",meta).put("l1_meta",meta).put("quote_published",at).put("l1_published",at)
            .put("l1_age_ms",0).put("quote_age_ms",0).put("windows",new JSONArray().put(w))
            .put("delta5",.8).put("queue_l1",.8).put("state","ALIGNED");
    }
    private static List<JSONObject> capture()throws Exception{
        AutoScalp m=new AutoScalp();List<JSONObject> rows=new ArrayList<>();
        for(long at=T;at<=T+60000;at+=5000){
            AutoScalp.Sample s=new AutoScalp.Sample(at,99.99,100.01,.8,.8,LiveMarketState.Direction.UP);
            Market.Quote q=new Market.Quote(at,at,100.99,101.01,.1);
            AutoScalp.Frame frame=m.step(at,s,100,false,null,f->q);
            rows.add(new JSONObject(row(at,frame).toString()));
        }
        return rows;
    }
    private static int train(List<JSONObject> rows,Set<Long> duplicates)throws Exception{
        TreeMap<Long,LivePressureArchive.ReplayRow> input=new TreeMap<>();
        for(JSONObject j:rows)input.put(j.getLong("at"),new LivePressureArchive.ReplayRow(new JSONObject(j.toString())));
        AutoScalp m=new AutoScalp();LivePressureArchive.replay(m,input,duplicates);
        AutoScalp.Frame f=m.step(T+65000,null,false);
        assertEquals(0,f.scores.get(2).n);assertEquals(0,f.rollingMatured);
        return f.scores.get(2).ridgeTrainN;
    }
    private static JSONObject minute(List<JSONObject> rows)throws Exception {
        JSONArray list=rows.get(12).getJSONObject("auto_scalp").getJSONArray("outcomes");
        for(int i=0;i<list.length();i++){
            JSONObject o=list.getJSONObject(i),f=o.getJSONObject("forecast");
            if(f.getInt("horizon_s")==60&&"NONOVERLAP_TRAIN".equals(f.getString("track")))return o;
        }
        throw new AssertionError();
    }
    @Test public void replayUsesRecordedQuoteAndDecisionAndRejectsBrokenContinuity()throws Exception{
        List<JSONObject> rows=capture();
        JSONObject o=minute(rows);
        assertEquals(Market.bps(101,100),o.getDouble("actual_bps"),1e-8);
        assertEquals(101.01,o.getJSONObject("target_quote").getDouble("ask"),0);
        assertEquals(1,train(rows,Collections.emptySet()));
        assertEquals(0,train(rows,Collections.singleton(T+30000)));
        rows.get(12).put("generation",2);
        assertEquals(0,train(rows,Collections.emptySet()));
        rows.get(12).put("generation",1);
        o.getJSONObject("forecast").put("track","ROLLING_DISPLAY");
        assertEquals(0,train(rows,Collections.emptySet()));
    }
    @Test public void validTargetSurvivesMissingFeaturesAtPoll()throws Exception{
        List<JSONObject> rows=capture();
        JSONObject last=rows.get(12),auto=last.getJSONObject("auto_scalp");
        auto.put("kind",JSONObject.NULL).put("decisions",new JSONArray());
        last.put("label_mid",JSONObject.NULL).put("quote_meta",JSONObject.NULL).put("state","NO_DATA");
        assertEquals(1,train(rows,Collections.emptySet()));
    }
    @Test public void legacyAndCorruptOutcomesFailClosed()throws Exception{
        for(String bad:new String[]{"policy","version","time","missing","actual","received","fractional","string"}){
            List<JSONObject> rows=capture();
            JSONObject auto=rows.get(12).getJSONObject("auto_scalp"),o=minute(rows),q=o.getJSONObject("target_quote");
            switch(bad){
                case "policy":auto.remove("label_policy");break;
                case "version":auto.put("version","autoscalp-minute-memory-v3");break;
                case "time":q.put("published",T+58500);break;
                case "fractional":q.put("published",T+60000+.5);break;
                case "string":q.put("received",Long.toString(T+60000));break;
                case "received":q.put("received",T+60001);break;
                case "missing":o.remove("target_quote");break;
                case "actual":o.put("actual_bps",0);break;
            }
            try{train(rows,Collections.emptySet());fail(bad);}catch(JSONException expected){}
        }
    }
}
