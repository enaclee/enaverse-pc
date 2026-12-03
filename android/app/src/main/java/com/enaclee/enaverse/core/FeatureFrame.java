package com.enaclee.enaverse.core;
import java.io.*;
import java.security.*;
import java.util.*;
import org.json.*;
/** Versioned immutable evidence, never a model prediction. Null-valued unavailable features stay absent numerically. */
public final class FeatureFrame {
    public static final String VERSION="feature-v1";
    public enum Role { DESCRIPTIVE, CANDIDATE }
    public enum Quality { AVAILABLE, PARTIAL, MISSING, STALE, INVALID, UNSUPPORTED }
    public static final class Value {
        public final String id,unit,formula,source,window;
        public final Role role;public final Quality quality;
        public final double number;public final int n,minN;public final long eventAt,availableAt;
        Value(String id,String unit,String formula,String source,String window,Role role,Quality q,double x,int n,int min,long event,long available,long decision){
            if(id==null||!id.matches("[a-z0-9_.]+")||unit.isEmpty()||formula.isEmpty()||source.isEmpty()||window.isEmpty()||n<0||min<1||event<0||available<0)throw new IllegalArgumentException("Invalid feature metadata");
            this.id=id;this.unit=unit;this.formula=formula;this.source=source;this.window=window;this.role=role;this.n=n;minN=min;eventAt=event;availableAt=available;
            if(q==Quality.AVAILABLE||q==Quality.PARTIAL){
                if(!Double.isFinite(x)||available<=0||available>decision||event>decision||n<min)q=Quality.INVALID;
            }
            quality=q;number=q==Quality.AVAILABLE||q==Quality.PARTIAL?x:Double.NaN;
        }
    }
    public static final class Builder{
        private final String market,scope,input;private final long decision;
        private final TreeMap<String,Value> values=new TreeMap<>();
        private final TreeMap<String,String> sourceHashes=new TreeMap<>();
        public void sourceHash(String id,String hash){
            if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}")||hash==null||!hash.matches("[0-9a-f]{64}")||sourceHashes.size()>=32&&!sourceHashes.containsKey(id))throw new IllegalArgumentException("Invalid feature source hash");
            String old=sourceHashes.putIfAbsent(id,hash);if(old!=null&&!old.equals(hash))throw new IllegalArgumentException("Mixed source revisions");
        }
        public Builder(String market,String scope,long decision,String input){
            if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||decision<=0||scope.isEmpty()||input==null)throw new IllegalArgumentException("Invalid feature frame");
            this.market=market;this.scope=scope;this.decision=decision;this.input=input;
        }
        public void add(String id,String unit,String formula,String source,String window,Role role,Quality q,double x,int n,int min,long event,long available){
            if(values.size()>=256||values.containsKey(id))throw new IllegalArgumentException("Duplicate or excess feature");
            values.put(id,new Value(id,unit,formula,source,window,role,q,x,n,min,event,available,decision));
        }
        public void copy(FeatureFrame other){
            if(other.decision!=decision||!market.equals(other.market))throw new IllegalArgumentException("Mixed feature snapshot");
            for(Map.Entry<String,String> e:other.sourceHashes.entrySet())sourceHash(e.getKey(),e.getValue());
            for(Value v:other.values.values())add(v.id,v.unit,v.formula,v.source,v.window,v.role,v.quality,v.number,v.n,v.minN,v.eventAt,v.availableAt);
        }
        public FeatureFrame finish(){return new FeatureFrame(market,scope,decision,input,values,sourceHashes);}
    }
    public final String market,scope,inputSha256,sha256;public final long decision,computedAt;
    private final Map<String,Value> values;
    public final Map<String,String> sourceHashes;
    private FeatureFrame(String m,String s,long t,String input,Map<String,Value> v,Map<String,String> sources){
        market=m;scope=s;decision=t;inputSha256=input;values=Collections.unmodifiableMap(new TreeMap<>(v));sourceHashes=Collections.unmodifiableMap(new TreeMap<>(sources));sha256=hash();
        computedAt=System.currentTimeMillis();
    }
    public Map<String,Value> values(){return values;}
    public Value get(String id){return values.get(id);}
    private String hash(){
        try{
            MessageDigest h=MessageDigest.getInstance("SHA-256");
            try(DataOutputStream d=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int n){}},h))){
                d.writeUTF(VERSION);d.writeUTF(market);d.writeUTF(scope);d.writeLong(decision);d.writeUTF(inputSha256);d.writeInt(sourceHashes.size());for(Map.Entry<String,String> e:sourceHashes.entrySet()){d.writeUTF(e.getKey());d.writeUTF(e.getValue());}d.writeInt(values.size());
                for(Value v:values.values()){d.writeUTF(v.id);d.writeUTF(v.unit);d.writeUTF(v.formula);d.writeUTF(v.source);d.writeUTF(v.window);d.writeUTF(v.role.name());d.writeUTF(v.quality.name());d.writeDouble(v.number);d.writeInt(v.n);d.writeInt(v.minN);d.writeLong(v.eventAt);d.writeLong(v.availableAt);}
            }
            StringBuilder s=new StringBuilder();for(byte b:h.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
        }catch(IOException|GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    public JSONObject json()throws JSONException{
        JSONArray a=new JSONArray();for(Value v:values.values())a.put(new JSONObject().put("id",v.id).put("value",Double.isFinite(v.number)?v.number:JSONObject.NULL).put("unit",v.unit).put("formula",v.formula).put("source",v.source).put("window",v.window).put("role",v.role.name()).put("quality",v.quality.name()).put("n",v.n).put("min_n",v.minN).put("event_at_ms",v.eventAt>0?v.eventAt:JSONObject.NULL).put("available_at_ms",v.availableAt>0?v.availableAt:JSONObject.NULL));
        JSONObject sources=new JSONObject();for(Map.Entry<String,String> e:sourceHashes.entrySet())sources.put(e.getKey(),e.getValue());
        return new JSONObject().put("version",VERSION).put("market",market).put("scope",scope).put("decision_ms",decision).put("computed_at_ms",computedAt).put("source_m1_hashes",sources).put("input_sha256",inputSha256).put("feature_sha256",sha256).put("features",a).put("limitations","Research/descriptive only; no validated model inputs. Availability is source observation or local snapshot, not inferred exchange latency. computed_at_ms is actual local calculation completion, excluded from deterministic hash. Historical calculation now is not proof of original publication.");
    }
    public String report(){
        StringBuilder s=new StringBuilder(market).append(" · ").append(scope).append(" · ").append(VERSION).append("\nГраница входов UTC: ").append(java.time.Instant.ofEpochMilli(decision)).append("\nРасчёт завершён UTC: ").append(java.time.Instant.ofEpochMilli(computedAt)).append("\nИсходных M1-отпечатков: ").append(sourceHashes.size());
        for(Value v:values.values()){s.append("\n\n").append(v.id).append(": ").append(Double.isFinite(v.number)?String.format(Locale.ROOT,"%.7g",v.number):"—").append(" ").append(v.unit).append(" · ").append(v.quality).append(" · ").append(v.role).append("\n").append(v.formula).append(" · ").append(v.window).append(" · n=").append(v.n).append("/").append(v.minN).append("\n").append(v.source);if(v.availableAt>0)s.append(" · available UTC ").append(java.time.Instant.ofEpochMilli(v.availableAt));}
        return s.append("\n\nSHA-256: ").append(sha256).append("\nНе подтверждённая прогнозная сила.").toString();
    }
}
