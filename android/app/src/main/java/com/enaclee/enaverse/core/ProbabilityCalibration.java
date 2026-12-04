package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Fixed temperature grid selected on separate calibration logits/labels only. */
public final class ProbabilityCalibration{
    public static final String VERSION="temperature-grid-v1";public static final int MIN=100,MIN_CLASS=20;
    private static final double[] GRID={1,.5,.75,1.5,2,3,4};
    private ProbabilityCalibration(){}
    public static double[] softmax(double[] logits,double temperature){
        if(logits==null||logits.length!=3||!Double.isFinite(temperature)||temperature<=0)return null;
        double max=Double.NEGATIVE_INFINITY;for(double x:logits){if(!ModelAdapter.bounded(x))return null;max=Math.max(max,x);}
        double[] p=new double[3];double sum=0;for(int i=0;i<3;i++){p[i]=Math.exp((logits[i]-max)/temperature);sum+=p[i];}for(int i=0;i<3;i++)p[i]/=sum;return ForecastDecisionGate.probabilities(p)?p:null;
    }
    public static final class Row{
        final long origin,available;final double[] logits;final int actual;
        public Row(long o,long a,double[] l,int y){if(o<=0||o%Market.MIN!=0||a<=o||y<0||y>2||softmax(l,1)==null)throw new IllegalArgumentException("Probability row");origin=o;available=a;logits=l.clone();actual=y;}
    }
    public static final class Fit{
        public final double temperature;public final JSONObject evidence;
        Fit(double t,JSONObject e){temperature=t;evidence=e;}
        public double[] apply(double[] logits){return softmax(logits,temperature);}
    }
    static double logLoss(double[] p,int y){return -Math.log(Math.max(1e-15,p[y]));}
    public static Fit fit(List<Row> rows,long start,long end,int horizon,int embargo)throws JSONException{
        if(rows.size()<MIN||rows.size()>4096||start<=0||end<=start||horizon<1||horizon>5||embargo<horizon)return null;
        int[] counts=new int[3];long prev=0;Set<Long> blocks=new HashSet<>();JSONArray ids=new JSONArray();
        for(Row r:rows){
            if(r.origin<start||r.origin<=prev||r.available<r.origin+horizon*Market.MIN||r.available>end||r.origin+(horizon+(long)embargo)*Market.MIN>end)throw new IllegalArgumentException("Future probability calibration row");
            prev=r.origin;counts[r.actual]++;blocks.add(r.origin/(60*Market.MIN));ids.put(new JSONArray().put(r.origin).put(r.available).put(new JSONArray().put(r.logits[0]).put(r.logits[1]).put(r.logits[2])).put(r.actual));
        }
        for(int n:counts)if(n<MIN_CLASS)return null;if(blocks.size()<6)return null;
        double best=Double.POSITIVE_INFINITY,t=1;JSONArray trials=new JSONArray();
        for(double temp:GRID){double loss=0;for(Row r:rows)loss+=logLoss(softmax(r.logits,temp),r.actual)/rows.size();trials.put(new JSONObject().put("temperature",temp).put("log_loss",loss));if(loss<best){best=loss;t=temp;}}
        return new Fit(t,new JSONObject().put("version",VERSION).put("temperature",t).put("n",rows.size()).put("hour_blocks",blocks.size()).put("classes",new JSONArray().put(counts[0]).put(counts[1]).put(counts[2])).put("trials",trials).put("source_sha",RidgeReturnModel.sha(ids.toString())).put("start",start).put("end",end));
    }
    public static final class Metrics{
        int n;double brier,logLoss;private final int[][] count=new int[3][10],positive=new int[3][10];private final double[][] sum=new double[3][10];
        public void add(double[] p,int y){if(!ForecastDecisionGate.probabilities(p)||y<0||y>2)throw new IllegalArgumentException("Invalid probability outcome");n++;logLoss+=ProbabilityCalibration.logLoss(p,y);
            for(int i=0;i<3;i++){double d=p[i]-(i==y?1:0);brier+=d*d;int k=Math.min(9,(int)(10*p[i]));count[i][k]++;sum[i][k]+=p[i];if(i==y)positive[i][k]++;}}
        public JSONObject json()throws JSONException{
            JSONArray reliability=new JSONArray();for(int i=0;i<3;i++){JSONArray bins=new JSONArray();for(int k=0;k<10;k++){int c=count[i][k];bins.put(new JSONObject().put("n",c).put("mean_probability",c==0?JSONObject.NULL:sum[i][k]/c).put("observed_rate",c==0?JSONObject.NULL:positive[i][k]/(double)c));}reliability.put(bins);}
            return new JSONObject().put("n",n).put("brier_multiclass_sum",n==0?JSONObject.NULL:brier/n).put("log_loss",n==0?JSONObject.NULL:logLoss/n).put("reliability_by_class",reliability);
        }
    }
}
