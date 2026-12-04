package com.enaclee.enaverse.core;
import java.util.*;
import org.json.JSONException;
import org.json.JSONObject;

/** Research-only model contract. Inputs never carry labels; fit receives matured training examples. */
public interface ModelAdapter {
    int MAX_TRAIN=4096, MIN_TRAIN=100;
    String id();
    String[] requiredFeatures();
    int[] supportedHorizons();
    Artifact fit(String market,String datasetSha,int horizon,long cutoff,int embargo,List<Example> train)throws JSONException;
    Artifact restore(JSONObject envelope)throws JSONException;
    interface Artifact {
        Prediction predict(Snapshot snapshot);
        JSONObject serialize()throws JSONException;
        String sha256();
    }
    /** Typed extension for families with other feature shapes or target tasks.
     * Fit scope and artifact restoration are explicit; the original Ridge API stays compatible. */
    final class Scope {
        public final String market,datasetSha,sourceSha;public final int horizon,embargo,delay;public final long cutoff;
        public Scope(String market,String datasetSha,String sourceSha,int horizon,long cutoff,int embargo,int delay){
            if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||datasetSha==null||!datasetSha.matches("[0-9a-f]{64}")||sourceSha!=null&&!sourceSha.matches("[0-9a-f]{64}")||horizon<1||horizon>5||cutoff<=0||cutoff%Market.MIN!=0||embargo<horizon||embargo>120||delay<0||delay>30000)throw new IllegalArgumentException("Invalid fit scope");
            this.market=market;this.datasetSha=datasetSha;this.sourceSha=sourceSha;this.horizon=horizon;this.cutoff=cutoff;this.embargo=embargo;this.delay=delay;
        }
        public static Scope dataset(ResearchDataset d,String hash,long cutoff,String sourceSha){return new Scope(d.market,hash,sourceSha,d.horizon,cutoff,d.embargo,d.decisionDelayMs);}
        public void requireMature(long origin,long available){
            if(origin<=0||origin%Market.MIN!=0||available<origin+horizon*Market.MIN||available>cutoff||origin+(horizon+(long)embargo)*Market.MIN>cutoff)throw new IllegalArgumentException("Unmatured fit label");
        }
        public boolean accepts(long origin){return origin>=cutoff&&origin%Market.MIN==0;}
    }
    interface Portable<S,P>{
        P predict(S snapshot);
        JSONObject serialize()throws JSONException;
        String sha256();
    }
    interface Family<S,E,P,F extends Portable<S,P>>{
        String id();
        String[] requiredFeatures();
        int[] supportedHorizons();
        F fit(Scope scope,List<E> train)throws JSONException;
        F restore(Scope scope,JSONObject artifact)throws JSONException;
    }
    interface Fitter<E,F>{F fit(Scope scope,List<E> train)throws JSONException;}
    interface Restorer<F>{F restore(Scope scope,JSONObject artifact)throws JSONException;}
    static <S,E,P,F extends Portable<S,P>> Family<S,E,P,F> family(String id,String[] required,Fitter<E,F> fit,Restorer<F> restore){
        final String[] features=required.clone();
        return new Family<S,E,P,F>(){
            public String id(){return id;}
            public String[] requiredFeatures(){return features.clone();}
            public int[] supportedHorizons(){return new int[]{1,2,3,4,5};}
            public F fit(Scope scope,List<E> train)throws JSONException{return fit.fit(scope,train);}
            public F restore(Scope scope,JSONObject artifact)throws JSONException{return restore.restore(scope,artifact);}
        };
    }
    static <S,E,P,F extends Portable<S,P>> F verifiedFit(Family<S,E,P,F> model,Scope scope,List<E> train)throws JSONException{
        F fitted=model.fit(scope,train);F restored=model.restore(scope,new JSONObject(fitted.serialize().toString()));
        if(!fitted.sha256().equals(restored.sha256()))throw new IllegalArgumentException("Artifact roundtrip mismatch");
        return restored;
    }
    final class Snapshot {
        public final String market;public final long origin,decision;public final int horizon;
        private final double[] features;
        public Snapshot(String market,long origin,long decision,int horizon,double[] features){
            if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||origin<=0||origin%Market.MIN!=0||decision<origin||decision-origin>30000||horizon<1||horizon>5||features==null||features.length!=3)throw new IllegalArgumentException("Invalid feature snapshot");
            for(double x:features)if(!bounded(x))throw new IllegalArgumentException("Invalid feature");
            this.market=market;this.origin=origin;this.decision=decision;this.horizon=horizon;this.features=features.clone();
        }
        public double feature(int i){return features[i];}
    }
    final class Example {
        public final Snapshot snapshot;public final long available;public final double label;
        public Example(Snapshot snapshot,long available,double label){
            this.snapshot=Objects.requireNonNull(snapshot);
            if(available<snapshot.origin+snapshot.horizon*Market.MIN||!bounded(label))throw new IllegalArgumentException("Invalid target label");
            this.available=available;this.label=label;
        }
    }
    final class Prediction {
        public final String state;public final double low,median,high;
        private Prediction(String state,double lo,double mid,double hi){this.state=state;low=lo;median=mid;high=hi;}
        public static Prediction issued(double lo,double mid,double hi){
            if(!bounded(lo)||!bounded(mid)||!bounded(hi)||lo>mid||mid>hi)return abstain("NUMERIC_RANGE");
            return new Prediction("ISSUED",lo,mid,hi);
        }
        public static Prediction abstain(String state){
            if(state==null||"ISSUED".equals(state))throw new IllegalArgumentException("Abstention state");
            return new Prediction(state,Double.NaN,Double.NaN,Double.NaN);
        }
        public boolean issued(){return "ISSUED".equals(state);}
    }
    static boolean bounded(double x){return Double.isFinite(x)&&Math.abs(x)<=1_000_000;}
}
