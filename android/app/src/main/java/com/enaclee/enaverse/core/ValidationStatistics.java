package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Descriptive research evidence, never automatic promotion. Fixed engineering defaults.
 * Whole UTC blocks are the resampling unit; simultaneous markets are never independent draws.
 * Nominal Bonferroni-adjusted bootstrap intervals are sensitivity diagnostics, not guaranteed inference. */
public final class ValidationStatistics {
    public static final String VERSION="paired-block-diagnostic-v1";
    public static final double NEUTRAL_BPS=1.0,MIN_COVERAGE=.5;
    public static final int MIN_PAIRS=100,MIN_BLOCKS=20,DRAWS=6000;
    private static final int[] HOURS={3,6,12};
    private final int[][] confusion=new int[3][3];
    private final List<NavigableMap<Long,Block>> groups=new ArrayList<>();
    private int n;private double delta,base;
    private static final class Block {int n;double sum;}
    public ValidationStatistics(){for(int ignored:HOURS)groups.add(new TreeMap<>());}
    public static int direction(double bps){
        if(!Double.isFinite(bps))throw new IllegalArgumentException("Invalid return");
        return bps< -NEUTRAL_BPS?0:bps>NEUTRAL_BPS?2:1;
    }
    public void add(long origin,double actual,double prediction){
        if(origin<=0||origin%MIN!=0)throw new IllegalArgumentException("Invalid origin");
        confusion[direction(actual)][direction(prediction)]++;
        double b=Math.abs(actual),d=b-Math.abs(prediction-actual);
        if(!Double.isFinite(d))throw new IllegalArgumentException("Invalid loss");
        n++;delta+=d;base+=b;
        for(int i=0;i<HOURS.length;i++){
            Block block=groups.get(i).computeIfAbsent(origin/(HOURS[i]*60L*MIN),k->new Block());
            block.n++;block.sum+=d;
        }
    }
    public int count(){return n;}
    public int blocks(int scale){return groups.get(scale).size();}
    public double balancedAccuracy(){
        double sum=0;for(int i=0;i<3;i++){int count=0;for(int j=0;j<3;j++)count+=confusion[i][j];if(count==0)return Double.NaN;sum+=confusion[i][i]/(double)count;}
        return sum/3;
    }
    /** Conditional on observed blocks. Return NaN if not enough data or too few tail draws. */
    public double[] interval(int scale,int trials){
        if(trials<1||trials>30)throw new IllegalArgumentException("Declared family size");
        List<Block> bs=new ArrayList<>(groups.get(scale).values());
        if(n<MIN_PAIRS||bs.size()<MIN_BLOCKS)return new double[]{Double.NaN,Double.NaN};
        double[] x=new double[DRAWS];Random rng=new Random(64021L+scale);
        for(int j=0;j<x.length;j++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Bootstrap interrupted");
            double sum=0;int count=0;for(int k=0;k<bs.size();k++){Block b=bs.get(rng.nextInt(bs.size()));sum+=b.sum;count+=b.n;}x[j]=sum/count;
        }
        Arrays.sort(x);double tail=.05/(2*trials);
        return new double[]{x[(int)Math.floor(tail*(DRAWS-1))],x[(int)Math.ceil((1-tail)*(DRAWS-1))]};
    }
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    public JSONObject json(int scheduled,int issued,int trials)throws JSONException{
        if(scheduled<0||issued<0||n>issued||issued>scheduled)throw new IllegalArgumentException("Invalid evidence denominator");
        JSONArray matrix=new JSONArray();for(int[] a:confusion){JSONArray r=new JSONArray();for(int i:a)r.put(i);matrix.put(r);}
        JSONArray intervals=new JSONArray();boolean enough=true,positive=true;
        for(int i=0;i<HOURS.length;i++){
            double[] ci=interval(i,trials);if(!Double.isFinite(ci[0]))enough=false;else if(ci[0]<=0)positive=false;
            intervals.put(new JSONObject().put("hours",HOURS[i]).put("blocks",blocks(i)).put("lo",number(ci[0])).put("hi",number(ci[1])));
        }
        String state=n<MIN_PAIRS||!enough||scheduled==0||n/(double)scheduled<MIN_COVERAGE||base<=0?"INSUFFICIENT_EVIDENCE":delta<=0||!positive?"BASELINE_NOT_BEATEN":"REPLICATION_REQUIRED";
        return new JSONObject().put("version",VERSION).put("state",state).put("scheduled",scheduled).put("issued",issued).put("scored",n)
            .put("issued_coverage",scheduled==0?JSONObject.NULL:issued/(double)scheduled).put("scored_coverage",scheduled==0?JSONObject.NULL:n/(double)scheduled)
            .put("neutral_bps",NEUTRAL_BPS).put("classes",new JSONArray(Arrays.asList("DOWN","NEUTRAL","UP"))).put("confusion_actual_rows_prediction_columns",matrix)
            .put("balanced_accuracy_three_class",number(balancedAccuracy())).put("paired_mae_improvement",n==0?JSONObject.NULL:delta/n)
            .put("skill",base>0?delta/base:JSONObject.NULL).put("declared_family_size",trials).put("nominal_family_alpha",.05)
            .put("block_sensitivity",intervals).put("min_pairs",MIN_PAIRS).put("min_blocks_each_scale",MIN_BLOCKS).put("min_scored_coverage",MIN_COVERAGE)
            .put("effective_n",JSONObject.NULL).put("promotion_allowed",false)
            .put("limitations","Fixed 1 bps engineering neutral zone, not observed spread/noise; nominal adjustment only within this declared family. Blocks may remain dependent; effective n not estimated. No cross-experiment FDR, p-values or independent replication. Positive diagnostic is not promotion.");
    }
}
