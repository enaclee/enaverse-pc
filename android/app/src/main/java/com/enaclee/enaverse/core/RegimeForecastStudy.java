package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Forecast v2 development candidates: empirical return quantiles conditional on
 * raw L05 M1 or M15 state. Same strictly causal features for both, no live publication.
 * A dataset defines one horizon; no TEST scoring or parameter selection on VALIDATION. */
public final class RegimeForecastStudy {
    public static final String VERSION="forecast-v2-regime-development-v4";
    public static final int LOOKBACK=525,MAX_POOL=2048,MAX_ORIGINS=256,MIN_TRAIN=100,MIN_GROUP=30,FOLD_MINUTES=360;
    private static final String[] NAMES={"persistence","train-median","forecast-v2-m1","forecast-v2-m15"};
    private static final double[] Q={.1,.5,.9};
    private RegimeForecastStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Regime forecast interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static double quantile(double[] sorted,double q){double x=q*(sorted.length-1);int i=(int)x;return sorted[i]+(sorted[Math.min(i+1,sorted.length-1)]-sorted[i])*(x-i);}
    private static JSONArray arr(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double x:a)j.put(x);return j;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static final class Input{
        final long origin;final double anchor;final RegimeDetector.State m1,m15;final String hash;
        Input(long o,double a,RegimeDetector.State m1,RegimeDetector.State m15,String hash){origin=o;anchor=a;this.m1=m1;this.m15=m15;this.hash=hash;}
    }
    private static boolean usable(RegimeDetector.State s){return s!=RegimeDetector.State.UNKNOWN&&s!=RegimeDetector.State.ILLQ_OR_DATA_GAP;}
    private static Input input(ResearchDataset d,NavigableMap<Long,ResearchDataset.Row> rows,long o){
        long at=o+d.decisionDelayMs;
        ReplayWindow.Builder b=new ReplayWindow.Builder(d.market,at,LOOKBACK);
        for(long t=o-LOOKBACK*MIN;t<o;t+=MIN){
            ResearchDataset.Row r=rows.get(t);
            if(!eligible(r,at))return null;
            b.add(new ReplayWindow.Observation(r.bar,r.source,r.received,r.available),0);
        }
        ReplayWindow w=b.finish();RegimeDetector.Observation obs=RegimeDetector.observe(w,Double.NaN,false);
        RegimeDetector.State m1=obs.readings.get(0).raw,m15=obs.readings.get(1).raw;
        if(!usable(m1)||!usable(m15))return null;
        return new Input(o,rows.get(o-MIN).bar.c,m1,m15,w.inputSha256);
    }
    private static final class Example{
        final Input x;final double label;final long available;
        Example(Input x,double label,long available){this.x=x;this.label=label;this.available=available;}
    }
    private static final class Group{
        final List<Example> train=new ArrayList<>();final List<Long> restored=new ArrayList<>();double[] q;
        int size(){return train.size()+restored.size();}
        List<Long> origins(){List<Long> a=new ArrayList<>(restored);for(Example e:train)a.add(e.x.origin);return a;}
        void seal(int minimum){
            if(train.size()<minimum)return;
            double[] a=new double[train.size()];for(int i=0;i<a.length;i++)a[i]=train.get(i).label;Arrays.sort(a);
            q=new double[]{quantile(a,.1),quantile(a,.5),quantile(a,.9)};
        }
        JSONObject json()throws JSONException{
            JSONArray origins=new JSONArray();for(long o:origins())origins.put(o);
            return new JSONObject().put("n",size()).put("origins",origins).put("quantiles",q==null?JSONObject.NULL:arr(q));
        }
        static Group restore(JSONObject p,ModelAdapter.Scope scope,int minimum)throws JSONException{
            Group g=new Group();int n=p.getInt("n");JSONArray ids=p.getJSONArray("origins");
            if(n<0||n>MAX_POOL||n!=ids.length())throw new IllegalArgumentException("Group count");
            long prev=0;for(int i=0;i<n;i++){long o=ids.getLong(i);ModelArtifactCodec.order(prev,o);scope.requireMature(o,o+scope.horizon*MIN);g.restored.add(o);prev=o;}
            if(n<minimum){if(!p.isNull("quantiles"))throw new IllegalArgumentException("Insufficient group has quantiles");}
            else g.q=ModelArtifactCodec.quantiles(p,"quantiles");
            return g;
        }
    }
    private static final class Fit implements ModelAdapter.Portable<Input,double[][]>{
        final Group global;
        final EnumMap<RegimeDetector.State,Group> m1=new EnumMap<>(RegimeDetector.State.class),m15=new EnumMap<>(RegimeDetector.State.class);
        final ModelAdapter.Scope scope;final JSONObject artifact;final String digest;
        Fit(ModelAdapter.Scope scope,List<Example> train)throws JSONException{
            this.scope=scope;global=new Group();if(train.size()>MAX_POOL)throw new IllegalArgumentException("Pool quota");long prev=0;
            JSONArray identity=new JSONArray();for(Example e:train){
                scope.requireMature(e.x.origin,e.available);ModelArtifactCodec.order(prev,e.x.origin);prev=e.x.origin;
                global.train.add(e);m1.computeIfAbsent(e.x.m1,k->new Group()).train.add(e);m15.computeIfAbsent(e.x.m15,k->new Group()).train.add(e);
                identity.put(new JSONArray().put(e.x.origin).put(e.x.hash).put(e.x.m1.name()).put(e.x.m15.name()).put(e.available).put(e.label));
            }
            global.seal(MIN_TRAIN);for(Group g:m1.values())g.seal(MIN_GROUP);for(Group g:m15.values())g.seal(MIN_GROUP);
            JSONObject a=new JSONObject(),b=new JSONObject();for(Map.Entry<RegimeDetector.State,Group> e:m1.entrySet())a.put(e.getKey().name(),e.getValue().json());for(Map.Entry<RegimeDetector.State,Group> e:m15.entrySet())b.put(e.getKey().name(),e.getValue().json());
            JSONObject payload=ModelArtifactCodec.payload(VERSION,scope,global.size(),RidgeReturnModel.sha(identity.toString())).put("global",global.json()).put("m1",a).put("m15",b);
            artifact=ModelArtifactCodec.seal(payload);digest=artifact.getString("sha256");
        }
        private void restoreGroups(JSONObject p,EnumMap<RegimeDetector.State,Group> target)throws JSONException{
            Set<Long> all=new HashSet<>();Iterator<String> names=p.keys();
            while(names.hasNext()){String name=names.next();RegimeDetector.State state=RegimeDetector.State.valueOf(name);if(!usable(state))throw new IllegalArgumentException("Unusable regime");
                Group g=Group.restore(p.getJSONObject(name),scope,MIN_GROUP);for(long o:g.origins())if(!all.add(o))throw new IllegalArgumentException("Duplicate group origin");target.put(state,g);
            }if(!all.equals(new HashSet<>(global.origins())))throw new IllegalArgumentException("Group membership mismatch");
        }
        Fit(ModelAdapter.Scope scope,JSONObject envelope)throws JSONException{
            this.scope=scope;JSONObject p=ModelArtifactCodec.checked(envelope,VERSION,scope,0,MAX_POOL);
            global=Group.restore(p.getJSONObject("global"),scope,MIN_TRAIN);if(global.size()!=p.getInt("n"))throw new IllegalArgumentException("Global membership");
            restoreGroups(p.getJSONObject("m1"),m1);restoreGroups(p.getJSONObject("m15"),m15);
            artifact=new JSONObject(envelope.toString());digest=artifact.getString("sha256");
        }
        Group group(int i,Input x){return (i==2?m1:m15).get(i==2?x.m1:x.m15);}
        public JSONObject serialize()throws JSONException{return new JSONObject(artifact.toString());}
        public String sha256(){return digest;}
        public double[][] predict(Input x){
            if(!scope.accepts(x.origin)||global.q==null)return null;
            Group a=group(2,x),b=group(3,x);return new double[][]{new double[3],global.q.clone(),a==null||a.q==null?null:a.q.clone(),b==null||b.q==null?null:b.q.clone()};
        }
    }
    private static final ModelAdapter.Family<Input,Example,double[][],Fit> ADAPTER=ModelAdapter.family(VERSION,new String[]{"raw_regime_m1","raw_regime_m15"},Fit::new,Fit::new);
    private static final class Loss{
        final ValidationStatistics evidence=new ValidationStatistics();int n,issued,covered;double abs,sq,bias,width,interval,medianBase,zeroBase;double[] pin=new double[3];
        void add(long o,double y,double[] p,double median){
            evidence.add(o,y,p[1]);n++;double e=p[1]-y;abs+=Math.abs(e);sq+=e*e;bias+=e;medianBase+=Math.abs(y-median);zeroBase+=Math.abs(y);width+=p[2]-p[0];if(y>=p[0]&&y<=p[2])covered++;
            interval+=p[2]-p[0]+10*Math.max(0,p[0]-y)+10*Math.max(0,y-p[2]);
            for(int j=0;j<3;j++){double r=y-p[j];pin[j]+=r>=0?Q[j]*r:(Q[j]-1)*r;}
        }
        JSONObject json(int scheduled)throws JSONException{
            return new JSONObject().put("evidence",evidence.json(scheduled,issued,4)).put("mae",avg(abs,n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n))
                .put("bias",avg(bias,n)).put("persistence_mae",avg(zeroBase,n)).put("train_median_mae",avg(medianBase,n)).put("skill_vs_train_median",medianBase>0?1-abs/medianBase:JSONObject.NULL)
                .put("coverage",avg(covered,n)).put("width",avg(width,n)).put("interval_score",avg(interval,n))
                .put("pinball",new JSONArray().put(avg(pin[0],n)).put(avg(pin[1],n)).put(avg(pin[2],n)));
        }
    }
    private static Loss[] losses(){return new Loss[]{new Loss(),new Loss(),new Loss(),new Loss()};}
    private static JSONObject metrics(Loss[] a,int scheduled)throws JSONException{JSONObject m=new JSONObject();for(int i=0;i<a.length;i++)m.put(NAMES[i],a[i].json(scheduled));return m;}
    private static long stride(long span,long step,int cap){return step*Math.max(1,(span+cap*step-1)/(cap*step));}
    public static JSONObject protocol(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Forecast v2: verified dataset with lookback >=525 required");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("dataset_frozen",d.frozen).put("market",d.market).put("horizon",d.horizon)
            .put("hypothesis","raw observed M1 or M15 state improves conditional return quantiles versus unconditional TRAIN quantiles")
            .put("models",new JSONArray(Arrays.asList(NAMES))).put("regime_detector",RegimeDetector.VERSION).put("features","raw M1/M15 states; 525 strictly eligible closed M1; no live quote or confirmed-state simulation")
            .put("label","log(target close/last eligible close)*10000").put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo)
            .put("fold_minutes",FOLD_MINUTES).put("min_train",MIN_TRAIN).put("min_regime",MIN_GROUP).put("max_pool",MAX_POOL).put("max_origins",MAX_ORIGINS)
            .put("selection","fixed candidates, no hyperparameter search; fit at fold boundary only matured rows; no fallback masquerading as regime forecast")
            .put("statistics",ValidationStatistics.VERSION).put("multiplicity","four descriptive models per selected horizon; no significance or promotion")
            .put("acceptance","research only; independent future replication and calibration required");
    }
    public static JSONObject evaluate(ResearchDataset d,String hash)throws JSONException{
        JSONObject protocol=protocol(d,hash);
        NavigableMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,poolStride=stride(d.validationEnd-d.start,step,MAX_POOL),outerStride=stride(d.validationEnd-d.trainEnd,step,MAX_ORIGINS);
        List<Example> pool=new ArrayList<>();
        for(long o=d.start+(poolStride-d.start%poolStride)%poolStride;o<d.validationEnd;o+=poolStride){
            cancel();ResearchDataset.Partition part=d.partition(o);if(part!=ResearchDataset.Partition.TRAIN&&part!=ResearchDataset.Partition.VALIDATION)continue;
            Input x=input(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(x!=null&&eligible(y,d.frozen)){double label=log(y.bar.c,x.anchor);if(ModelAdapter.bounded(label))pool.add(new Example(x,label,y.available));}
        }
        Loss[] separate=losses(),common=losses();JSONArray folds=new JSONArray(),slots=new JSONArray();
        int scheduled=0,inputs=0;long last=0;Fit fit=null;String fitHash=null;
        for(long o=d.trainEnd+(outerStride-d.trainEnd%outerStride)%outerStride;o<d.validationEnd;o+=outerStride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            long cutoff=Math.max(d.trainEnd,o/(FOLD_MINUTES*MIN)*(FOLD_MINUTES*MIN));
            if(cutoff!=last){
                List<Example> train=new ArrayList<>();for(Example e:pool)if(e.x.origin+(d.horizon+(long)d.embargo)*MIN<=cutoff&&e.available<=cutoff)train.add(e);
                fit=ModelAdapter.verifiedFit(ADAPTER,ModelAdapter.Scope.dataset(d,hash,cutoff,null),train);JSONObject artifact=fit.serialize();fitHash=fit.sha256();folds.put(artifact);last=cutoff;
            }
            JSONObject slot=new JSONObject().put("origin",o).put("fit_sha",fitHash);
            Input x=input(d,rows,o);if(x==null){slots.put(slot.put("state","MATCHED_INPUT_UNAVAILABLE"));continue;}inputs++;
            slot.put("input_sha",x.hash).put("anchor",x.anchor).put("m1",x.m1.name()).put("m15",x.m15.name()).put("explanation_type","empirical quantiles conditioned on raw regime; fit_sha links training group; no additive or causal attribution");
            if(fit.global.q==null){slots.put(slot.put("state","INSUFFICIENT_TRAIN"));continue;}
            double[][] p=fit.predict(x);JSONArray candidates=new JSONArray();if(p==null){slots.put(slot.put("state","INSUFFICIENT_TRAIN"));continue;}
            for(int i=0;i<4;i++){
                JSONObject c=new JSONObject().put("model",NAMES[i]);
                if(i>=2){Group g=fit.group(i,x);c.put("training_n",g==null?0:g.size());}
                if(p[i]==null)c.put("state","INSUFFICIENT_REGIME");else{c.put("state","ISSUED").put("quantiles",arr(p[i]));separate[i].issued++;}
                candidates.put(c);
            }
            boolean all=p[2]!=null&&p[3]!=null;if(all)for(Loss m:common)m.issued++;
            slot.put("candidates",candidates);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(!eligible(y,d.frozen)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,x.anchor);if(!ModelAdapter.bounded(actual)){slots.put(slot.put("state","TARGET_NUMERIC_RANGE"));continue;}
            for(int i=0;i<4;i++)if(p[i]!=null){separate[i].add(o,actual,p[i],p[1][1]);if(all)common[i].add(o,actual,p[i],p[1][1]);}
            slots.put(slot.put("state","SCORED").put("actual",actual).put("target_available",y.available));
        }
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("eligible_inputs",inputs).put("pool_stride_minutes",poolStride/MIN).put("outer_stride_minutes",outerStride/MIN)
            .put("folds",folds).put("slots",slots).put("separate",metrics(separate,scheduled)).put("common_four",metrics(common,scheduled))
            .put("limits","Research only; raw state, not live confirmed state; conservative complete 525-minute lookback and conflict quarantine. Empirical quantiles uncalibrated. Conditional metrics compared on identical scored rows versus TRAIN median; common set for direct model comparison. Selected dataset horizon only, rerun per horizon on a registered dataset. No TEST, no verified market skill, no promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L07.3 · FORECAST V2\nГоризонт ").append(out.getJSONObject("protocol").getInt("horizon")).append(" мин\nОкон ").append(out.getInt("scheduled")).append(" · доступные входы ").append(out.getInt("eligible_inputs"));
        JSONObject m=out.getJSONObject("separate");for(String name:NAMES){JSONObject a=m.getJSONObject(name),e=a.getJSONObject("evidence");s.append("\n\n").append(name).append(" · n=").append(e.getInt("scored")).append(" · MAE ").append(a.get("mae")).append(" / persistence ").append(a.get("persistence_mae")).append(" / TRAIN median ").append(a.get("train_median_mae")).append("\n").append(e.getString("state"));}
        return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
