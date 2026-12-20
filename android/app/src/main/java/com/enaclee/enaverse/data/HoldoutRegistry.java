package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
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
    public static final String NAME="holdout-registry.db";private static final int DETAIL_LIMIT=32,MAX=1024*1024;@Deprecated public static final long TOTAL=32L*1024*1024;private final java.io.File location;
    public HoldoutRegistry(Context c,String name){super(c,name,null,2);location=c.getDatabasePath(name);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE trials(id TEXT PRIMARY KEY,m TEXT NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,registered INTEGER NOT NULL,manifest TEXT NOT NULL,result TEXT,result_sha TEXT) WITHOUT ROWID");createWindowIndex(d);}
    private static void createWindowIndex(SQLiteDatabase d){d.execSQL("CREATE INDEX IF NOT EXISTS trials_market_window ON trials(m,start,end)");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){createWindowIndex(d);return;}throw new IllegalStateException("Unsupported holdout migration");}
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
    private static Trial find(SQLiteDatabase d,String id){
        try(Cursor c=d.rawQuery("SELECT id,m,start,end,registered,result_sha FROM trials WHERE id=?",new String[]{id})){return c.moveToFirst()?new Trial(c):null;}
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
    /** Stream metadata and one bounded report at a time. Preserve verify-all and interval non-reuse. */
    private static final class Scan{
        long rows,sealed,pending,invalid,overlap;boolean found;JSONObject saved;String savedHash;
        final StringBuilder details=new StringBuilder();
    }
    private static Scan scan(SQLiteDatabase d,String wanted,boolean strict)throws Exception{
        Scan out=new Scan();String market=null;long end=Long.MIN_VALUE;
        try(Cursor c=d.rawQuery("SELECT id,m,start,end,registered,result_sha FROM trials ORDER BY m,start,end,id",null)){
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Registry audit interrupted");
                Trial t=new Trial(c);out.rows++;
                if(!Objects.equals(market,t.market)){market=t.market;end=Long.MIN_VALUE;}
                if(t.start<end){out.overlap++;if(strict)throw new IllegalStateException("Registry overlap; review required");}
                end=Math.max(end,t.end);
                boolean detail=!strict&&out.rows<=DETAIL_LIMIT;
                if(detail)out.details.append("\n\n").append(t.market).append(" · ").append(java.time.Instant.ofEpochMilli(t.start)).append(" — ").append(java.time.Instant.ofEpochMilli(t.end)).append("\n").append(t.id);
                try{
                    JSONObject checked=verifyTrial(d,t);
                    if(checked==null){out.pending++;if(detail)out.details.append("\nRESERVED_NO_RESULT");}
                    else{out.sealed++;if(detail)out.details.append("\nSEALED_CHECKED ").append(t.hash);}
                    if(t.id.equals(wanted)){out.found=true;out.saved=checked;out.savedHash=t.hash;}
                }catch(java.util.concurrent.CancellationException ex){throw ex;}
                catch(Exception ex){
                    if(strict)throw ex;out.invalid++;
                    if(detail){String msg=String.valueOf(ex.getMessage());out.details.append("\nCORRUPT: ").append(ex.getClass().getSimpleName()).append(" · ").append(msg,0,Math.min(200,msg.length()));}
                }
            }
        }
        return out;
    }
    public synchronized void requireUnused(String market,long start,long end){
        if(overlaps(market,start,end))throw new IllegalStateException("Reserved TEST overlaps hypothesis development; choose new data");
    }
    public synchronized boolean overlaps(String market,long start,long end){
        if(start>=end)throw new IllegalArgumentException("Invalid development range");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM trials WHERE m=? AND start<? AND end>? LIMIT 1",new String[]{market,Long.toString(end),Long.toString(start)})){
            return c.moveToFirst();
        }
    }
    public synchronized String run(DatasetArchive.Verified v)throws Exception{
        JSONObject fixed=FrozenHoldout.freeze(v.dataset,v.sha256);
        String manifest=new JSONObject().put("build",BuildConfig.SOURCE_SHA).put("fixed",fixed).toString(),id=sha(manifest);
        if(manifest.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Manifest quota");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            Scan existing=scan(d,id,true);
            if(existing.found){
                if(!manifest.equals(value(d,id,"manifest")))throw new IllegalStateException("Manifest mismatch");
                if(existing.saved==null)throw new IllegalStateException("Период уже зарезервирован, итог отсутствует. Повторный запуск запрещён.");
                return FrozenHoldout.report(existing.saved)+"\nSHA-256: "+existing.savedHash+"\nСохранённый итог, без пересчёта.";
            }
            try(Cursor c=d.rawQuery("SELECT 1 FROM trials WHERE m=? AND start<? AND end>? LIMIT 1",new String[]{v.dataset.market,Long.toString(v.dataset.end),Long.toString(v.dataset.validationEnd)})){
                if(c.moveToFirst())throw new IllegalStateException("Пересекающийся TEST уже использован для этого рынка. Новый подбор запрещён.");
            }
            if(!DeviceBudget.hasSpace(location.getParentFile(),128L*1024*1024+2L*MAX,size(manifest)))throw new IllegalStateException("Holdout storage reserve; TEST not consumed");
            ContentValues row=new ContentValues();row.put("id",id);row.put("m",v.dataset.market);row.put("start",v.dataset.validationEnd);row.put("end",v.dataset.end);row.put("registered",System.currentTimeMillis());row.put("manifest",manifest);d.insertOrThrow("trials",null,row);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        // Reservation is durable before the first TEST outcome is evaluated.
        JSONObject result=FrozenHoldout.evaluate(v.dataset,v.sha256,fixed).put("manifest_sha",id).put("build",BuildConfig.SOURCE_SHA);
        String p=result.toString();if(p.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Report quota; reservation retained");
        String hash=sha(p);ContentValues r=new ContentValues();r.put("result",p);r.put("result_sha",hash);
        if(d.update("trials",r,"id=? AND result IS NULL",new String[]{id})!=1)throw new IllegalStateException("Immutable result conflict");
        Trial sealed=find(d,id);if(sealed==null)throw new IllegalStateException("Seal readback missing");
        JSONObject checked=verifyTrial(d,sealed);
        if(checked==null)throw new IllegalStateException("Seal missing");
        return FrozenHoldout.report(checked)+"\nSHA-256: "+hash;
    }
    public synchronized String history()throws Exception{
        SQLiteDatabase d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            Scan rows=scan(d,null,false);long used=allocated(d);
            String result="Локальный реестр TEST · не слепой OOS\nЗаписей "+rows.rows+" · проверено "+rows.sealed+" · без итога "+rows.pending+" · повреждено "+rows.invalid+" · пересечения "+rows.overlap+"\nОбъём "+used+" байт (включая резерв). "+(rows.invalid>0||rows.overlap>0?"REVIEW_REQUIRED":"LOCAL_INTEGRITY_CHECKED")+"\nКонтроль хешей, структуры и пересчёт метрик из сохранённых окон. Не внешняя аттестация.\nПодробности первых "+Math.min(rows.rows,DETAIL_LIMIT)+" записей; весь реестр сохранён."+rows.details;
            d.setTransactionSuccessful();return result;
        }finally{d.endTransaction();}
    }
}
