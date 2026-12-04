package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** L07 isolated development DAG: causal features -> matured training -> model adapter ->
 * serialized artifact roundtrip -> predictions -> paired L06 statistics. TEST never evaluated. */
public final class ModelLibraryStudy {
    public static final String VERSION="model-library-ridge-development-v2";
    private static final int LOOKBACK=6,FOLD_MINUTES=360,MAX_ORIGINS=512;
    private ModelLibraryStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Model study interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static ModelAdapter.Snapshot snapshot(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,long o){
        long decision=o+d.decisionDelayMs;
        for(int i=1;i<=LOOKBACK;i++)if(!eligible(rows.get(o-i*MIN),decision))return null;
        double a=rows.get(o-MIN).bar.c;
        return new ModelAdapter.Snapshot(d.market,o,decision,d.horizon,new double[]{log(a,rows.get(o-2*MIN).bar.c),log(a,rows.get(o-4*MIN).bar.c),log(a,rows.get(o-6*MIN).bar.c)});
    }
    public static JSONObject protocol(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Verified dataset, lookback >=6 required");
        ModelAdapter model=new RidgeReturnModel();
        return new JSONObject().put("protocol",VERSION).put("dataset_sha",hash).put("dataset_frozen",d.frozen).put("market",d.market).put("horizon",d.horizon).put("lookback",d.lookback)
            .put("hypothesis","fixed ridge on M1/M3/M5 returns improves paired close-return MAE").put("model",model.id()).put("features",new JSONArray(Arrays.asList(model.requiredFeatures())))
            .put("label","log(target close/last eligible close)*10000").put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo).put("fold_minutes",FOLD_MINUTES)
            .put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("minimum_train",ModelAdapter.MIN_TRAIN).put("maximum_train",ModelAdapter.MAX_TRAIN).put("maximum_origins",MAX_ORIGINS)
            .put("lambda",RidgeReturnModel.LAMBDA).put("ood_z",RidgeReturnModel.OOD_Z).put("baselines",new JSONArray(Arrays.asList("persistence","train-median-quantiles")))
            .put("selection","single fixed candidate; no hyperparameter search; fit only matured earlier examples; VALIDATION only").put("statistics",ValidationStatistics.VERSION)
            .put("multiple_testing","three descriptive paired models, no significance or promotion").put("acceptance","research only; independent future replication and calibrated status required");
    }
    private static JSONArray quantiles(ModelAdapter.Prediction p)throws JSONException{return new JSONArray().put(p.low).put(p.median).put(p.high);}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static final class Loss {
        int n,covered;double abs,sq,bias,width,interval;double[] pin=new double[3];final ValidationStatistics stats=new ValidationStatistics();
        void add(long o,double y,ModelAdapter.Prediction p){
            stats.add(o,y,p.median);n++;double e=p.median-y;abs+=Math.abs(e);sq+=e*e;bias+=e;width+=p.high-p.low;if(y>=p.low&&y<=p.high)covered++;
            interval+=p.high-p.low+10*Math.max(0,p.low-y)+10*Math.max(0,y-p.high);
            double[] v={p.low,p.median,p.high},q={.1,.5,.9};for(int i=0;i<3;i++){double r=y-v[i];pin[i]+=r>=0?q[i]*r:(q[i]-1)*r;}
        }
        JSONObject json(int scheduled,int issued)throws JSONException{
            JSONArray p=new JSONArray();for(double x:pin)p.put(avg(x,n));
            return new JSONObject().put("evidence",stats.json(scheduled,issued,3)).put("mae",avg(abs,n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n)).put("bias",avg(bias,n)).put("pinball",p).put("coverage",avg(covered,n)).put("width",avg(width,n)).put("interval_score",avg(interval,n));
        }
    }
    /** Separate fixed TRAIN-only fit for the optional offline worker. No validation/TEST labels. */
    public static JSONObject trainOnly(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Verified dataset, lookback >=6 required");
        long cutoff=d.trainEnd,step=d.horizon*MIN;NavigableMap<Long,ResearchDataset.Row> rows=new TreeMap<>();
        for(ResearchDataset.Row r:d.rows())if(r.bar.t<cutoff)rows.put(r.bar.t,r);
        List<ModelAdapter.Example> train=new ArrayList<>();int scheduled=0;
        for(long o=d.start+(step-d.start%step)%step;o<cutoff;o+=step){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TRAIN||o+(d.horizon+(long)d.embargo)*MIN>cutoff)continue;
            scheduled++;ModelAdapter.Snapshot x=snapshot(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(x!=null&&eligible(y,cutoff)){double label=log(y.bar.c,rows.get(o-MIN).bar.c);if(ModelAdapter.bounded(label))train.add(new ModelAdapter.Example(x,y.available,label));}
        }
        int eligible=train.size();
        if(train.size()>ModelAdapter.MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-ModelAdapter.MAX_TRAIN,train.size()));
        JSONObject out=new JSONObject().put("protocol","ridge-train-only-v1").put("model",RidgeReturnModel.ID).put("dataset_sha",hash).put("market",d.market).put("horizon",d.horizon).put("cutoff",cutoff).put("embargo",d.embargo).put("delay_ms",d.decisionDelayMs)
            .put("scheduled",scheduled).put("eligible",eligible).put("n",train.size()).put("scope","RESEARCH_ONLY_UNSIGNED_NOT_INSTALLABLE");
        if(train.size()<ModelAdapter.MIN_TRAIN)return out.put("state","INSUFFICIENT_TRAIN").put("artifact",JSONObject.NULL);
        ModelAdapter model=new RidgeReturnModel();ModelAdapter.Artifact fitted=model.fit(d.market,hash,d.horizon,cutoff,d.embargo,train);
        ModelAdapter.Artifact restored=model.restore(new JSONObject(fitted.serialize().toString()));
        if(!fitted.sha256().equals(restored.sha256()))throw new IllegalArgumentException("Artifact roundtrip mismatch");
        JSONArray origins=new JSONArray();for(ModelAdapter.Example e:train)origins.put(e.snapshot.origin);
        return out.put("state","FIT").put("training_origins",origins).put("artifact",restored.serialize()).put("artifact_sha",restored.sha256());
    }
    public static JSONObject evaluate(ResearchDataset d,String hash)throws JSONException{
        JSONObject protocol=protocol(d,hash);ModelAdapter model=new RidgeReturnModel();
        NavigableMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_ORIGINS*step-1)/(MAX_ORIGINS*step));
        List<ModelAdapter.Example> pool=new ArrayList<>();
        for(long o=d.start+(step-d.start%step)%step;o<d.validationEnd;o+=step){
            cancel();ResearchDataset.Partition part=d.partition(o);if(part!=ResearchDataset.Partition.TRAIN&&part!=ResearchDataset.Partition.VALIDATION)continue;
            ModelAdapter.Snapshot x=snapshot(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(x!=null&&eligible(y,d.frozen)){double label=log(y.bar.c,rows.get(o-MIN).bar.c);if(ModelAdapter.bounded(label))pool.add(new ModelAdapter.Example(x,y.available,label));}
        }
        JSONArray folds=new JSONArray(),slots=new JSONArray();Loss[] losses={new Loss(),new Loss(),new Loss()};
        int scheduled=0,eligibleInputs=0,issued=0,scored=0;long lastFold=0;ModelAdapter.Artifact fitted=null;
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            long cutoff=Math.max(d.trainEnd,o/(FOLD_MINUTES*MIN)*(FOLD_MINUTES*MIN));
            if(cutoff!=lastFold){
                lastFold=cutoff;fitted=null;List<ModelAdapter.Example> train=new ArrayList<>();
                for(ModelAdapter.Example e:pool)if(e.snapshot.origin+(d.horizon+(long)d.embargo)*MIN<=cutoff&&e.available<=cutoff&&e.snapshot.decision<=cutoff)train.add(e);
                if(train.size()>ModelAdapter.MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-ModelAdapter.MAX_TRAIN,train.size()));
                JSONObject f=new JSONObject().put("cutoff",cutoff).put("n",train.size());
                if(train.size()>=ModelAdapter.MIN_TRAIN){
                    // Fit and validate the actual serialized artifact before any outer prediction.
                    ModelAdapter.Artifact original=model.fit(d.market,hash,d.horizon,cutoff,d.embargo,train);
                    fitted=model.restore(new JSONObject(original.serialize().toString()));
                    JSONArray ids=new JSONArray();for(ModelAdapter.Example e:train)ids.put(e.snapshot.origin);
                    f.put("state","FIT").put("training_origins",ids).put("artifact",fitted.serialize());
                }else f.put("state","INSUFFICIENT_TRAIN");
                folds.put(f);
            }
            JSONObject slot=new JSONObject().put("origin",o);
            ModelAdapter.Snapshot x=snapshot(d,rows,o);
            if(x==null){slots.put(slot.put("state","INPUT_UNAVAILABLE"));continue;}eligibleInputs++;
            if(fitted==null){slots.put(slot.put("state","INSUFFICIENT_TRAIN"));continue;}
            ModelAdapter.Prediction p=fitted.predict(x);
            slot.put("artifact_sha",fitted.sha256());
            if(!p.issued()){slots.put(slot.put("state",p.state));continue;}
            ModelAdapter.Prediction baseline=((RidgeReturnModel.Fitted)fitted).baseline();
            if(!baseline.issued()){slots.put(slot.put("state","BASELINE_UNAVAILABLE"));continue;}
            ModelAdapter.Prediction[] predictions={ModelAdapter.Prediction.issued(0,0,0),baseline,p};issued++;
            JSONArray values=new JSONArray();for(ModelAdapter.Prediction v:predictions)values.put(quantiles(v));slot.put("predictions",values).put("explanation",((RidgeReturnModel.Fitted)fitted).explanation(x)).put("anchor",rows.get(o-MIN).bar.c);
            // No target value is supplied to predict.
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(!eligible(y,d.frozen)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,rows.get(o-MIN).bar.c);
            if(!ModelAdapter.bounded(actual)){slots.put(slot.put("state","TARGET_NUMERIC_RANGE"));continue;}
            scored++;for(int i=0;i<3;i++)losses[i].add(o,actual,predictions[i]);
            slots.put(slot.put("state","SCORED").put("actual",actual).put("target_available",y.available));
        }
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("eligible_inputs",eligibleInputs).put("issued",issued).put("scored",scored).put("stride_minutes",stride/MIN).put("folds",folds).put("slots",slots)
            .put("metrics",new JSONObject().put("persistence",losses[0].json(scheduled,issued)).put("train_median",losses[1].json(scheduled,issued)).put(RidgeReturnModel.ID,losses[2].json(scheduled,issued)))
            .put("limits","Research-only, no TEST or live publication. All paired metrics conditional on candidate issue; scheduled denominator includes abstentions. Standardized training-only ridge; residual intervals uncalibrated; OOD threshold engineering default. No verified market skill, no promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L07 · RIDGE / MODEL ADAPTER\nTRAIN/VALIDATION, без TEST\nЗапланировано ").append(out.getInt("scheduled")).append(" · доступные входы ").append(out.getInt("eligible_inputs")).append(" · выдано ").append(out.getInt("issued")).append(" · оценено ").append(out.getInt("scored"));
        for(String name:new String[]{"persistence","train_median",RidgeReturnModel.ID}){
            JSONObject m=out.getJSONObject("metrics").getJSONObject(name),e=m.getJSONObject("evidence");
            s.append("\n\n").append(name).append(" · MAE ").append(m.get("mae")).append(" · RMSE ").append(m.get("rmse")).append(" · skill ").append(e.get("skill")).append("\n").append(e.getString("state"));
        }return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
