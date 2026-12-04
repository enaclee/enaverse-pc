package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.core.ProspectivePlan;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.BuildConfig;
/** Local prospective commitment journal. No historical replay, update or deletion API.
 * A separate post-commit marker proves the first insert returned before the decision deadline,
 * under the local wall clock. Not an external timestamp or tamper-proof attestation. */
public final class ProspectiveJournal extends SQLiteOpenHelper {
    public static final String NAME="prospective-validation.db";
    public ProspectiveJournal(Context c,String name){super(c,name,null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,version TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL)");
        d.execSQL("CREATE TABLE commitments(origin INTEGER PRIMARY KEY,decision INTEGER NOT NULL,recorded INTEGER NOT NULL,input_sha TEXT NOT NULL,anchor REAL NOT NULL,prediction REAL NOT NULL,CHECK(decision<=recorded))");
        d.execSQL("CREATE TABLE confirmations(origin INTEGER PRIMARY KEY,confirmed INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported prospective migration");}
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
    public synchronized String report(){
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
            "\nОценка исходов ещё не реализована. Пропущенные окна не восстанавливаются задним числом. Локальный журнал не является внешней аттестацией времени.";
    }
}
