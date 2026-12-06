package com.enaclee.enaverse.data;

import android.content.Context;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded sampled decision-time observations for later independent testing.
 * Appends off the feed/UI thread. A killed process may leave a truncated final JSONL line; readers must reject it.
 * Retention is rolling; no implied continuous tick history or independently verified predictive skill. */
public final class LivePressureArchive {
    public static final String DIR="live-pressure";
    public static final int CAP=72,MAX_SEGMENT_BYTES=256*1024;
    private LivePressureArchive(){}
    private static Object finite(double x){return Double.isFinite(x)?x:JSONObject.NULL;}
    public static JSONObject row(String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s)throws JSONException{
        JSONArray windows=new JSONArray();
        for(LiveMarketState.Window w:s.windows)windows.put(new JSONObject().put("seconds",w.seconds).put("from",w.from).put("to",w.to).put("direction",w.direction.name()).put("change_bps",finite(w.changeBps)).put("trade_count",w.tradeCount).put("observed",w.tradeObserved).put("buy",finite(w.buyNotional)).put("sell",finite(w.sellNotional)));
        return new JSONObject().put("schema",1).put("session",session).put("market",market).put("build",BuildConfig.SOURCE_SHA).put("rule",LivePressure.VERSION).put("at",r.at).put("state",r.state.name()).put("scope","OBSERVATION_UNVALIDATED").put("delta5",finite(r.delta5)).put("delta15",finite(r.delta15)).put("delta30",finite(r.delta30)).put("queue_l1",finite(r.queue)).put("weighted_mid",finite(r.microprice)).put("spread_bps",finite(r.spreadBps)).put("ofi_l50_60s",finite(r.ofi)).put("ofi_partial",r.ofiPartial).put("quote_age_ms",r.quoteAgeMs).put("l1_age_ms",r.l1AgeMs).put("bid",q==null?JSONObject.NULL:finite(q.bid)).put("ask",q==null?JSONObject.NULL:finite(q.ask)).put("quote_published",q==null?JSONObject.NULL:q.publishedAt).put("l1_published",l1==null?JSONObject.NULL:l1.publishedAt).put("windows",windows);
    }
    /** Warm-start from bounded earlier raw observations, never counted as live validation.
     * Each recorded session/generation is separate. A missing or malformed row breaks continuity. */
    public static AutoScalp warmStart(Context c,String market,long before,String currentSession)throws IOException{
        AutoScalp model=new AutoScalp();File dir=new File(c.getFilesDir(),DIR);
        File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("pressure-[0-9]+-[a-f0-9-]{36}[.]jsonl"));
        if(files==null)return model;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        TreeMap<Long,JSONObject> rows=new TreeMap<>();Set<Long> duplicates=new HashSet<>();
        for(int i=Math.max(0,files.length-24);i<files.length;i++){
            File f=files[i];if(f.length()>MAX_SEGMENT_BYTES||Thread.currentThread().isInterrupted())continue;
            try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){
                String line;while((line=in.readLine())!=null){
                    try{JSONObject j=new JSONObject(line);long at=j.getLong("at");
                        if(j.getInt("schema")!=1||!LivePressure.VERSION.equals(j.getString("rule"))||!market.equals(j.getString("market"))||currentSession.equals(j.getString("session"))||at<=0||at>=before||before-at>24L*60*60*1000)continue;
                        if(rows.putIfAbsent(at,j)!=null)duplicates.add(at);
                    }catch(JSONException ex){/* Missing observations are never filled. */}
                }
            }
        }
        String previous="";long gen=Long.MIN_VALUE;
        for(JSONObject j:rows.values()){
            long at=j.optLong("at"),g=j.optLong("generation",-1);String session=j.optString("session");
            if(!session.equals(previous)||g!=gen){model.boundary();previous=session;gen=g;}
            AutoScalp.Sample sample=null;
            try{
                JSONArray w=j.getJSONArray("windows");JSONObject w5=null;for(int i=0;i<w.length();i++)if(w.getJSONObject(i).getInt("seconds")==5)w5=w.getJSONObject(i);
                if(!duplicates.contains(at)&&(!j.has("auto_scalp")||!j.getJSONObject("auto_scalp").isNull("kind"))&&w5!=null&&w5.getBoolean("observed")&&w5.getLong("trade_count")>=5&&w5.getLong("from")>0&&w5.getLong("to")<=at&&w5.getLong("to")>=w5.getLong("from")&&j.getLong("quote_age_ms")>=0&&j.getLong("quote_age_ms")<=2000&&j.getLong("l1_age_ms")>=0&&j.getLong("l1_age_ms")<=2000&&j.getLong("quote_published")<=at&&j.getLong("l1_published")<=at&&Math.abs(j.getLong("quote_published")-j.getLong("l1_published"))<=1500&&!j.getString("state").equals("NO_DATA")&&!j.getString("state").equals("WARMING"))
                    sample=new AutoScalp.Sample(at,j.getDouble("bid"),j.getDouble("ask"),j.getDouble("delta5"),j.getDouble("queue_l1"),LiveMarketState.Direction.valueOf(w5.getString("direction")));
            }catch(JSONException|IllegalArgumentException ex){sample=null;}
            model.step(at,sample,true);
        }
        model.boundary();return model;
    }
    public static void append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s)throws Exception{
        append(c,session,market,r,q,l1,s,null,-1);
    }
    private static JSONObject forecast(AutoScalp.Forecast f)throws JSONException{
        return new JSONObject().put("horizon_s",f.horizon).put("at",f.at).put("target",f.target).put("kind",f.kind.name()).put("sign",f.sign).put("anchor",f.anchor).put("estimate_bps",f.estimateBps).put("pooled_bps",f.pooledBps).put("radius_bps",finite(f.radiusBps)).put("category_n",f.categoryN).put("calibration_n",f.calibrationN);
    }
    private static JSONObject auto(AutoScalp.Frame f)throws JSONException{
        JSONArray decisions=new JSONArray(),active=new JSONArray(),outcomes=new JSONArray(),scores=new JSONArray();
        for(AutoScalp.Forecast a:f.decisions)decisions.put(forecast(a));
        for(AutoScalp.Forecast a:f.active)active.put(forecast(a));
        for(AutoScalp.Outcome a:f.outcomes)outcomes.put(new JSONObject().put("forecast",forecast(a.forecast)).put("observed_at",a.at).put("status",a.status).put("actual_bps",finite(a.actualBps)));
        for(int i=0;i<f.scores.size();i++){AutoScalp.Score a=f.scores.get(i);scores.put(new JSONObject().put("horizon_s",AutoScalp.HORIZONS[i]).put("n",a.n).put("missing",a.missing).put("range_n",a.rangeN).put("hits",a.hits).put("mae",finite(a.modelMae)).put("zero_mae",finite(a.zeroMae)).put("pooled_mae",finite(a.pooledMae)));}
        return new JSONObject().put("version",AutoScalp.VERSION).put("scope","SHADOW_UNVALIDATED").put("kind",f.kind==null?JSONObject.NULL:f.kind.name()).put("sign",f.sign).put("decisions",decisions).put("active",active).put("outcomes",outcomes).put("session_scores",scores);
    }
    public static void append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation)throws Exception{
        if(!session.matches("[a-f0-9-]{36}")||r.at<=0||Thread.currentThread().isInterrupted())throw new IOException("Invalid or interrupted capture");
        File dir=new File(c.getFilesDir(),DIR);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create pressure archive");
        if(dir.getUsableSpace()<256L*1024*1024)throw new IOException("Low free storage");
        JSONObject data=row(session,market,r,q,l1,s);
        if(frame!=null){
            long attempt=System.currentTimeMillis();
            if(frame.at!=r.at||frame.replay||attempt<r.at||attempt-r.at>2000)throw new IOException("AutoScalp clock / stale decision");
            data.put("generation",generation).put("auto_archive_attempt_at",attempt).put("auto_scalp",auto(frame));
        }
        byte[] line=(data.toString()+"\n").getBytes(StandardCharsets.UTF_8);
        File file=new File(dir,"pressure-"+(r.at/300000)+"-"+session+".jsonl");
        if(file.length()+line.length>MAX_SEGMENT_BYTES)throw new IOException("Pressure segment limit");
        try(FileOutputStream out=new FileOutputStream(file,true)){out.write(line);}
        File[] entries=dir.listFiles(f->f.isFile()&&f.getName().matches("pressure-[0-9]+-[a-f0-9-]{36}[.]jsonl"));
        if(entries==null)throw new IOException("Cannot enumerate pressure archive");
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for(int i=0;i<entries.length-CAP;i++)if(!entries[i].delete())throw new IOException("Pressure retention failed");
    }
}
