package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Session accounting independent of the sampled archive; counters survive individual write failures in RAM. */
public final class AutoScalpAudit {
    private static final int CAP=128,PENDING_CAP=1024;
    private final Map<String,Long> lastByMarket=new HashMap<>();
    private final String session;
    private final long started;
    private long attempts,saved,failed,skipped,missingSlots,clockRegressions,invalidInputs,memoryFailed,memorySaved,first=-1,last=-1,evictedErrors,pendingEvicted,retentionWarnings,decisions,outcomes,orphanOutcomes;
    private final ArrayDeque<JSONObject> failures=new ArrayDeque<>(),chartSamples=new ArrayDeque<>();
    private final LinkedHashMap<String,JSONObject> pending=new LinkedHashMap<>();
    private final LatencyWindow captureLatency=new LatencyWindow(128);
    public AutoScalpAudit(String session,long started){this.session=session;this.started=started;}
    public synchronized void attempt(long at){attempt("legacy-selected",at);}
    public synchronized void attempt(String market,long at){
        attempts++;if(first<0)first=at;
        Long prior=lastByMarket.put(market,at);
        if(prior!=null){if(at<prior)clockRegressions++;else missingSlots+=Math.max(0,at/5000-prior/5000-1);}
        last=at;
    }
    public synchronized void skip(){skipped++;}
    private static String key(String market,AutoScalp.Forecast f){return market+":"+f.horizon+":"+f.at+":"+f.rolling;}
    public synchronized void saved(String market,long generation,AutoScalp.Frame frame,long duration,boolean retentionWarning){
        saved++;captureLatency.add(Math.max(0,duration));if(frame.kind==null)invalidInputs++;if(retentionWarning)retentionWarnings++;
        try{
            for(AutoScalp.Outcome o:frame.outcomes){outcomes++;if(pending.remove(key(market,o.forecast))==null)orphanOutcomes++;}
            for(AutoScalp.Forecast f:frame.decisions){
                decisions++;pending.put(key(market,f),new JSONObject().put("market",market).put("generation",generation).put("origin",f.at).put("target",f.target).put("horizon_s",f.horizon).put("track",f.rolling?"ROLLING_DISPLAY":"NONOVERLAP_TRAIN").put("model",f.model).put("ready",f.ready()));
                if(pending.size()>PENDING_CAP){pending.remove(pending.keySet().iterator().next());pendingEvicted++;}
            }
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    public synchronized void failure(long at,String market,long generation,String stage,Exception ex){
        if(stage.equals("MEMORY"))memoryFailed++;else if(!stage.equals("POST_ARCHIVE"))failed++;
        try{JSONObject j=new JSONObject().put("at",at).put("market",market).put("generation",generation).put("stage",stage).put("error_class",ex.getClass().getSimpleName());
            // Do not store exception messages: they may contain local paths or server payloads.
            failures.addLast(j);if(failures.size()>CAP){failures.removeFirst();evictedErrors++;}
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    public synchronized void memorySaved(){memorySaved++;}
    public synchronized void chart(JSONObject metrics){
        if(metrics==null)return;
        try{
            JSONObject row=new JSONObject();
            for(String key:new String[]{"captured_ms","market","auto_draw_market","auto_draw_at","auto_draw_origin","auto_draw_state","auto_event_markers","interval_seconds","scalp_enabled","scenario_layer","live_viewport","expanded","dark","visible_bars","width_px","height_px","p95_ns"})if(metrics.has(key))row.put(key,metrics.get(key));
            chartSamples.addLast(row);if(chartSamples.size()>120)chartSamples.removeFirst();
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    public synchronized JSONObject json(long at)throws JSONException{
        JSONArray p=new JSONArray(),f=new JSONArray(),charts=new JSONArray();for(JSONObject x:pending.values())p.put(x);for(JSONObject x:failures)f.put(x);for(JSONObject x:chartSamples)charts.put(x);
        return new JSONObject().put("schema","autoscalp-session-audit-v1").put("session",session).put("started_at",started).put("captured_at",at)
            .put("attempts",attempts).put("saved",saved).put("failed",failed).put("skipped_after_start",skipped).put("in_flight_or_unaccounted",Math.max(0,attempts-saved-failed-skipped))
            .put("first_attempt",first).put("last_attempt",last).put("uncaptured_intervening_5s_buckets",missingSlots).put("clock_regressions",clockRegressions)
            .put("invalid_input_rows",invalidInputs).put("memory_saved",memorySaved).put("memory_failed",memoryFailed).put("retention_warnings",retentionWarnings)
            .put("decisions",decisions).put("outcomes",outcomes).put("outcomes_without_tracked_decision",orphanOutcomes).put("unresolved_count",pending.size()).put("unresolved_tracking_evicted",pendingEvicted)
            .put("unresolved",p).put("recent_chart_samples",charts).put("recent_failures",f).put("failure_events_evicted",evictedErrors).put("capture_latency",captureLatency.snapshot().json())
            .put("scope","session only; unresolved is not a forecast error; missing buckets counted per market; buckets are not independent samples");
    }
}
