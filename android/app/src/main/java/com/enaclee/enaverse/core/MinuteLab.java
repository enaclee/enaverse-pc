package com.enaclee.enaverse.core;

import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.*;

/**
 * Market-local M1 research. A separate close-to-close target, never a proxy for
 * order flow, a 60s mid-price label, or a permission to publish a trade signal.
 * The last 120 outcomes cannot choose a model, parameters or band width.
 */
public final class MinuteLab {
    private MinuteLab(){}
    public static final String VERSION="closed-m1-lab-v1";
    public static final int LOOKBACK=20, TRAIN_MIN=360, SELECT=240, TEST=120, MAX_BARS=4500;
    private static final String[] NAMES={"CONDITIONAL_MEDIAN","CONTINUATION","REVERSAL"};
    private static final class State {
        final double scale,last;
        final int cell;
        State(double[] delta,int i){
            double sum=0;
            for(int j=i-LOOKBACK+1;j<=i;j++)sum+=Math.abs(delta[j]);
            scale=sum/LOOKBACK;
            last=scale>0?Math.max(-2,Math.min(2,delta[i]/scale)):0;
            int bin=last< -1?0:last<-.25?1:last<=.25?2:last<=1?3:4;
            cell=bin*2+(delta[i]+delta[i-1]+delta[i-2]>0?1:0);
        }
        double estimate(int which,double[] centers){
            return scale*(which==0?centers[cell]:(which==1?.2:-.2)*last);
        }
    }

    /** Frozen qualification snapshot. Only the neutral historical range is shown on the chart. */
    public static final class Result {
        public final long origin,target,created;
        public final double close,radius,estimate,testMae,flatMae,selectionMae,selectionFlat;
        public final int training,hits;
        public final String strategy;
        private final double[] comparisons;
        Result(Bar last,long built,int n,int choice,double prediction,double width,
               double[] losses,double reference,double test,double flat,int covered){
            origin=last.t+MIN;target=origin+MIN;created=built;close=last.c;training=n;strategy=NAMES[choice];
            estimate=prediction;radius=width;selectionMae=losses[choice]/SELECT;selectionFlat=reference/SELECT;
            testMae=test/TEST;flatMae=flat/TEST;hits=covered;comparisons=losses.clone();
        }
        public boolean current(long now){return now>=created&&now>=origin&&now<target;}
        public double low(){return close*Math.exp(-radius/10000);}
        public double high(){return close*Math.exp(radius/10000);}
        public JSONObject json()throws JSONException{
            JSONObject contest=new JSONObject();
            for(int i=0;i<NAMES.length;i++)contest.put(NAMES[i],comparisons[i]/SELECT);
            return new JSONObject().put("version",VERSION).put("origin",origin).put("target",target).put("built",created)
                .put("anchor_close",close).put("training",training).put("selection_n",SELECT).put("test_n",TEST)
                .put("selection_mae_bps",contest).put("selection_flat_bps",selectionFlat)
                .put("shadow",strategy).put("shadow_bps",estimate).put("test_mae_bps",testMae)
                .put("test_flat_bps",flatMae).put("test_band_hits",hits).put("range_bps",radius);
        }
    }

    /** Caller passes closed bars in time order. Never cross a gap, disputed bar or empty minute. */
    public static Result train(Bar[] bars,Set<Long> disputed,long now){
        int end=bars.length;
        while(end>0&&bars[end-1].t+MIN>now)end--;
        if(end==0||bars[end-1].t+2*MIN<=now)return null;
        int from=Math.max(0,end-MAX_BARS);
        int n=end-from,run=0;
        if(n<TRAIN_MIN+SELECT+TEST+LOOKBACK+1)return null;
        double[] y=new double[n];int[] targets=new int[n];int usable=0;
        for(int i=0;i<n;i++){
            Bar b=bars[from+i];
            if(b.v<=0||disputed.contains(b.t)){run=0;continue;}
            if(run==0||bars[from+i-1].t+MIN!=b.t){run=1;continue;}
            y[i]=bps(b.c,bars[from+i-1].c);
            if(!Double.isFinite(y[i]))return null;
            // Each row has its own continuous prefix and target. Keep older valid segments.
            if(++run>=LOOKBACK+2&&new State(y,i-1).scale>0)targets[usable++]=i;
        }
        int split=usable-TEST-SELECT;
        if(run<LOOKBACK+1||split<TRAIN_MIN)return null;
        double[][] bins=new double[10][split];int[] counts=new int[10];int trained=0;
        for(int row=0;row<split;row++){
            int i=targets[row]-1;
            State x=new State(y,i);
            if(x.scale<=0)continue;
            bins[x.cell][counts[x.cell]++]=y[i+1]/x.scale;trained++;
        }
        if(trained<TRAIN_MIN)return null;
        double[] centers=new double[10];
        for(int i=0;i<10;i++){
            int k=counts[i];if(k<20)continue;
            Arrays.sort(bins[i],0,k);
            double median=(bins[i][(k-1)/2]+bins[i][k/2])/2;
            centers[i]=Math.max(-1,Math.min(1,median))*k/(k+50d);
        }
        double[] losses=new double[NAMES.length],scores=new double[SELECT];double base=0;
        for(int row=split;row<usable-TEST;row++){
            int j=targets[row];
            State x=new State(y,j-1);
            if(x.scale<=0)return null;
            for(int k=0;k<NAMES.length;k++)losses[k]+=Math.abs(x.estimate(k,centers)-y[j]);
            base+=Math.abs(y[j]);scores[row-split]=Math.abs(y[j])/x.scale;
        }
        int winner=0;
        for(int k=1;k<NAMES.length;k++)if(losses[k]<losses[winner])winner=k;
        Arrays.sort(scores);
        double cutoff=scores[(int)Math.ceil(.8*(SELECT+1))-1];
        double test=0,flat=0;int hits=0;
        for(int row=usable-TEST;row<usable;row++){
            int j=targets[row];
            State x=new State(y,j-1);
            if(x.scale<=0)return null;
            test+=Math.abs(x.estimate(winner,centers)-y[j]);flat+=Math.abs(y[j]);
            if(Math.abs(y[j])<=cutoff*x.scale)hits++;
        }
        State next=new State(y,n-1);
        double width=cutoff*next.scale;
        if(!(width>0&&width<10000))return null;
        Result result=new Result(bars[end-1],now,trained,winner,next.estimate(winner,centers),width,losses,base,test,flat,hits);
        return positive(result.low())&&positive(result.high())?result:null;
    }

    /** Engine monitor owns this ledger. Freeze once, score only against an observed,
     * undisputed next close. Missed intervals and late calculations stay distinct. */
    static final class Ledger {
        private Result pending;
        private long lastOrigin=-1,lastScored=-1;
        private int scored,missed,late,hits,changed;
        private double errors,flat;
        private final ArrayDeque<JSONObject> recent=new ArrayDeque<>();
        void accept(Result next,long published,NavigableMap<Long,Bar> bars,Set<Long> disputed){
            if(pending!=null&&published>=pending.target){
                Bar label=bars.get(pending.origin);
                boolean valid=published-pending.target<=15000&&label!=null&&label.v>0&&!disputed.contains(label.t)&&!disputed.contains(pending.origin-MIN);
                double y=valid?bps(label.c,pending.close):Double.NaN;
                if(Double.isFinite(y)){
                    scored++;errors+=Math.abs(y-pending.estimate);flat+=Math.abs(y);
                    if(Math.abs(y)<=pending.radius)hits++;
                    lastScored=pending.target;
                }else missed++;
                try{
                    recent.addLast(new JSONObject().put("origin",pending.origin).put("target",pending.target)
                        .put("published",issued).put("scored_at",published).put("strategy",pending.strategy)
                        .put("estimate_bps",pending.estimate).put("radius_bps",pending.radius)
                        .put("actual_bps",Double.isFinite(y)?y:JSONObject.NULL));
                    if(recent.size()>20)recent.removeFirst();
                }catch(JSONException invalid){throw new IllegalStateException(invalid);}
                pending=null;
            }
            if(next==null||next.origin<=lastOrigin)return;
            lastOrigin=next.origin;
            if(!next.current(published)||published-next.origin>15000){late++;return;}
            pending=next;issued=published;
        }
        private long issued;
        void invalidate(){
            if(pending!=null){missed++;pending=null;}
            changed++;
        }
        JSONObject json(Result result)throws JSONException{
            return new JSONObject().put("version",VERSION).put("scope","SHADOW_CLOSE_TO_CLOSE; retrospective split and prospective scores separate")
                .put("latest",result==null?JSONObject.NULL:result.json()).put("prospective_n",scored)
                .put("prospective_mae_bps",scored>0?errors/scored:JSONObject.NULL).put("prospective_flat_bps",scored>0?flat/scored:JSONObject.NULL)
                .put("prospective_band_hits",hits).put("unresolved",pending!=null).put("missed",missed)
                .put("late_starts",late).put("conflict_resets",changed).put("last_scored_target",lastScored)
                .put("last_20",new JSONArray(recent));
        }
    }
}
