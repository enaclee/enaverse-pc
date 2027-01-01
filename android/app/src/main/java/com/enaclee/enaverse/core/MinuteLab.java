package com.enaclee.enaverse.core;

import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.*;

/**
 * Closed M1 research, isolated from the mid-price and order-flow learners. Historical
 * candles are a retrospective reconstruction, never evidence of live availability.
 * Select on one block, calibrate on subsequent expanding folds and leave the last
 * 120 targets untouched until the candidate and both interval cutoffs are frozen.
 */
public final class MinuteLab {
    private MinuteLab(){}
    public static final String VERSION="closed-m1-walk-forward-v2";
    public static final int LOOKBACK=20, TRAIN_MIN=360, SELECT=120, CALIBRATION=120, TEST=120, MAX_BARS=4500;
    public static final int MIN_BARS=LOOKBACK+1+TRAIN_MIN+SELECT+CALIBRATION+TEST;
    private static final int BLOCK=40;
    private static final String[] NAMES={"CONDITIONAL_MEDIAN","CONTINUATION","REVERSAL"};

    /** Built from prices through the origin only. All candidates share the same scale. */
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

    /** Reuse one bounded set of bins. Only append labels after scoring their block. */
    private static final class MedianFit {
        final double[][] bins=new double[10][];
        final int[] counts=new int[10];
        final double[] centers=new double[10];
        void add(State x,double label){
            int k=x.cell,n=counts[k];
            if(bins[k]==null)bins[k]=new double[64];
            if(bins[k].length==n)bins[k]=Arrays.copyOf(bins[k],Math.min(MAX_BARS,n*2));
            bins[k][counts[k]++]=label/x.scale;
        }
        void freeze(){
            for(int i=0;i<bins.length;i++){
                int k=counts[i];if(k<20)continue;
                Arrays.sort(bins[i],0,k);
                double median=(bins[i][(k-1)/2]+bins[i][k/2])/2;
                centers[i]=Math.max(-1,Math.min(1,median))*k/(k+50d);
            }
        }
    }

    private static final class Contest {
        final double[] losses=new double[NAMES.length];
        double flat;
        int choice,runner;
        void select(){
            for(int k=1;k<NAMES.length;k++)if(losses[k]<losses[choice])choice=k;
            runner=choice==0?1:0;
            for(int k=0;k<NAMES.length;k++)if(k!=choice&&losses[k]<losses[runner])runner=k;
        }
        boolean disagrees(State x,double[] centers){
            // Opposite mechanical momentum rules alone are not a useful warning.
            // Compare only two competitive estimates above a small noise floor.
            if(losses[runner]>losses[choice]*1.10+.05*SELECT)return false;
            double a=x.estimate(choice,centers),b=x.estimate(runner,centers);
            return a*b<0&&Math.min(Math.abs(a),Math.abs(b))>.05*x.scale;
        }
    }

    private static final class Fold {
        final long trainedThrough,firstOrigin,lastTarget;
        double errors,flat;
        Fold(long through,long first,long last){
            if(through>first||first>=last)throw new IllegalArgumentException("Invalid M1 split");
            trainedThrough=through;firstOrigin=first;lastTarget=last;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("fit_target_through",trainedThrough).put("first_origin",firstOrigin)
                .put("last_target",lastTarget).put("n",BLOCK).put("mae_bps",errors/BLOCK).put("flat_bps",flat/BLOCK);
        }
    }

    /** Both the chart's neutral band and the candidate's residual band are evaluated.
     * The candidate is never promoted into the live model by this diagnostic. */
    private static final class Check {
        double errors,flat;
        int hits,residualHits,disagreements;
        void score(double prediction,double y,double width,double shadowWidth,boolean conflict){
            errors+=Math.abs(prediction-y);flat+=Math.abs(y);
            if(Math.abs(y)<=width)hits++;
            if(Math.abs(prediction-y)<=shadowWidth)residualHits++;
            if(conflict)disagreements++;
        }
    }

    public static final class Result {
        public final long origin,target,created;
        public final double close,radius,estimate,testMae,flatMae,selectionMae,selectionFlat,shadowRadius;
        public final double recentMae,recentFlatMae,calibrationMae,calibrationFlatMae;
        public final int training,hits,calibrationN,folds,disagreements,recentN,recentHits,shadowHits,recentShadowHits;
        public final boolean degraded,disagreement,supported;
        public final String strategy;
        private final double[] comparisons;
        private final Fold[] walk;
        private final long selectionStart,selectionEnd,testStart,testEnd;
        private final double cutoff,residualCutoff;
        private final String runner;
        Result(Bar last,long built,int n,Contest contest,State next,double[] centers,Fold[] history,
               double width,double residual,Check test,Check recent,long first,long selected,long start,long end){
            origin=last.t+MIN;target=origin+MIN;created=built;close=last.c;training=n;
            strategy=NAMES[contest.choice];runner=NAMES[contest.runner];comparisons=contest.losses.clone();
            selectionStart=first;selectionEnd=selected;testStart=start;testEnd=end;
            selectionMae=comparisons[contest.choice]/SELECT;selectionFlat=contest.flat/SELECT;
            estimate=next.estimate(contest.choice,centers);cutoff=width;residualCutoff=residual;
            radius=width*next.scale;shadowRadius=residual*next.scale;
            walk=history;folds=history.length;calibrationN=folds*BLOCK;
            int wins=0;double errors=0,flat=0;
            for(Fold f:history){
                errors+=f.errors;flat+=f.flat;
                if(f.errors<f.flat)wins++;
            }
            calibrationMae=errors/calibrationN;calibrationFlatMae=flat/calibrationN;
            testMae=test.errors/TEST;flatMae=test.flat/TEST;hits=test.hits;shadowHits=test.residualHits;
            recentN=BLOCK;recentMae=recent.errors/BLOCK;recentFlatMae=recent.flat/BLOCK;
            recentHits=recent.hits;recentShadowHits=recent.residualHits;
            disagreements=test.disagreements;disagreement=contest.disagrees(next,centers);
            // Diagnostic veto only. Do not re-rank models or retune widths on holdout.
            degraded=testMae>flatMae*1.10+.05||recentMae>recentFlatMae*1.10+.05
                ||hits<.60*TEST||shadowHits<.60*TEST||recentHits<.60*BLOCK||recentShadowHits<.60*BLOCK;
            supported=!degraded&&!disagreement&&wins*2>folds&&calibrationMae+.02<calibrationFlatMae*.97
                &&testMae+.02<flatMae*.97&&recentMae<recentFlatMae;
        }
        public boolean current(long now){return now>=created&&now>=origin&&now<target;}
        public double low(){return close*Math.exp(-radius/10000);}
        public double high(){return close*Math.exp(radius/10000);}
        public boolean outside(double price){return positive(price)&&(price<low()||price>high());}
        public JSONObject json()throws JSONException{
            JSONObject contest=new JSONObject();
            for(int i=0;i<NAMES.length;i++)contest.put(NAMES[i],comparisons[i]/SELECT);
            JSONArray blocks=new JSONArray();for(Fold f:walk)blocks.put(f.json());
            return new JSONObject().put("version",VERSION).put("origin",origin).put("target",target).put("built",created)
                .put("anchor_close",close).put("training",training).put("selection_n",SELECT).put("test_n",TEST)
                .put("selection_first_origin",selectionStart).put("selection_last_target",selectionEnd)
                .put("selection_mae_bps",contest).put("selection_flat_bps",selectionFlat)
                .put("calibration_n",calibrationN).put("walk_forward",blocks)
                .put("calibration_mae_bps",calibrationMae).put("calibration_flat_bps",calibrationFlatMae)
                .put("neutral_q80",cutoff).put("residual_q80",residualCutoff)
                .put("test_first_origin",testStart).put("test_last_target",testEnd)
                .put("shadow",strategy).put("shadow_bps",estimate).put("test_mae_bps",testMae)
                .put("test_flat_bps",flatMae).put("test_band_hits",hits).put("range_bps",radius)
                .put("shadow_radius_bps",shadowRadius).put("test_shadow_hits",shadowHits)
                .put("recent_n",recentN).put("recent_mae_bps",recentMae).put("recent_flat_bps",recentFlatMae)
                .put("recent_band_hits",recentHits).put("recent_shadow_hits",recentShadowHits)
                .put("runner_up",runner).put("test_disagreements",disagreements)
                .put("disagreement",disagreement).put("degraded",degraded).put("supported",supported);
        }
    }

    private static double quantile(double[] scores){
        Arrays.sort(scores);
        return scores[(int)Math.ceil(.8*(scores.length+1))-1];
    }

    /** Inputs are canonical, ascending observations. Gaps and disputes break the
     * lookback; older intact segments remain eligible. No imputed prices or ticks. */
    public static Result train(Bar[] bars,Set<Long> disputed,long now){
        if(bars==null||disputed==null||now<MIN||now>Long.MAX_VALUE-MIN)return null;
        int end=bars.length;
        while(end>0&&bars[end-1]!=null&&bars[end-1].t>now-MIN)end--;
        if(end<MIN_BARS||bars[end-1]==null||now-bars[end-1].t>=2*MIN)return null;
        // Fix all evaluation boundaries before inspecting any returns. A missing,
        // disputed or unscalable target in these windows must not pull a previously
        // selected/calibrated example into a later block to make up its count.
        long firstSelection=bars[end-1].t-(SELECT+CALIBRATION+TEST-1L)*MIN;
        int from=Math.max(0,end-MAX_BARS),n=end-from,run=0,usable=0;
        double[] y=new double[n];int[] targets=new int[n];State[] x=new State[n];
        for(int i=0;i<n;i++){
            Bar b=bars[from+i];
            if(b==null||i>0&&b.t<=bars[from+i-1].t)return null;
            if(b.v<=0||disputed.contains(b.t)){run=0;continue;}
            if(run==0||bars[from+i-1].t+MIN!=b.t){run=1;continue;}
            y[i]=bps(b.c,bars[from+i-1].c);
            if(!Double.isFinite(y[i]))return null;
            if(++run<LOOKBACK+2)continue;
            State state=new State(y,i-1);
            if(state.scale>0){x[usable]=state;targets[usable++]=i;}
        }
        int test=usable-TEST,calibrate=test-CALIBRATION,select=calibrate-SELECT;
        if(run<LOOKBACK+1||select<TRAIN_MIN||bars[from+targets[select]].t!=firstSelection)return null;
        MedianFit fit=new MedianFit();
        for(int r=0;r<select;r++)fit.add(x[r],y[targets[r]]);
        fit.freeze();
        Contest contest=new Contest();
        for(int r=select;r<calibrate;r++){
            double actual=y[targets[r]];
            for(int k=0;k<NAMES.length;k++)contest.losses[k]+=Math.abs(x[r].estimate(k,fit.centers)-actual);
            contest.flat+=Math.abs(actual);
        }
        contest.select();
        // Refit on expanding past data. A scored block cannot influence its own
        // coefficients. The last fit stops at the last calibration target.
        double[] neutral=new double[CALIBRATION],residual=new double[CALIBRATION];
        Fold[] walk=new Fold[CALIBRATION/BLOCK];
        for(int r=select;r<calibrate;r++)fit.add(x[r],y[targets[r]]);
        for(int k=0;k<walk.length;k++){
            int first=calibrate+k*BLOCK,stop=first+BLOCK;
            fit.freeze();
            Fold fold=walk[k]=new Fold(bars[from+targets[first-1]].t+MIN,
                bars[from+targets[first]].t,bars[from+targets[stop-1]].t+MIN);
            for(int r=first;r<stop;r++){
                double actual=y[targets[r]],error=Math.abs(x[r].estimate(contest.choice,fit.centers)-actual);
                fold.errors+=error;fold.flat+=Math.abs(actual);
                neutral[r-calibrate]=Math.abs(actual)/x[r].scale;
                residual[r-calibrate]=error/x[r].scale;
            }
            for(int r=first;r<stop;r++)fit.add(x[r],y[targets[r]]);
        }
        fit.freeze();
        double width=quantile(neutral),shadowWidth=quantile(residual);
        Check full=new Check(),recent=new Check();
        for(int r=test;r<usable;r++){
            double yhat=x[r].estimate(contest.choice,fit.centers),actual=y[targets[r]];
            double band=width*x[r].scale,shadowBand=shadowWidth*x[r].scale;
            boolean conflict=contest.disagrees(x[r],fit.centers);
            full.score(yhat,actual,band,shadowBand,conflict);
            if(r>=usable-BLOCK)recent.score(yhat,actual,band,shadowBand,conflict);
        }
        State next=new State(y,n-1);
        Result result=new Result(bars[end-1],now,select,contest,next,fit.centers,walk,width,shadowWidth,full,recent,
            bars[from+targets[select]].t,bars[from+targets[calibrate-1]].t+MIN,
            bars[from+targets[test]].t,bars[from+targets[usable-1]].t+MIN);
        if(!(result.radius>0&&result.radius<10000&&result.shadowRadius>=0&&result.shadowRadius<10000))return null;
        return positive(result.low())&&positive(result.high())?result:null;
    }

    /** Engine monitor owns this ledger. Freeze once, score only against an observed,
     * undisputed next close. Missed intervals and late calculations stay distinct. */
    static final class Ledger {
        private Result pending;
        private long lastOrigin=-1,lastScored=-1;
        private int scored,missed,late,hits,changed,knownTargets;
        private double errors,flat;
        private final ArrayDeque<JSONObject> recent=new ArrayDeque<>();
        void accept(Result next,long published,NavigableMap<Long,Bar> bars,Set<Long> disputed){
            if(pending!=null&&published>=pending.target){
                Bar label=bars.get(pending.origin);
                boolean valid=published-pending.target<=15000&&label!=null&&label.t==pending.origin
                    &&label.v>0&&!disputed.contains(label.t)&&!disputed.contains(pending.origin-MIN);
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
            // An archived result can never be issued against an already known close.
            if(!bars.isEmpty()&&bars.lastKey()>=next.origin){knownTargets++;return;}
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
                .put("late_starts",late).put("already_observed_targets",knownTargets)
                .put("conflict_resets",changed).put("last_scored_target",lastScored)
                .put("last_20",new JSONArray(recent));
        }
    }
}
