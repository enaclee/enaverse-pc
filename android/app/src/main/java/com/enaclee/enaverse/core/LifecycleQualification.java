package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Separate local forward-in-time historical qualification of a frozen candidate.
 * Window is determined at registration, not chosen after observing outcomes.
 * This is not a recorded prospective prediction or external attestation. */
public final class LifecycleQualification{
    public static final String VERSION="lifecycle-fixed-oos-v1";
    public static final long STEP=30*MIN,SPAN=12*1440*MIN,GRACE=30*MIN;
    public static final int SLOTS=(int)(SPAN/STEP);
    private LifecycleQualification(){}
    public static long startAfter(long registered){return (registered/STEP+2)*STEP;}
    public static JSONObject calibration(JSONObject train,RidgeReturnModel.Fitted model)throws JSONException{
        JSONObject p=train.getJSONObject("protocol");long start=p.getLong("train_end"),end=p.getLong("validation_end");
        if(!LifecycleStudy.VERSION.equals(p.getString("version"))||!model.market.equals(p.getString("market"))||
            !model.datasetSha.equals(p.getString("dataset_sha"))||model.horizon!=p.getInt("horizon")||
            model.embargo!=p.getInt("embargo")||model.cutoff!=start||end<=start||
            !model.sha256().equals(train.getJSONObject("artifact").getString("sha256")))throw new IllegalArgumentException("Calibration scope");
        List<IntervalCalibration.Row> rows=new ArrayList<>();double width=0;JSONArray slots=train.getJSONArray("slots");
        if(slots.length()!=train.getInt("scheduled")||slots.length()>LifecycleStudy.MAX_EVAL)throw new IllegalArgumentException("Calibration schedule");
        long prev=0;int scored=0;
        for(int i=0;i<slots.length();i++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Calibration interrupted");
            JSONObject s=slots.getJSONObject(i);long o=s.getLong("origin");
            if(o%MIN!=0||o<start+(LifecycleStudy.LOOKBACK+(long)model.embargo)*MIN||o+(long)model.horizon*MIN>end||prev>0&&o-prev<model.horizon*MIN)throw new IllegalArgumentException("Calibration slot origin");
            prev=o;if(!"SCORED".equals(s.getString("state")))continue;scored++;
            long available=s.getLong("available");if(available<o+model.horizon*MIN||available>p.getLong("frozen"))throw new IllegalArgumentException("Calibration label availability");
            if(available>end||o+(model.horizon+(long)model.embargo)*MIN>end)continue;
            double[] q=vector(s.getJSONArray("prediction")),features=vector(s.getJSONArray("features"));
            ModelAdapter.Prediction predicted=model.predict(new ModelAdapter.Snapshot(model.market,o,o+30000,model.horizon,features));
            if(!predicted.issued()||!Arrays.equals(q,new double[]{predicted.low,predicted.median,predicted.high}))throw new IllegalArgumentException("Calibration prediction mismatch");
            rows.add(new IntervalCalibration.Row(o,available,s.getDouble("actual"),q));width+=q[2]-q[0];
        }
        if(scored!=train.getInt("scored"))throw new IllegalArgumentException("Calibration scored count");
        IntervalCalibration f=null;if(rows.size()>=IntervalCalibration.MIN)try{f=IntervalCalibration.fit(rows,start,end,model.horizon,model.embargo);}catch(IllegalArgumentException ex){if(!"Insufficient calibration time blocks".equals(ex.getMessage()))throw ex;}
        boolean ok=f!=null&&rows.size()>=.5*train.getInt("scheduled")&&f.expansion<=4*Math.max(1,width/Math.max(1,rows.size()));
        return new JSONObject().put("artifact_sha",model.sha256()).put("state",ok?"FROZEN_DEVELOPMENT_CALIBRATOR":"CALIBRATION_INSUFFICIENT").put("n",rows.size()).put("fit",f==null?JSONObject.NULL:f.json()).put("scope","historical development VALIDATION; not independent evidence");
    }
    /** Refit the calibration from stored, model-checked development predictions before admission. */
    public static JSONObject verifyCalibration(JSONObject train,RidgeReturnModel.Fitted model)throws JSONException{
        JSONObject actual=calibration(train,model),stored=train.getJSONObject("calibration");
        if(!actual.toString().equals(stored.toString()))throw new IllegalArgumentException("Calibration evidence mismatch");
        return actual;
    }
    public static double expansion(JSONObject cal,RidgeReturnModel.Fitted model)throws JSONException{
        if(!model.sha256().equals(cal.getString("artifact_sha"))||!"FROZEN_DEVELOPMENT_CALIBRATOR".equals(cal.getString("state")))throw new IllegalArgumentException("Unusable calibrator");
        double e=cal.getJSONObject("fit").getDouble("expansion_bps");if(!ModelAdapter.bounded(e)||e<0)throw new IllegalArgumentException("Calibration expansion");return e;
    }
    public static double[] expanded(ModelAdapter.Prediction p,double e){
        if(!p.issued())return null;double[] q={p.low-e,p.median,p.high+e};return ForecastDecisionGate.quantiles(q)?q:null;
    }
    private static double[] vector(JSONArray a)throws JSONException{if(a.length()!=3)throw new IllegalArgumentException("Vector");return new double[]{a.getDouble(0),a.getDouble(1),a.getDouble(2)};}
    private static void source(JSONArray a,ResearchDataset.Row r)throws JSONException{
        Market.Bar b=r.bar;a.put(new JSONArray().put(b.t).put(b.o).put(b.h).put(b.l).put(b.c).put(b.v).put(r.source==null?JSONObject.NULL:r.source).put(r.received).put(r.available).put(r.conflict));
    }
    public static JSONObject evaluate(RidgeReturnModel.Fitted model,JSONObject cal,long registered,long start,long end,long now,Map<Long,ResearchDataset.Row> rows)throws JSONException{
        if(start!=startAfter(registered)||end!=start+SPAN||now<end+GRACE||model.cutoff>=start||rows.size()>ResearchDataset.MAX_MINUTES)throw new IllegalArgumentException("OOS schedule");
        double e=expansion(cal,model);JSONArray slots=new JSONArray(),sourceRows=new JSONArray();Set<Long> included=new TreeSet<>();ValidationStatistics stat=new ValidationStatistics();
        int n=0,issued=0,covered=0;double err=0,zero=0,median=0,rawInterval=0,interval=0;
        for(long o=start;o<end;o+=STEP){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Qualification interrupted");
            JSONObject slot=new JSONObject().put("origin",o);
            for(int i=1;i<=6;i++)included.add(o-i*MIN);included.add(o+(model.horizon-1)*MIN);
            LifecycleStudy.Frame f=LifecycleStudy.frame(model.market,model.horizon,o,o+30000,rows);
            if(f==null){slots.put(slot.put("state","INPUT_UNAVAILABLE"));continue;}
            ModelAdapter.Prediction p=model.predict(f.snapshot);double[] q=expanded(p,e);
            if(q==null){slots.put(slot.put("state",p.issued()?"INVALID_EXPANDED":p.state));continue;}
            issued++;slot.put("input_sha",f.hash).put("anchor",f.anchor).put("prediction",LifecycleStudy.vector(q));
            ResearchDataset.Row y=rows.get(o+(model.horizon-1)*MIN);
            if(!LifecycleStudy.eligible(y,end+GRACE)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double a=LifecycleStudy.log(y.bar.c,f.anchor);if(!ModelAdapter.bounded(a)){slots.put(slot.put("state","TARGET_RANGE"));continue;}
            n++;err+=Math.abs(a-q[1]);zero+=Math.abs(a);median+=Math.abs(a-model.baseline().median);if(a>=q[0]&&a<=q[2])covered++;
            rawInterval+=score(a,p.low,p.high);interval+=score(a,q[0],q[2]);stat.add(o,a,q[1]);
            slots.put(slot.put("state","SCORED").put("actual",a).put("available",y.available));
        }
        for(long t:included){ResearchDataset.Row r=rows.get(t);if(r!=null)source(sourceRows,r);}
        JSONObject evidence=stat.json(SLOTS,issued,1);double coverage=n==0?Double.NaN:covered/(double)n;
        String state=n<SLOTS/2?"OOS_INSUFFICIENT":err>=.95*Math.min(zero,median)||!"REPLICATION_REQUIRED".equals(evidence.getString("state"))?"OOS_NOT_BEATEN":
            coverage<.70||coverage>.90||interval>1.10*rawInterval?"OOS_CALIBRATION_REJECTED":"OOS_RESEARCH_ELIGIBLE";
        return new JSONObject().put("version",VERSION).put("artifact_sha",model.sha256()).put("calibration",cal).put("registered",registered).put("start",start).put("end",end).put("cutoff",end+GRACE).put("evaluated_at",now)
            .put("market",model.market).put("horizon",model.horizon).put("state",state).put("scheduled",SLOTS).put("issued",issued).put("scored",n).put("slots",slots).put("source_rows",sourceRows).put("source_sha",RidgeReturnModel.sha(sourceRows.toString()))
            .put("mae",n==0?JSONObject.NULL:err/n).put("zero_mae",n==0?JSONObject.NULL:zero/n).put("median_mae",n==0?JSONObject.NULL:median/n).put("coverage",n==0?JSONObject.NULL:coverage)
            .put("raw_interval_score",n==0?JSONObject.NULL:rawInterval/n).put("expanded_interval_score",n==0?JSONObject.NULL:interval/n).put("statistics",evidence)
            .put("external_attestation",false).put("promotion_allowed",false).put("limits","Frozen artifact evaluated on a fixed later window with recorded availability. Historical replay, not actually committed future predictions; local qualification only.");
    }
    /** Reproduce a sealed historical report from its frozen source slice, without reopening the live Store. */
    public static JSONObject verifySealedReplay(RidgeReturnModel.Fitted model, JSONObject verifiedCalibration,
            long registeredAt, long asOf, JSONObject sealed)throws JSONException{
        return SealedQualificationReplay.verify(model,verifiedCalibration,registeredAt,asOf,sealed);
    }
    private static double score(double y,double lo,double hi){return hi-lo+10*Math.max(0,lo-y)+10*Math.max(0,y-hi);}
}
