package com.enaclee.enaverse.core;
import org.json.*;
/** Shared typed artifact scope/hash/finite-value validation. Local integrity, not external authenticity. */
final class ModelArtifactCodec{
    private ModelArtifactCodec(){}
    static JSONObject payload(String version,ModelAdapter.Scope s,int n,String training)throws JSONException{
        return new JSONObject().put("version",version).put("dataset_sha",s.datasetSha).put("market",s.market).put("horizon",s.horizon).put("cutoff",s.cutoff)
            .put("embargo",s.embargo).put("delay_ms",s.delay).put("n",n).put("source_sha",s.sourceSha==null?JSONObject.NULL:s.sourceSha).put("training_sha",training);
    }
    static JSONObject seal(JSONObject p)throws JSONException{return new JSONObject().put("payload",p).put("sha256",RidgeReturnModel.sha(p.toString()));}
    static JSONObject checked(JSONObject a,String version,ModelAdapter.Scope s,int min,int max)throws JSONException{
        JSONObject p=a.getJSONObject("payload");String hash=a.getString("sha256");
        if(a.length()!=2||!hash.matches("[0-9a-f]{64}")||!RidgeReturnModel.sha(p.toString()).equals(hash)||!version.equals(p.getString("version"))||!s.datasetSha.equals(p.getString("dataset_sha"))||!s.market.equals(p.getString("market"))||s.horizon!=p.getInt("horizon")||s.cutoff!=p.getLong("cutoff")||s.embargo!=p.getInt("embargo")||s.delay!=p.getInt("delay_ms")||p.getInt("n")<min||p.getInt("n")>max||!p.getString("training_sha").matches("[0-9a-f]{64}")||!p.has("source_sha")||(s.sourceSha==null?!p.isNull("source_sha"):!s.sourceSha.equals(p.getString("source_sha"))))throw new IllegalArgumentException("Artifact scope/schema/checksum");
        return p;
    }
    static double number(JSONObject p,String key)throws JSONException{double x=p.getDouble(key);if(!ModelAdapter.bounded(x))throw new IllegalArgumentException("Invalid artifact number "+key);return x;}
    static double[] vector(JSONArray a,int n)throws JSONException{
        if(a.length()!=n)throw new IllegalArgumentException("Artifact vector shape");
        double[] x=new double[n];for(int i=0;i<n;i++){x[i]=a.getDouble(i);if(!ModelAdapter.bounded(x[i]))throw new IllegalArgumentException("Artifact vector range");}return x;
    }
    static double[] vector(JSONObject p,String k,int n)throws JSONException{return vector(p.getJSONArray(k),n);}
    static double[] quantiles(JSONObject p,String k)throws JSONException{double[] q=vector(p,k,3);if(q[0]>q[1]||q[1]>q[2])throw new IllegalArgumentException("Artifact quantile order");return q;}
    static void scales(double[] a,double min){for(double v:a)if(v<min)throw new IllegalArgumentException("Artifact scale");}
    static void order(long prior,long origin){if(origin<=prior)throw new IllegalArgumentException("Unordered training origins");}
}
