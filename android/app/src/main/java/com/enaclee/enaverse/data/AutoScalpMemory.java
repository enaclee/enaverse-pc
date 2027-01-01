package com.enaclee.enaverse.data;
import android.content.Context;
import android.util.Base64;
import com.enaclee.enaverse.core.AutoScalp;
import com.enaclee.enaverse.core.TargetQuotes;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
/** Per-market atomic, checksummed checkpoint. No pending forecast is restored. */
public final class AutoScalpMemory {
    // Keep earlier checkpoints available for evidence export. Never overwrite or train from them.
    public static final String LEGACY_DIR="autoscalp-memory",PREVIOUS_DIR="autoscalp-memory-v4",DIR="autoscalp-memory-v5";
    public static final int CAP=32,MAX_BYTES=512*1024;
    private AutoScalpMemory(){}
    private static File path(Context c,String market)throws IOException{
        if(!com.enaclee.enaverse.core.Market.validId(market))throw new IOException("Market identity");
        return new File(new File(c.getFilesDir(),DIR),market.replace(':','-')+".json");
    }
    private static String hash(byte[] a)throws IOException{
        try{byte[] h=MessageDigest.getInstance("SHA-256").digest(a);StringBuilder b=new StringBuilder();for(byte x:h)b.append(String.format(Locale.US,"%02x",x&255));return b.toString();}
        catch(NoSuchAlgorithmException e){throw new IOException(e);}
    }
    public static AutoScalp read(Context c,String market,long before)throws Exception{
        File f=path(c,market);if(!f.exists())return new AutoScalp();
        if(!f.isFile()||f.length()<=0||f.length()>MAX_BYTES)throw new IOException("Memory size");
        JSONObject j=new JSONObject(new String(Files.readAllBytes(f.toPath()),StandardCharsets.UTF_8));
        if(j.getInt("schema")!=1||!AutoScalp.VERSION.equals(j.optString("model"))||!AutoScalp.POLICY.equals(j.optString("policy"))||!TargetQuotes.POLICY.equals(j.optString("label_policy"))||!market.equals(j.getString("market")))throw new IOException("Memory identity");
        byte[] raw=Base64.decode(j.getString("payload"),Base64.NO_WRAP);
        if(raw.length>MAX_BYTES||!hash(raw).equals(j.getString("sha256")))throw new IOException("Memory integrity");
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw))){
            AutoScalp a=AutoScalp.readMemory(in,before);if(in.read()!=-1||a.restoredThrough()!=j.getLong("through"))throw new IOException("Memory trailing / clock");return a;
        }
    }
    public static void save(Context c,String market,AutoScalp model,long at)throws Exception{
        File f=path(c,market),dir=f.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Memory directory");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){model.writeMemory(out,at);}
        byte[] raw=bytes.toByteArray();byte[] json=new JSONObject().put("schema",1).put("model",AutoScalp.VERSION).put("policy",AutoScalp.POLICY).put("label_policy",TargetQuotes.POLICY).put("market",market).put("through",at).put("sha256",hash(raw)).put("payload",Base64.encodeToString(raw,Base64.NO_WRAP)).toString().getBytes(StandardCharsets.UTF_8);
        if(json.length>MAX_BYTES)throw new IOException("Memory size limit");
        File tmp=new File(dir,f.getName()+".pending");
        try{
            try(FileOutputStream out=new FileOutputStream(tmp)){out.write(json);out.getFD().sync();}
            Files.move(tmp.toPath(),f.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{if(tmp.exists())tmp.delete();}
        // Inactive and expired instruments retain checkpoints. RAM cache has its own policy.
    }
}
