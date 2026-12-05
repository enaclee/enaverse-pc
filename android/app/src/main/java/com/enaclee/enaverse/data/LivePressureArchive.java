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
    public static void append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s)throws Exception{
        if(!session.matches("[a-f0-9-]{36}")||r.at<=0||Thread.currentThread().isInterrupted())throw new IOException("Invalid or interrupted capture");
        File dir=new File(c.getFilesDir(),DIR);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create pressure archive");
        if(dir.getUsableSpace()<256L*1024*1024)throw new IOException("Low free storage");
        byte[] line=(row(session,market,r,q,l1,s).toString()+"\n").getBytes(StandardCharsets.UTF_8);
        File file=new File(dir,"pressure-"+(r.at/300000)+"-"+session+".jsonl");
        if(file.length()+line.length>MAX_SEGMENT_BYTES)throw new IOException("Pressure segment limit");
        try(FileOutputStream out=new FileOutputStream(file,true)){out.write(line);}
        File[] entries=dir.listFiles(f->f.isFile()&&f.getName().matches("pressure-[0-9]+-[a-f0-9-]{36}[.]jsonl"));
        if(entries==null)throw new IOException("Cannot enumerate pressure archive");
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for(int i=0;i<entries.length-CAP;i++)if(!entries[i].delete())throw new IOException("Pressure retention failed");
    }
}
