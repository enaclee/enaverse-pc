package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.FrozenHoldout;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.json.*;
/** One local irreversible reservation per overlapping market TEST range, across builds and horizons.
 * Crash after reservation consumes the range; no rerun of an unsealed trial. Not tamper-proof. */
public final class HoldoutRegistry extends SQLiteOpenHelper {
    public static final String NAME="holdout-registry.db";private static final int CAP=64,MAX=1024*1024;public static final long TOTAL=32L*1024*1024;private final java.io.File location;
    public HoldoutRegistry(Context c,String name){super(c,name,null,1);location=c.getDatabasePath(name);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE trials(id TEXT PRIMARY KEY,m TEXT NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,registered INTEGER NOT NULL,manifest TEXT NOT NULL,result TEXT,result_sha TEXT) WITHOUT ROWID");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported holdout migration");}
    private static String sha(String p)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(p.getBytes(StandardCharsets.UTF_8)));}
    private static long size(String s){return s.getBytes(StandardCharsets.UTF_8).length;}
    private static String value(SQLiteDatabase d,String id,String column)throws Exception{
        // Fixed internal column names only. Do not fetch two large strings in one CursorWindow.
        try(Cursor c=d.rawQuery("SELECT length(CAST("+column+" AS BLOB)) FROM trials WHERE id=?",new String[]{id})){
            if(!c.moveToFirst()||c.isNull(0)||c.getLong(0)>MAX)throw new IllegalStateException("Missing or oversized "+column);
        }
        try(Cursor c=d.rawQuery("SELECT "+column+" FROM trials WHERE id=?",new String[]{id})){
            if(!c.moveToFirst()||c.isNull(0))throw new IllegalStateException("Missing "+column);return c.getString(0);
        }
    }
    private static final class Trial {
        final String id,market,hash;final long start,end,registered;
        Trial(Cursor c){id=c.getString(0);market=c.getString(1);start=c.getLong(2);end=c.getLong(3);registered=c.getLong(4);hash=c.getString(5);}
    }
    private static List<Trial> trials(SQLiteDatabase d){
        List<Trial> out=new ArrayList<>();
        try(Cursor c=d.rawQuery("SELECT id,m,start,end,registered,result_sha FROM trials ORDER BY registered DESC,id",null)){
            while(c.moveToNext()){if(out.size()>=CAP)throw new IllegalStateException("Trial count exceeds quota");out.add(new Trial(c));}
        }return out;
    }
    private static JSONObject verifyTrial(SQLiteDatabase d,Trial t)throws Exception{
        if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Registry audit interrupted");
        String raw=value(d,t.id,"manifest");if(!sha(raw).equals(t.id))throw new IllegalStateException("Manifest checksum");
        JSONObject manifest=new JSONObject(raw),fixed=manifest.getJSONObject("fixed");
        if(!manifest.getString("build").matches("[0-9a-f]{40}")||!fixed.getString("dataset_sha").matches("[0-9a-f]{64}")||!t.market.equals(fixed.getString("market"))||t.start!=fixed.getLong("test_start")||t.end!=fixed.getLong("test_end")||t.start>=t.end||t.start%60000!=0||t.end%60000!=0||t.registered<=0)throw new IllegalStateException("Manifest registry mismatch");
        if(t.hash==null){
            try(Cursor c=d.rawQuery("SELECT result IS NULL FROM trials WHERE id=?",new String[]{t.id})){if(!c.moveToFirst()||c.getInt(0)!=1)throw new IllegalStateException("Unsealed result");}
            return null;
        }
        String payload=value(d,t.id,"result");if(!sha(payload).equals(t.hash))throw new IllegalStateException("Report checksum");
        JSONObject r=new JSONObject(payload);
        if(!t.id.equals(r.getString("manifest_sha"))||!manifest.getString("build").equals(r.getString("build"))||!fixed.toString().equals(r.getJSONObject("frozen").toString()))throw new IllegalStateException("Report manifest mismatch");
        JSONArray slots=r.getJSONArray("slots");int scheduled=r.getInt("scheduled"),issued=0,scored=0;long prev=t.start-1;
        if(scheduled!=slots.length()||scheduled<0||scheduled>FrozenHoldout.MAX_SLOTS)throw new IllegalStateException("Schedule mismatch");
        for(int i=0;i<slots.length();i++){
            JSONObject a=slots.getJSONObject(i);long o=a.getLong("origin");String state=a.getString("state");
            if(o<=prev||o<t.start||o>=t.end||o%60000!=0)throw new IllegalStateException("Slot order");prev=o;
            if("SCORED".equals(state)||"TARGET_UNAVAILABLE".equals(state)){issued++;if("SCORED".equals(state))scored++;}
            else if(!"INPUT_UNAVAILABLE".equals(state))throw new IllegalStateException("Unknown slot state");
        }
        if(issued!=r.getInt("issued"))throw new IllegalStateException("Issued mismatch");
        for(String name:new String[]{"persistence","train_median","fixed_challenger"}){
            JSONObject e=r.getJSONObject("metrics").getJSONObject(name).getJSONObject("evidence");
            if(e.getInt("scheduled")!=scheduled||e.getInt("issued")!=issued||e.getInt("scored")!=scored||e.getBoolean("promotion_allowed"))throw new IllegalStateException("Metric denominator mismatch");
        }
        FrozenHoldout.verifyStoredMetrics(r);
        return r;
    }
    private static long allocated(SQLiteDatabase d){
        try(Cursor c=d.rawQuery("SELECT coalesce(sum(length(CAST(manifest AS BLOB))+coalesce(length(CAST(result AS BLOB)), "+MAX+")),0) FROM trials",null)){c.moveToFirst();return c.getLong(0);}
    }
    private static int overlaps(List<Trial> rows){
        Map<String,List<Trial>> markets=new HashMap<>();
        for(Trial t:rows)markets.computeIfAbsent(t.market,k->new ArrayList<>()).add(t);
        int overlaps=0;for(List<Trial> list:markets.values()){list.sort(Comparator.comparingLong(t->t.start));long end=0;for(Trial t:list){if(t.start<end)overlaps++;end=Math.max(end,t.end);}}return overlaps;
    }
    public synchronized void requireUnused(String market,long start,long end){
        if(start>=end)throw new IllegalArgumentException("Invalid development range");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM trials WHERE m=? AND start<? AND end>? LIMIT 1",new String[]{market,Long.toString(end),Long.toString(start)})){
            if(c.moveToFirst())throw new IllegalStateException("Reserved TEST overlaps hypothesis development; choose new data");
        }
    }
    public synchronized String run(DatasetArchive.Verified v)throws Exception{
        JSONObject fixed=FrozenHoldout.freeze(v.dataset,v.sha256);
        String manifest=new JSONObject().put("build",BuildConfig.SOURCE_SHA).put("fixed",fixed).toString(),id=sha(manifest);
        if(manifest.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Manifest quota");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            List<Trial> existing=trials(d);
            if(overlaps(existing)>0)throw new IllegalStateException("Registry overlap; review required");
            JSONObject saved=null;boolean found=false;String savedHash=null;
            for(Trial t:existing){
                JSONObject r=verifyTrial(d,t);
                if(t.id.equals(id)){found=true;saved=r;savedHash=t.hash;}
            }
            if(found){
                if(!manifest.equals(value(d,id,"manifest")))throw new IllegalStateException("Manifest mismatch");
                if(saved==null)throw new IllegalStateException("Период уже зарезервирован, итог отсутствует. Повторный запуск запрещён.");
                return FrozenHoldout.report(saved)+"\nSHA-256: "+savedHash+"\nСохранённый итог, без пересчёта.";
            }
            try(Cursor c=d.rawQuery("SELECT 1 FROM trials WHERE m=? AND start<? AND end>? LIMIT 1",new String[]{v.dataset.market,Long.toString(v.dataset.end),Long.toString(v.dataset.validationEnd)})){
                if(c.moveToFirst())throw new IllegalStateException("Пересекающийся TEST уже использован для этого рынка. Новый подбор запрещён.");
            }
            try(Cursor c=d.rawQuery("SELECT count(*) FROM trials",null)){c.moveToFirst();if(c.getInt(0)>=CAP)throw new IllegalStateException("Trial quota; history retained");}
            if(allocated(d)+size(manifest)+MAX>TOTAL||location.getParentFile()==null||location.getParentFile().getUsableSpace()<128L*1024*1024+2L*MAX)throw new IllegalStateException("Holdout storage quota; TEST not consumed");
            ContentValues row=new ContentValues();row.put("id",id);row.put("m",v.dataset.market);row.put("start",v.dataset.validationEnd);row.put("end",v.dataset.end);row.put("registered",System.currentTimeMillis());row.put("manifest",manifest);d.insertOrThrow("trials",null,row);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        // Reservation is durable before the first TEST outcome is evaluated.
        JSONObject result=FrozenHoldout.evaluate(v.dataset,v.sha256,fixed).put("manifest_sha",id).put("build",BuildConfig.SOURCE_SHA);
        String p=result.toString();if(p.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Report quota; reservation retained");
        String hash=sha(p);ContentValues r=new ContentValues();r.put("result",p);r.put("result_sha",hash);
        if(d.update("trials",r,"id=? AND result IS NULL",new String[]{id})!=1)throw new IllegalStateException("Immutable result conflict");
        for(Trial t:trials(d))if(t.id.equals(id)){
            JSONObject checked=verifyTrial(d,t);
            if(checked==null)throw new IllegalStateException("Seal missing");
            return FrozenHoldout.report(checked)+"\nSHA-256: "+hash;
        }
        throw new IllegalStateException("Seal readback missing");
    }
    public synchronized String history()throws Exception{
        SQLiteDatabase d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            List<Trial> rows=trials(d);long used=allocated(d);int sealed=0,pending=0,invalid=0;
            StringBuilder details=new StringBuilder();
            for(Trial t:rows){
                details.append("\n\n").append(t.market).append(" · ").append(java.time.Instant.ofEpochMilli(t.start)).append(" — ").append(java.time.Instant.ofEpochMilli(t.end)).append("\n").append(t.id);
                try{JSONObject r=verifyTrial(d,t);if(r==null){pending++;details.append("\nRESERVED_NO_RESULT");}else{sealed++;details.append("\nSEALED_CHECKED ").append(t.hash);}}
                catch(java.util.concurrent.CancellationException ex){throw ex;}
                catch(Exception ex){invalid++;details.append("\nCORRUPT: ").append(ex.getClass().getSimpleName()).append(" · ").append(ex.getMessage());}
            }
            int overlap=overlaps(rows);
            String result="Локальный реестр TEST · не слепой OOS\nЗаписей "+rows.size()+" / "+CAP+" · проверено "+sealed+" · без итога "+pending+" · повреждено "+invalid+" · пересечения "+overlap+"\nБюджет "+used+" / "+TOTAL+" байт (включая резерв). "+(invalid>0||overlap>0||used>TOTAL?"REVIEW_REQUIRED":"LOCAL_INTEGRITY_CHECKED")+"\nКонтроль хешей, структуры и пересчёт метрик из сохранённых окон. Не внешняя аттестация."+details;
            d.setTransactionSuccessful();return result;
        }finally{d.endTransaction();}
    }
}
