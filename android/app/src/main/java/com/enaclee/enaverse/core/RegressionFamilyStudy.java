package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Fixed research-only convex regression family. Separate return and direction tasks.
 * Train-only scaling, bounded optimizer, no hyperparameter search, no TEST or live publication. */
public final class RegressionFamilyStudy{
    public static final String VERSION="regression-family-development-v3";
    private static final int LOOKBACK=31,MAX_TRAIN=2048,MIN_TRAIN=100,MAX_OUTER=256,ITER=240;
    private static final double LAMBDA=.1,LR=.08,OOD=8;
    private static final String[] NAMES={"ridge-fixed","huber-fixed","quantile-fixed","ridge-plus-volatility"};
    private static final double[] Q={.1,.5,.9};
    private RegressionFamilyStudy(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Regression interrupted");}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double quantile(double[] a,double q){double x=q*(a.length-1);int i=(int)x;return a[i]+(a[Math.min(i+1,a.length-1)]-a[i])*(x-i);}
    private static JSONArray arr(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double x:a)j.put(x);return j;}
    private static final class X{
        final long o;final double anchor;final double[] f;
        X(long o,double anchor,double[] f){this.o=o;this.anchor=anchor;this.f=f;}
    }
    private static X input(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,long o){
        double[] c=new double[LOOKBACK];for(int i=0;i<LOOKBACK;i++){ResearchDataset.Row r=rows.get(o-(i+1L)*MIN);if(!eligible(r,o+d.decisionDelayMs))return null;c[i]=r.bar.c;}
        double vol=0;for(int i=0;i<30;i++){double r=log(c[i],c[i+1]);vol+=r*r;}
        double[] f={log(c[0],c[1]),log(c[0],c[3]),log(c[0],c[5]),Math.sqrt(vol/30)};
        for(double x:f)if(!ModelAdapter.bounded(x))return null;return new X(o,c[0],f);
    }
    private static final class E{
        final X x;final long available;final double y;
        E(X x,long a,double y){this.x=x;available=a;this.y=y;}
    }
    private static double dot(double[] a,double[] b){double s=0;for(int i=0;i<a.length;i++)s+=a[i]*b[i];return s;}
    private static final class Scale{
        final double[] mean,std;final double yScale,yCenter;
        Scale(List<E> train,int dim){
            mean=new double[dim];std=new double[dim];double[] y=new double[train.size()];
            for(int j=0;j<y.length;j++){E e=train.get(j);y[j]=e.y;for(int i=0;i<dim;i++)mean[i]+=e.x.f[i]/y.length;}
            for(E e:train)for(int i=0;i<dim;i++){double v=e.x.f[i]-mean[i];std[i]+=v*v/train.size();}
            for(int i=0;i<dim;i++)std[i]=Math.max(1,Math.sqrt(std[i]));
            Arrays.sort(y);yCenter=quantile(y,.5);yScale=Math.max(1,quantile(y,.75)-quantile(y,.25));
        }
        Scale(double[] mean,double[] std,double center,double scale){this.mean=mean;this.std=std;yCenter=center;yScale=scale;ModelArtifactCodec.scales(std,1);if(scale<1)throw new IllegalArgumentException("Label scale");}
        double[] z(X x){double[] a=new double[mean.length+1];a[0]=1;for(int i=0;i<mean.length;i++)a[i+1]=(x.f[i]-mean[i])/std[i];return a;}
        boolean accepts(X x){double[] z=z(x);for(int i=1;i<z.length;i++)if(Math.abs(z[i])>OOD)return false;return true;}
    }
    // Squared, Huber(delta=1 normalized label), or pinball subgradient. Regularize slopes only.
    private static double gradient(int kind,double error,double q){return kind==1?Math.max(-1,Math.min(1,error)):kind==2?(error>0?1-q:error<0?-q:0):error;}
    static double[] optimize(double[][] x,double[] y,int kind,double q){
        double[] b=new double[x[0].length];double lipschitz=1;for(double[] z:x)lipschitz+=dot(z,z)/x.length;
        for(int iter=0;iter<ITER;iter++){cancel();double[] g=new double[b.length];
            for(int i=0;i<x.length;i++){double d=gradient(kind,dot(b,x[i])-y[i],q);for(int j=0;j<b.length;j++)g[j]+=d*x[i][j]/x.length;}
            double step=kind==2?LR/Math.sqrt(1+iter/10d):Math.min(LR,1/(lipschitz+LAMBDA));
            for(int j=0;j<b.length;j++)b[j]-=step*(g[j]+(j==0?0:LAMBDA*b[j]));
        }return b;
    }
    private static double[] softmax(double[][] beta,double[] x){
        double[] p=new double[3];double max=Double.NEGATIVE_INFINITY;for(int i=0;i<3;i++){p[i]=dot(beta[i],x);max=Math.max(max,p[i]);}
        double sum=0;for(int i=0;i<3;i++){p[i]=Math.exp(p[i]-max);sum+=p[i];}for(int i=0;i<3;i++)p[i]/=sum;return p;
    }
    private static int argmax(double[] p){int k=1;for(int i:new int[]{0,2})if(p[i]>p[k])k=i;return k;}
    private static double[][] logistic(double[][] x,List<E> train){
        double[][] b=new double[3][x[0].length];double norm=1;for(double[] z:x)norm+=dot(z,z)/x.length;
        double step=Math.min(LR,1/(norm+LAMBDA));
        for(int it=0;it<ITER;it++){cancel();double[][] g=new double[3][b[0].length];
            for(int i=0;i<x.length;i++){double[] p=softmax(b,x[i]);int cls=ValidationStatistics.direction(train.get(i).y);
                for(int k=0;k<3;k++)for(int j=0;j<b[k].length;j++)g[k][j]+=(p[k]-(k==cls?1:0))*x[i][j]/x.length;}
            for(int k=0;k<3;k++)for(int j=0;j<b[k].length;j++)b[k][j]-=step*(g[k][j]+(j==0?0:LAMBDA*b[k][j]));
        }return b;
    }
    private static final class Fit implements ModelAdapter.Portable<X,double[][]>{
        final Scale base,vol;final double[][][] beta=new double[4][][];final double[][] residual=new double[4][3];
        final double[][] direction;final double[] median;final int[] classes=new int[3];final String digest;final JSONObject artifact;final ModelAdapter.Scope scope;
        Fit(ModelAdapter.Scope scope,List<E> train)throws JSONException{
            this.scope=scope;if(train.size()<MIN_TRAIN||train.size()>MAX_TRAIN)throw new IllegalArgumentException("Training count");long previous=0;
            for(E e:train){scope.requireMature(e.x.o,e.available);ModelArtifactCodec.order(previous,e.x.o);previous=e.x.o;}
            base=new Scale(train,3);vol=new Scale(train,4);double[][] x=new double[train.size()][],v=new double[train.size()][];double[] y=new double[train.size()],actual=new double[train.size()];
            JSONArray identity=new JSONArray();for(int i=0;i<y.length;i++){E e=train.get(i);x[i]=base.z(e.x);v[i]=vol.z(e.x);y[i]=(e.y-base.yCenter)/base.yScale;actual[i]=e.y;classes[ValidationStatistics.direction(e.y)]++;identity.put(new JSONArray().put(e.x.o).put(e.available).put(arr(e.x.f)).put(e.y));}
            Arrays.sort(actual);median=new double[]{quantile(actual,.1),quantile(actual,.5),quantile(actual,.9)};
            for(int k=0;k<4;k++){
                double[][] z=k==3?v:x;beta[k]=new double[k==2?3:1][];
                for(int j=0;j<beta[k].length;j++)beta[k][j]=optimize(z,y,k==2?2:k==1?1:0,Q[j]);
                if(k!=2){double[] r=new double[y.length];for(int i=0;i<r.length;i++)r[i]=y[i]-dot(beta[k][0],z[i]);Arrays.sort(r);for(int j=0;j<3;j++)residual[k][j]=quantile(r,Q[j]);}
            }
            direction=logistic(x,train);
            JSONArray models=new JSONArray();for(int k=0;k<4;k++){JSONArray b=new JSONArray();for(double[] a:beta[k])b.put(arr(a));models.put(new JSONObject().put("id",NAMES[k]).put("beta",b).put("residual",arr(residual[k])));}
            JSONArray logits=new JSONArray();for(double[] a:direction)logits.put(arr(a));
            JSONObject payload=ModelArtifactCodec.payload(VERSION,scope,train.size(),RidgeReturnModel.sha(identity.toString())).put("mean",arr(base.mean)).put("std",arr(base.std)).put("vol_mean",arr(vol.mean)).put("vol_std",arr(vol.std))
                .put("y_center",base.yCenter).put("y_scale",base.yScale).put("models",models).put("logistic_beta",logits).put("median",arr(median)).put("classes",new JSONArray().put(classes[0]).put(classes[1]).put(classes[2]));
            digest=RidgeReturnModel.sha(payload.toString());artifact=new JSONObject().put("payload",payload).put("sha256",digest);
        }
        Fit(ModelAdapter.Scope scope,JSONObject envelope)throws JSONException{
            this.scope=scope;JSONObject p=ModelArtifactCodec.checked(envelope,VERSION,scope,MIN_TRAIN,MAX_TRAIN);
            double center=ModelArtifactCodec.number(p,"y_center"),scale=ModelArtifactCodec.number(p,"y_scale");
            base=new Scale(ModelArtifactCodec.vector(p,"mean",3),ModelArtifactCodec.vector(p,"std",3),center,scale);
            vol=new Scale(ModelArtifactCodec.vector(p,"vol_mean",4),ModelArtifactCodec.vector(p,"vol_std",4),center,scale);
            JSONArray models=p.getJSONArray("models");if(models.length()!=4)throw new IllegalArgumentException("Model family shape");
            for(int i=0;i<4;i++){JSONObject m=models.getJSONObject(i);if(!NAMES[i].equals(m.getString("id")))throw new IllegalArgumentException("Model identity");
                JSONArray b=m.getJSONArray("beta");int count=i==2?3:1;if(b.length()!=count)throw new IllegalArgumentException("Coefficient shape");
                beta[i]=new double[count][];for(int j=0;j<count;j++)beta[i][j]=ModelArtifactCodec.vector(b.getJSONArray(j),i==3?5:4);
                residual[i]=ModelArtifactCodec.quantiles(m,"residual");
            }
            JSONArray l=p.getJSONArray("logistic_beta");if(l.length()!=3)throw new IllegalArgumentException("Logistic shape");direction=new double[3][];for(int i=0;i<3;i++)direction[i]=ModelArtifactCodec.vector(l.getJSONArray(i),4);
            median=ModelArtifactCodec.quantiles(p,"median");JSONArray counts=p.getJSONArray("classes");int n=0;if(counts.length()!=3)throw new IllegalArgumentException("Class shape");
            for(int i=0;i<3;i++){classes[i]=counts.getInt(i);if(classes[i]<0||classes[i]>MAX_TRAIN)throw new IllegalArgumentException("Class count");n+=classes[i];}
            if(n!=p.getInt("n"))throw new IllegalArgumentException("Class denominator");artifact=new JSONObject(envelope.toString());digest=artifact.getString("sha256");
        }
        public JSONObject serialize()throws JSONException{return new JSONObject(artifact.toString());}
        public String sha256(){return digest;}
        boolean accepts(X x){return scope.accepts(x.o)&&base.accepts(x)&&vol.accepts(x);}
        JSONObject explain(X x)throws JSONException{
            JSONArray all=new JSONArray();
            for(int i=0;i<4;i++){
                double[] z=(i==3?vol:base).z(x);JSONArray contributions=new JSONArray();
                for(int j=1;j<z.length;j++)contributions.put(base.yScale*beta[i][i==2?1:0][j]*z[j]);
                double intercept=base.yCenter+base.yScale*beta[i][i==2?1:0][0];
                all.put(new JSONObject().put("model",NAMES[i]).put("intercept_bps",intercept).put("median_residual_bps",i==2?0:base.yScale*residual[i][1]).put("contribution_bps",contributions));
            }
            return new JSONObject().put("fit_sha",digest).put("feature_values",arr(x.f)).put("return_contributions",all).put("direction_logits",arr(new double[]{dot(direction[0],base.z(x)),dot(direction[1],base.z(x)),dot(direction[2],base.z(x))})).put("interpretation","additive fitted contributions, not causality");
        }
        public double[][] predict(X x){if(!accepts(x))return null;double[][] out=new double[4][];for(int i=0;i<4;i++)out[i]=predict(i,x);return out;}
        double[] predict(int k,X x){
            Scale scale=k==3?vol:base;double[] z=scale.z(x),p=new double[3];
            for(int j=0;j<3;j++)p[j]=base.yCenter+base.yScale*(k==2?dot(beta[k][j],z):dot(beta[k][0],z)+residual[k][j]);
            // Crossed quantiles are refused, not silently sorted.
            for(double a:p)if(!ModelAdapter.bounded(a))return null;return p[0]<=p[1]&&p[1]<=p[2]?p:null;
        }
    }
    private static final ModelAdapter.Family<X,E,double[][],Fit> ADAPTER=ModelAdapter.family(VERSION,new String[]{"return_m1_bps","return_m3_bps","return_m5_bps","rms30_bps"},Fit::new,Fit::new);
    private static final class Loss{
        final ValidationStatistics stats=new ValidationStatistics();int n,issued,covered;double abs,sq,median,interval;double[] pin=new double[3];
        void add(long o,double y,double[] p,double b){
            stats.add(o,y,p[1]);n++;double e=p[1]-y;abs+=Math.abs(e);sq+=e*e;median+=Math.abs(y-b);if(y>=p[0]&&y<=p[2])covered++;
            interval+=p[2]-p[0]+10*Math.max(0,p[0]-y)+10*Math.max(0,y-p[2]);
            for(int i=0;i<3;i++){double r=y-p[i];pin[i]+=r>=0?Q[i]*r:(Q[i]-1)*r;}
        }
        Object avg(double x){return n==0?JSONObject.NULL:x/n;}
        JSONObject json(int scheduled)throws JSONException{return new JSONObject().put("evidence",stats.json(scheduled,issued,6)).put("mae",avg(abs)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n)).put("train_median_mae",avg(median)).put("coverage",avg(covered)).put("interval_score",avg(interval)).put("pinball",new JSONArray().put(avg(pin[0])).put(avg(pin[1])).put(avg(pin[2])));}
    }
    public static JSONObject protocol(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Regression family requires lookback >=31");
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",d.market).put("horizon",d.horizon).put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo)
            .put("features","M1/M3/M5 log returns, add 30-return RMS only in volatility ablation").put("label","log close return bps; direction DOWN/NEUTRAL/UP at +/-1 bp")
            .put("lambda",LAMBDA).put("iterations",ITER).put("learning_rate_cap",LR).put("min_train",MIN_TRAIN).put("max_train",MAX_TRAIN).put("max_outer",MAX_OUTER).put("ood_z",OOD)
            .put("models",new JSONArray(Arrays.asList(NAMES))).put("direction_model","regularized 3-class softmax, uncalibrated").put("selection","fixed 6-hour folds, matured train only, no tuning, common inputs, no TEST")
            .put("acceptance","diagnostic only; fixed iteration budget not a convergence certificate; no promotion");
    }
    public static JSONObject evaluate(ResearchDataset d,String hash)throws JSONException{
        JSONObject protocol=protocol(d,hash);TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_OUTER*step-1)/(MAX_OUTER*step));
        List<E> pool=new ArrayList<>();for(long o=d.start+(step-d.start%step)%step;o<d.validationEnd;o+=step){cancel();ResearchDataset.Partition p=d.partition(o);if(p!=ResearchDataset.Partition.TRAIN&&p!=ResearchDataset.Partition.VALIDATION)continue;X x=input(d,rows,o);ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);if(x!=null&&eligible(y,d.frozen)){double a=log(y.bar.c,x.anchor);if(ModelAdapter.bounded(a))pool.add(new E(x,y.available,a));}}
        Loss[] loss={new Loss(),new Loss(),new Loss(),new Loss(),new Loss(),new Loss()};
        int scheduled=0,issued=0,dirN=0,dirCorrect=0,majorityCorrect=0;int[][] confusion=new int[3][3],majorityMatrix=new int[3][3];
        JSONArray folds=new JSONArray(),slots=new JSONArray();long last=0;Fit fit=null;
        for(long o=d.trainEnd+(stride-d.trainEnd%stride)%stride;o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            long cutoff=Math.max(d.trainEnd,o/(360*MIN)*(360*MIN));if(cutoff!=last){
                last=cutoff;fit=null;List<E> train=new ArrayList<>();for(E e:pool)if(e.x.o+(d.horizon+(long)d.embargo)*MIN<=cutoff&&e.available<=cutoff)train.add(e);
                if(train.size()>MAX_TRAIN)train=new ArrayList<>(train.subList(train.size()-MAX_TRAIN,train.size()));
                if(train.size()>=MIN_TRAIN)fit=ModelAdapter.verifiedFit(ADAPTER,ModelAdapter.Scope.dataset(d,hash,cutoff,null),train);
                folds.put(fit==null?new JSONObject().put("cutoff",cutoff).put("n",train.size()).put("state","INSUFFICIENT_TRAIN"):fit.artifact);
            }
            JSONObject s=new JSONObject().put("origin",o);X x=input(d,rows,o);
            if(x==null){slots.put(s.put("state","INPUT_UNAVAILABLE"));continue;}if(fit==null){slots.put(s.put("state","INSUFFICIENT_TRAIN"));continue;}
            if(!fit.accepts(x)){slots.put(s.put("state","OOD"));continue;}
            double[][] candidate=fit.predict(x);double[][] p={new double[3],fit.median,candidate[0],candidate[1],candidate[2],candidate[3]};
            boolean all=true;for(double[] a:p)if(a==null)all=false;if(!all){slots.put(s.put("state","NONFINITE_OR_CROSSED_QUANTILES"));continue;}
            issued++;for(Loss l:loss)l.issued++;
            int cls=argmax(softmax(fit.direction,fit.base.z(x))),majority=argmax(new double[]{fit.classes[0],fit.classes[1],fit.classes[2]});
            JSONArray predictions=new JSONArray();for(double[] a:p)predictions.put(arr(a));
            s.put("fit_sha",fit.digest).put("explanation",fit.explain(x)).put("anchor",x.anchor).put("predictions",predictions).put("direction_class",cls).put("majority_class",majority);
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);if(!eligible(y,d.frozen)){slots.put(s.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,x.anchor);if(!ModelAdapter.bounded(actual)){slots.put(s.put("state","TARGET_NUMERIC_RANGE"));continue;}
            for(int i=0;i<p.length;i++)loss[i].add(o,actual,p[i],fit.median[1]);
            int target=ValidationStatistics.direction(actual);dirN++;if(cls==target)dirCorrect++;if(majority==target)majorityCorrect++;confusion[target][cls]++;majorityMatrix[target][majority]++;
            slots.put(s.put("state","SCORED").put("actual",actual).put("target_available",y.available));
        }
        JSONObject metrics=new JSONObject();String[] names={"persistence","train-median",NAMES[0],NAMES[1],NAMES[2],NAMES[3]};for(int i=0;i<names.length;i++)metrics.put(names[i],loss[i].json(scheduled));
        JSONArray cm=new JSONArray(),bm=new JSONArray();for(int i=0;i<3;i++){JSONArray a=new JSONArray(),b=new JSONArray();for(int j=0;j<3;j++){a.put(confusion[i][j]);b.put(majorityMatrix[i][j]);}cm.put(a);bm.put(b);}
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("issued",issued).put("folds",folds).put("slots",slots).put("metrics",metrics)
            .put("volatility_incremental_skill",loss[2].abs>0?1-loss[5].abs/loss[2].abs:JSONObject.NULL)
            .put("direction",new JSONObject().put("n",dirN).put("correct",dirCorrect).put("majority_correct",majorityCorrect).put("confusion",cm).put("majority_confusion",bm).put("probabilities","NOT_CALIBRATED; not reported"))
            .put("limits","All models evaluated on common issued rows; crossed quantiles cause common abstention. Fixed optimizer budget, no convergence certificate or independent skill. Volatility feature ablation only; no volatility target model. No TEST, no promotion.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L07.4 / L07.6 · Регрессии и вклад волатильности\nОкон ").append(out.getInt("scheduled")).append(" · выдано ").append(out.getInt("issued"));
        JSONObject metrics=out.getJSONObject("metrics");for(String name:new String[]{"persistence","train-median",NAMES[0],NAMES[1],NAMES[2],NAMES[3]}){
            JSONObject m=metrics.getJSONObject(name);s.append("\n").append(name).append(" · MAE ").append(m.get("mae")).append(" · n=").append(m.getJSONObject("evidence").getInt("scored"));
        }s.append("\nIncremental volatility skill: ").append(out.get("volatility_incremental_skill"));JSONObject d=out.getJSONObject("direction");return s.append("\nLogistic direction: ").append(d.getInt("correct")).append("/").append(d.getInt("n")).append(" · majority ").append(d.getInt("majority_correct")).append("\n\n").append(out.getString("limits")).toString();
    }
}
