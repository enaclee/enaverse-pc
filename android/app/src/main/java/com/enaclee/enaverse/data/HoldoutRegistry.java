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
    public static final String NAME="holdout-registry.db";private static final int CAP=64,MAX=1024*1024;
    public HoldoutRegistry(Context c,String name){super(c,name,null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE trials(id TEXT PRIMARY KEY,m TEXT NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,registered INTEGER NOT NULL,manifest TEXT NOT NULL,result TEXT,result_sha TEXT) WITHOUT ROWID");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported holdout migration");}
    private static String sha(String p)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(p.getBytes(StandardCharsets.UTF_8)));}
    public synchronized String run(DatasetArchive.Verified v)throws Exception{
        JSONObject fixed=FrozenHoldout.freeze(v.dataset,v.sha256);
        String manifest=new JSONObject().put("build",BuildConfig.SOURCE_SHA).put("fixed",fixed).toString(),id=sha(manifest);
        if(manifest.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Manifest quota");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            try(Cursor c=d.rawQuery("SELECT manifest,result,result_sha FROM trials WHERE id=?",new String[]{id})){
                if(c.moveToFirst()){
                    if(!manifest.equals(c.getString(0)))throw new IllegalStateException("Manifest mismatch");
                    if(c.isNull(1))throw new IllegalStateException("Период уже зарезервирован, итог отсутствует. Повторный запуск запрещён.");
                    String p=c.getString(1);if(p.getBytes(StandardCharsets.UTF_8).length>MAX||!sha(p).equals(c.getString(2)))throw new IllegalStateException("Report damaged");
                    return FrozenHoldout.report(new JSONObject(p))+"\nSHA-256: "+c.getString(2)+"\nСохранённый итог, без пересчёта.";
                }
            }
            try(Cursor c=d.rawQuery("SELECT 1 FROM trials WHERE m=? AND start<? AND end>? LIMIT 1",new String[]{v.dataset.market,Long.toString(v.dataset.end),Long.toString(v.dataset.validationEnd)})){
                if(c.moveToFirst())throw new IllegalStateException("Пересекающийся TEST уже использован для этого рынка. Новый подбор запрещён.");
            }
            try(Cursor c=d.rawQuery("SELECT count(*) FROM trials",null)){c.moveToFirst();if(c.getInt(0)>=CAP)throw new IllegalStateException("Trial quota; history retained");}
            ContentValues row=new ContentValues();row.put("id",id);row.put("m",v.dataset.market);row.put("start",v.dataset.validationEnd);row.put("end",v.dataset.end);row.put("registered",System.currentTimeMillis());row.put("manifest",manifest);d.insertOrThrow("trials",null,row);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        // Reservation is durable before the first TEST outcome is evaluated.
        JSONObject result=FrozenHoldout.evaluate(v.dataset,v.sha256,fixed).put("manifest_sha",id).put("build",BuildConfig.SOURCE_SHA);
        String p=result.toString();if(p.getBytes(StandardCharsets.UTF_8).length>MAX)throw new IllegalStateException("Report quota; reservation retained");
        String hash=sha(p);ContentValues r=new ContentValues();r.put("result",p);r.put("result_sha",hash);
        if(d.update("trials",r,"id=? AND result IS NULL",new String[]{id})!=1)throw new IllegalStateException("Immutable result conflict");
        return FrozenHoldout.report(result)+"\nSHA-256: "+hash;
    }
    public synchronized String history()throws Exception{
        StringBuilder s=new StringBuilder("Локальный реестр TEST · не слепой OOS");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,m,start,end,registered,result_sha FROM trials ORDER BY registered DESC",null)){
            while(c.moveToNext())s.append("\n\n").append(c.getString(1)).append(" · ").append(java.time.Instant.ofEpochMilli(c.getLong(2))).append(" — ").append(java.time.Instant.ofEpochMilli(c.getLong(3))).append("\n").append(c.isNull(5)?"RESERVED_NO_RESULT": "SEALED "+c.getString(5)).append("\n").append(c.getString(0));
        }return s.toString();
    }
}
