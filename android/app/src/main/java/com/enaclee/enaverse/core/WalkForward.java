package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Fixed development protocol, independent of the legacy model's own historical gate.
 * Outer VALIDATION only; never reads TEST prices. Inner fit/selection purged by label availability.
 * Fixed candidates and thresholds; all trials retained. Not blind final OOS or promotion. */
public final class WalkForward {
    private WalkForward(){}
    public static final String VERSION="walk-forward-development-v5";
    public static final int FOLD_MINUTES=360, MAX_ORIGINS=512, MIN_FIT=60, MIN_TUNE=30, MAX_SCALP=32;
    private static final double[] WEIGHTS={-1,0,1};
    private static final String[] NAMES={"persistence","train-median","reversal","momentum","inner-selected","cscalp-own-legacy"};
    private static final double[] Q={.1,.5,.9};
    private static final class Sample{
        final long origin,available;final double x,y;
        Sample(long o,long a,double x,double y){origin=o;available=a;this.x=x;this.y=y;}
    }
    private static final class Prediction{
        final double lo,mid,hi;
        Prediction(double lo,double mid,double hi){this.lo=lo;this.mid=mid;this.hi=hi;if(!Double.isFinite(lo)||!Double.isFinite(mid)||!Double.isFinite(hi)||lo>mid||mid>hi)throw new IllegalArgumentException("Invalid prediction");}
        JSONArray json()throws JSONException{return new JSONArray().put(lo).put(mid).put(hi);}
    }
    private static final class Metrics{
        int n,up,down,hitUp,hitDown,flat,abstain,covered;double abs,sq,bias,base,width,interval;final double[] pin=new double[3];final Map<Long,double[]> blocks=new TreeMap<>();
        final ValidationStatistics evidence=new ValidationStatistics();
        void add(long t,Prediction p,double y){
            evidence.add(t,y,p.mid);
            double e=p.mid-y,b=Math.abs(y),a=Math.abs(e);n++;abs+=a;sq+=e*e;bias+=e;base+=b;width+=p.hi-p.lo;
            if(y>=p.lo&&y<=p.hi)covered++;
            interval+=p.hi-p.lo+10*Math.max(0,p.lo-y)+10*Math.max(0,y-p.hi);
            double[] v={p.lo,p.mid,p.hi};for(int i=0;i<3;i++){double r=y-v[i];pin[i]+=r>=0?Q[i]*r:(Q[i]-1)*r;}
            if(y>0){up++;if(p.mid>0)hitUp++;}else if(y<0){down++;if(p.mid<0)hitDown++;}else flat++;
            if(y!=0&&p.mid==0)abstain++;
            double[] block=blocks.computeIfAbsent(t/(FOLD_MINUTES*MIN),k->new double[2]);block[0]+=b-a;block[1]++;
        }
        JSONObject json(int scheduled,int issued)throws JSONException{
            JSONArray losses=new JSONArray();for(double p:pin)losses.put(mean(p,n));
            Object ci=JSONObject.NULL;
            if(n>=100&&blocks.size()>=20){
                List<double[]> bs=new ArrayList<>(blocks.values());Random rng=new Random(64022);double[] x=new double[1000];
                for(int j=0;j<x.length;j++){double s=0,c=0;for(int k=0;k<bs.size();k++){double[] a=bs.get(rng.nextInt(bs.size()));s+=a[0];c+=a[1];}x[j]=s/c;}
                Arrays.sort(x);ci=new JSONArray().put(x[24]).put(x[974]);
            }
            return new JSONObject().put("evidence",evidence.json(scheduled,issued,6)).put("n",n).put("mae",mean(abs,n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n)).put("bias",mean(bias,n))
                .put("paired_persistence_mae",mean(base,n)).put("skill",base>0?1-abs/base:JSONObject.NULL).put("pinball_p10_p50_p90",losses)
                .put("coverage",mean(covered,n)).put("width",mean(width,n)).put("interval_score",mean(interval,n))
                .put("balanced_directional_accuracy",up>0&&down>0?.5*(hitUp/(double)up+hitDown/(double)down):JSONObject.NULL)
                .put("actual_up",up).put("actual_down",down).put("actual_flat",flat).put("correct_up",hitUp).put("correct_down",hitDown).put("direction_abstain",abstain)
                .put("six_hour_blocks",blocks.size()).put("paired_delta_ci_diagnostic",ci);
        }
    }
    private static Object mean(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static double log(double a,double b){return (Math.log(a)-Math.log(b))*10000;}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Walk-forward interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static Sample sample(ResearchDataset ds,NavigableMap<Long,ResearchDataset.Row> rows,long origin){
        if(ds.partition(origin)!=ResearchDataset.Partition.TRAIN&&ds.partition(origin)!=ResearchDataset.Partition.VALIDATION)return null;
        ResearchDataset.Row a=rows.get(origin-MIN),b=rows.get(origin-2*MIN),y=rows.get(origin+(ds.horizon-1)*MIN);
        if(!eligible(a,origin+ds.decisionDelayMs)||!eligible(b,origin+ds.decisionDelayMs)||!eligible(y,ds.frozen))return null;
        return new Sample(origin,y.available,ds.horizon*log(a.bar.c,b.bar.c),log(y.bar.c,a.bar.c));
    }
    private static double quantile(double[] sorted,double q){double i=q*(sorted.length-1);int l=(int)i;return sorted[l]+(sorted[Math.min(l+1,sorted.length-1)]-sorted[l])*(i-l);}
    private static Prediction fit(List<Sample> samples,double weight,double x){
        if(samples.isEmpty())throw new IllegalArgumentException("Empty fit");
        double[] r=new double[samples.size()];for(int i=0;i<r.length;i++)r[i]=samples.get(i).y-weight*samples.get(i).x;Arrays.sort(r);
        return new Prediction(weight*x+quantile(r,.1),weight*x+quantile(r,.5),weight*x+quantile(r,.9));
    }
    private static List<Sample> matured(List<Sample> samples,long cutoff,int h,int embargo){
        List<Sample> out=new ArrayList<>();
        for(Sample s:samples)if(s.origin+(h+embargo)*MIN<=cutoff&&s.available<=cutoff)out.add(s);
        return out;
    }
    private static int select(List<Sample> train,List<Sample> tune){
        double[] loss=new double[WEIGHTS.length];for(int i=0;i<WEIGHTS.length;i++){
            Prediction p=fit(train,WEIGHTS[i],0);
            for(Sample t:tune)loss[i]+=Math.abs(p.mid+WEIGHTS[i]*t.x-t.y);
        }
        int best=0;for(int i=1;i<loss.length;i++)if(loss[i]<loss[best])best=i;return best;
    }
    private static JSONArray origins(List<Sample> rows)throws JSONException{JSONArray a=new JSONArray();for(Sample s:rows)a.put(s.origin);return a;}
    public static JSONObject protocol(ResearchDataset ds,String hash)throws JSONException{
        if(hash==null||!hash.matches("[0-9a-f]{64}")||ds.lookback<2)throw new IllegalArgumentException("Verified dataset and >=2 lookback required");
        return new JSONObject().put("protocol",VERSION).put("statistics",ValidationStatistics.VERSION).put("dataset_sha",hash).put("market",ds.market).put("horizon",ds.horizon)
            .put("lookback",ds.lookback).put("decision_delay_ms",ds.decisionDelayMs).put("embargo_minutes",ds.embargo)
            .put("label","log close target / last eligible close * 10000").put("candidate_features","last M1 log return; CScalp own historical gate")
            .put("fold_minutes",FOLD_MINUTES).put("max_origins",MAX_ORIGINS).put("max_scalp_origins",MAX_SCALP).put("minimum_fit",MIN_FIT).put("minimum_tune",MIN_TUNE)
            .put("candidates",new JSONArray(Arrays.asList(NAMES))).put("selection","inner chronological 70/30, purge plus embargo, earliest tied index, MAE; outer VALIDATION only")
            .put("multiplicity","all fixed trials reported; no significance testing, selection on outer results or promotion; replication required")
            .put("acceptance","development diagnostic only; insufficient independent evidence for promotion");
    }
    public static JSONObject evaluate(ResearchDataset ds,String hash)throws JSONException{
        JSONObject protocol=protocol(ds,hash);
        NavigableMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:ds.rows())if(r.bar.t<ds.validationEnd)rows.put(r.bar.t,r);
        long step=ds.horizon*MIN;int multiplier=Math.max(1,(int)((ds.validationEnd-ds.trainEnd+MAX_ORIGINS*step-1)/(MAX_ORIGINS*step)));
        long stride=step*multiplier;
        List<Sample> pool=new ArrayList<>();
        for(long o=ds.start+(step-ds.start%step)%step;o<ds.validationEnd;o+=step){cancel();Sample s=sample(ds,rows,o);if(s!=null)pool.add(s);}
        Metrics[] metrics=new Metrics[NAMES.length];for(int i=0;i<metrics.length;i++)metrics[i]=new Metrics();
        Metrics scalpBase=new Metrics();JSONArray slots=new JSONArray(),folds=new JSONArray();
        int scheduled=0,issued=0,eligible=0,scalpScheduled=0,scalpIssued=0,scalpPairs=0;long lastFold=Long.MIN_VALUE;List<Sample> training=Collections.emptyList();Prediction[] coefficients=null;int selected=-1;
        int scalpEvery=Math.max(1,(MAX_ORIGINS+MAX_SCALP-1)/MAX_SCALP);
        long first=ds.trainEnd+(stride-ds.trainEnd%stride)%stride;
        for(long o=first;o<ds.validationEnd;o+=stride){
            cancel();if(ds.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;
            scheduled++;long fold=Math.max(ds.trainEnd,o/(FOLD_MINUTES*MIN)*(FOLD_MINUTES*MIN));
            if(fold!=lastFold){
                lastFold=fold;training=matured(pool,fold,ds.horizon,ds.embargo);selected=-1;coefficients=null;
                int cut=(int)(training.size()*.7);List<Sample> inner=new ArrayList<>(),tune=new ArrayList<>();
                if(cut>0&&cut<training.size()){
                    long innerBoundary=training.get(cut).origin;
                    inner=matured(training,innerBoundary,ds.horizon,ds.embargo);
                    for(int i=cut;i<training.size();i++)if(training.get(i).origin>=innerBoundary+ds.embargo*MIN)tune.add(training.get(i));
                    if(inner.size()>=MIN_FIT&&tune.size()>=MIN_TUNE){selected=select(inner,tune);coefficients=new Prediction[3];for(int i=0;i<3;i++)coefficients[i]=fit(training,WEIGHTS[i],0);}
                }
                folds.put(new JSONObject().put("fold_start",fold).put("train_origins",origins(training)).put("inner_fit_origins",origins(inner)).put("inner_tune_origins",origins(tune)).put("selected_weight",selected<0?JSONObject.NULL:WEIGHTS[selected]));
            }
            JSONObject slot=new JSONObject().put("origin",o);
            boolean scalpSlot=(scheduled-1)%scalpEvery==0&&scalpScheduled<MAX_SCALP;if(scalpSlot)scalpScheduled++;
            ResearchDataset.Row a=rows.get(o-MIN),b=rows.get(o-2*MIN);
            if(!eligible(a,o+ds.decisionDelayMs)||!eligible(b,o+ds.decisionDelayMs)){
                slot.put("state","INPUT_UNAVAILABLE");if(scalpSlot)slot.put("scalp_state","INPUT_UNAVAILABLE");slots.put(slot);continue;
            }
            double x=ds.horizon*log(a.bar.c,b.bar.c);
            Prediction[] predicted=null;
            if(coefficients!=null){
                issued++;predicted=new Prediction[5];predicted[0]=new Prediction(0,0,0);predicted[1]=coefficients[1];
                Prediction r=coefficients[0],m=coefficients[2];predicted[2]=new Prediction(r.lo-x,r.mid-x,r.hi-x);predicted[3]=new Prediction(m.lo+x,m.mid+x,m.hi+x);
                predicted[4]=predicted[selected==0?2:selected==1?1:3];
                // Preserve every issuance, including those with no scoreable outcome.
                JSONArray preds=new JSONArray();
                for(Prediction p:predicted)preds.put(p.json());
                slot.put("predictions",preds);
            }
            // Actual CScalp own algorithm, strict as-of map, no peer or target data.
            Prediction scalp=null;
            if(scalpSlot){
                TreeMap<Long,Market.Bar> known=new TreeMap<>();
                for(ResearchDataset.Row r:rows.headMap(o,false).values())if(eligible(r,o+ds.decisionDelayMs))known.put(r.bar.t,r.bar);
                if(known.size()<800)slot.put("scalp_state","INSUFFICIENT_HISTORY");
                else{
                    HistoricalSampleGate gate=new HistoricalSampleGate(ds.market,Collections.singletonMap(ds.market,21),Collections.singletonMap(ds.market,rows),Collections.singletonMap(ds.market,known),o+ds.decisionDelayMs,ds.decisionDelayMs);
                    ScalpStudy.Result r=ScalpStudy.compute(known,new TreeMap<>(),o+ds.decisionDelayMs,gate);
                    slot.put("scalp_feature_rejections",gate.featureRejected).put("scalp_label_rejections",gate.labelRejected).put("scalp_fit_rejections",gate.fitRejected);
                    slot.put("scalp_state",r.state);
                    if(r.passed&&r.available()&&r.origin==o&&!r.peer){
                        int h=ds.horizon-1;scalp=new Prediction(log(r.low[h],r.anchor),log(r.median[h],r.anchor),log(r.high[h],r.anchor));scalpIssued++;
                        slot.put("scalp_prediction",scalp.json());
                    }
                }
            }
            // Read outcome only after all predictions at this origin are fixed.
            ResearchDataset.Row target=rows.get(o+(ds.horizon-1)*MIN);
            if(!eligible(target,ds.frozen)){slot.put("state","TARGET_UNAVAILABLE");slots.put(slot);continue;}
            double y=log(target.bar.c,a.bar.c);slot.put("actual",y);
            if(scalp!=null){scalpPairs++;metrics[5].add(o,scalp,y);scalpBase.add(o,new Prediction(0,0,0),y);}
            if(predicted==null){slot.put("state","INSUFFICIENT_TRAIN_TUNE");slots.put(slot);continue;}
            eligible++;for(int i=0;i<predicted.length;i++)metrics[i].add(o,predicted[i],y);
            slot.put("state","SCORED");slots.put(slot);
        }
        JSONObject result=new JSONObject();for(int i=0;i<NAMES.length;i++)result.put(NAMES[i],metrics[i].json(i==5?scalpScheduled:scheduled,i==5?scalpIssued:issued));
        result.put("scalp-paired-persistence",scalpBase.json(scalpScheduled,scalpIssued));
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("common_pairs",eligible).put("scalp_scheduled",scalpScheduled).put("scalp_issued",scalpIssued).put("scalp_pairs",scalpPairs)
            .put("stride_minutes",stride/MIN).put("folds",folds).put("slots",slots).put("metrics",result)
            .put("limitations","Conservative conflict quarantine as of freeze; strict local recorded availability; selected single-market dataset not blind. Legacy six-hour diagnostic and additional nominal family-adjusted 3/6/12-hour block sensitivity; dependence across blocks and cross-experiment multiplicity not controlled. CScalp own uses strict historical parity and fit-label gates in bounded replay, not comparable to other candidates except its paired baseline. Forecast and peer need multi-market archive. No promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("WALK_FORWARD · ").append(out.getJSONObject("protocol").getString("protocol")).append("\nПроверка разработки; TEST не читается.\nЗапланировано ").append(out.getInt("scheduled")).append(" · общих пар ").append(out.getInt("common_pairs")).append("\nCScalp own: запланировано ").append(out.getInt("scalp_scheduled")).append(" · выдано ").append(out.getInt("scalp_issued")).append(" · оценено ").append(out.getInt("scalp_pairs"));
        JSONObject m=out.getJSONObject("metrics");for(String name:NAMES){JSONObject a=m.getJSONObject(name);s.append("\n\n").append(name).append(" · n=").append(a.getInt("n")).append("\nMAE ").append(a.get("mae")).append(" · RMSE ").append(a.get("rmse")).append(" · skill ").append(a.get("skill")).append("\nPinball P10/50/90 ").append(a.getJSONArray("pinball_p10_p50_p90")).append("\nПокрытие ").append(a.get("coverage")).append(" · ширина ").append(a.get("width")).append(" · interval score ").append(a.get("interval_score")).append("\nBalanced direction ").append(a.get("balanced_directional_accuracy")).append(" · CI ").append(a.get("paired_delta_ci_diagnostic"));}
        return s.append("\n\n").append(out.getString("limitations")).toString();
    }
}
