package com.enaclee.enaverse.core;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Fixed lambda=0.1, three causal return features; no optimization on evaluation data.
 * Ridge on training-only standardized features. Residual quantiles are uncalibrated. */
public final class RidgeReturnModel implements ModelAdapter {
    public static final String ID="ridge-return-v1",SCHEMA="ridge-artifact-v1";
    public static final double LAMBDA=.1,OOD_Z=8,MIN_SCALE=1;
    private static final String[] FEATURES={"return_m1_bps","return_m3_bps","return_m5_bps"};
    public String id(){return ID;}
    public String[] requiredFeatures(){return FEATURES.clone();}
    public int[] supportedHorizons(){return new int[]{1,2,3,4,5};}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Ridge interrupted");}
    static String sha(String value){
        try{
            byte[] d=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:d)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
        }catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static String trainingHash(List<Example> train){
        // Bounded binary identity of actual ordered features, labels and availability.
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(bytes);d.writeUTF(ID);d.writeInt(train.size());
            for(Example e:train){Snapshot s=e.snapshot;d.writeUTF(s.market);d.writeLong(s.origin);d.writeLong(s.decision);d.writeInt(s.horizon);d.writeLong(e.available);for(int i=0;i<3;i++)d.writeDouble(s.feature(i));d.writeDouble(e.label);}d.flush();
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());StringBuilder out=new StringBuilder();for(byte b:hash)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
        }catch(IOException|GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static double quantile(double[] a,double q){double i=q*(a.length-1);int l=(int)i;return a[l]+(a[Math.min(l+1,a.length-1)]-a[l])*(i-l);}
    private static double dot(double[] a,double[] b){double s=0;for(int i=0;i<3;i++)s+=a[i]*b[i];return s;}
    private static double[] solve(double[][] a,double[] b){
        // Positive definite matrix X'X/n+lambda I. Deterministic Cholesky, no external ML dependency.
        double[][] l=new double[3][3];
        for(int i=0;i<3;i++)for(int j=0;j<=i;j++){double v=a[i][j];for(int k=0;k<j;k++)v-=l[i][k]*l[j][k];if(i==j){if(!(v>0)||!Double.isFinite(v))throw new IllegalArgumentException("Singular ridge fit");l[i][j]=Math.sqrt(v);}else l[i][j]=v/l[j][j];}
        double[] y=new double[3],x=new double[3];
        for(int i=0;i<3;i++){double v=b[i];for(int j=0;j<i;j++)v-=l[i][j]*y[j];y[i]=v/l[i][i];}
        for(int i=2;i>=0;i--){double v=y[i];for(int j=i+1;j<3;j++)v-=l[j][i]*x[j];x[i]=v/l[i][i];}return x;
    }
    public Artifact fit(String market,String datasetSha,int horizon,long cutoff,int embargo,List<Example> train)throws JSONException{
        if(train==null||train.size()<MIN_TRAIN||train.size()>MAX_TRAIN||cutoff<=0||cutoff%Market.MIN!=0||embargo<horizon||embargo>120)throw new IllegalArgumentException("Invalid training bounds");
        int n=train.size();long last=0;double[] mean=new double[3],scale=new double[3];double yMean=0;
        for(Example e:train){cancel();Snapshot s=e.snapshot;
            if(!market.equals(s.market)||s.horizon!=horizon||s.origin<=last||s.decision>cutoff||e.available>cutoff||s.origin+(horizon+(long)embargo)*Market.MIN>cutoff)throw new IllegalArgumentException("Future, overlapping, unordered or incompatible fit example");
            last=s.origin;yMean+=e.label/n;for(int i=0;i<3;i++)mean[i]+=s.feature(i)/n;
        }
        for(Example e:train)for(int i=0;i<3;i++){double d=e.snapshot.feature(i)-mean[i];scale[i]+=d*d/n;}
        for(int i=0;i<3;i++)scale[i]=Math.max(MIN_SCALE,Math.sqrt(scale[i]));
        double[][] a=new double[3][3];double[] b=new double[3];
        for(Example e:train){double[] z=normalized(e.snapshot,mean,scale);for(int i=0;i<3;i++){b[i]+=z[i]*(e.label-yMean)/n;for(int j=0;j<3;j++)a[i][j]+=z[i]*z[j]/n;}}
        for(int i=0;i<3;i++)a[i][i]+=LAMBDA;
        double[] beta=solve(a,b),res=new double[n],labels=new double[n];
        for(int i=0;i<n;i++){Example e=train.get(i);labels[i]=e.label;res[i]=e.label-yMean-dot(beta,normalized(e.snapshot,mean,scale));}
        Arrays.sort(res);Arrays.sort(labels);
        return new Fitted(market,datasetSha,trainingHash(train),horizon,cutoff,embargo,n,mean,scale,beta,yMean,new double[]{quantile(res,.1),quantile(res,.5),quantile(res,.9)},new double[]{quantile(labels,.1),quantile(labels,.5),quantile(labels,.9)});
    }
    private static double[] normalized(Snapshot s,double[] mean,double[] scale){double[] z=new double[3];for(int i=0;i<3;i++)z[i]=(s.feature(i)-mean[i])/scale[i];return z;}
    private static JSONArray arr(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double v:a)j.put(v);return j;}
    private static double[] vector(JSONObject p,String key)throws JSONException{
        JSONArray a=p.getJSONArray(key);if(a.length()!=3)throw new IllegalArgumentException("Vector length: "+key);double[] x=new double[3];for(int i=0;i<3;i++)x[i]=a.getDouble(i);return x;
    }
    private static boolean hash(String s){return s!=null&&s.matches("[0-9a-f]{64}");}
    private static void bounded(double[] a){for(double x:a)if(!ModelAdapter.bounded(x))throw new IllegalArgumentException("Nonfinite/range artifact");}
    public static final class Fitted implements Artifact {
        public final String market,datasetSha,trainingSha;public final int horizon,embargo,n;public final long cutoff;
        private final double[] mean,scale,beta,residual,baseline;private final double intercept;private final String digest;
        private Fitted(String market,String ds,String training,int h,long cutoff,int embargo,int n,double[] mean,double[] scale,double[] beta,double intercept,double[] residual,double[] baseline)throws JSONException{
            if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||!hash(ds)||!hash(training)||h<1||h>5||cutoff<=0||cutoff%Market.MIN!=0||embargo<h||embargo>120||n<MIN_TRAIN||n>MAX_TRAIN||!ModelAdapter.bounded(intercept))throw new IllegalArgumentException("Invalid ridge artifact metadata");
            for(double[] a:new double[][]{mean,scale,beta,residual,baseline}){if(a.length!=3)throw new IllegalArgumentException("Artifact shape");bounded(a);}
            for(double x:scale)if(x<MIN_SCALE)throw new IllegalArgumentException("Invalid training scale");
            for(double[] q:new double[][]{residual,baseline})if(q[0]>q[1]||q[1]>q[2])throw new IllegalArgumentException("Invalid quantile order");
            this.market=market;datasetSha=ds;trainingSha=training;horizon=h;this.cutoff=cutoff;this.embargo=embargo;this.n=n;this.mean=mean.clone();this.scale=scale.clone();this.beta=beta.clone();this.intercept=intercept;this.residual=residual.clone();this.baseline=baseline.clone();digest=sha(payload().toString());
        }
        private JSONObject payload()throws JSONException{return new JSONObject().put("schema",SCHEMA).put("model",ID).put("features",new JSONArray(Arrays.asList(FEATURES))).put("market",market).put("dataset_sha",datasetSha).put("training_sha",trainingSha).put("horizon",horizon).put("cutoff",cutoff).put("embargo",embargo).put("n",n).put("lambda",LAMBDA).put("ood_z",OOD_Z).put("mean",arr(mean)).put("scale",arr(scale)).put("beta",arr(beta)).put("intercept",intercept).put("residual",arr(residual)).put("baseline",arr(baseline));}
        public JSONObject serialize()throws JSONException{return new JSONObject().put("payload",payload()).put("sha256",digest);}
        public String sha256(){return digest;}
        public Prediction predict(Snapshot s){
            if(s==null||!market.equals(s.market)||horizon!=s.horizon||s.origin<cutoff)return Prediction.abstain("INCOMPATIBLE_SNAPSHOT");
            double[] z=normalized(s,mean,scale);for(double x:z)if(Math.abs(x)>OOD_Z)return Prediction.abstain("OOD");
            double mid=intercept+dot(beta,z);return Prediction.issued(mid+residual[0],mid+residual[1],mid+residual[2]);
        }
        /** Exact contribution to raw median in log-bps, not causal attribution. */
        public JSONObject explanation(Snapshot s)throws JSONException{
            Prediction prediction=predict(s);if(!prediction.issued())throw new IllegalArgumentException("No issued prediction");
            double[] z=normalized(s,mean,scale);JSONArray features=new JSONArray();
            for(int i=0;i<3;i++)features.put(new JSONObject().put("id",FEATURES[i]).put("value_bps",s.feature(i)).put("train_mean",mean[i]).put("train_scale",scale[i]).put("z",z[i]).put("coefficient",beta[i]).put("contribution_bps",beta[i]*z[i]));
            return new JSONObject().put("model",ID).put("artifact_sha",digest).put("training_sha",trainingSha).put("market",market).put("origin",s.origin).put("decision",s.decision).put("horizon",horizon)
                .put("features",features).put("intercept_bps",intercept).put("median_residual_bps",residual[1]).put("raw_median_bps",prediction.median)
                .put("interpretation","additive fitted-model contribution, not causal market explanation");
        }
        public Prediction baseline(){return Prediction.issued(baseline[0],baseline[1],baseline[2]);}
    }
    public Artifact restore(JSONObject envelope)throws JSONException{
        JSONObject p=envelope.getJSONObject("payload");String hash=envelope.getString("sha256");
        if(envelope.length()!=2||!SCHEMA.equals(p.getString("schema"))||!ID.equals(p.getString("model"))||!hash(hash)||!sha(p.toString()).equals(hash))throw new IllegalArgumentException("Artifact checksum/version");
        Fitted f=new Fitted(p.getString("market"),p.getString("dataset_sha"),p.getString("training_sha"),p.getInt("horizon"),p.getLong("cutoff"),p.getInt("embargo"),p.getInt("n"),vector(p,"mean"),vector(p,"scale"),vector(p,"beta"),p.getDouble("intercept"),vector(p,"residual"),vector(p,"baseline"));
        if(!f.payload().toString().equals(p.toString())||!f.sha256().equals(hash))throw new IllegalArgumentException("Noncanonical artifact");
        return f;
    }
}
