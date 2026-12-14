package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.*;

/** Shared stopped-maintenance archive runner. Keep existing protocol/result wire formats.
 * Runtime measurements are separate from deterministic results. No promotion or live caller. */
public final class ResearchExperimentArchive{
    private ResearchExperimentArchive(){}
    public interface Evaluate{JSONObject run()throws Exception;}
    public interface Report{String render(JSONObject output)throws Exception;}
    private static String hash(byte[] b)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(b));}
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static byte[] read(File f,long limit)throws IOException{
        if(!f.isFile()||f.length()>limit)throw new IOException("Report size");
        try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>limit)throw new IOException("Report size");out.write(buf,0,n);}return out.toByteArray();}
    }
    private static void save(File dir,File dest,byte[] b,long limit,long total)throws Exception{
        if(b.length>limit)throw new IOException("Report quota");
        if(dest.exists()){if(!Arrays.equals(b,read(dest,limit)))throw new IOException("Immutable report mismatch");return;}
        File[] list=dir.listFiles();if(list==null||list.length>=128)throw new IOException("Archive file quota");
        long used=0;for(File f:list)used+=f.length();
        if(used+b.length>total||!DeviceBudget.hasSpace(dir,128L*1024*1024,b.length))throw new IOException("Archive storage quota");
        File tmp=File.createTempFile("experiment-",".pending",dir);
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);out.getFD().sync();}
            if(!Arrays.equals(b,read(tmp,limit))||!tmp.renameTo(dest))throw new IOException("Report commit failed");
        }finally{if(tmp.exists())tmp.delete();}
    }
    private static JSONObject verify(File f,String id,long limit)throws Exception{
        JSONObject envelope=new JSONObject(new String(read(f,limit),StandardCharsets.UTF_8));String payload=envelope.getString("payload");
        if(!id.equals(envelope.getString("protocol_sha"))||!hash(bytes(payload)).equals(envelope.getString("sha256")))throw new IOException("Report checksum");
        return envelope;
    }
    private static void bind(JSONObject result,JSONObject manifest,boolean required)throws Exception{
        if(!required)return;
        JSONObject expected=new JSONObject(manifest.toString());expected.remove("build");
        if(!expected.toString().equals(result.getJSONObject("protocol").toString()))throw new IOException("Result protocol mismatch");
        if(result.getInt("scheduled")!=result.getJSONArray("slots").length())throw new IOException("Result denominator mismatch");
    }
    private static long heap(){Runtime r=Runtime.getRuntime();return r.totalMemory()-r.freeMemory();}
    private static String cost(File f,String id,String resultHash)throws Exception{
        if(!f.exists())return "\nЗамер ресурсов отсутствует (старый или незавершённый отчёт).";
        try{
            JSONObject e=verify(f,id,65536),p=new JSONObject(e.getString("payload"));
            if(!"research-cost-v1".equals(p.getString("version"))||!resultHash.equals(p.getString("result_sha"))||p.getLong("elapsed_ms")<0||p.getLong("heap_before")<0||p.getLong("heap_after")<0)throw new IOException("Cost binding");
            return "\nВремя исследовательского расчёта: "+p.getLong("elapsed_ms")+" мс · heap до/после "+p.getLong("heap_before")/1048576+" / "+p.getLong("heap_after")/1048576+" МиБ. Не пиковая RAM/CPU/температура.";
        }catch(Exception e){return "\nЗамер ресурсов повреждён или недоступен: "+e.getClass().getSimpleName();}
    }
    public static synchronized String run(File dir,JSONObject manifest,boolean bindProtocol,long limit,long total,Evaluate evaluate,Report report)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Report directory");
        byte[] raw=bytes(manifest.toString());String id=hash(raw);
        File registered=new File(dir,id+".protocol"),result=new File(dir,id+".result"),costFile=new File(dir,id+".cost");
        save(dir,registered,raw,limit,total);
        if(result.exists()){
            JSONObject e=verify(result,id,limit),out=new JSONObject(e.getString("payload"));bind(out,manifest,bindProtocol);
            return report.render(out)+"\nОтчёт: "+result.getName()+"\nПовторно не рассчитывался."+cost(costFile,id,e.getString("sha256"));
        }
        // Time and heap samples are deliberately excluded from the deterministic result.
        long before=heap(),began=System.nanoTime();JSONObject output=evaluate.run();long elapsed=Math.max(0,(System.nanoTime()-began)/1000000),after=heap();
        bind(output,manifest,bindProtocol);String payload=output.toString(),resultHash=hash(bytes(payload));
        JSONObject envelope=new JSONObject().put("protocol_sha",id).put("payload",payload).put("sha256",resultHash);
        save(dir,result,bytes(envelope.toString()),limit,total);
        JSONObject verified=verify(result,id,limit);JSONObject checked=new JSONObject(verified.getString("payload"));bind(checked,manifest,bindProtocol);
        String measurement="";
        try{
            JSONObject p=new JSONObject().put("version","research-cost-v1").put("result_sha",resultHash).put("elapsed_ms",elapsed).put("heap_before",before).put("heap_after",after)
                .put("payload_bytes",bytes(payload).length).put("scope","whole research calculation; JVM heap samples only; no peak/RSS/thermal or per-candidate timing");
            String q=p.toString();JSONObject c=new JSONObject().put("protocol_sha",id).put("payload",q).put("sha256",hash(bytes(q)));
            save(dir,costFile,bytes(c.toString()),65536,total);measurement=cost(costFile,id,resultHash);
        }catch(Exception ex){measurement="\nРезультат сохранён; отдельный замер ресурсов не сохранён: "+ex.getClass().getSimpleName();}
        return report.render(checked)+"\nОтчёт: "+result.getName()+measurement;
    }
}
