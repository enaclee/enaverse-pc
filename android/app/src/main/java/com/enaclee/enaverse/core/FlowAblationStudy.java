package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Research-only causal trade-imbalance ablation. Existing flow timestamp was sampled
 * before transaction commit, so one extra minute is required; exact durability is unknown.
 * Same matched inputs and outcomes for price-only and price+flow. No synthetic OFI. */
public final class FlowAblationStudy{
    public static final String VERSION="flow-imbalance-ablation-v3";
    public static final int MAX_FLOW=5000,MAX_OUTER=512,MIN_TRAIN=100,MAX_TRAIN=2048;
    private static final double LAMBDA=.1;
    private FlowAblationStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Flow study interrupted");}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    public static JSONArray evidence(ResearchDataset d,List<FlowResearch.Observation> source)throws JSONException{
        if(source.size()>MAX_FLOW)throw new IllegalArgumentException("Flow quota");
        TreeMap<Long,FlowResearch.Observation> sorted=new TreeMap<>();
        for(FlowResearch.Observation a:source){
            if(a.minute<d.start||a.minute>=d.validationEnd||a.availableAt>d.frozen)continue;
            if(FlowResearch.origin(a)<0||!Double.isFinite(a.buy+a.sell))continue;
            if(sorted.put(a.minute,a)!=null)throw new IllegalArgumentException("Duplicate flow minute");
        }
        JSONArray out=new JSONArray();for(FlowResearch.Observation a:sorted.values())out.put(new JSONArray().put(a.minute).put(a.availableAt).put(a.buy).put(a.sell));return out;
    }
    public static JSONObject protocol(ResearchDataset d,String hash,JSONArray evidence)throws JSONException{
        if(d.lookback<2||hash==null||!hash.matches("[0-9a-f]{64}")||evidence.length()>MAX_FLOW)throw new IllegalArgumentException("Flow dataset bounds");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",d.market).put("horizon",d.horizon).put("frozen",d.frozen)
            .put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo)
            .put("hypothesis","incremental archived trade imbalance improves price-only ridge MAE")
            .put("flow_rows",evidence).put("flow_sha",RidgeReturnModel.sha(evidence.toString()))
            .put("availability","legacy archive timestamp plus extra 60s; last valid completed summary no more than 3min since recorded availability")
            .put("features","last M1 close return bps; plus (buy-sell)/(buy+sell) from executed trades, not order book OFI")
            .put("lambda",LAMBDA).put("min_train",MIN_TRAIN).put("max_train",MAX_TRAIN).put("max_outer",MAX_OUTER)
            .put("selection","fixed 6-hour folds, train-only scaling, matured labels, common inputs, no TEST or tuning")
            .put("acceptance","diagnostic only; legacy archive completeness/durable commit unknown; no promotion");
    }
    private static TreeMap<Long,FlowResearch.Observation> index(ResearchDataset d,JSONArray evidence)throws JSONException{
        TreeMap<Long,FlowResearch.Observation> out=new TreeMap<>();long prev=0;
        for(int i=0;i<evidence.length();i++){
            JSONArray a=evidence.getJSONArray(i);if(a.length()!=4)throw new IllegalArgumentException("Flow shape");
            FlowResearch.Observation r=new FlowResearch.Observation(a.getLong(0),a.getLong(1),a.getDouble(2),a.getDouble(3));long base=FlowResearch.origin(r);
            if(base<0||r.minute<=prev||r.minute<d.start||r.minute>=d.validationEnd||r.availableAt>d.frozen||!Double.isFinite(r.buy+r.sell))throw new IllegalArgumentException("Flow evidence");
            prev=r.minute;long known=base+MIN;FlowResearch.Observation old=out.get(known);if(old==null||old.minute<r.minute)out.put(known,r);
        }return out;
    }
    private static final class X{
        final long o,minute,available;final double anchor,price,flow;
        X(long o,FlowResearch.Observation f,double anchor,double price){this.o=o;minute=f.minute;available=f.availableAt;this.anchor=anchor;this.price=price;flow=(f.buy-f.sell)/(f.buy+f.sell);}
    }
    private static X input(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,TreeMap<Long,FlowResearch.Observation> flow,long o){
        ResearchDataset.Row a=rows.get(o-MIN),b=rows.get(o-2*MIN);long at=o+d.decisionDelayMs;
        if(!eligible(a,at)||!eligible(b,at))return null;
        Map.Entry<Long,FlowResearch.Observation> entry=flow.floorEntry(o);
        if(entry==null||at-entry.getValue().availableAt>3*MIN||entry.getValue().minute+MIN>o)return null;
        X x=new X(o,entry.getValue(),a.bar.c,log(a.bar.c,b.bar.c));return ModelAdapter.bounded(x.price)&&Double.isFinite(x.flow)?x:null;
    }
    private static final class E{final X x;final long available;final double y;E(X x,long a,double y){this.x=x;available=a;this.y=y;}}
    private static final class Fit implements ModelAdapter.Portable<X,double[]>{
        final double pMean,fMean,pScale,fScale,yMean,b1,b2,bf,median;final JSONObject artifact;final String digest;final ModelAdapter.Scope scope;
        Fit(ModelAdapter.Scope scope,List<E> train)throws JSONException{
            this.scope=scope;if(scope.sourceSha==null||train.size()<MIN_TRAIN||train.size()>MAX_TRAIN)throw new IllegalArgumentException("Flow fit scope");long previous=0;
            for(E e:train){scope.requireMature(e.x.o,e.available);ModelArtifactCodec.order(previous,e.x.o);previous=e.x.o;}
            double p=0,f=0,y=0;int n=train.size();double[] labels=new double[n];
            JSONArray ids=new JSONArray();
            for(int i=0;i<n;i++){E e=train.get(i);p+=e.x.price/n;f+=e.x.flow/n;y+=e.y/n;labels[i]=e.y;ids.put(new JSONArray().put(e.x.o).put(e.x.minute).put(e.x.available).put(e.x.price).put(e.x.flow).put(e.available).put(e.y));}
            pMean=p;fMean=f;yMean=y;Arrays.sort(labels);median=labels[(n-1)/2]/2+labels[n/2]/2;
            double pp=0,ff=0;for(E e:train){double a=e.x.price-p,b=e.x.flow-f;pp+=a*a/n;ff+=b*b/n;}
            pScale=Math.max(1,Math.sqrt(pp));fScale=Math.max(.1,Math.sqrt(ff));
            double a=LAMBDA,b=0,c=LAMBDA,u=0,v=0;
            for(E e:train){double z=(e.x.price-p)/pScale,w=(e.x.flow-f)/fScale,t=e.y-y;a+=z*z/n;b+=z*w/n;c+=w*w/n;u+=z*t/n;v+=w*t/n;}
            double det=a*c-b*b;if(!(det>0))throw new IllegalArgumentException("Nonpositive ridge determinant");
            b1=u/a;b2=(c*u-b*v)/det;bf=(a*v-b*u)/det;
            JSONObject payload=ModelArtifactCodec.payload(VERSION,scope,n,RidgeReturnModel.sha(ids.toString())).put("flow_sha",scope.sourceSha).put("price_mean",pMean).put("flow_mean",fMean).put("price_scale",pScale).put("flow_scale",fScale).put("intercept",yMean)
                .put("price_only_beta",b1).put("price_plus_flow_beta",b2).put("flow_beta",bf).put("median",median);
            digest=RidgeReturnModel.sha(payload.toString());artifact=new JSONObject().put("payload",payload).put("sha256",digest);
        }
        Fit(ModelAdapter.Scope scope,JSONObject envelope)throws JSONException{
            this.scope=scope;JSONObject p=ModelArtifactCodec.checked(envelope,VERSION,scope,MIN_TRAIN,MAX_TRAIN);
            if(scope.sourceSha==null||!scope.sourceSha.equals(p.getString("flow_sha")))throw new IllegalArgumentException("Flow source identity");
            pMean=ModelArtifactCodec.number(p,"price_mean");fMean=ModelArtifactCodec.number(p,"flow_mean");pScale=ModelArtifactCodec.number(p,"price_scale");fScale=ModelArtifactCodec.number(p,"flow_scale");
            yMean=ModelArtifactCodec.number(p,"intercept");b1=ModelArtifactCodec.number(p,"price_only_beta");b2=ModelArtifactCodec.number(p,"price_plus_flow_beta");bf=ModelArtifactCodec.number(p,"flow_beta");median=ModelArtifactCodec.number(p,"median");
            if(pScale<1||fScale<.1||Math.abs(fMean)>1)throw new IllegalArgumentException("Flow scale");
            artifact=new JSONObject(envelope.toString());digest=artifact.getString("sha256");
        }
        public JSONObject serialize()throws JSONException{return new JSONObject(artifact.toString());}
        public String sha256(){return digest;}
        JSONObject explain(X x)throws JSONException{
            double p=(x.price-pMean)/pScale,f=(x.flow-fMean)/fScale;
            return new JSONObject().put("fit_sha",digest).put("anchor",x.anchor).put("price_return_bps",x.price).put("trade_imbalance",x.flow).put("intercept_bps",yMean)
                .put("price_only_contribution_bps",b1*p).put("price_plus_flow_price_contribution_bps",b2*p).put("flow_contribution_bps",bf*f).put("interpretation","fitted linear contribution, not causal influence");
        }
        public double[] predict(X x){
            if(!scope.accepts(x.o))return null;
            double p=(x.price-pMean)/pScale,f=(x.flow-fMean)/fScale;if(Math.abs(p)>8||Math.abs(f)>8)return null;
            double[] a={0,median,yMean+b1*p,yMean+b2*p+bf*f};for(double v:a)if(!ModelAdapter.bounded(v))return null;return a;
        }
    }
    private static final ModelAdapter.Family<X,E,double[],Fit> ADAPTER=ModelAdapter.family(VERSION,new String[]{"return_m1_bps","trade_imbalance"},Fit::new,Fit::new);
    public static JSONObject evaluate(ResearchDataset d,String hash,JSONArray evidence)throws JSONException{
        JSONObject protocol=protocol(d,hash,evidence);TreeMap<Long,FlowResearch.Observation> flow=index(d,evidence);TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();
        for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_OUTER*step-1)/(MAX_OUTER*step));
        List<E> pool=new ArrayList<>();for(long o=d.start+(step-d.start%step)%step;o<d.validationEnd;o+=step){
            cancel();ResearchDataset.Partition p=d.partition(o);if(p!=ResearchDataset.Partition.TRAIN&&p!=ResearchDataset.Partition.VALIDATION)continue;
            X x=input(d,rows,flow,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);if(x!=null&&eligible(y,d.frozen)){double a=log(y.bar.c,x.anchor);if(ModelAdapter.bounded(a))pool.add(new E(x,y.available,a));}
        }
        ValidationStatistics[] stats={new ValidationStatistics(),new ValidationStatistics(),new ValidationStatistics(),new ValidationStatistics()};double[] abs=new double[4],sq=new double[4];
        int scheduled=0,eligibleInputs=0,issued=0,n=0;long last=0;Fit fit=null;JSONArray folds=new JSONArray(),slots=new JSONArray();
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            long cutoff=Math.max(d.trainEnd,o/(360*MIN)*(360*MIN));if(cutoff!=last){
                last=cutoff;fit=null;List<E> train=new ArrayList<>();for(E e:pool)if(e.x.o+(d.horizon+(long)d.embargo)*MIN<=cutoff&&e.available<=cutoff)train.add(e);
                if(train.size()>MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-MAX_TRAIN,train.size()));
                if(train.size()>=MIN_TRAIN)fit=ModelAdapter.verifiedFit(ADAPTER,ModelAdapter.Scope.dataset(d,hash,cutoff,protocol.getString("flow_sha")),train);
                folds.put(fit==null?new JSONObject().put("cutoff",cutoff).put("n",train.size()).put("state","INSUFFICIENT_TRAIN"):fit.artifact);
            }
            JSONObject s=new JSONObject().put("origin",o);X x=input(d,rows,flow,o);
            if(x==null){slots.put(s.put("state","MATCHED_INPUT_UNAVAILABLE"));continue;}eligibleInputs++;
            s.put("flow_minute",x.minute).put("recorded_available_at",x.available).put("price_return",x.price).put("imbalance",x.flow);
            if(fit==null){slots.put(s.put("state","INSUFFICIENT_TRAIN"));continue;}
            double[] p=fit.predict(x);if(p==null){slots.put(s.put("state","OOD_OR_NUMERIC"));continue;}issued++;
            JSONArray a=new JSONArray();for(double v:p)a.put(v);s.put("fit_sha",fit.digest).put("predictions",a).put("explanation",fit.explain(x));
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);if(!eligible(y,d.frozen)){slots.put(s.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,x.anchor);if(!ModelAdapter.bounded(actual)){slots.put(s.put("state","TARGET_NUMERIC_RANGE"));continue;}
            n++;for(int i=0;i<p.length;i++){stats[i].add(o,actual,p[i]);double e=p[i]-actual;abs[i]+=Math.abs(e);sq[i]+=e*e;}
            slots.put(s.put("state","SCORED").put("actual",actual).put("target_available",y.available));
        }
        JSONObject metrics=new JSONObject();String[] names={"persistence","train-median","price-only","price-plus-flow"};
        for(int i=0;i<names.length;i++)metrics.put(names[i],new JSONObject().put("evidence",stats[i].json(scheduled,issued,4)).put("mae",avg(abs[i],n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq[i]/n)));
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("eligible_inputs",eligibleInputs).put("issued",issued).put("scored",n).put("folds",folds).put("slots",slots).put("metrics",metrics)
            .put("incremental_skill",abs[2]>0?1-abs[3]/abs[2]:JSONObject.NULL)
            .put("limits","Trade imbalance only. Legacy flow timestamp is not proven durable; extra minute conservative delay, not a certificate. No OFI, microprice, basis, OI or liquidity historical substitution. No TEST, calibration or promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L07.5 / L07.6 · Архивная дельта исполнений\nОкон ").append(out.getInt("scheduled")).append(" · доступно ").append(out.getInt("eligible_inputs")).append(" · оценено ").append(out.getInt("scored"));
        JSONObject m=out.getJSONObject("metrics");for(String name:new String[]{"persistence","train-median","price-only","price-plus-flow"})s.append("\n").append(name).append(" · MAE ").append(m.getJSONObject(name).get("mae"));
        return s.append("\nIncremental skill: ").append(out.get("incremental_skill")).append("\n\n").append(out.getString("limits")).toString();
    }
}
