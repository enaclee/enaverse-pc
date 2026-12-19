package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** L10 fixed-family retrain, immutable artifact and disjoint development validation.
 * A historical screen is not independent OOS certification. */
public final class LifecycleStudy{
    public static final String VERSION="lifecycle-ridge-v1";
    public static final int LOOKBACK=6,MAX_EVAL=768,MIN_EVAL=100,MIN_BLOCKS=6;
    private LifecycleStudy(){}
    public static final class Frame{
        public final ModelAdapter.Snapshot snapshot;public final double anchor;public final String hash;public final long latest;
        Frame(ModelAdapter.Snapshot s,double a,String h,long l){snapshot=s;anchor=a;hash=h;latest=l;}
    }
    public static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    public static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    public static Frame frame(String market,int h,long origin,long decision,Map<Long,ResearchDataset.Row> rows)throws JSONException{
        double[] c=new double[6];long latest=0;JSONArray ids=new JSONArray();
        for(int i=1;i<=6;i++){
            ResearchDataset.Row r=rows.get(origin-i*MIN);if(!eligible(r,decision))return null;
            Market.Bar b=r.bar;c[i-1]=b.c;latest=Math.max(latest,r.available);
            ids.put(new JSONArray().put(b.t).put(b.o).put(b.h).put(b.l).put(b.c).put(b.v).put(r.source).put(r.received).put(r.available));
        }
        double[] f={log(c[0],c[1]),log(c[0],c[3]),log(c[0],c[5])};
        for(double v:f)if(!ModelAdapter.bounded(v))return null;
        return new Frame(new ModelAdapter.Snapshot(market,origin,decision,h,f),c[0],RidgeReturnModel.sha(ids.toString()),latest);
    }
    public static JSONArray vector(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double v:a)j.put(v);return j;}
    public static JSONObject protocol(ResearchDataset d,String sha)throws JSONException{
        if(d.lookback<LOOKBACK||d.decisionDelayMs!=30000||sha==null||!sha.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Lifecycle requires verified dataset with six bars and 30s delay");
        return new JSONObject().put("version",VERSION).put("dataset_sha",sha).put("market",d.market).put("horizon",d.horizon).put("start",d.start).put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("frozen",d.frozen).put("embargo",d.embargo)
            .put("model",RidgeReturnModel.ID).put("lambda",RidgeReturnModel.LAMBDA).put("min_train",ModelAdapter.MIN_TRAIN).put("min_eval",MIN_EVAL).put("min_blocks",MIN_BLOCKS)
            .put("selection","fixed train, no validation refit, no TEST, no automatic promotion");
    }
    /** V1 historical studies remain reproducible; adaptive studies may not score labels that arrived in TEST. */
    public static JSONObject protocol(ResearchDataset d,String sha,boolean adaptive)throws JSONException{
        JSONObject p=protocol(d,sha);
        return adaptive?p.put("adaptive_validation_cutoff",d.validationEnd):p;
    }
    private static final class Training{
        final List<ModelAdapter.Example> examples;final JSONArray members;final int scheduled;
        Training(List<ModelAdapter.Example> x,JSONArray m,int n){examples=x;members=m;scheduled=n;}
    }
    private static Training training(ResearchDataset d,Map<Long,ResearchDataset.Row> rows)throws JSONException{
        long step=d.horizon*MIN;List<ModelAdapter.Example> train=new ArrayList<>();JSONArray members=new JSONArray();int scheduledTrain=0;
        for(long o=d.start+(step-d.start%step)%step;o<d.trainEnd;o+=step){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TRAIN||o+(d.horizon+(long)d.embargo)*MIN>d.trainEnd)continue;scheduledTrain++;
            Frame f=frame(d.market,d.horizon,o,o+d.decisionDelayMs,rows);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(f!=null&&eligible(y,d.trainEnd)){double label=log(y.bar.c,f.anchor);if(ModelAdapter.bounded(label))train.add(new ModelAdapter.Example(f.snapshot,y.available,label));}
        }
        if(train.size()>ModelAdapter.MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-ModelAdapter.MAX_TRAIN,train.size()));
        for(ModelAdapter.Example e:train)members.put(new JSONArray().put(e.snapshot.origin).put(e.snapshot.decision).put(e.available).put(vector(new double[]{e.snapshot.feature(0),e.snapshot.feature(1),e.snapshot.feature(2)})).put(e.label));
        return new Training(train,members,scheduledTrain);
    }
    /** Reconstruct exact matured training membership from the verified frozen archive.
     * Does not evaluate validation/TEST or modify a model pointer. Caller must verify archive bytes. */
    public static RidgeReturnModel.Fitted verifyTrainingFromDataset(ResearchDataset d,String sha,JSONObject report)throws JSONException{
        JSONObject expected=protocol(d,sha,report.getJSONObject("protocol").has("adaptive_validation_cutoff"));
        if(!expected.toString().equals(report.getJSONObject("protocol").toString()))throw new IllegalArgumentException("Dataset protocol mismatch");
        TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.trainEnd)rows.put(r.bar.t,r);
        Training actual=training(d,rows);
        if(actual.scheduled!=report.getInt("train_scheduled")||!actual.members.toString().equals(report.getJSONArray("train_members").toString()))throw new IllegalArgumentException("Dataset training membership mismatch");
        return verifyTraining(report);
    }
    public static JSONObject evaluate(ResearchDataset d,String sha)throws JSONException{
        return evaluate(d,sha,false);
    }
    public static JSONObject evaluate(ResearchDataset d,String sha,boolean adaptive)throws JSONException{
        JSONObject p=protocol(d,sha,adaptive);TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN;Training training=training(d,rows);List<ModelAdapter.Example> train=training.examples;JSONArray members=training.members;int scheduledTrain=training.scheduled;
        RidgeReturnModel.Fitted model=null;RidgeReturnModel m=new RidgeReturnModel();
        if(train.size()>=ModelAdapter.MIN_TRAIN)model=(RidgeReturnModel.Fitted)m.restore(m.fit(d.market,sha,d.horizon,d.trainEnd,d.embargo,train).serialize());
        long stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_EVAL*step-1)/(MAX_EVAL*step));
        JSONArray slots=new JSONArray();int scheduled=0,issued=0,n=0,covered=0;double base=0,med=0,err=0,width=0;Set<Long> blocks=new HashSet<>();ValidationStatistics stat=new ValidationStatistics();
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            JSONObject slot=new JSONObject().put("origin",o);
            Frame f=frame(d.market,d.horizon,o,o+d.decisionDelayMs,rows);
            if(f==null||model==null){slots.put(slot.put("state",f==null?"INPUT_UNAVAILABLE":"INSUFFICIENT_TRAIN"));continue;}
            ModelAdapter.Prediction pred=model.predict(f.snapshot);if(!pred.issued()){slots.put(slot.put("state",pred.state));continue;}
            issued++;slot.put("input_sha",f.hash).put("anchor",f.anchor).put("features",vector(new double[]{f.snapshot.feature(0),f.snapshot.feature(1),f.snapshot.feature(2)})).put("prediction",vector(new double[]{pred.low,pred.median,pred.high}));
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(!eligible(y,adaptive?d.validationEnd:d.frozen)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double a=log(y.bar.c,f.anchor);if(!ModelAdapter.bounded(a)){slots.put(slot.put("state","TARGET_RANGE"));continue;}
            n++;base+=Math.abs(a);med+=Math.abs(a-model.baseline().median);err+=Math.abs(a-pred.median);if(a>=pred.low&&a<=pred.high)covered++;width+=pred.high-pred.low;blocks.add(o/(180*MIN));stat.add(o,a,pred.median);
            slots.put(slot.put("state","SCORED").put("actual",a).put("available",y.available));
        }
        String state=model==null?"INSUFFICIENT_TRAIN":n<MIN_EVAL||blocks.size()<MIN_BLOCKS||n<.5*scheduled?"INSUFFICIENT_VALIDATION":err>=.95*Math.min(base,med)?"HISTORICAL_NOT_BEATEN":"SHADOW_ELIGIBLE_RESEARCH";
        return new JSONObject().put("protocol",p).put("state",state).put("artifact",model==null?JSONObject.NULL:model.serialize()).put("train_members",members).put("train_scheduled",scheduledTrain).put("scheduled",scheduled).put("slots",slots).put("issued",issued).put("scored",n)
            .put("blocks",blocks.size()).put("mae",n==0?JSONObject.NULL:err/n).put("zero_mae",n==0?JSONObject.NULL:base/n).put("median_mae",n==0?JSONObject.NULL:med/n).put("coverage",n==0?JSONObject.NULL:covered/(double)n).put("width",n==0?JSONObject.NULL:width/n)
            .put("diagnostics",stat.json(scheduled,issued,1)).put("independent_oos",false).put("promotion_allowed",false);
    }
    /** Refit from the persisted ordered numeric examples, not merely trusting artifact metadata.
     * Source lineage is independently bound to the immutable dataset archive. */
    public static RidgeReturnModel.Fitted verifyTraining(JSONObject report)throws JSONException{
        JSONObject p=report.getJSONObject("protocol");if(!VERSION.equals(p.getString("version")))throw new IllegalArgumentException("Lifecycle version");
        RidgeReturnModel m=new RidgeReturnModel();RidgeReturnModel.Fitted old=(RidgeReturnModel.Fitted)m.restore(report.getJSONObject("artifact"));
        String market=p.getString("market"),sha=p.getString("dataset_sha");int h=p.getInt("horizon"),embargo=p.getInt("embargo");long cutoff=p.getLong("train_end");
        List<ModelAdapter.Example> train=new ArrayList<>();JSONArray a=report.getJSONArray("train_members");
        if(a.length()!=old.n||a.length()>ModelAdapter.MAX_TRAIN)throw new IllegalArgumentException("Training count");
        long prev=0;
        for(int i=0;i<a.length();i++){
            JSONArray row=a.getJSONArray(i),f=row.getJSONArray(3);if(row.length()!=5||f.length()!=3)throw new IllegalArgumentException("Training row shape");
            long o=row.getLong(0);if(o<p.getLong("start")+LOOKBACK*MIN||o%MIN!=0||prev>0&&o-prev<h*MIN||row.getLong(1)!=o+30000)throw new IllegalArgumentException("Training row schedule");prev=o;
            ModelAdapter.Snapshot x=new ModelAdapter.Snapshot(market,o,row.getLong(1),h,new double[]{f.getDouble(0),f.getDouble(1),f.getDouble(2)});
            train.add(new ModelAdapter.Example(x,row.getLong(2),row.getDouble(4)));
        }
        RidgeReturnModel.Fitted fresh=(RidgeReturnModel.Fitted)m.fit(market,sha,h,cutoff,embargo,train);
        if(!fresh.sha256().equals(old.sha256()))throw new IllegalArgumentException("Training reproducibility mismatch");return fresh;
    }
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Lifecycle interrupted");}
}
