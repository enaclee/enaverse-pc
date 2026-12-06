package com.enaclee.enaverse.data;
import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
/** Latest session diagnostic, not market history. Explicitly marked incomplete on startup. */
public final class MarketQualityFile {
    public static final String DIR="quality-sessions";public static final int CAP=16;
    private MarketQualityFile(){}
    public static File path(Context c){return new File(c.getFilesDir(),"market-quality-last.json");}
    public static void write(Context c,JSONObject report)throws IOException{
        byte[] bytes=report.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>1024*1024)throw new IOException("Quality report limit");
        atomic(path(c),bytes);
        JSONObject audit=report.optJSONObject("autoscalp_audit");String session=audit==null?"":audit.optString("session");
        if(session.matches("[a-f0-9-]{36}")){
            File dir=new File(c.getFilesDir(),DIR);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Quality history directory");
            atomic(new File(dir,"session-"+session+".json"),bytes);
            File[] files=dir.listFiles(f->f.isFile()&&f.getName().matches("session-[a-f0-9-]{36}[.]json"));if(files==null)throw new IOException("Quality history listing");
            java.util.Arrays.sort(files,java.util.Comparator.comparingLong(File::lastModified).thenComparing(File::getName));if(files.length>CAP){File oldest=files[0];if(!oldest.getName().equals("session-"+session+".json")&&!LongTermEvidence.preserve(c,"quality",oldest))throw new IOException("Quality cold storage");}
        }
    }
    private static void atomic(File path,byte[] bytes)throws IOException{
        AtomicFile file=new AtomicFile(path);FileOutputStream out=null;
        try{out=file.startWrite();out.write(bytes);file.finishWrite(out);}
        catch(IOException|RuntimeException e){if(out!=null)file.failWrite(out);throw e;}
    }
}
