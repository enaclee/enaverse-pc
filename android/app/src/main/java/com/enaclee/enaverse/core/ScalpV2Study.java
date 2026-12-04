package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Research-only matched-eligibility own/peer analog experiment.
 * Fixed outer VALIDATION, K selected inside TRAIN; no TEST, no live publication.
 * All four candidates train on the SAME rows (peer required even for own ablation). */
public final class ScalpV2Study {
    public static final String VERSION="cscalp-v2-matched-development-v4";
    public static final int MAX_TRAIN=512,MIN_TRAIN=100,MIN_TUNE=30,MAX_ORIGINS=32;
    private static final int[] KS={16,32};
    private static final double[] GROUP_WEIGHTS={1,.5,2};
    private static final String[] NAMES={"cscalp-v2-own-equal","cscalp-v2-own-weighted","cscalp-v2-peer-equal","cscalp-v2-peer-weighted"};
    private static final double[] Q={.1,.5,.9};
    private ScalpV2Study(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Scalp v2 interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static double q(double[] sorted,double p){double x=p*(sorted.length-1);int i=(int)x;return sorted[i]+(sorted[Math.min(i+1,sorted.length-1)]-sorted[i])*(x-i);}
    private static JSONArray arr(double[] x)throws JSONException{JSONArray a=new JSONArray();for(double v:x)a.put(v);return a;}
    private static JSONArray ids(List<Sample> samples)throws JSONException{JSONArray a=new JSONArray();for(Sample s:samples)a.put(s.origin);return a;}
    private static final class Sample{
        final long origin,available;final double[] f,path;
        Sample(long origin,long available,double[] f,double[] path){this.origin=origin;this.available=available;this.f=f;this.path=path;}
    }
    private static double[] features(NavigableMap<Long,ResearchDataset.Row> own,NavigableMap<Long,ResearchDataset.Row> peer,long o){
        long at=o+MultiMarketStudy.DELAY;
        double hi=0,lo=Double.POSITIVE_INFINITY,volume=0;
        for(int i=1;i<=21;i++){
            ResearchDataset.Row r=own.get(o-i*MIN);if(!eligible(r,at))return null;
            if(i<=20){hi=Math.max(hi,r.bar.h);lo=Math.min(lo,r.bar.l);}
            if(i>=2&&i<=20)volume+=r.bar.v/19;
        }
        for(int i=1;i<=4;i++)if(!eligible(peer.get(o-i*MIN),at))return null;
        double a=own.get(o-MIN).bar.c,r3=log(a,own.get(o-4*MIN).bar.c),r10=log(a,own.get(o-11*MIN).bar.c);
        double p3=log(peer.get(o-MIN).bar.c,peer.get(o-4*MIN).bar.c);
        if(hi<=lo||volume<=0)return null;
        double[] f={r3,r10,log(hi,lo),Math.log1p(own.get(o-MIN).bar.v/volume),r3-p3};
        for(double x:f)if(!ModelAdapter.bounded(x))return null;return f;
    }
    private static Sample example(NavigableMap<Long,ResearchDataset.Row> own,NavigableMap<Long,ResearchDataset.Row> peer,long o,long cutoff){
        double[] f=features(own,peer,o);if(f==null||o+10*MIN>cutoff)return null;
        double a=own.get(o-MIN).bar.c;double[] path=new double[5];long available=0;
        for(int h=1;h<=5;h++){ResearchDataset.Row y=own.get(o+(h-1)*MIN);if(!eligible(y,cutoff))return null;path[h-1]=log(y.bar.c,a);if(!ModelAdapter.bounded(path[h-1]))return null;available=Math.max(available,y.available);}
        return new Sample(o,available,f,path);
    }
    private static final class Neighbor{
        final Sample s;final double d;
        Neighbor(Sample s,double d){this.s=s;this.d=d;}
    }
    private static final class Fit{
        final List<Sample> rows;final int dim;final double[] center,scale;final double groupWeight;
        Fit(List<Sample> rows,int dim,double groupWeight){
            this.rows=Collections.unmodifiableList(new ArrayList<>(rows));this.dim=dim;this.groupWeight=groupWeight;center=new double[dim];scale=new double[dim];
            for(int j=0;j<dim;j++){double[] a=new double[rows.size()];for(int i=0;i<a.length;i++)a[i]=rows.get(i).f[j];Arrays.sort(a);center[j]=q(a,.5);scale[j]=Math.max(j==3?.1:1,q(a,.75)-q(a,.25));}
        }
        List<Neighbor> nearest(double[] f,long exclude,int k){
            List<Neighbor> a=new ArrayList<>(rows.size());
            for(Sample s:rows){if(s.origin==exclude)continue;double d=0,total=0;for(int j=0;j<dim;j++){double w=dim==5?(j==4?groupWeight:1):(j<2?groupWeight:1);double z=(f[j]-s.f[j])/scale[j];d+=w*z*z;total+=w;}a.add(new Neighbor(s,Math.sqrt(d/total)));}
            a.sort(Comparator.comparingDouble((Neighbor n)->n.d).thenComparingLong(n->n.s.origin));
            if(a.size()<k)throw new IllegalArgumentException("Insufficient neighbors");return new ArrayList<>(a.subList(0,k));
        }
        double density(int k){
            double[] distances=new double[rows.size()];
            for(int i=0;i<rows.size();i++){cancel();Sample s=rows.get(i);distances[i]=nearest(s.f,s.origin,k).get(k-1).d;}
            Arrays.sort(distances);return q(distances,.95);
        }
    }
    private static double weightedQ(List<Neighbor> neighbors,int h,double p,boolean weighted){
        List<Neighbor> byValue=new ArrayList<>(neighbors);byValue.sort(Comparator.comparingDouble((Neighbor n)->n.s.path[h]).thenComparingLong(n->n.s.origin));
        double total=0;for(Neighbor n:byValue)total+=weighted?1/(1+n.d):1;
        double count=0;for(Neighbor n:byValue){count+=weighted?1/(1+n.d):1;if(count>=p*total)return n.s.path[h];}
        return byValue.get(byValue.size()-1).s.path[h];
    }
    private static double[][] predict(List<Neighbor> n,boolean weighted){
        double[][] p=new double[5][3];for(int h=0;h<5;h++)for(int j=0;j<3;j++)p[h][j]=weightedQ(n,h,Q[j],weighted);return p;
    }
    private static final class AnalogInput{
        final long origin;final double[] f;AnalogInput(long o,double[] f){origin=o;this.f=f.clone();}
    }
    private static final class AnalogPrediction{
        final double distance;final double[][] path;final List<Neighbor> neighbors;
        AnalogPrediction(double distance,double[][] path,List<Neighbor> neighbors){this.distance=distance;this.path=path;this.neighbors=neighbors;}
    }
    private static final class AnalogArtifact implements ModelAdapter.Portable<AnalogInput,AnalogPrediction>{
        final ModelAdapter.Scope scope;final Fit fit;final int k,variant;final double weight,threshold;final JSONObject artifact;final String digest;
        AnalogArtifact(ModelAdapter.Scope scope,List<Sample> train,int variant,int k,double weight)throws JSONException{
            this.scope=scope;this.variant=variant;this.k=k;this.weight=weight;
            if(train.size()<MIN_TRAIN||train.size()>MAX_TRAIN||scope.horizon!=5||!(k==16||k==32)||!(weight==1||weight==.5||weight==2)||variant<0||variant>=4)throw new IllegalArgumentException("Analog fit bounds");
            long prev=0;JSONArray samples=new JSONArray();
            for(Sample s:train){scope.requireMature(s.origin,s.available);ModelArtifactCodec.order(prev,s.origin);prev=s.origin;samples.put(new JSONArray().put(s.origin).put(s.available).put(arr(s.f)).put(arr(s.path)));}
            fit=new Fit(train,variant<2?4:5,weight);threshold=fit.density(k);
            JSONObject payload=ModelArtifactCodec.payload(VERSION,scope,train.size(),RidgeReturnModel.sha(samples.toString()))
                .put("variant",NAMES[variant]).put("K",k).put("group_weight",weight).put("center",arr(fit.center)).put("scale",arr(fit.scale)).put("density_threshold",threshold).put("samples",samples);
            artifact=ModelArtifactCodec.seal(payload);digest=artifact.getString("sha256");
        }
        AnalogArtifact(ModelAdapter.Scope scope,JSONObject envelope,int variant,int k,double weight)throws JSONException{
            this.scope=scope;this.variant=variant;this.k=k;this.weight=weight;
            JSONObject p=ModelArtifactCodec.checked(envelope,VERSION,scope,MIN_TRAIN,MAX_TRAIN);
            if(scope.horizon!=5||!NAMES[variant].equals(p.getString("variant"))||k!=p.getInt("K")||weight!=ModelArtifactCodec.number(p,"group_weight"))throw new IllegalArgumentException("Analog artifact variant");
            JSONArray samples=p.getJSONArray("samples");if(samples.length()!=p.getInt("n")||!RidgeReturnModel.sha(samples.toString()).equals(p.getString("training_sha")))throw new IllegalArgumentException("Analog training identity");
            List<Sample> train=new ArrayList<>();long prev=0;
            for(int i=0;i<samples.length();i++){
                JSONArray a=samples.getJSONArray(i);if(a.length()!=4)throw new IllegalArgumentException("Analog row");
                long o=a.getLong(0),known=a.getLong(1);scope.requireMature(o,known);ModelArtifactCodec.order(prev,o);prev=o;
                train.add(new Sample(o,known,ModelArtifactCodec.vector(a.getJSONArray(2),5),ModelArtifactCodec.vector(a.getJSONArray(3),5)));
            }
            int dim=variant<2?4:5;fit=new Fit(train,dim,weight);
            if(!Arrays.equals(fit.center,ModelArtifactCodec.vector(p,"center",dim))||!Arrays.equals(fit.scale,ModelArtifactCodec.vector(p,"scale",dim)))throw new IllegalArgumentException("Analog scaling mismatch");
            threshold=ModelArtifactCodec.number(p,"density_threshold");if(threshold<0)throw new IllegalArgumentException("Analog density");
            artifact=new JSONObject(envelope.toString());digest=artifact.getString("sha256");
        }
        public JSONObject serialize()throws JSONException{return new JSONObject(artifact.toString());}
        public String sha256(){return digest;}
        public AnalogPrediction predict(AnalogInput x){
            if(!scope.accepts(x.origin)||x.f.length!=5)return new AnalogPrediction(Double.NaN,null,Collections.emptyList());
            for(double f:x.f)if(!ModelAdapter.bounded(f))return new AnalogPrediction(Double.NaN,null,Collections.emptyList());
            List<Neighbor> n=fit.nearest(x.f,0,k);double distance=n.get(n.size()-1).d,maxZ=0;
            for(int j=0;j<fit.dim;j++)maxZ=Math.max(maxZ,Math.abs((x.f[j]-fit.center[j])/fit.scale[j]));
            if(distance>threshold||maxZ>8)return new AnalogPrediction(distance,null,Collections.emptyList());
            return new AnalogPrediction(distance,ScalpV2Study.predict(n,variant%2==1),n);
        }
    }
    private static ModelAdapter.Family<AnalogInput,Sample,AnalogPrediction,AnalogArtifact> adapter(int variant,int k,double weight){
        String[] f=variant<2?new String[]{"return3_bps","return10_bps","range20_bps","log_relative_volume"}:new String[]{"return3_bps","return10_bps","range20_bps","log_relative_volume","peer_return_difference_bps"};
        return ModelAdapter.family(NAMES[variant],f,(scope,train)->new AnalogArtifact(scope,train,variant,k,weight),(scope,envelope)->new AnalogArtifact(scope,envelope,variant,k,weight));
    }
    private static JSONObject protocol0(MultiMarketStudy.Dataset ds,String hash)throws JSONException{
        if(hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Dataset identity");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",ds.selected).put("peer",Engine.researchPeer(ds.catalog.get(ds.selected)))
            .put("train_end",ds.trainEnd).put("validation_end",ds.validationEnd).put("dataset_frozen",ds.frozen)
            .put("hypothesis","peer feature and distance weighting improve analog forecasts on matched eligibility")
            .put("models",new JSONArray(Arrays.asList(NAMES))).put("features",new JSONArray(Arrays.asList("return3_bps","return10_bps","range20_bps","log_relative_volume","peer_return_difference_bps")))
            .put("feature_weights","own: group weight on two return features; peer: group weight on peer difference; others 1").put("group_weight_candidates",new JSONArray().put(1).put(.5).put(2)).put("scale","training median/IQR, floor 1 bps or 0.1 log volume")
            .put("K_candidates",new JSONArray().put(16).put(32)).put("inner_selection","chronological 70/30 TRAIN, purge 5m labels plus 5m embargo, mean MAE over all 5 horizons; fixed trial order K ascending, group weights 1/.5/2, first exact tie wins")
            .put("baselines",new JSONArray().put("persistence").put("unconditional-training-median")).put("weighting","equal or 1/(1+distance); empirical inverse CDF").put("density","training leave-one-out Kth distance P95; abstain above threshold")
            .put("min_train",MIN_TRAIN).put("min_tune",MIN_TUNE).put("max_train",MAX_TRAIN).put("max_origins",MAX_ORIGINS)
            .put("label","log(target close/last eligible close)*10000").put("delay_ms",MultiMarketStudy.DELAY).put("embargo_minutes",5)
            .put("statistics",ValidationStatistics.VERSION).put("multiple_testing","all 4 variants x 5 horizons descriptive, all 24 inner K/weight trials recorded; no promotion")
            .put("acceptance","development only; independent future results and calibration required");
    }
    public static JSONObject protocol(MultiMarketStudy.Dataset ds,String hash)throws JSONException{return protocol0(ds,hash);}
    private static final class Loss{
        final ValidationStatistics evidence=new ValidationStatistics();int n,issued,covered;double abs,sq,bias,base,medianBase,width,interval;double[] pin=new double[3];
        void add(long o,double y,double[] p,double trainMedian){
            evidence.add(o,y,p[1]);n++;double e=p[1]-y;abs+=Math.abs(e);sq+=e*e;bias+=e;base+=Math.abs(y);medianBase+=Math.abs(y-trainMedian);width+=p[2]-p[0];if(y>=p[0]&&y<=p[2])covered++;
            interval+=p[2]-p[0]+10*Math.max(0,p[0]-y)+10*Math.max(0,y-p[2]);
            for(int j=0;j<3;j++){double r=y-p[j];pin[j]+=r>=0?Q[j]*r:(Q[j]-1)*r;}
        }
        Object avg(double x){return n==0?JSONObject.NULL:x/n;}
        JSONObject json(int scheduled)throws JSONException{
            JSONArray p=new JSONArray();for(double x:pin)p.put(avg(x));
            return new JSONObject().put("evidence",evidence.json(scheduled,issued,20)).put("mae",avg(abs)).put("baseline_mae",avg(base)).put("train_median_mae",avg(medianBase)).put("skill_vs_train_median",medianBase>0?1-abs/medianBase:JSONObject.NULL).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n)).put("bias",avg(bias)).put("coverage",avg(covered)).put("width",avg(width)).put("interval_score",avg(interval)).put("pinball",p);
        }
    }
    private static Loss[][] losses(){Loss[][] a=new Loss[4][5];for(int i=0;i<4;i++)for(int j=0;j<5;j++)a[i][j]=new Loss();return a;}
    private static JSONObject metrics(Loss[][] a,int scheduled)throws JSONException{JSONObject out=new JSONObject();for(int i=0;i<4;i++){JSONArray h=new JSONArray();for(Loss l:a[i])h.put(l.json(scheduled));out.put(NAMES[i],h);}return out;}
    public static JSONObject evaluate(MultiMarketStudy.Dataset ds,String hash)throws JSONException{
        JSONObject protocol=protocol(ds,hash);String peerId=protocol.getString("peer");
        TreeMap<Long,ResearchDataset.Row> own=new TreeMap<>(),peer=new TreeMap<>();
        for(ResearchDataset.Row r:ds.rows(ds.selected))if(r.bar.t<ds.validationEnd)own.put(r.bar.t,r);
        if(ds.catalog.containsKey(peerId)&&!peerId.equals(ds.selected))for(ResearchDataset.Row r:ds.rows(peerId))if(r.bar.t<ds.validationEnd)peer.put(r.bar.t,r);
        long step=5*MIN;List<Sample> train=new ArrayList<>();
        for(long o=ds.start+((step-ds.start%step)%step);o<ds.trainEnd;o+=step){
            cancel();if(o-21*MIN<ds.start)continue;Sample s=example(own,peer,o,ds.trainEnd);if(s!=null)train.add(s);
        }
        if(train.size()>MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-MAX_TRAIN,train.size()));
        int cut=(int)(train.size()*.7);List<Sample> inner=new ArrayList<>(),tune=new ArrayList<>();
        if(cut>0&&cut<train.size()){
            long boundary=train.get(cut).origin;
            for(Sample s:train){if(s.origin+10*MIN<=boundary&&s.available<=boundary)inner.add(s);else if(s.origin>=boundary+5*MIN)tune.add(s);}
        }
        boolean ready=inner.size()>=MIN_TRAIN&&tune.size()>=MIN_TUNE;
        AnalogArtifact[] fit=new AnalogArtifact[4];int[] chosen=new int[4];double[] chosenWeight=new double[4],trainMedian=new double[5];
        if(ready)for(int h=0;h<5;h++){double[] labels=new double[train.size()];for(int j=0;j<labels.length;j++)labels[j]=train.get(j).path[h];Arrays.sort(labels);trainMedian[h]=q(labels,.5);}
        JSONArray models=new JSONArray();
        for(int i=0;i<4;i++){
            cancel();JSONObject m=new JSONObject().put("model",NAMES[i]);
            if(ready){
                int dim=i<2?4:5;boolean weighted=i%2==1;double best=Double.POSITIVE_INFINITY;JSONArray trials=new JSONArray();
                for(int k:KS)for(double weight:GROUP_WEIGHTS){Fit f=new Fit(inner,dim,weight);
                    double loss=0;for(Sample s:tune){cancel();double[][] p=predict(f.nearest(s.f,0,k),weighted);for(int h=0;h<5;h++)loss+=Math.abs(p[h][1]-s.path[h]);}
                    loss/=tune.size()*5;trials.put(new JSONObject().put("K",k).put("group_weight",weight).put("mae_all_horizons",loss));
                    if(loss<best){best=loss;chosen[i]=k;chosenWeight[i]=weight;}
                }
                ModelAdapter.Scope scope=new ModelAdapter.Scope(ds.selected,hash,null,5,ds.trainEnd,5,MultiMarketStudy.DELAY);
                fit[i]=ModelAdapter.verifiedFit(adapter(i,chosen[i],chosenWeight[i]),scope,train);
                m.put("state","FIT").put("K",chosen[i]).put("group_weight",chosenWeight[i]).put("center",arr(fit[i].fit.center)).put("scale",arr(fit[i].fit.scale)).put("density_threshold",fit[i].threshold).put("inner_trials",trials).put("artifact",fit[i].serialize());
            }else m.put("state","INSUFFICIENT_TRAIN_TUNE");
            models.put(m);
        }
        long stride=step*Math.max(1,(ds.validationEnd-ds.trainEnd+MAX_ORIGINS*step-1)/(MAX_ORIGINS*step));
        int scheduled=0,eligibleInputs=0;Loss[][] separate=losses(),common=losses();JSONArray slots=new JSONArray();
        for(long o=ds.trainEnd+(stride-ds.trainEnd%stride)%stride;o<ds.validationEnd;o+=stride){
            cancel();if(!ds.origin(o)||o-21*MIN<ds.trainEnd+5*MIN)continue;scheduled++;
            JSONObject slot=new JSONObject().put("origin",o);
            double[] f=features(own,peer,o);if(f==null){slots.put(slot.put("state","MATCHED_INPUT_UNAVAILABLE"));continue;}eligibleInputs++;
            if(!ready){slots.put(slot.put("state","INSUFFICIENT_TRAIN_TUNE"));continue;}
            JSONArray candidates=new JSONArray();double[][][] predictions=new double[4][][];boolean all=true;
            for(int i=0;i<4;i++){
                AnalogPrediction prediction=fit[i].predict(new AnalogInput(o,f));JSONObject candidate=new JSONObject().put("model",NAMES[i]).put("artifact_sha",fit[i].sha256()).put("kth_distance",Double.isFinite(prediction.distance)?prediction.distance:JSONObject.NULL);
                if(prediction.path!=null){
                    predictions[i]=prediction.path;List<Neighbor> n=prediction.neighbors;JSONArray points=new JSONArray(),neighbors=new JSONArray();
                    for(double[] p:predictions[i])points.put(arr(p));
                    for(Neighbor a:n)neighbors.put(new JSONObject().put("origin",a.s.origin).put("distance",a.d));
                    candidate.put("state","ISSUED").put("quantiles",points).put("neighbors",neighbors).put("explanation_type","weighted or equal empirical analog quantiles; distances and timestamps are evidence, not causality");
                    for(Loss l:separate[i])l.issued++;
                }else{candidate.put("state","OOD_OR_LOW_DENSITY");all=false;}
                candidates.put(candidate);
            }
            if(all)for(Loss[] a:common)for(Loss l:a)l.issued++;
            slot.put("state","EVALUATED").put("features",arr(f)).put("candidates",candidates);JSONArray targets=new JSONArray();
            double anchor=own.get(o-MIN).bar.c;slot.put("anchor",anchor);
            for(int h=1;h<=5;h++){
                ResearchDataset.Row y=ds.target(o,h);JSONObject target=new JSONObject().put("h",h);
                if(y==null){targets.put(target.put("state","TARGET_UNAVAILABLE"));continue;}
                double actual=log(y.bar.c,anchor);if(!ModelAdapter.bounded(actual)){targets.put(target.put("state","TARGET_NUMERIC_RANGE"));continue;}
                target.put("state","OBSERVED").put("actual",actual).put("available",y.available);
                for(int i=0;i<4;i++)if(predictions[i]!=null){separate[i][h-1].add(o,actual,predictions[i][h-1],trainMedian[h-1]);if(all)common[i][h-1].add(o,actual,predictions[i][h-1],trainMedian[h-1]);}
                targets.put(target);
            }slots.put(slot.put("targets",targets));
        }
        return new JSONObject().put("protocol",protocol).put("training_origins",ids(train)).put("inner_fit_origins",ids(inner)).put("inner_tune_origins",ids(tune)).put("models",models).put("train_median",ready?arr(trainMedian):JSONObject.NULL)
            .put("scheduled",scheduled).put("eligible_inputs",eligibleInputs).put("stride_minutes",stride/MIN).put("slots",slots).put("paired_persistence",metrics(separate,scheduled)).put("common_four_models",metrics(common,scheduled))
            .put("limits","Fixed outer VALIDATION, not rolling refit. Matched cohort requires peer even for own; not production own coverage. Empirical quantiles uncalibrated; density threshold and weight search grid engineering choices. No TEST, no live publication, no proof of skill. At most 32 origins: statistical gate cannot pass.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L07.2 · CScalp v2\nОкон ").append(out.getInt("scheduled")).append(" · общие доступные входы ").append(out.getInt("eligible_inputs")).append("\nTRAIN ").append(out.getJSONArray("training_origins").length());
        JSONObject m=out.getJSONObject("paired_persistence");JSONArray models=out.getJSONArray("models");
        for(int i=0;i<4;i++){
            JSONObject model=models.getJSONObject(i);s.append("\n\n").append(NAMES[i]).append(" · ").append(model.getString("state"));if(model.has("K"))s.append(" · K=").append(model.getInt("K")).append(" · вес ").append(model.getDouble("group_weight"));
            JSONArray a=m.getJSONArray(NAMES[i]);for(int h=0;h<5;h++){JSONObject l=a.getJSONObject(h),e=l.getJSONObject("evidence");s.append("\n+").append(h+1).append("м · n=").append(e.getInt("scored")).append(" · MAE ").append(l.get("mae")).append(" / база ").append(l.get("baseline_mae")).append(" · медиана TRAIN ").append(l.get("train_median_mae"));}
        }
        return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
