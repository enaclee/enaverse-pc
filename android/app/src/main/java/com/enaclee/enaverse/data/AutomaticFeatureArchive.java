package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import android.content.Context;
import android.util.AtomicFile;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.FeatureFrame;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
/** Bounded, separate, descriptive rolling research evidence. No model promotion. */
public final class AutomaticFeatureArchive{
    private AutomaticFeatureArchive(){}
    public static final String DIR="live-features";
    public static final int CAP=72,MAX_BYTES=256*1024;
    public static void save(Context c,FeatureFrame frame)throws Exception{
        if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");
        File dir=new File(c.getFilesDir(),DIR);if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cannot create feature archive");
        if(!DeviceBudget.hasSpace(dir,256L*1024*1024,0))throw new IOException("Low free storage");
        byte[] data=frame.json().put("source_sha",BuildConfig.SOURCE_SHA).put("archive_scope","DESCRIPTIVE_NOT_PREDICTION").toString().getBytes(StandardCharsets.UTF_8);
        if(data.length>MAX_BYTES)throw new IOException("Feature record too large");
        String name="feature-"+frame.decision+"-"+frame.market.replace(':','-')+".json";
        File file=new File(dir,name);if(file.exists())throw new IOException("Feature observation already exists");
        AtomicFile atomic=new AtomicFile(file);FileOutputStream stream=null;
        try{stream=atomic.startWrite();stream.write(data);if(Thread.currentThread().isInterrupted())throw new IOException("Cancelled");atomic.finishWrite(stream);stream=null;}
        finally{if(stream!=null)atomic.failWrite(stream);}
        File[] entries=dir.listFiles(f->f.isFile()&&f.getName().matches("feature-[0-9]+-(spot|linear)-[A-Z0-9-]+[.]json"));
        if(entries==null)throw new IOException("Cannot enumerate feature archive");
        Arrays.sort(entries,Comparator.comparing(File::getName));
        if(entries.length>CAP&&!entries[0].equals(file)&&!LongTermEvidence.preserve(c,"feature",entries[0]))throw new IOException("Feature source retained; cold copy incomplete");
    }
}
