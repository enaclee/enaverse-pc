package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Separate volatility and range-hit tasks, not return-direction models.
 * Fixed engineering threshold and causal complete M1 inputs; no probability calibration claim. */
public final class VolatilityRangeStudy{
    public static final String VERSION="volatility-range-development-v3";
    public static final int LOOKBACK=31,MIN_TRAIN=100,MAX_TRAIN=2048,MAX_OUTER=256;
    private static final double HIT=10,LAMBDA=.1;
    private VolatilityRangeStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Volatility study interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static JSONArray arr(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double x:a)j.put(x);return j;}
    private static class X{final long o;final double anchor,vol,range;X(long o,double anchor,double vol,double range){this.o=o;this.anchor=anchor;this.vol=vol;this.range=range;}}
    private static class Y{final double vol;final int hit;final long available;Y(double vol,int hit,long available){this.vol=vol;this.hit=hit;this.available=available;}}
    private static class E{final X x;final Y y;E(X x,Y y){this.x=x;this.y=y;}}
    private static X input(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,long o){
        double[] c=new double[LOOKBACK];for(int i=0;i<LOOKBACK;i++){ResearchDataset.Row r=rows.get(o-(i+1L)*MIN);if(!eligible(r,o+d.decisionDelayMs))return null;c[i]=r.bar.c;}
        double vol=0;for(int i=0;i<30;i++){double r=log(c[i],c[i+1]);vol+=r*r;}
        Market.Bar a=rows.get(o-MIN).bar;double v=Math.sqrt(vol/30),range=log(a.h,a.l);
        return ModelAdapter.bounded(v)&&ModelAdapter.bounded(range)&&range>=0?new X(o,a.c,v,range):null;
    }
    private static Y target(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,X x,long at){
        double sum=0,last=x.anchor;int hit=0;long available=0;
        for(int i=0;i<d.horizon;i++){
            ResearchDataset.Row r=rows.get(x.o+i*MIN);if(!eligible(r,at))return null;
            double v=log(r.bar.c,last);sum+=v*v;last=r.bar.c;available=Math.max(available,r.available);
            if(log(r.bar.h,x.anchor)>=HIT||log(r.bar.l,x.anchor)<=-HIT)hit=1;
        }
        double vol=Math.sqrt(sum/d.horizon);return ModelAdapter.bounded(vol)?new Y(vol,hit,available):null;
    }
    private static double median(double[] a){Arrays.sort(a);return a[(a.length-1)/2]/2+a[a.length/2]/2;}
    private static double sigmoid(double z){return z>=0?1/(1+Math.exp(-z)):Math.exp(z)/(1+Math.exp(z));}
    private static final class Fit implements ModelAdapter.Portable<X,double[]>{
        final double mean,scale,rangeMean,rangeScale,intercept,beta,median;
        final double[] direction=new double[3];final int majority;final JSONObject artifact;final String digest;final ModelAdapter.Scope scope;
        Fit(ModelAdapter.Scope scope,List<E> train)throws JSONException{
            this.scope=scope;if(train.size()<MIN_TRAIN||train.size()>MAX_TRAIN)throw new IllegalArgumentException("Training count");long previous=0;
            for(E e:train){scope.requireMature(e.x.o,e.y.available);ModelArtifactCodec.order(previous,e.x.o);previous=e.x.o;}
            int n=train.size(),hits=0;double m=0,r=0,y=0;double[] ys=new double[n];JSONArray identity=new JSONArray();
            for(int i=0;i<n;i++){E e=train.get(i);m+=Math.log1p(e.x.vol)/n;r+=Math.log1p(e.x.range)/n;y+=Math.log1p(e.y.vol)/n;ys[i]=e.y.vol;hits+=e.y.hit;
                identity.put(new JSONArray().put(e.x.o).put(e.x.vol).put(e.x.range).put(e.y.vol).put(e.y.hit).put(e.y.available));}
            mean=m;rangeMean=r;intercept=y;median=median(ys);majority=hits>n/2?1:0;
            double v=0,rv=0;for(E e:train){double a=Math.log1p(e.x.vol)-m,b=Math.log1p(e.x.range)-r;v+=a*a/n;rv+=b*b/n;}scale=Math.max(.1,Math.sqrt(v));rangeScale=Math.max(.1,Math.sqrt(rv));
            double xx=LAMBDA,xy=0;for(E e:train){double z=(Math.log1p(e.x.vol)-m)/scale;xx+=z*z/n;xy+=z*(Math.log1p(e.y.vol)-y)/n;}beta=xy/xx;
            double norm=1;for(E e:train){double[] z=features(e.x);norm+=(z[1]*z[1]+z[2]*z[2]+1)/n;}
            double step=Math.min(.1,1/(norm+LAMBDA));
            for(int it=0;it<160;it++){cancel();double[] g=new double[3];for(E e:train){double[] z=features(e.x);double delta=sigmoid(direction[0]+direction[1]*z[1]+direction[2]*z[2])-e.y.hit;for(int j=0;j<3;j++)g[j]+=delta*z[j]/n;}for(int j=0;j<3;j++)direction[j]-=step*(g[j]+(j==0?0:LAMBDA*direction[j]));}
            JSONObject payload=ModelArtifactCodec.payload(VERSION,scope,n,RidgeReturnModel.sha(identity.toString())).put("vol_mean",mean).put("vol_scale",scale).put("range_mean",rangeMean).put("range_scale",rangeScale)
                .put("vol_intercept",intercept).put("vol_beta",beta).put("vol_median",median).put("hit_coefficients",arr(direction)).put("hit_majority",majority);
            digest=RidgeReturnModel.sha(payload.toString());artifact=new JSONObject().put("payload",payload).put("sha256",digest);
        }
        Fit(ModelAdapter.Scope scope,JSONObject envelope)throws JSONException{
            this.scope=scope;JSONObject p=ModelArtifactCodec.checked(envelope,VERSION,scope,MIN_TRAIN,MAX_TRAIN);
            mean=ModelArtifactCodec.number(p,"vol_mean");scale=ModelArtifactCodec.number(p,"vol_scale");rangeMean=ModelArtifactCodec.number(p,"range_mean");rangeScale=ModelArtifactCodec.number(p,"range_scale");
            intercept=ModelArtifactCodec.number(p,"vol_intercept");beta=ModelArtifactCodec.number(p,"vol_beta");median=ModelArtifactCodec.number(p,"vol_median");majority=p.getInt("hit_majority");
            if(scale<.1||rangeScale<.1||mean<0||rangeMean<0||intercept<0||median<0||majority<0||majority>1)throw new IllegalArgumentException("Volatility artifact range");
            double[] b=ModelArtifactCodec.vector(p,"hit_coefficients",3);System.arraycopy(b,0,direction,0,3);
            artifact=new JSONObject(envelope.toString());digest=artifact.getString("sha256");
        }
        public JSONObject serialize()throws JSONException{return new JSONObject(artifact.toString());}
        public String sha256(){return digest;}
        double[] features(X x){return new double[]{1,(Math.log1p(x.vol)-mean)/scale,(Math.log1p(x.range)-rangeMean)/rangeScale};}
        public double[] predict(X x){
            if(!scope.accepts(x.o))return null;
            double[] z=features(x);if(Math.abs(z[1])>8||Math.abs(z[2])>8)return null;
            double vol=Math.max(0,Math.expm1(intercept+beta*z[1]));int cls=direction[0]+direction[1]*z[1]+direction[2]*z[2]>0?1:0;
            return ModelAdapter.bounded(vol)?new double[]{x.vol,median,vol,majority,cls}:null;
        }
    }
    private static final ModelAdapter.Family<X,E,double[],Fit> ADAPTER=ModelAdapter.family(VERSION,new String[]{"rms30_bps","last_range_bps"},Fit::new,Fit::new);
    private static Object balanced(int[][] c){
        int n0=c[0][0]+c[0][1],n1=c[1][0]+c[1][1];return n0==0||n1==0?JSONObject.NULL:.5*(c[0][0]/(double)n0+c[1][1]/(double)n1);
    }
    private static JSONArray matrix(int[][] c)throws JSONException{return new JSONArray().put(new JSONArray().put(c[0][0]).put(c[0][1])).put(new JSONArray().put(c[1][0]).put(c[1][1]));}
    public static JSONObject protocol(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Volatility/range study requires lookback >=31");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",d.market).put("horizon",d.horizon).put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo)
            .put("features","past 30 M1 log return RMS; last candle high-low log bps")
            .put("vol_label","RMS of the next h consecutive close-to-close log returns in bps").put("hit_label","any future closed M1 high/low reaches +/-10 log bps relative to anchor; no order of touches inferred")
            .put("hit_threshold_bps",HIT).put("lambda",LAMBDA).put("logistic_iterations",160).put("min_train",MIN_TRAIN).put("max_train",MAX_TRAIN).put("max_outer",MAX_OUTER)
            .put("selection","fixed 6-hour folds, matured train only, no TEST; volatility baselines past RMS and train median; range hit baseline train majority")
            .put("acceptance","diagnostic only; binary probability not calibrated, range hit not trade outcome; no promotion");
    }
    public static JSONObject evaluate(ResearchDataset d,String hash)throws JSONException{
        JSONObject protocol=protocol(d,hash);TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_OUTER*step-1)/(MAX_OUTER*step));
        List<E> pool=new ArrayList<>();for(long o=d.start+(step-d.start%step)%step;o<d.validationEnd;o+=step){
            cancel();ResearchDataset.Partition p=d.partition(o);if(p!=ResearchDataset.Partition.TRAIN&&p!=ResearchDataset.Partition.VALIDATION)continue;
            X x=input(d,rows,o);if(x==null)continue;Y y=target(d,rows,x,d.frozen);if(y!=null)pool.add(new E(x,y));
        }
        int scheduled=0,issued=0,n=0;double[] abs=new double[3],sq=new double[3];int[][] c=new int[2][2],b=new int[2][2];JSONArray slots=new JSONArray(),folds=new JSONArray();
        long last=0;Fit fit=null;
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            long cutoff=Math.max(d.trainEnd,o/(360*MIN)*(360*MIN));if(cutoff!=last){
                last=cutoff;fit=null;List<E> train=new ArrayList<>();for(E e:pool)if(e.x.o+(d.horizon+(long)d.embargo)*MIN<=cutoff&&e.y.available<=cutoff)train.add(e);
                if(train.size()>MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-MAX_TRAIN,train.size()));
                if(train.size()>=MIN_TRAIN)fit=ModelAdapter.verifiedFit(ADAPTER,ModelAdapter.Scope.dataset(d,hash,cutoff,null),train);
                folds.put(fit==null?new JSONObject().put("cutoff",cutoff).put("n",train.size()).put("state","INSUFFICIENT_TRAIN"):fit.artifact);
            }
            JSONObject s=new JSONObject().put("origin",o);X x=input(d,rows,o);
            if(x==null){slots.put(s.put("state","INPUT_UNAVAILABLE"));continue;}if(fit==null){slots.put(s.put("state","INSUFFICIENT_TRAIN"));continue;}
            double[] p=fit.predict(x);if(p==null){slots.put(s.put("state","OOD_OR_NUMERIC"));continue;}issued++;
            s.put("fit_sha",fit.digest).put("explanation",new JSONObject().put("anchor",x.anchor).put("past_rms_bps",x.vol).put("last_range_bps",x.range).put("normalized_features",arr(fit.features(x))).put("interpretation","volatility uses log1p scale; binary classifier uses logit, not calibrated probability")).put("vol_predictions",new JSONArray().put(p[0]).put(p[1]).put(p[2])).put("range_hit_prediction",(int)p[4]).put("majority_prediction",(int)p[3]);
            Y y=target(d,rows,x,d.frozen);if(y==null){slots.put(s.put("state","TARGET_UNAVAILABLE"));continue;}
            n++;for(int i=0;i<3;i++){double e=p[i]-y.vol;abs[i]+=Math.abs(e);sq[i]+=e*e;}c[y.hit][(int)p[4]]++;b[y.hit][(int)p[3]]++;
            slots.put(s.put("state","SCORED").put("actual_vol",y.vol).put("actual_hit",y.hit).put("target_available",y.available));
        }
        JSONObject metrics=new JSONObject();String[] names={"past-rms","train-median","volatility-ridge"};for(int i=0;i<3;i++)metrics.put(names[i],new JSONObject().put("n",n).put("mae",avg(abs[i],n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq[i]/n)));
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("issued",issued).put("scored",n).put("folds",folds).put("slots",slots).put("volatility",metrics)
            .put("range_hit",new JSONObject().put("confusion",matrix(c)).put("majority_confusion",matrix(b)).put("balanced_accuracy",balanced(c)).put("majority_balanced_accuracy",balanced(b)).put("probabilities","NOT_CALIBRATED"))
            .put("limits","Separate target tasks; range threshold fixed engineering diagnostic, not executable return or touch order. Volatility point forecast only. Common denominator, descriptive metrics, no independent inference or promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        JSONObject v=out.getJSONObject("volatility"),h=out.getJSONObject("range_hit");
        return "L07 · Волатильность / достижение диапазона\nОкон "+out.getInt("scheduled")+" · выдано "+out.getInt("issued")+" · оценено "+out.getInt("scored")+"\nMAE RMS: "+v.getJSONObject("volatility-ridge").get("mae")+" / past RMS "+v.getJSONObject("past-rms").get("mae")+" / median "+v.getJSONObject("train-median").get("mae")+"\nRange hit balanced accuracy: "+h.get("balanced_accuracy")+" / majority "+h.get("majority_balanced_accuracy")+"\n\n"+out.getString("limits");
    }
}
