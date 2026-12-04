package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** L08. Fixed base fit, disjoint chronological calibration, then untouched VALIDATION.
 * No use of TEST and no live authorization. Calibration does not establish model skill. */
public final class CalibrationStudy{
    public static final String VERSION="ridge-calibration-development-v2";
    private static final int LOOKBACK=6,MAX_OUTER=512,MAX_CAL=4096,MAX_TRAIN=4096;
    private static final double MAX_CAL_WIDTH_FACTOR=4;
    private CalibrationStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Calibration interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static long split(ResearchDataset d){return d.start+((d.trainEnd-d.start)/MIN*7/10)*MIN;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static JSONArray arr(double[] q)throws JSONException{JSONArray a=new JSONArray();for(double x:q)a.put(x);return a;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static final class Frame{
        final ModelAdapter.Snapshot x;final long latest;final String hash;final double anchor;
        Frame(ModelAdapter.Snapshot x,long latest,String hash,double anchor){this.x=x;this.latest=latest;this.hash=hash;this.anchor=anchor;}
    }
    private static Frame frame(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,long o)throws JSONException{
        long at=o+d.decisionDelayMs,latest=0;JSONArray identity=new JSONArray();double[] c=new double[LOOKBACK];
        for(int i=1;i<=LOOKBACK;i++){
            ResearchDataset.Row r=rows.get(o-i*MIN);if(!eligible(r,at))return null;
            Market.Bar b=r.bar;c[i-1]=b.c;latest=Math.max(latest,r.available);
            identity.put(new JSONArray().put(b.t).put(b.o).put(b.h).put(b.l).put(b.c).put(b.v).put(r.source).put(r.received).put(r.available));
        }
        double[] f={log(c[0],c[1]),log(c[0],c[3]),log(c[0],c[5])};for(double a:f)if(!ModelAdapter.bounded(a))return null;
        return new Frame(new ModelAdapter.Snapshot(d.market,o,at,d.horizon,f),latest,RidgeReturnModel.sha(identity.toString()),c[0]);
    }
    private static double[] q(ModelAdapter.Prediction p){return p==null||!p.issued()?null:new double[]{p.low,p.median,p.high};}
    private static final class Classification{
        final double[] mean,scale;final double[][] beta;final int[] counts;final JSONObject artifact;
        Classification(List<ModelAdapter.Example> train)throws JSONException{
            int n=train.size();mean=new double[3];scale=new double[3];beta=new double[3][4];counts=new int[3];
            for(ModelAdapter.Example e:train){counts[ValidationStatistics.direction(e.label)]++;for(int i=0;i<3;i++)mean[i]+=e.snapshot.feature(i)/n;}
            for(ModelAdapter.Example e:train)for(int i=0;i<3;i++){double z=e.snapshot.feature(i)-mean[i];scale[i]+=z*z/n;}
            for(int i=0;i<3;i++)scale[i]=Math.max(1,Math.sqrt(scale[i]));
            double[][] xs=new double[n][];double norm=1;for(int j=0;j<n;j++){xs[j]=features(train.get(j).snapshot);for(double v:xs[j])norm+=v*v/n;}
            double step=Math.min(.1,1/(norm+.1));
            for(int it=0;it<240;it++){cancel();double[][] g=new double[3][4];for(int j=0;j<n;j++){double[] p=ProbabilityCalibration.softmax(logits(xs[j]),1);int y=ValidationStatistics.direction(train.get(j).label);
                for(int k=0;k<3;k++)for(int l=0;l<4;l++)g[k][l]+=(p[k]-(k==y?1:0))*xs[j][l]/n;}
                for(int k=0;k<3;k++)for(int l=0;l<4;l++)beta[k][l]-=step*(g[k][l]+(l==0?0:.1*beta[k][l]));
            }
            JSONArray b=new JSONArray();for(double[] z:beta)b.put(arr(z));
            JSONObject payload=new JSONObject().put("version","direction-softmax-fixed-v1").put("mean",arr(mean)).put("scale",arr(scale)).put("beta",b).put("counts",new JSONArray().put(counts[0]).put(counts[1]).put(counts[2])).put("n",n);
            artifact=ModelArtifactCodec.seal(payload);
        }
        boolean sufficient(){for(int c:counts)if(c<ProbabilityCalibration.MIN_CLASS)return false;return true;}
        double[] features(ModelAdapter.Snapshot s){return new double[]{1,(s.feature(0)-mean[0])/scale[0],(s.feature(1)-mean[1])/scale[1],(s.feature(2)-mean[2])/scale[2]};}
        double[] logits(double[] x){double[] a=new double[3];for(int i=0;i<3;i++)for(int j=0;j<4;j++)a[i]+=beta[i][j]*x[j];return a;}
        double[] predict(ModelAdapter.Snapshot s){double[] x=features(s);for(int i=1;i<4;i++)if(Math.abs(x[i])>8)return null;return logits(x);}
    }
    private static class Score{
        int n,covered;double width,interval,absolute;double[] pin=new double[3];
        void add(double y,double[] q){
            n++;if(y>=q[0]&&y<=q[2])covered++;width+=q[2]-q[0];absolute+=Math.abs(y-q[1]);
            interval+=q[2]-q[0]+10*Math.max(0,q[0]-y)+10*Math.max(0,y-q[2]);
            double[] p={.1,.5,.9};for(int i=0;i<3;i++){double d=y-q[i];pin[i]+=d>=0?p[i]*d:(p[i]-1)*d;}
        }
        JSONObject json()throws JSONException{return new JSONObject().put("n",n).put("coverage",avg(covered,n)).put("mean_width_bps",avg(width,n)).put("interval_score",avg(interval,n)).put("mae",avg(absolute,n)).put("pinball",new JSONArray().put(avg(pin[0],n)).put(avg(pin[1],n)).put(avg(pin[2],n)));}
    }
    public static JSONObject protocol(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Calibration requires lookback >=6");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",d.market).put("horizon",d.horizon).put("fit_end",split(d)).put("calibration_end",d.trainEnd).put("validation_end",d.validationEnd)
            .put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo).put("fit","fixed Ridge v1; first 70% of TRAIN only; last 30% independent calibration, purge and embargo at boundaries")
            .put("gate",ForecastDecisionGate.VERSION).put("interval",IntervalCalibration.VERSION).put("temperature",ProbabilityCalibration.VERSION).put("classifier","separate fixed three-class softmax; neutral +/-1 bp")
            .put("min_fit",ModelAdapter.MIN_TRAIN).put("min_calibration",IntervalCalibration.MIN).put("min_hour_blocks",6).put("min_direction_class",ProbabilityCalibration.MIN_CLASS)
            .put("max_calibration_width_factor",MAX_CAL_WIDTH_FACTOR).put("min_calibration_coverage",.5).put("max_train",MAX_TRAIN).put("max_calibration",MAX_CAL).put("max_outer",MAX_OUTER)
            .put("selection","no TEST, no refit or tuning on VALIDATION, no live publication; 80% pointwise target not guarantee");
    }
    public static JSONObject evaluate(ResearchDataset d,String hash)throws JSONException{
        JSONObject protocol=protocol(d,hash);long cut=split(d),step=d.horizon*MIN;
        TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        List<ModelAdapter.Example> train=new ArrayList<>();JSONArray fitIds=new JSONArray();
        for(long o=d.start+(step-d.start%step)%step;o<cut;o+=step){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TRAIN||o+(d.horizon+(long)d.embargo)*MIN>cut)continue;
            Frame f=frame(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(f!=null&&eligible(y,cut)){double a=log(y.bar.c,f.anchor);if(ModelAdapter.bounded(a))train.add(new ModelAdapter.Example(f.x,y.available,a));}
        }
        if(train.size()>MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-MAX_TRAIN,train.size()));
        for(ModelAdapter.Example e:train)fitIds.put(e.snapshot.origin);
        RidgeReturnModel.Fitted model=null;Classification cls=null;
        if(train.size()>=ModelAdapter.MIN_TRAIN){RidgeReturnModel m=new RidgeReturnModel();model=(RidgeReturnModel.Fitted)m.restore(new JSONObject(m.fit(d.market,hash,d.horizon,cut,d.embargo,train).serialize().toString()));cls=new Classification(train);}
        List<IntervalCalibration.Row> cal=new ArrayList<>();List<ProbabilityCalibration.Row> probs=new ArrayList<>();JSONArray calibrationRows=new JSONArray();
        int calScheduled=0;Score calRaw=new Score();
        long calStart=cut+(d.embargo+(long)LOOKBACK)*MIN;
        for(long o=calStart+(step-calStart%step)%step;o<d.trainEnd;o+=step){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TRAIN||o+(d.horizon+(long)d.embargo)*MIN>d.trainEnd)continue;calScheduled++;
            JSONObject slot=new JSONObject().put("origin",o);
            Frame f=frame(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(model==null||f==null||!eligible(y,d.trainEnd)){calibrationRows.put(slot.put("state","UNAVAILABLE"));continue;}
            double[] raw=q(model.predict(f.x));double actual=log(y.bar.c,f.anchor);
            if(raw==null||!ModelAdapter.bounded(actual)){calibrationRows.put(slot.put("state","OOD_OR_NUMERIC"));continue;}
            if(cal.size()>=MAX_CAL){calibrationRows.put(slot.put("state","CALIBRATION_CAP"));continue;}
            cal.add(new IntervalCalibration.Row(o,y.available,actual,raw));calRaw.add(actual,raw);
            slot.put("state","CALIBRATION_ROW").put("raw",arr(raw)).put("actual",actual).put("available",y.available).put("input_sha",f.hash);
            if(cls.sufficient()){double[] logits=cls.predict(f.x);if(logits!=null){probs.add(new ProbabilityCalibration.Row(o,y.available,logits,ValidationStatistics.direction(actual)));slot.put("logits",arr(logits));}}
            calibrationRows.put(slot);
        }
        IntervalCalibration interval=null;
        if(cal.size()>=IntervalCalibration.MIN){try{interval=IntervalCalibration.fit(cal,calStart,d.trainEnd,d.horizon,d.embargo);}catch(IllegalArgumentException ex){if(!"Insufficient calibration time blocks".equals(ex.getMessage()))throw ex;}}
        boolean widthHealthy=interval!=null&&interval.expansion<=MAX_CAL_WIDTH_FACTOR*Math.max(1,calRaw.width/Math.max(1,calRaw.n));
        ProbabilityCalibration.Fit temp=ProbabilityCalibration.fit(probs,calStart,d.trainEnd,d.horizon,d.embargo);
        long stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_OUTER*step-1)/(MAX_OUTER*step));
        int scheduled=0,issued=0,probIssued=0;Score rawScore=new Score(),calScore=new Score();
        ProbabilityCalibration.Metrics probRaw=new ProbabilityCalibration.Metrics(),probCal=new ProbabilityCalibration.Metrics(),probBaseline=new ProbabilityCalibration.Metrics();
        JSONArray slots=new JSONArray();JSONObject firstExplanation=null;Map<String,Integer> reasons=new TreeMap<>();
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            Frame f=frame(d,rows,o);double[] raw=f==null||model==null?null:q(model.predict(f.x)),expanded=raw==null||interval==null?null:interval.apply(raw);
            double[] logits=f==null||cls==null||temp==null?null:cls.predict(f.x),p=logits==null?null:temp.apply(logits);
            ForecastDecisionGate.Input gate=new ForecastDecisionGate.Input();gate.origin=o;gate.decision=o+d.decisionDelayMs;gate.completed=gate.decision;gate.horizon=d.horizon;
            gate.anchor=f==null?Double.NaN:f.anchor;gate.latestAvailability=f==null?0:f.latest;gate.dataQuality=f!=null;gate.requiredFeatures=f!=null;gate.train=train.size();gate.calibration=cal.size();gate.regimeSupported=true;
            gate.ood=f!=null&&model!=null&&raw==null;gate.calibrationHealthy=widthHealthy&&calScheduled>0&&cal.size()>=.5*calScheduled;gate.quantiles=expanded;gate.probabilities=p;
            // Do not access target before making a decision. Replay has no historical quote/spread and no actual wall-clock inference measurement.
            JSONObject decision=ForecastDecisionGate.evidence(gate),slot=new JSONObject().put("origin",o).put("gate",decision);
            for(ForecastDecisionGate.Reason reason:ForecastDecisionGate.reasons(gate))reasons.put(reason.name(),reasons.getOrDefault(reason.name(),0)+1);
            if(f!=null)slot.put("input_sha",f.hash).put("anchor",f.anchor);
            if(!decision.getBoolean("issued")){slots.put(slot.put("state","ABSTAIN"));continue;}
            issued++;slot.put("raw_interval_bps",arr(raw)).put("expanded_interval_bps",arr(expanded));
            JSONObject explanation=model.explanation(f.x).put("source_sha",f.hash).put("anchor",f.anchor).put("latest_available",f.latest).put("interval_expansion_bps",interval.expansion).put("calibration_sha",interval.sourceSha)
                .put("uncertainty","held-out expansion; not proven coverage").put("counterevidence","unvalidated candidate; no historical spread/live context; regime shift and dependent residuals may invalidate coverage");
            slot.put("explanation",explanation);if(firstExplanation==null)firstExplanation=explanation;
            if(p!=null){probIssued++;slot.put("raw_probabilities",arr(ProbabilityCalibration.softmax(logits,1))).put("temperature_probabilities",arr(p)).put("direction_logits",arr(logits)).put("classifier_sha",cls.artifact.getString("sha256"));}
            else slot.put("probability_state","INSUFFICIENT_CALIBRATION_OR_OOD");
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(!eligible(y,d.frozen)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,f.anchor);if(!ModelAdapter.bounded(actual)){slots.put(slot.put("state","TARGET_NUMERIC_RANGE"));continue;}
            rawScore.add(actual,raw);calScore.add(actual,expanded);
            if(p!=null){int direction=ValidationStatistics.direction(actual);probRaw.add(ProbabilityCalibration.softmax(logits,1),direction);probCal.add(p,direction);
                double[] base=new double[3];for(int i=0;i<3;i++)base[i]=(cls.counts[i]+1d)/(train.size()+3d);probBaseline.add(base,direction);}
            slots.put(slot.put("state","SCORED").put("actual_bps",actual).put("target_available",y.available));
        }
        JSONObject reasonCounts=new JSONObject();for(Map.Entry<String,Integer> e:reasons.entrySet())reasonCounts.put(e.getKey(),e.getValue());
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("issued",issued).put("scored",calScore.n).put("slots",slots).put("reasons",reasonCounts)
            .put("fit_origins",fitIds).put("fit_artifact",model==null?JSONObject.NULL:model.serialize()).put("classification_artifact",cls==null?JSONObject.NULL:cls.artifact)
            .put("calibration_scheduled",calScheduled).put("calibration_rows",calibrationRows).put("interval_fit",interval==null?JSONObject.NULL:interval.json()).put("temperature_fit",temp==null?JSONObject.NULL:temp.evidence)
            .put("width_health",widthHealthy).put("calibration_coverage",calScheduled==0?JSONObject.NULL:cal.size()/(double)calScheduled).put("raw_interval",rawScore.json()).put("expanded_interval",calScore.json())
            .put("probability_issued",probIssued).put("probability_raw",probRaw.json()).put("probability_temperature",probCal.json()).put("probability_baseline",probBaseline.json())
            .put("example_explanation",firstExplanation==null?JSONObject.NULL:firstExplanation)
            .put("limits","Chronological held-out calibration and development VALIDATION only; not sealed independent OOS. 80% pointwise target, no simultaneous path or distribution-free guarantee. Nonnegative expansion never narrows intervals. Probability diagnostics conditional on issued return interval; separate classifier, fixed optimizer. No calibrated production status, no live authorization.");
    }
    public static String report(JSONObject out)throws JSONException{
        JSONObject a=out.getJSONObject("raw_interval"),b=out.getJSONObject("expanded_interval"),p=out.getJSONObject("probability_temperature");
        StringBuilder s=new StringBuilder("L08 · Калибровка и неопределённость\nИсследование, не подтверждённый прогноз\nОкон ").append(out.getInt("scheduled")).append(" · выдано ").append(out.getInt("issued")).append(" · оценено ").append(out.getInt("scored"))
            .append("\nКалибровочные окна: ").append(out.getInt("calibration_scheduled")).append("\nЦель покрытия отдельного горизонта: 80%, не гарантия")
            .append("\nФактическое покрытие raw / expanded: ").append(a.get("coverage")).append(" / ").append(b.get("coverage"))
            .append("\nСредняя ширина б.п.: ").append(a.get("mean_width_bps")).append(" / ").append(b.get("mean_width_bps"))
            .append("\nInterval score: ").append(a.get("interval_score")).append(" / ").append(b.get("interval_score"))
            .append("\nВероятности · n=").append(p.getInt("n")).append(" · Brier ").append(p.get("brier_multiclass_sum")).append(" · log loss ").append(p.get("log_loss"))
            .append("\nПричины решений (могут пересекаться): ").append(out.getJSONObject("reasons"));
        if(!out.isNull("example_explanation")){
            JSONObject e=out.getJSONObject("example_explanation");s.append("\n\nПример фактического разложения Ridge, б.п.\nБаза ").append(e.get("intercept_bps")).append(" + поправка медианы ").append(e.get("median_residual_bps"));
            JSONArray f=e.getJSONArray("features");for(int i=0;i<f.length();i++){JSONObject v=f.getJSONObject(i);s.append("\n").append(v.getString("id")).append(": ").append(v.get("value_bps")).append(" → вклад ").append(v.get("contribution_bps"));}
            s.append("\nМедиана ").append(e.get("raw_median_bps")).append(" · расширение ").append(e.get("interval_expansion_bps")).append("\nВклад в вычисление, не причинность.");
        }
        return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
