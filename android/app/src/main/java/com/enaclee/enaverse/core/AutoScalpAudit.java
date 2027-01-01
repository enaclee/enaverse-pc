package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Session accounting independent of the sampled archive; counters survive individual write failures in RAM. */
public final class AutoScalpAudit {
    private static final int CAP=128,PENDING_CAP=1024;
    private final Map<String,Long> lastByMarket=new HashMap<>();
    // Aggregate live labels independently from overlapping screen updates and replay.
    private static final class Results{
        long n,missing,ready,hits,closer,worse;
        double abs,base,signed,raw;long reduced;
        long shadowN,up,down,neutral,matchedDirection;
        double shadowAbs,shadowFlat,shadowCurrent;
        long blendedN;
        double blendedError,slowSameGuardError,blendedFlatError;
        long adaptiveN;
        double adaptiveError,adaptiveCurrent,adaptiveFlat;
        final Map<String,Integer> choices=new TreeMap<>();
        final Map<String,Integer> reasons=new TreeMap<>();
        void observe(AutoScalp.Outcome o){
            if(!o.matured()){
                missing++;reasons.merge(o.status,1,Integer::sum);return;
            }
            n++;
            if(!o.forecast.ready())return;
            ready++;double diff=o.forecast.estimateBps-o.actualBps,err=Math.abs(diff),zero=Math.abs(o.actualBps);
            abs+=err;base+=zero;signed+=diff;raw+=Math.abs(o.forecast.rawEstimateBps-o.actualBps);
            if(o.forecast.guard.weight<1)reduced++;
            if(o.forecast.fastUsed){
                blendedN++;
                blendedError+=err;
                slowSameGuardError+=Math.abs(o.forecast.slowGuardedBps-o.actualBps);
                blendedFlatError+=zero;
            }
            int direction=o.forecast.direction();
            if(direction==0)neutral++;
            else{
                if(direction>0)up++;else down++;
                if(direction==o.forecast.outlook.side(o.actualBps))matchedDirection++;
            }
            MinuteContest.Ticket ticket=o.forecast.adaptive;
            if(ticket!=null){
                adaptiveN++;adaptiveError+=Math.abs(ticket.estimateBps-o.actualBps);
                adaptiveCurrent+=err;adaptiveFlat+=zero;choices.merge(ticket.selected.name(),1,Integer::sum);
            }
            double median=o.forecast.outlook.medianBps;
            if(Double.isFinite(median)){
                shadowN++;shadowAbs+=Math.abs(median-o.actualBps);shadowFlat+=zero;shadowCurrent+=err;
            }
            if(err<=o.forecast.radiusBps)hits++;
            if(err<zero)closer++;else if(err>zero)worse++;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("matured",n).put("missing",missing).put("missing_reasons",new JSONObject(reasons))
                .put("eligible",ready).put("interval_hits",hits).put("closer_than_flat",closer).put("worse_than_flat",worse)
                .put("direction_up",up).put("direction_down",down).put("no_direction",neutral)
                .put("direction_correct_beyond_origin_spread",matchedDirection)
                .put("blended_n",blendedN)
                .put("blended_mae_bps",blendedN==0?JSONObject.NULL:blendedError/blendedN)
                .put("matched_slow_same_guard_mae_bps",blendedN==0?JSONObject.NULL:slowSameGuardError/blendedN)
                .put("matched_blended_flat_mae_bps",blendedN==0?JSONObject.NULL:blendedFlatError/blendedN)
                .put("adaptive_n",adaptiveN).put("adaptive_selected",new JSONObject(choices))
                .put("adaptive_mae_bps",adaptiveN==0?JSONObject.NULL:adaptiveError/adaptiveN)
                .put("adaptive_matched_current_mae_bps",adaptiveN==0?JSONObject.NULL:adaptiveCurrent/adaptiveN)
                .put("adaptive_matched_flat_mae_bps",adaptiveN==0?JSONObject.NULL:adaptiveFlat/adaptiveN)
                .put("median_shadow_n",shadowN).put("median_shadow_mae_bps",shadowN==0?JSONObject.NULL:shadowAbs/shadowN)
                .put("median_matched_flat_mae_bps",shadowN==0?JSONObject.NULL:shadowFlat/shadowN)
                .put("median_matched_current_mae_bps",shadowN==0?JSONObject.NULL:shadowCurrent/shadowN)
                .put("reduced_weight",reduced).put("raw_mae_bps",ready==0?JSONObject.NULL:raw/ready)
                .put("mae_bps",ready==0?JSONObject.NULL:abs/ready).put("flat_mae_bps",ready==0?JSONObject.NULL:base/ready)
                .put("bias_estimate_minus_actual_bps",ready==0?JSONObject.NULL:signed/ready);
        }
    }
    private static Object finite(double value){return Double.isFinite(value)?value:JSONObject.NULL;}
    /** Pre-update raw comparisons from the live segment, separate from errors on ready forecasts. */
    public static JSONObject adaptation(MinuteRidge.Adaptation a)throws JSONException{
        return new JSONObject().put("model",MinuteRidge.VERSION).put("state",a.state)
            .put("updates",a.updates).put("paired_n",a.checked).put("required",a.required)
            .put("slow_mae_bps",finite(a.slowMae)).put("fast_mae_bps",finite(a.fastMae))
            .put("blend_mae_bps",finite(a.blendMae)).put("flat_mae_bps",finite(a.flatMae))
            .put("candidate_fast_weight",a.fastWeight).put("switches",a.switches)
            .put("last_label_received_ms",a.lastUpdate>0?a.lastUpdate:JSONObject.NULL);
    }
    /** First observed blocking condition. One reason per suppressed sample, separate from missing labels. */
    public enum InputGap { INSTRUMENT_UNCONFIRMED, INGRESS_GAP, UNCERTAIN_TRADES, NO_FRESH_QUOTE, L1_UNAVAILABLE_OR_SKEWED, TOO_FEW_TRADES, INCOMPLETE_WINDOW, INVALID_FEATURES, UNKNOWN }
    public static InputGap inputGap(boolean confirmed,boolean blocked,boolean uncertain,LivePressure.Result r){
        if(!confirmed)return InputGap.INSTRUMENT_UNCONFIRMED;
        if(blocked)return InputGap.INGRESS_GAP;
        if(uncertain)return InputGap.UNCERTAIN_TRADES;
        if(r==null||r.state==LivePressure.State.NO_DATA||r.quoteAgeMs<0||r.quoteAgeMs>2000)return InputGap.NO_FRESH_QUOTE;
        if(r.l1AgeMs<0||r.l1AgeMs>2000)return InputGap.L1_UNAVAILABLE_OR_SKEWED;
        if(r.trades5<LivePressure.MIN_TRADES)return InputGap.TOO_FEW_TRADES;
        return r.state==LivePressure.State.WARMING?InputGap.INCOMPLETE_WINDOW:InputGap.INVALID_FEATURES;
    }
    private static final class Stats{
        long rows,noInput,storage,resources,gaps,maxGap,prior=-1,failed,checkpoints,drawCount;
        final Results drawn=new Results();
        final ArrayDeque<Long> origins=new ArrayDeque<>();
        final LinkedHashSet<Long> awaiting=new LinkedHashSet<>();
        String state="NO_DATA",memory="NOT_LOADED",lastReason="STARTING";
        int trained,calibrated;
        final Results independent=new Results(),rolling=new Results(),short15=new Results(),short30=new Results();
        final Map<String,Results> byKind=new TreeMap<>();
        final Map<String,Integer> inputGaps=new TreeMap<>();
        final Map<String,Results> byModel=new TreeMap<>(),byRegime=new TreeMap<>();
        MinuteSpecialists.Ticket lastSpecialists;
        MinuteRidge.Adaptation lastAdaptation;
        MinuteContest.Ticket lastTicket;long lastOrigin;
        void accept(AutoScalp.Frame frame,InputGap gap){
            rows++;
            lastReason=frame.kind==null?(gap==null?InputGap.UNKNOWN:gap).name():"AVAILABLE";
            if(frame.kind==null){noInput++;inputGaps.merge((gap==null?InputGap.UNKNOWN:gap).name(),1,Integer::sum);}
            if(prior>=0){long dt=frame.at-prior;if(dt>AutoScalp.MAX_GAP)gaps++;maxGap=Math.max(maxGap,dt);}
            prior=frame.at;state=frame.qualityState;lastAdaptation=frame.adaptation;
            AutoScalp.Score score=frame.scores.get(frame.scores.size()-1);
            trained=score.ridgeTrainN;calibrated=score.ridgeCalN;
            for(AutoScalp.Forecast f:frame.decisions)if(f.specialists!=null)lastSpecialists=f.specialists;
            for(AutoScalp.Forecast f:frame.decisions)if(f.adaptive!=null){
                lastTicket=f.adaptive;lastOrigin=f.at;
            }
            for(AutoScalp.Outcome o:frame.outcomes){
                if(o.forecast.horizon==15){short15.observe(o);continue;}
                if(o.forecast.horizon==30){short30.observe(o);continue;}
                if(o.forecast.rolling){
                    rolling.observe(o);
                    if(awaiting.remove(o.forecast.at))drawn.observe(o);
                }
                else{
                    independent.observe(o);
                    if(o.forecast.adaptive!=null)
                        byRegime.computeIfAbsent(o.forecast.adaptive.regime.name(),k->new Results()).observe(o);
                    byKind.computeIfAbsent(o.forecast.kind.name(),k->new Results()).observe(o);
                    byModel.computeIfAbsent(o.forecast.model,k->new Results()).observe(o);
                }
            }
        }
        JSONObject json(String id)throws JSONException{
            JSONObject groups=new JSONObject(),models=new JSONObject(),regimes=new JSONObject();
            for(Map.Entry<String,Results> e:byRegime.entrySet())regimes.put(e.getKey(),e.getValue().json());
            for(Map.Entry<String,Results> e:byModel.entrySet())models.put(e.getKey(),e.getValue().json());
            for(Map.Entry<String,Results> e:byKind.entrySet())groups.put(e.getKey(),e.getValue().json());
            return new JSONObject().put("market",id).put("samples",rows).put("no_input",noInput).put("no_input_reasons",new JSONObject(inputGaps)).put("by_model",models)
                .put("live_adaptation",lastAdaptation==null?JSONObject.NULL:adaptation(lastAdaptation))
                .put("last_specialists",lastSpecialists==null?JSONObject.NULL:lastSpecialists.json())
                .put("by_regime",regimes).put("last_adaptive",lastTicket==null?JSONObject.NULL:lastTicket.json().put("origin",lastOrigin))
                .put("failed",failed).put("storage_pauses",storage).put("resource_pauses",resources)
                .put("last_input",lastReason).put("last_at",prior).put("max_gap_ms",maxGap).put("continuity_gaps",gaps)
                .put("quality",state).put("memory_start",memory).put("memory_saved",checkpoints)
                .put("ridge_train_n",trained).put("ridge_calibration_n",calibrated)
                .put("nonoverlap_15s",short15.json()).put("nonoverlap_30s",short30.json()).put("nonoverlap_60s",independent.json()).put("by_flow_kind",groups).put("rolling_60s",rolling.json())
                .put("drawn_60s",drawn.json().put("unique_draws",drawCount)
                    .put("recent_origins_ms",new JSONArray(origins)).put("truncated_origins",drawCount-origins.size()).put("pending",awaiting.size())
                    .put("scope","CPU endpoint inside visible rectangle, deduplicated rolling forecasts. Does not verify GPU, user attention or independent samples."));
        }
    }
    private final Map<String,Stats> breakdown=new TreeMap<>();
    private Stats stats(String id){return breakdown.computeIfAbsent(id,k->new Stats());}
    public synchronized void pause(String id,boolean disk){if(disk)stats(id).storage++;else stats(id).resources++;}
    public synchronized void restored(String id,String memory){stats(id).memory=memory;}
    public synchronized void memorySaved(String id){stats(id).checkpoints++;memorySaved();}
    private JSONArray byMarket()throws JSONException{
        JSONArray rows=new JSONArray();
        for(Market m:Market.activeDefaults())rows.put(stats(m.id).json(m.id));
        return rows;
    }
    public synchronized JSONArray progress()throws JSONException{return byMarket();}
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
    public synchronized void endpoint(String market,long origin){
        if(!pending.containsKey(market+":"+AutoScalp.PRIMARY+":"+origin+":true"))return;
        Stats s=stats(market);
        if(s.awaiting.add(origin)){
            s.drawCount++;s.origins.addLast(origin);if(s.origins.size()>512)s.origins.removeFirst();
            if(s.awaiting.size()>128)s.awaiting.remove(s.awaiting.iterator().next());
        }
    }
    private static String key(String market,AutoScalp.Forecast f){return market+":"+f.horizon+":"+f.at+":"+f.rolling;}
    public synchronized void saved(String market,long generation,AutoScalp.Frame frame,long duration,boolean retentionWarning){
        saved(market,generation,frame,duration,retentionWarning,InputGap.UNKNOWN);
    }
    public synchronized void saved(String market,long generation,AutoScalp.Frame frame,long duration,boolean retentionWarning,InputGap gap){
        stats(market).accept(frame,gap);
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
        if(stage.equals("MEMORY"))memoryFailed++;else if(!stage.equals("POST_ARCHIVE")){failed++;stats(market).failed++;}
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
            for(String key:new String[]{"captured_ms","market","auto_draw_market","auto_draw_at","auto_draw_origin","auto_draw_state","auto_event_markers","interval_seconds","scalp_enabled","scenario_layer","live_viewport","expanded",
                    "active_plot","price_plot_visible","order_flow","large_filter","displayed_prints","large_visible_groups","large_visible_fills",
                    "large_visible_labels","large_groups_in_window","large_fills_in_window","large_dropped_in_minutes","large_sum_usdt","dark","visible_bars","width_px","height_px","p95_ns"})if(metrics.has(key))row.put(key,metrics.get(key));
            chartSamples.addLast(row);if(chartSamples.size()>120)chartSamples.removeFirst();
        }catch(JSONException impossible){throw new IllegalStateException(impossible);}
    }
    public synchronized JSONObject json(long at)throws JSONException{
        JSONArray p=new JSONArray(),f=new JSONArray(),charts=new JSONArray();for(JSONObject x:pending.values())p.put(x);for(JSONObject x:failures)f.put(x);for(JSONObject x:chartSamples)charts.put(x);
        return new JSONObject().put("schema","autoscalp-session-audit-v1").put("session",session).put("started_at",started).put("captured_at",at)
            .put("markets",byMarket()).put("policy",AutoScalp.POLICY).put("label_policy",TargetQuotes.POLICY).put("attempts",attempts).put("saved",saved).put("failed",failed).put("skipped_after_start",skipped).put("in_flight_or_unaccounted",Math.max(0,attempts-saved-failed-skipped))
            .put("first_attempt",first).put("last_attempt",last).put("uncaptured_intervening_5s_buckets",missingSlots).put("clock_regressions",clockRegressions)
            .put("invalid_input_rows",invalidInputs).put("memory_saved",memorySaved).put("memory_failed",memoryFailed).put("retention_warnings",retentionWarnings)
            .put("decisions",decisions).put("outcomes",outcomes).put("outcomes_without_tracked_decision",orphanOutcomes).put("unresolved_count",pending.size()).put("unresolved_tracking_evicted",pendingEvicted)
            .put("unresolved",p).put("recent_chart_samples",charts).put("recent_failures",f).put("failure_events_evicted",evictedErrors).put("capture_latency",captureLatency.snapshot().json())
            .put("scope","session only; unresolved is not a forecast error; missing buckets counted per market; buckets are not independent samples");
    }
}
