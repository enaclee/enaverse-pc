package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Fail-closed decision policy. Research decisions are NEVER live publication authorizations.
 * Legacy journal guards remain independent until validated models are promoted. */
public final class ForecastDecisionGate{
    public static final String VERSION="forecast-decision-gate-v2";
    public enum Mode{RESEARCH,LIVE}
    public enum Reason{RESEARCH_ISSUED,LIVE_ELIGIBLE,INVALID_CLOCK,TARGET_ALREADY_KNOWN,LATE_RESULT,DATA_QUALITY,INPUT_NOT_AVAILABLE,MISSING_REQUIRED_FEATURE,MODEL_NOT_VALIDATED,INSUFFICIENT_SAMPLE,REGIME_UNSUPPORTED,OOD,CALIBRATION_UNAVAILABLE,INVALID_QUANTILES,INVALID_PROBABILITIES,MARKET_CONTEXT_UNKNOWN,STALE_QUOTE,ANCHOR_DRIFT,SPREAD_TOO_WIDE,MODEL_CONFLICT}
    private ForecastDecisionGate(){}
    public static final class Input{
        public Mode mode=Mode.RESEARCH;
        public long origin,decision,completed,latestAvailability,targetKnownAt,quoteAt;
        public int horizon,train,calibration,minTrain=100,minCalibration=100;
        public boolean dataQuality,requiredFeatures,regimeSupported,ood,calibrationHealthy,validated,conflicting,contextKnown;
        public double anchor=Double.NaN,currentMid=Double.NaN,spreadBps=Double.NaN,maxDriftBps=Double.NaN,maxSpreadBps=Double.NaN;
        public double[] quantiles,probabilities;
    }
    public static boolean quantiles(double[] q){
        return q!=null&&q.length==3&&ModelAdapter.bounded(q[0])&&ModelAdapter.bounded(q[1])&&ModelAdapter.bounded(q[2])&&q[0]<=q[1]&&q[1]<=q[2];
    }
    public static boolean probabilities(double[] p){
        if(p==null||p.length!=3)return false;double sum=0;for(double a:p){if(!Double.isFinite(a)||a<0||a>1)return false;sum+=a;}return Math.abs(sum-1)<=1e-9;
    }
    public static List<Reason> reasons(Input x){
        List<Reason> out=new ArrayList<>();
        if(x==null||x.mode==null)return Collections.singletonList(Reason.INVALID_CLOCK);
        boolean time=x.origin>0&&x.origin%Market.MIN==0&&x.horizon>=1&&x.horizon<=5&&x.origin<=Long.MAX_VALUE-5*Market.MIN&&x.decision>=x.origin&&x.completed>=x.decision;
        if(!time||x.targetKnownAt<0)out.add(Reason.INVALID_CLOCK);
        else{
            if(x.targetKnownAt>0&&x.targetKnownAt<=x.completed)out.add(Reason.TARGET_ALREADY_KNOWN);
            if(x.completed-x.origin>PredictionGate.PUBLICATION_WINDOW_MS||x.completed>=x.origin+x.horizon*Market.MIN)out.add(Reason.LATE_RESULT);
        }
        if(!x.dataQuality)out.add(Reason.DATA_QUALITY);
        if(x.latestAvailability<=0||x.latestAvailability>x.decision)out.add(Reason.INPUT_NOT_AVAILABLE);
        if(!x.requiredFeatures)out.add(Reason.MISSING_REQUIRED_FEATURE);
        if(x.mode==Mode.LIVE&&!x.validated)out.add(Reason.MODEL_NOT_VALIDATED);
        if(x.minTrain<1||x.minCalibration<1||x.train<x.minTrain||x.calibration<x.minCalibration)out.add(Reason.INSUFFICIENT_SAMPLE);
        if(!x.regimeSupported)out.add(Reason.REGIME_UNSUPPORTED);
        if(x.ood)out.add(Reason.OOD);
        if(!x.calibrationHealthy)out.add(Reason.CALIBRATION_UNAVAILABLE);
        if(!quantiles(x.quantiles))out.add(Reason.INVALID_QUANTILES);
        if(x.probabilities!=null&&!probabilities(x.probabilities))out.add(Reason.INVALID_PROBABILITIES);
        if(x.conflicting)out.add(Reason.MODEL_CONFLICT);
        if(x.mode==Mode.LIVE){
            if(!x.contextKnown||!Market.positive(x.anchor)||!Market.positive(x.currentMid)||!Double.isFinite(x.spreadBps)||x.spreadBps<0||!Double.isFinite(x.maxDriftBps)||x.maxDriftBps<0||!Double.isFinite(x.maxSpreadBps)||x.maxSpreadBps<0)out.add(Reason.MARKET_CONTEXT_UNKNOWN);
            else{
                if(Math.abs((Math.log(x.currentMid)-Math.log(x.anchor))*10000)>x.maxDriftBps)out.add(Reason.ANCHOR_DRIFT);
                if(x.spreadBps>x.maxSpreadBps)out.add(Reason.SPREAD_TOO_WIDE);
            }
            if(x.quoteAt<=0||x.quoteAt>x.completed||x.completed-x.quoteAt>Market.Quote.TTL_MS)out.add(Reason.STALE_QUOTE);
        }
        if(out.isEmpty())out.add(x.mode==Mode.LIVE?Reason.LIVE_ELIGIBLE:Reason.RESEARCH_ISSUED);
        return Collections.unmodifiableList(out);
    }
    public static boolean issued(List<Reason> r){return r.size()==1&&(r.get(0)==Reason.RESEARCH_ISSUED||r.get(0)==Reason.LIVE_ELIGIBLE);}
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    private static Object vector(double[] a)throws JSONException{
        if(a==null)return JSONObject.NULL;JSONArray v=new JSONArray();for(double d:a)v.put(number(d));return v;
    }
    public static JSONObject evidence(Input x)throws JSONException{
        JSONArray r=new JSONArray();List<Reason> reasons=reasons(x);for(Reason a:reasons)r.put(a.name());
        return new JSONObject().put("version",VERSION).put("mode",x.mode.name()).put("origin",x.origin).put("decision",x.decision).put("completed",x.completed).put("latest_available",x.latestAvailability).put("target_known_at",x.targetKnownAt)
            .put("horizon",x.horizon).put("train",x.train).put("calibration",x.calibration).put("data_quality",x.dataQuality).put("required_features",x.requiredFeatures)
            .put("regime_supported",x.regimeSupported).put("ood",x.ood).put("calibration_health",x.calibrationHealthy).put("validated",x.validated).put("conflicting",x.conflicting)
            .put("market_context_known",x.contextKnown).put("quote_at",x.quoteAt).put("anchor",number(x.anchor)).put("current_mid",number(x.currentMid)).put("spread_bps",number(x.spreadBps)).put("max_drift_bps",number(x.maxDriftBps)).put("max_spread_bps",number(x.maxSpreadBps)).put("min_train",x.minTrain).put("min_calibration",x.minCalibration).put("quantiles",vector(x.quantiles)).put("probabilities",vector(x.probabilities)).put("reasons",r).put("issued",issued(reasons)).put("live_authorized",x.mode==Mode.LIVE&&issued(reasons));
    }
}
