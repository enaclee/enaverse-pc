package com.enaclee.enaverse.data;

import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.DeviceBudget;
import com.enaclee.enaverse.core.VenueMatrix;
import com.enaclee.enaverse.core.VenueStudy;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Comparator;

/** Five-second observations, not a reconstruction of every trade. Own 48 hourly segments only. */
final class VenueHistory {
    static final String DIR="venue-samples-v1";
    private static final long LIMIT=2L*1024*1024;
    private final File dir;
    private long checkedHour=-1;
    VenueHistory(File files){dir=new File(files,DIR);}
    private static JSONArray print(VenueMatrix.Print p)throws JSONException{
        return new JSONArray().put(p.price).put(p.at).put(p.received);
    }
    static String encode(VenueMatrix.Frame f,String session)throws JSONException{
        JSONObject prices=new JSONObject().put("Bybit",print(f.bybit));
        for(VenueMatrix.Row row:f.rows)if(Double.isFinite(row.gapBps))prices.put(row.venue,print(row.print));
        VenueStudy.Score q=f.score;
        JSONObject out=new JSONObject().put("v",1).put("build",BuildConfig.SOURCE_SHA).put("session",session)
            .put("market",f.market).put("utc_ms",f.at).put("elapsed_ms",f.elapsed)
            .put("last_price_event_received",prices).put("scored",q.tests)
            .put("opposed",q.contradictions).put("comparable",q.comparisons);
        if(Double.isFinite(q.bybitMae))out.put("bybit_mae_bp",q.bybitMae)
            .put("external_mae_bp",q.extendedMae).put("unchanged_mae_bp",q.flatMae);
        return out.toString()+"\n";
    }
    void append(VenueMatrix.Frame frame,String session)throws JSONException,IOException{
        if(!frame.sample||frame.count==0||frame.bybit==null)return;
        long hour=frame.at/3600000;
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("directory");
        if(!DeviceBudget.hasSpace(dir,320L*1024*1024,4096))throw new IOException("disk");
        File file=new File(dir,"sample-"+hour+".jsonl");
        if(checkedHour!=hour){
            File[] files=dir.listFiles((d,n)->n.matches("sample-[0-9]{6,9}\\.jsonl"));
            if(files==null)throw new IOException("read");
            Arrays.sort(files,Comparator.comparing(File::getName));
            int keep=file.exists()?48:47;
            for(int i=0;i<files.length-keep;i++){
                if(files[i].compareTo(file)>=0||!files[i].delete())throw new IOException("rotate");
            }
            checkedHour=hour;
        }
        byte[] line=encode(frame,session).getBytes(StandardCharsets.UTF_8);
        if(file.length()+line.length>LIMIT)throw new IOException("limit");
        try(FileOutputStream out=new FileOutputStream(file,true)){out.write(line);}
    }
}
