package com.enaclee.enaverse.data;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.WalkForward;
import com.enaclee.enaverse.core.ModelLibraryStudy;
import com.enaclee.enaverse.core.RegimeForecastStudy;
import com.enaclee.enaverse.core.RegressionFamilyStudy;
import com.enaclee.enaverse.core.FlowAblationStudy;
import com.enaclee.enaverse.core.FlowResearch;
import com.enaclee.enaverse.core.VolatilityRangeStudy;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.*;
/** Persist a predeclared protocol before executing; result is immutable, readback checked.
 * Interrupted runs remain explicit pending manifests. No silent overwrite. */
public final class WalkForwardArchive {
    private WalkForwardArchive(){}
    private static final long LIMIT=8L*1024*1024,TOTAL=64L*1024*1024;
    private static String sha(byte[] b)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(b));}
    private static byte[] read(File f)throws IOException{
        if(!f.isFile()||f.length()>LIMIT)throw new IOException("Report size");
        try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>LIMIT)throw new IOException("Report size");out.write(b,0,n);}return out.toByteArray();}
    }
    private static void save(File dir,File dest,byte[] data)throws Exception{
        if(data.length>LIMIT)throw new IOException("Report quota");
        if(dest.exists()){if(!java.util.Arrays.equals(read(dest),data))throw new IOException("Immutable report mismatch");return;}
        long total=0;File[] list=dir.listFiles();if(list==null||list.length>=128)throw new IOException("Report quota");for(File f:list)total+=f.length();
        if(total+data.length>TOTAL||dir.getUsableSpace()<128L*1024*1024+data.length)throw new IOException("Report storage quota");
        File tmp=File.createTempFile("walk-",".pending",dir);
        try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(data);out.getFD().sync();}if(!java.util.Arrays.equals(data,read(tmp))||!tmp.renameTo(dest))throw new IOException("Report commit failed");}finally{if(tmp.exists())tmp.delete();}
    }
    public static synchronized String run(File dir,DatasetArchive.Verified v)throws Exception{return runInternal(dir,v,0);}
    public static synchronized String runModels(File dir,DatasetArchive.Verified v)throws Exception{return runInternal(dir,v,1);}
    public static synchronized String runForecastV2(File dir,DatasetArchive.Verified v)throws Exception{return runInternal(dir,v,2);}
    public static synchronized String runRegressions(File dir,DatasetArchive.Verified v)throws Exception{return runInternal(dir,v,3);}
    public static synchronized String runVolatilityRange(File dir,DatasetArchive.Verified v)throws Exception{return runInternal(dir,v,4);}
    public static synchronized String runFlow(File dir,DatasetArchive.Verified v,java.util.List<FlowResearch.Observation> rows)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Report directory");
        JSONArray evidence=FlowAblationStudy.evidence(v.dataset,rows);JSONObject p=FlowAblationStudy.protocol(v.dataset,v.sha256,evidence).put("build",BuildConfig.SOURCE_SHA);
        byte[] manifest=p.toString().getBytes(StandardCharsets.UTF_8);String id=sha(manifest);
        File registered=new File(dir,id+".protocol"),result=new File(dir,id+".result");save(dir,registered,manifest);
        if(result.exists()){
            JSONObject envelope=new JSONObject(new String(read(result),StandardCharsets.UTF_8));String payload=envelope.getString("payload");
            if(!sha(payload.getBytes(StandardCharsets.UTF_8)).equals(envelope.getString("sha256"))||!id.equals(envelope.getString("protocol_sha")))throw new IOException("Report damaged");
            return FlowAblationStudy.report(new JSONObject(payload))+"\nОтчёт: "+result.getName()+"\nПовторно не рассчитывался.";
        }
        long began=System.nanoTime();JSONObject output=FlowAblationStudy.evaluate(v.dataset,v.sha256,evidence);String payload=output.toString();
        JSONObject envelope=new JSONObject().put("protocol_sha",id).put("payload",payload).put("sha256",sha(payload.getBytes(StandardCharsets.UTF_8)));
        save(dir,result,envelope.toString().getBytes(StandardCharsets.UTF_8));
        return FlowAblationStudy.report(output)+"\nОтчёт: "+result.getName()+"\nВремя расчёта: "+(System.nanoTime()-began)/1000000+" мс (вне хеша).";
    }
    private static String runInternal(File dir,DatasetArchive.Verified v,int mode)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Report directory");
        JSONObject p=(mode==4?VolatilityRangeStudy.protocol(v.dataset,v.sha256):mode==3?RegressionFamilyStudy.protocol(v.dataset,v.sha256):mode==2?RegimeForecastStudy.protocol(v.dataset,v.sha256):mode==1?ModelLibraryStudy.protocol(v.dataset,v.sha256):WalkForward.protocol(v.dataset,v.sha256)).put("build",BuildConfig.SOURCE_SHA);
        byte[] manifest=p.toString().getBytes(StandardCharsets.UTF_8);String id=sha(manifest);
        File registered=new File(dir,id+".protocol"),result=new File(dir,id+".result");
        save(dir,registered,manifest);
        if(result.exists()){
            JSONObject envelope=new JSONObject(new String(read(result),StandardCharsets.UTF_8));String payload=envelope.getString("payload");
            if(!sha(payload.getBytes(StandardCharsets.UTF_8)).equals(envelope.getString("sha256"))||!id.equals(envelope.getString("protocol_sha")))throw new IOException("Report damaged");
            return report(new JSONObject(payload),mode)+"\nОтчёт: "+result.getName()+"\nПовторно не рассчитывался.";
        }
        long began=System.nanoTime();JSONObject output=mode==4?VolatilityRangeStudy.evaluate(v.dataset,v.sha256):mode==3?RegressionFamilyStudy.evaluate(v.dataset,v.sha256):mode==2?RegimeForecastStudy.evaluate(v.dataset,v.sha256):mode==1?ModelLibraryStudy.evaluate(v.dataset,v.sha256):WalkForward.evaluate(v.dataset,v.sha256);String payload=output.toString();
        JSONObject envelope=new JSONObject().put("protocol_sha",id).put("payload",payload).put("sha256",sha(payload.getBytes(StandardCharsets.UTF_8)));
        save(dir,result,envelope.toString().getBytes(StandardCharsets.UTF_8));
        return report(output,mode)+"\nОтчёт: "+result.getName()+"\nВремя расчёта на этом устройстве: "+(System.nanoTime()-began)/1000000+" мс (вне хеша).";
    }
    private static String report(JSONObject output,int mode)throws JSONException{return mode==4?VolatilityRangeStudy.report(output):mode==3?RegressionFamilyStudy.report(output):mode==2?RegimeForecastStudy.report(output):mode==1?ModelLibraryStudy.report(output):WalkForward.report(output);}
}
