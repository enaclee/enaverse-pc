package com.enaclee.enaverse.data;
import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
/** Latest session diagnostic, not market history. Explicitly marked incomplete on startup. */
public final class MarketQualityFile {
    private MarketQualityFile(){}
    public static File path(Context c){return new File(c.getFilesDir(),"market-quality-last.json");}
    public static void write(Context c,JSONObject report)throws IOException{
        byte[] bytes=report.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>1024*1024)throw new IOException("Quality report limit");
        AtomicFile file=new AtomicFile(path(c));FileOutputStream out=null;
        try{out=file.startWrite();out.write(bytes);file.finishWrite(out);}
        catch(IOException|RuntimeException e){if(out!=null)file.failWrite(out);throw e;}
    }
}
