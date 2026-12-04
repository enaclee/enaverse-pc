package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** One-sided nonnegative expansion of raw P10/P90 with held-out residual scores.
 * Split-conformal rank is used as an engineering rule, NOT a guarantee for dependent markets. */
public final class IntervalCalibration{
    public static final String VERSION="split-interval-expansion-v1";public static final int MIN=100,MAX=4096;
    public static final class Row{
        public final long origin,available;public final double actual;private final double[] q;
        public Row(long origin,long available,double actual,double[] q){
            if(origin<=0||origin%Market.MIN!=0||available<=origin||!ModelAdapter.bounded(actual)||!ForecastDecisionGate.quantiles(q))throw new IllegalArgumentException("Invalid calibration row");
            this.origin=origin;this.available=available;this.actual=actual;this.q=q.clone();
        }
        public double score(){return Math.max(0,Math.max(q[0]-actual,actual-q[2]));}
    }
    public final int n,rank,blocks;public final double expansion;public final long start,end;public final String sourceSha;
    private IntervalCalibration(int n,int rank,int blocks,double expansion,long start,long end,String hash){this.n=n;this.rank=rank;this.blocks=blocks;this.expansion=expansion;this.start=start;this.end=end;sourceSha=hash;}
    public static IntervalCalibration fit(List<Row> rows,long start,long end,int horizon,int embargo)throws JSONException{
        if(rows.size()<MIN||rows.size()>MAX||start<=0||end<=start||horizon<1||horizon>5||embargo<horizon)throw new IllegalArgumentException("Calibration bounds");
        double[] scores=new double[rows.size()];long prev=0;Set<Long> blocks=new HashSet<>();JSONArray evidence=new JSONArray();
        for(int i=0;i<rows.size();i++){Row r=rows.get(i);if(r.origin<start||r.origin<=prev||r.available<r.origin+horizon*Market.MIN||r.available>end||r.origin+(horizon+(long)embargo)*Market.MIN>end)throw new IllegalArgumentException("Future/overlapping calibration row");
            prev=r.origin;blocks.add(r.origin/(60*Market.MIN));scores[i]=r.score();
            evidence.put(new JSONArray().put(r.origin).put(r.available).put(r.actual).put(new JSONArray().put(r.q[0]).put(r.q[1]).put(r.q[2])));
        }
        if(blocks.size()<6)throw new IllegalArgumentException("Insufficient calibration time blocks");
        Arrays.sort(scores);int rank=(int)Math.ceil((scores.length+1)*.8);if(rank>scores.length)throw new IllegalArgumentException("Calibration rank");
        return new IntervalCalibration(scores.length,rank,blocks.size(),scores[rank-1],start,end,RidgeReturnModel.sha(evidence.toString()));
    }
    public double[] apply(double[] q){
        if(!ForecastDecisionGate.quantiles(q))return null;
        double[] x={q[0]-expansion,q[1],q[2]+expansion};return ForecastDecisionGate.quantiles(x)?x:null;
    }
    public JSONObject json()throws JSONException{return new JSONObject().put("version",VERSION).put("n",n).put("rank",rank).put("hour_blocks",blocks).put("expansion_bps",expansion).put("start",start).put("end",end).put("source_sha",sourceSha).put("target_pointwise",.8).put("guarantee",false);}
}
