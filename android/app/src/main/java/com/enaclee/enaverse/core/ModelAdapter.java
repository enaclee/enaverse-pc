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
