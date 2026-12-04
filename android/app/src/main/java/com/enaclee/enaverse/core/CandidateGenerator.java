package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;

/** Finite, versioned search space. No generated code, SQL, network or model promotion. */
public final class CandidateGenerator{
    public static final String VERSION="hypothesis-catalog-v1";
    public enum Target{RETURN,VOLATILITY}
    public enum Source{PRICE,PEER,FLOW,REGIME,UNAVAILABLE}
    public enum Template{
        BREAK_CONT(Source.PRICE,Target.RETURN,"range_break_bps","Continuation after a close outside prior 20-bar range",1),
        BREAK_REV(Source.PRICE,Target.RETURN,"range_break_bps","Reversal after a close outside prior 20-bar range",-1),
        VOL_EXP(Source.PRICE,Target.VOLATILITY,"rms5_minus_rms25","Recent volatility expansion may persist",1),
        VOLUME(Source.PRICE,Target.RETURN,"signed_volume_anomaly","Directional volume anomaly may add return information",0),
        RESIDUAL(Source.PRICE,Target.RETURN,"return3_minus_return1","Longer return may add information conditional on recent return",0),
        REGIME_TRANS(Source.REGIME,Target.RETURN,"raw_m1_transition","Change of observed L05 state may add return information",0),
        PEER_ZERO(Source.PEER,Target.RETURN,"peer_return_latest","Latest completed peer return as matched lag reference",0),
        PEER_LAG1(Source.PEER,Target.RETURN,"peer_return_lag1","Peer return delayed by one extra minute",0),
        PEER_LAG2(Source.PEER,Target.RETURN,"peer_return_lag2","Peer return delayed by two extra minutes",0),
        PEER_LAG3(Source.PEER,Target.RETURN,"peer_return_lag3","Peer return delayed by three extra minutes",0),
        BASIS(Source.PEER,Target.RETURN,"linear_spot_divergence","Same-symbol spot/perpetual divergence may revert",-1),
        FLOW(Source.FLOW,Target.RETURN,"trade_imbalance","Archived executed buy/sell imbalance may add return information",0),
        SPREAD_DEPTH(Source.UNAVAILABLE,Target.RETURN,"spread_depth_change","Historical book depth/spread required; no synthetic replacement",0);
        public final Source source;public final Target target;public final String feature,rationale;public final int sign;
        Template(Source s,Target t,String f,String r,int sign){source=s;target=t;feature=f;rationale=r;this.sign=sign;}
        public String id(){return name().toLowerCase(Locale.ROOT)+"-v1";}
    }
    private CandidateGenerator(){}
    public static JSONArray catalog()throws JSONException{
        JSONArray a=new JSONArray();for(Template t:Template.values())a.put(new JSONObject().put("id",t.id()).put("source",t.source.name()).put("target",t.target.name()).put("feature",t.feature).put("rationale",t.rationale)
            .put("coefficient_sign",t.sign).put("search_space","one fixed feature and lambda=.1; no outer selection").put("required","strict closed M1 and available source; target matured by boundary"));
        return a;
    }
    /** Availability is determined only by TRAIN rows; rare/no-change inputs abstain. */
    public static String select(Template t,int n,int active,int blocks,double variance){
        if(t.source==Source.UNAVAILABLE)return "SOURCE_BLOCKED";
        if(n<100||blocks<6)return "INSUFFICIENT_TRAIN";
        if(active<30||!Double.isFinite(variance)||variance<1e-10)return "NO_TRAIN_ANOMALY_OR_VARIATION";
        return "FIT";
    }
    /** Optional LLM proposals remain inert typed drafts; unknown templates cannot execute. */
    public static Template parseDraft(String id){
        if(id!=null)for(Template t:Template.values())if(t.id().equals(id)&&t.source!=Source.UNAVAILABLE)return t;
        throw new IllegalArgumentException("Only registered hypothesis templates are executable");
    }
}
