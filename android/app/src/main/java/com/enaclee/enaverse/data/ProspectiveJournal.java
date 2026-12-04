package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.core.ProspectivePlan;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.ProspectiveEvaluation;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.*;
import com.enaclee.enaverse.BuildConfig;
/** Local prospective commitment journal. No historical replay, update or deletion API.
 * A separate post-commit marker proves the first insert returned before the decision deadline,
 * under the local wall clock. Not an external timestamp or tamper-proof attestation. */
public final class ProspectiveJournal extends SQLiteOpenHelper {
    public static final String NAME="prospective-validation.db";
    public ProspectiveJournal(Context c,String name){super(c,name,null,2);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,version TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL)");
        d.execSQL("CREATE TABLE commitments(origin INTEGER PRIMARY KEY,decision INTEGER NOT NULL,recorded INTEGER NOT NULL,input_sha TEXT NOT NULL,anchor REAL NOT NULL,prediction REAL NOT NULL,CHECK(decision<=recorded))");
        d.execSQL("CREATE TABLE confirmations(origin INTEGER PRIMARY KEY,confirmed INTEGER NOT NULL)");
        createSeal(d);
    }
    private void createSeal(SQLiteDatabase d){d.execSQL("CREATE TABLE seal(id INTEGER PRIMARY KEY CHECK(id=1),payload TEXT NOT NULL,sha TEXT NOT NULL)");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){createSeal(d);return;}throw new IllegalStateException("Unsupported prospective migration");}
    private static String sha(String text){
        try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
        catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static final int MAX_PAYLOAD=1024*1024;
    private synchronized String sealedPayload(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT payload,sha FROM seal WHERE id=1",null)){
            if(!c.moveToFirst())return null;String payload=c.getString(0);
            if(payload.getBytes(StandardCharsets.UTF_8).length>MAX_PAYLOAD||!sha(payload).equals(c.getString(1)))throw new IllegalStateException("Prospective seal damaged");
            return payload;
        }
    }
    /** Only the stopped-analysis maintenance caller may seal a cohort. Store before journal lock. */
    public String seal(Store store)throws JSONException{
        synchronized(store){synchronized(this){
            String existing=sealedPayload();if(existing!=null)return ProspectiveEvaluation.report(new JSONObject(existing));
            ProspectivePlan p=plan();if(p==null)throw new IllegalStateException("Эксперимент не зарегистрирован");
            long now=System.currentTimeMillis();if(now<p.end+ProspectiveEvaluation.GRACE)throw new IllegalStateException("Итог доступен через 30 минут после окончания эксперимента");
            Map<Long,ProspectiveEvaluation.Commitment> entries=new TreeMap<>();
            try(Cursor c=getReadableDatabase().rawQuery("SELECT p.origin,p.decision,p.recorded,c.confirmed,p.anchor,p.prediction,p.input_sha FROM commitments p LEFT JOIN confirmations c ON c.origin=p.origin ORDER BY p.origin",null)){
                while(c.moveToNext()){
                    if(entries.size()>=ProspectivePlan.SLOTS)throw new IllegalStateException("Commitment quota");
                    entries.put(c.getLong(0),new ProspectiveEvaluation.Commitment(c.getLong(0),c.getLong(1),c.getLong(2),c.isNull(3)?0:c.getLong(3),c.getDouble(4),c.getDouble(5),c.getString(6)));
                }
            }
            JSONObject result=ProspectiveEvaluation.evaluate(p,entries,t->store.prospectiveRow(p.market,t),now);
            String payload=result.toString();if(payload.getBytes(StandardCharsets.UTF_8).length>MAX_PAYLOAD)throw new IllegalStateException("Prospective seal quota");
            ContentValues v=new ContentValues();v.put("id",1);v.put("payload",payload);v.put("sha",sha(payload));getWritableDatabase().insertOrThrow("seal",null,v);
            return ProspectiveEvaluation.report(new JSONObject(java.util.Objects.requireNonNull(sealedPayload())));
        }}
    }
    public synchronized byte[] exportEvidence(){
        String payload=sealedPayload();if(payload==null)throw new IllegalStateException("Сначала зафиксируй итог эксперимента");
        return ("ENAVERSE-PROSPECTIVE-1\n"+payload+"\nSHA256 "+sha(payload)+"\n").getBytes(StandardCharsets.UTF_8);
    }
    public synchronized ProspectivePlan plan(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT m,build,version,registered,start,end FROM plan WHERE id=1",null)){
            if(!c.moveToFirst())return null;
            if(!ProspectivePlan.VERSION.equals(c.getString(2)))throw new IllegalStateException("Unknown prospective protocol");
            return new ProspectivePlan(c.getString(0),c.getString(1),c.getLong(3),c.getLong(4),c.getLong(5));
        }
    }
    public synchronized ProspectivePlan register(String market){
        if(plan()!=null)throw new IllegalStateException("Эксперимент уже зарегистрирован; перезапись запрещена");
        long now=System.currentTimeMillis(),start=ProspectivePlan.startAfter(now);
        ProspectivePlan p=new ProspectivePlan(market,BuildConfig.SOURCE_SHA,now,start,start+ProspectivePlan.SLOTS*ProspectivePlan.STEP);
        ContentValues v=new ContentValues();v.put("id",1);v.put("m",p.market);v.put("build",p.build);v.put("version",ProspectivePlan.VERSION);v.put("registered",p.registered);v.put("start",p.start);v.put("end",p.end);
        getWritableDatabase().insertOrThrow("plan",null,v);
        return p;
    }
    /** Caller holds the market Store lock, has verified no target-window bars already stored. */
    public synchronized boolean commit(ProspectivePlan.Prediction p){
        if(sealedPayload()!=null)return false;
        ProspectivePlan plan=plan();long now=System.currentTimeMillis();
        if(plan==null||p==null||!plan.build.equals(BuildConfig.SOURCE_SHA)||!plan.window(p.origin,now)||!plan.window(p.origin,p.decision)||p.decision>now||!Market.positive(p.anchor)||!Double.isFinite(p.logBps)||!p.hash.matches("[0-9a-f]{64}"))return false;
        SQLiteDatabase d=getWritableDatabase();
        try(Cursor c=d.rawQuery("SELECT max(origin) FROM commitments",null)){if(c.moveToFirst()&&!c.isNull(0)&&c.getLong(0)>=p.origin)return false;}
        ContentValues v=new ContentValues();v.put("origin",p.origin);v.put("decision",p.decision);v.put("recorded",now);v.put("input_sha",p.hash);v.put("anchor",p.anchor);v.put("prediction",p.logBps);
        d.insertOrThrow("commitments",null,v);
        long confirmed=System.currentTimeMillis();
        if(confirmed<now||!plan.window(p.origin,confirmed))return false;
        ContentValues marker=new ContentValues();marker.put("origin",p.origin);marker.put("confirmed",confirmed);d.insertOrThrow("confirmations",null,marker);
        return true;
    }
    public synchronized String report()throws JSONException{
        String sealed=sealedPayload();if(sealed!=null)return ProspectiveEvaluation.report(new JSONObject(sealed));
        ProspectivePlan p=plan();if(p==null)return "Эксперимент не зарегистрирован.";
        int total=0,confirmed=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*),count(c.origin) FROM commitments p LEFT JOIN confirmations c ON c.origin=p.origin AND c.confirmed>=p.recorded AND c.confirmed<=p.origin+30000",null)){
            if(c.moveToFirst()){total=c.getInt(0);confirmed=c.getInt(1);}
        }
        long now=System.currentTimeMillis();
        int elapsed=now<p.start+30000?0:(int)Math.min(ProspectivePlan.SLOTS,(now-p.start-30000)/ProspectivePlan.STEP+1);
        return "PROSPECTIVE_RESEARCH · "+ProspectivePlan.VERSION+"\n"+p.market+"\nКоммит сборки: "+p.build+
            "\nРегистрация UTC: "+java.time.Instant.ofEpochMilli(p.registered)+"\nСтарт: "+java.time.Instant.ofEpochMilli(p.start)+"\nКонец: "+java.time.Instant.ofEpochMilli(p.end)+
            "\nГоризонт 5 мин · фиксированный шаг 5 мин · 288 окон"+
            "\nПрошло окон: "+elapsed+" / "+ProspectivePlan.SLOTS+"\nЗаписано: "+total+" · подтверждено вовремя: "+confirmed+
            "\nСравнение: неизменная цена vs продолжение последней M1 доходности."+
            "\n"+(!p.build.equals(BuildConfig.SOURCE_SHA)?"Сборка изменилась: новые записи запрещены.":now<p.start?"Ожидание начала.":now>=p.end?"Период завершён.":"Период сбора: требуется запущенный анализ.")+
            "\nИтог можно зафиксировать после окончания + 30 минут. Пропущенные окна не восстанавливаются задним числом. Локальный журнал не является внешней аттестацией времени.";
    }
}
