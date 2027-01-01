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
 * Hot segments roll into verified compressed cold storage; no implied continuous tick history or independently verified predictive skill. */
public final class LivePressureArchive {
    public static final String DIR="live-pressure";
    public static final int CAP=72,MAX_SEGMENT_BYTES=512*1024;
    private static boolean segment(File f){return f.isFile()&&f.getName().matches("pressure-[0-9]+-[a-f0-9-]{36}(-[0-9]{3})?[.]jsonl");}
    static File nextSegment(File dir,String stem,int bytes,int cap)throws IOException{
        if(bytes<=0||bytes>cap)throw new IOException("Pressure row limit");
        for(int i=0;i<1000;i++){File f=new File(dir,stem+(i==0?"":String.format(Locale.US,"-%03d",i))+".jsonl");if(f.length()+bytes<=cap){if(f.length()==0)return f;try(RandomAccessFile r=new RandomAccessFile(f,"r")){r.seek(r.length()-1);if(r.read()==10)return f;}}}
        throw new IOException("Pressure segment count limit");
    }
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
        return warmMarkets(c,Collections.singletonList(market),before).get(market);
    }
    static final class ReplayRow {
        final JSONObject data;
        final ReplayTargets targets;
        ReplayRow(JSONObject j)throws JSONException{
            data=j;
            if(ReplayTargets.integer(j,"generation")<0||!(j.get("session") instanceof String))
                throw new JSONException("Invalid replay generation or session");
            targets=new ReplayTargets(j.getJSONObject("auto_scalp"),ReplayTargets.integer(j,"at"),j.optDouble("label_mid",Double.NaN));
            j.remove("auto_scalp");j.remove("flow_context");j.remove("depth_impact");j.remove("btc_link");j.remove("pair_context");
        }
    }
    /** One scan of shared files. Retain only the fields needed for replay, never entire prediction graphs. */
    public static Map<String,AutoScalp> warmMarkets(Context c,List<String> markets,long before)throws IOException{
        Map<String,AutoScalp> models=new LinkedHashMap<>();
        Map<String,TreeMap<Long,ReplayRow>> data=new HashMap<>();
        Map<String,Set<Long>> duplicateTimes=new HashMap<>();
        for(String market:markets){
            AutoScalp model;
            try{model=AutoScalpMemory.read(c,market,before);}catch(Exception ex){model=new AutoScalp();model.memoryRejected();}
            models.put(market,model);data.put(market,new TreeMap<>());duplicateTimes.put(market,new HashSet<>());
        }
        File dir=new File(c.getFilesDir(),DIR);File[] files=dir.listFiles(LivePressureArchive::segment);
        if(files==null)return models;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for(int i=Math.max(0,files.length-24);i<files.length;i++){
            File f=files[i];if(f.length()>MAX_SEGMENT_BYTES)continue;
            try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){
                String line;while((line=in.readLine())!=null){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Warm start interrupted");
                    try{
                        JSONObject j=new JSONObject(line);long at=j.getLong("at");String market=j.getString("market");
                        AutoScalp model=models.get(market);
                        if(model==null||j.getInt("schema")!=1||!LivePressure.VERSION.equals(j.getString("rule"))||at<=Math.max(0,model.restoredThrough())||at>=before||before-at>24L*60*60*1000)continue;
                        try{
                            ReplayRow row=new ReplayRow(j);
                            if(data.get(market).putIfAbsent(at,row)!=null)duplicateTimes.get(market).add(at);
                        }catch(JSONException|IllegalArgumentException invalid){
                            // Older evidence stays in the archive and is a hard replay boundary.
                            data.get(market).put(at,null);duplicateTimes.get(market).add(at);
                            model.memoryReplayIncomplete();
                        }
                    }catch(JSONException malformed){for(AutoScalp m:models.values())m.memoryReplayIncomplete();}
                }
            }catch(FileNotFoundException moved){if(f.exists())throw moved;for(AutoScalp m:models.values())m.memoryReplayIncomplete();}
        }
        for(String id:markets)replay(models.get(id),data.get(id),duplicateTimes.get(id));
        return models;
    }
    static void replay(AutoScalp model,TreeMap<Long,ReplayRow> rows,Set<Long> duplicates)throws IOException{
        String previous="";long gen=Long.MIN_VALUE;
        for(Map.Entry<Long,ReplayRow> entry:rows.entrySet()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Replay interrupted");
            ReplayRow row=entry.getValue();
            if(row==null||duplicates.contains(entry.getKey())){model.boundary();model.memoryReplayIncomplete();continue;}
            JSONObject j=row.data;
            long at=j.optLong("at"),g=j.optLong("generation",-1);String session=j.optString("session");
            if(session.isEmpty()||g<0){model.boundary();model.memoryReplayIncomplete();continue;}
            if(!session.equals(previous)||g!=gen){model.boundary();previous=session;gen=g;}
            try{
                AutoScalp.Sample sample=row.targets.kind==null?null:sample(j,at);
                if(sample!=null&&!sample.kind.name().equals(row.targets.kind))throw new JSONException("Sample mismatch");
                if(row.targets.interrupted)model.breakContinuity();
                model.step(at,sample,j.optDouble("label_mid",Double.NaN),true,null,row.targets);
            }catch(JSONException|IllegalArgumentException ex){model.boundary();model.memoryReplayIncomplete();}
        }
        model.boundary();
    }
    private static AutoScalp.Sample sample(JSONObject j,long at)throws JSONException{
        JSONArray windows=j.getJSONArray("windows");JSONObject w5=null,w15=null,w30=null;
        for(int i=0;i<windows.length();i++){
            JSONObject v=windows.getJSONObject(i);
            switch(v.getInt("seconds")){case 5:w5=v;break;case 15:w15=v;break;case 30:w30=v;break;default:break;}
        }
        long published=j.getLong("quote_published"),l1=j.getLong("l1_published");
        JSONObject meta=j.getJSONObject("quote_meta"),top=j.getJSONObject("l1_meta");
        if(w5==null||!w5.getBoolean("observed")||w5.getLong("trade_count")<5||w5.getLong("from")<=0
                ||w5.getLong("to")>at||w5.getLong("to")<w5.getLong("from")
                ||j.getLong("quote_age_ms")<0||j.getLong("quote_age_ms")>2000
                ||j.getLong("l1_age_ms")<0||j.getLong("l1_age_ms")>2000
                ||published!=meta.getLong("published")||l1!=top.getLong("published")
                ||published>meta.getLong("received")||meta.getLong("received")>at||at-published>2000
                ||l1>top.getLong("received")||top.getLong("received")>at||at-l1>2000
                ||meta.getDouble("bid")!=j.getDouble("bid")||meta.getDouble("ask")!=j.getDouble("ask")
                ||Math.abs(published-l1)>1500||"NO_DATA".equals(j.getString("state"))||"WARMING".equals(j.getString("state")))
            throw new JSONException("Invalid archived input");
        return new AutoScalp.Sample(at,j.getDouble("bid"),j.getDouble("ask"),j.getDouble("delta5"),j.getDouble("queue_l1"),
            LiveMarketState.Direction.valueOf(w5.getString("direction")),j.optDouble("delta15",Double.NaN),
            j.optDouble("delta30",Double.NaN),j.optBoolean("ofi_partial",true)?Double.NaN:j.optDouble("ofi_l50_60s",Double.NaN),
            w5.optDouble("change_bps",Double.NaN),w15==null?Double.NaN:w15.optDouble("change_bps",Double.NaN),
            w30==null?Double.NaN:w30.optDouble("change_bps",Double.NaN),j.optDouble("pair_basis_bps",Double.NaN),
            j.optDouble("pair_return_difference_bps",Double.NaN),j.optDouble("book_imbalance",Double.NaN));
    }
    public static void append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s)throws Exception{
        append(c,session,market,r,q,l1,s,null,-1);
    }
    private static Object pairContext(LiveCrossContext.Snapshot cross)throws JSONException{
        if(cross==null||cross.pair==null)return JSONObject.NULL;
        LiveCrossContext.Pair p=cross.pair;
        return new JSONObject().put("at",cross.at).put("closed_at",cross.closedAt).put("status",p.status.name()).put("spot",p.spot).put("perpetual",p.perpetual).put("basis_bps",finite(p.basisBps)).put("spot_return_3m",finite(p.spotReturn3)).put("perpetual_return_3m",finite(p.perpetualReturn3)).put("quote_skew_ms",p.quoteSkewMs).put("breadth_expected",cross.breadthExpected).put("breadth_observed",cross.breadthObserved).put("breadth",finite(cross.breadth));
    }
    private static Object quoteMeta(Market.Quote q)throws JSONException{
        if(q==null)return JSONObject.NULL;
        return new JSONObject().put("depth",q.depth).put("published",q.publishedAt).put("received",q.received).put("matching",q.matchingAt).put("sequence",q.sequence).put("update_id",q.updateId).put("sequence_reset_at",q.sequenceResetAt).put("bid",q.bid).put("ask",q.ask).put("imbalance",q.imbalance);
    }
    private static JSONObject forecast(AutoScalp.Forecast f)throws JSONException{
        JSONArray vector=new JSONArray(),terms=new JSONArray();for(double x:f.features())vector.put(x);for(double x:f.contributions())terms.put(x);
        JSONObject result=new JSONObject().put("ready",f.ready()).put("raw_estimate_bps",f.rawEstimateBps)
            .put("flow_outlook",f.outlook.json()).put("direction",f.direction())
            .put("weight",f.guard.weight).put("prior_matched_n",f.guard.count).put("prior_raw_mae",finite(f.guard.error))
            .put("prior_flat_mae",finite(f.guard.flat)).put("prior_supported",f.guard.supported).put("track",f.rolling?"ROLLING_DISPLAY":"NONOVERLAP_TRAIN").put("model",f.model).put("quality_state",f.qualityState).put("interval_scope",f.intervalScope).put("ridge_n",f.ridgeN).put("ridge_bps",finite(f.ridgeBps)).put("category_bps",f.categoryBps).put("features",vector).put("contribution_bps",terms).put("horizon_s",f.horizon).put("at",f.at).put("target",f.target).put("kind",f.kind.name()).put("sign",f.sign).put("anchor",f.anchor).put("estimate_bps",f.estimateBps).put("pooled_bps",f.pooledBps).put("radius_bps",finite(f.radiusBps)).put("category_n",f.categoryN).put("calibration_n",f.calibrationN);
        if(f.horizon==AutoScalp.PRIMARY){
            result.put("fast_used",f.fastUsed).put("fast_weight",f.fastWeight);
            if(f.fastUsed)result.put("slow_same_guard_bps",finite(f.slowGuardedBps));
        }
        if(f.adaptive!=null)result.put("adaptive",f.adaptive.json());
        if(f.specialists!=null)result.put("specialists",f.specialists.json());
        return result;
    }
    static JSONObject auto(AutoScalp.Frame f)throws JSONException{
        JSONArray decisions=new JSONArray(),active=new JSONArray(),outcomes=new JSONArray(),scores=new JSONArray(),events=new JSONArray();
        for(ScalpTimeline.Event e:f.newEvents)events.put(new JSONObject().put("at",e.at).put("type",e.type.name()).put("reason",e.reason).put("price",finite(e.price)).put("side",e.side).put("previous_origin",e.previousOrigin).put("previous_bps",finite(e.previousBps)).put("next_bps",finite(e.nextBps)).put("quantity",finite(e.quantity)));
        for(AutoScalp.Forecast a:f.decisions)decisions.put(forecast(a));
        for(AutoScalp.Forecast a:f.active)active.put(forecast(a));
        for(AutoScalp.Outcome a:f.outcomes){
            JSONObject row=new JSONObject().put("forecast",forecast(a.forecast)).put("observed_at",a.at).put("status",a.status).put("actual_bps",finite(a.actualBps));
            if(a.matured()){
                double diff=a.forecast.estimateBps-a.actualBps;
                row.put("target_quote",quoteMeta(a.targetQuote)).put("target_delay_ms",a.targetQuote.received-a.forecast.target)
                    .put("poll_delay_ms",a.at-a.forecast.target).put("error_bps",diff)
                    .put("absolute_error_bps",Math.abs(diff)).put("flat_error_bps",Math.abs(a.actualBps))
                    .put("inside_interval",a.forecast.ready()?Math.abs(diff)<=a.forecast.radiusBps:JSONObject.NULL);
            }
            outcomes.put(row);
        }
        for(int i=0;i<f.scores.size();i++){AutoScalp.Score a=f.scores.get(i);scores.put(new JSONObject().put("horizon_s",AutoScalp.HORIZONS[i]).put("n",a.n).put("missing",a.missing).put("eligible_mae_bps",finite(a.eligibleMae)).put("eligible_raw_mae_bps",finite(a.eligibleRawMae)).put("eligible_flat_mae_bps",finite(a.eligibleFlatMae)).put("range_n",a.rangeN).put("hits",a.hits).put("mae",finite(a.modelMae)).put("zero_mae",finite(a.zeroMae)).put("pooled_mae",finite(a.pooledMae)).put("ridge_train_n",a.ridgeTrainN).put("ridge_cal_n",a.ridgeCalN).put("ridge_matched_n",a.ridgeMatchedN).put("ridge_mae",finite(a.ridgeMae)).put("ridge_category_mae",finite(a.ridgeCategoryMae)).put("ridge_zero_mae",finite(a.ridgeZeroMae)));}
        return new JSONObject().put("version",AutoScalp.VERSION).put("policy",AutoScalp.POLICY).put("label_policy",TargetQuotes.POLICY).put("scope","SHADOW_UNVALIDATED")
            .put("live_adaptation",AutoScalpAudit.adaptation(f.adaptation)).put("kind",f.kind==null?JSONObject.NULL:f.kind.name()).put("sign",f.sign).put("decisions",decisions).put("active",active).put("outcomes",outcomes).put("session_scores",scores).put("timeline_events",events).put("recent_monitor",new JSONObject().put("state",f.qualityState).put("n",f.recentN).put("kind_n",f.recentKindN).put("kind_ridge_mae",finite(f.kindRidgeMae)).put("kind_category_mae",finite(f.kindCategoryMae)).put("kind_zero_mae",finite(f.kindZeroMae)).put("ridge_mae",finite(f.recentRidgeMae)).put("category_mae",finite(f.recentCategoryMae)).put("zero_mae",finite(f.recentZeroMae)).put("interval_n",f.recentIntervalN).put("hits",f.recentHits)).put("rolling_display_score",new JSONObject().put("scope","OVERLAPPING_NOT_INDEPENDENT").put("n",f.rollingMatured).put("missing",f.rollingMissing).put("mae",finite(f.rollingMae)));
    }
    public static void append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation)throws Exception{
        append(c,session,market,r,q,l1,s,frame,generation,null,Double.NaN);
    }
    public static boolean append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation,LiveCrossContext.Snapshot cross,double labelMid)throws Exception{
        return append(c,session,market,r,q,l1,s,frame,generation,cross,labelMid,null);
    }
    public static boolean append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation,LiveCrossContext.Snapshot cross,double labelMid,MarketLinkStudy.Result btcLink)throws Exception{
        return append(c,session,market,r,q,l1,s,frame,generation,cross,labelMid,btcLink,null);
    }
    public static boolean append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation,LiveCrossContext.Snapshot cross,double labelMid,MarketLinkStudy.Result btcLink,DepthImpact.Result impact)throws Exception{
        return append(c,session,market,r,q,l1,s,frame,generation,cross,labelMid,btcLink,impact,null,null);
    }
    public static boolean append(Context c,String session,String market,LivePressure.Result r,Market.Quote q,Market.Quote l1,LiveMarketState.Snapshot s,AutoScalp.Frame frame,long generation,LiveCrossContext.Snapshot cross,double labelMid,MarketLinkStudy.Result btcLink,DepthImpact.Result impact,AutoScalpAudit.InputGap gap,FlowContext.Snapshot context)throws Exception{
        if(!Market.validId(market)||!session.matches("[a-f0-9-]{36}")||r.at<=0||Thread.currentThread().isInterrupted())throw new IOException("Invalid or interrupted capture");
        File dir=new File(c.getFilesDir(),DIR);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create pressure archive");
        if(!DeviceBudget.canArchive(DeviceBudget.usableBytes(dir),false))throw new IOException("Low free storage");
        JSONObject data=row(session,market,r,q,l1,s);
        if(impact!=null)data.put("depth_impact",impact.json());
        if(context!=null){
            if(context.at!=r.at||context.generation!=generation)throw new IOException("Wrong flow context");
            data.put("flow_context",context.json());
        }
        if(frame!=null)data.put("input_gap",frame.kind!=null?JSONObject.NULL:(gap==null?AutoScalpAudit.InputGap.UNKNOWN:gap).name());
        data.put("btc_link",btcLink==null?JSONObject.NULL:btcLink.json());
        data.put("quote_meta",quoteMeta(q)).put("l1_meta",quoteMeta(l1));
        if(frame!=null){LiveCrossContext.Pair pair=cross!=null&&cross.at==r.at&&cross.pair!=null&&cross.pair.status==LiveCrossContext.PairStatus.AVAILABLE?cross.pair:null;
            data.put("pair_context",pairContext(cross)).put("label_mid",finite(labelMid)).put("book_imbalance",q!=null&&q.depth==50?finite(q.imbalance):JSONObject.NULL).put("pair_basis_bps",pair==null?JSONObject.NULL:finite(pair.basisBps)).put("pair_return_difference_bps",pair==null?JSONObject.NULL:finite(pair.perpetualReturn3-pair.spotReturn3));}
        if(frame!=null){
            long attempt=System.currentTimeMillis();
            if(frame.at!=r.at||frame.replay||attempt<r.at||attempt-r.at>2000)throw new IOException("AutoScalp clock / stale decision");
            data.put("generation",generation).put("auto_archive_attempt_at",attempt).put("auto_scalp",auto(frame));
        }
        byte[] line=(data.toString()+"\n").getBytes(StandardCharsets.UTF_8);
        File file=nextSegment(dir,"pressure-"+(r.at/300000)+"-"+session,line.length,MAX_SEGMENT_BYTES);
        try(FileOutputStream out=new FileOutputStream(file,true)){out.write(line);}
        return true;
    }
    /** Maintenance lane only. Never compact a current or immediately previous bucket. */
    public static String compact(Context c,long now)throws IOException{
        File dir=new File(c.getFilesDir(),DIR);if(!dir.exists())return "EMPTY";
        File[] entries=dir.listFiles(LivePressureArchive::segment);if(entries==null)throw new IOException("Pressure listing");
        if(entries.length<=CAP)return "HOT "+entries.length;
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).thenComparing(File::getName));
        for(File f:entries){
            long bucket=Long.parseLong(f.getName().split("-")[1]);
            if(bucket>=now/300000-1)continue;
            return LongTermEvidence.preserve(c,"pressure",f)?"COMPACTED "+f.getName():"RETAINED_SOURCE "+f.getName();
        }
        return "WAIT_SEALED "+entries.length;
    }
}
