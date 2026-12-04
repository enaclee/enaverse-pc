package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.ModelInputIdentity;
import com.enaclee.enaverse.core.TrainingMembership;
import java.util.*;
/** First observed status per minute; separate non-atomic sidecar, not scheduled coverage. */
public final class ModelAttemptJournal extends SQLiteOpenHelper {
    public static final String NAME="model-attempts.db";
    public static final int CAP=100000;
    public static final class Event {
        public final String family,market,status,model,output;
        public final long calculation,origin,observed;
        public final int train,test;public final TrainingMembership membership;
        public Event(String f,String m,String s,String model,long c,long o,long a,int tr,int te,String output){this(f,m,s,model,c,o,a,tr,te,output,null);}
        public Event(String f,String m,String s,String model,long c,long o,long a,int tr,int te,String output,TrainingMembership membership){
            if(!Arrays.asList("FORECAST","CSCALP").contains(f)||m==null||!m.matches("(spot|linear):[A-Z0-9-]{2,45}")||s==null||!s.matches("[A-Z0-9_]{1,80}")||model==null||!model.matches("[a-z0-9-]{1,80}")||c<=0||o<0||o%Market.MIN!=0||a<c||tr<0||te<0||output!=null&&!output.matches("[0-9a-f]{64}")||"PUBLISHED".equals(s)!=(output!=null))throw new IllegalArgumentException("Invalid attempt");
            family=f;market=m;status=s;this.model=model;calculation=c;origin=o;observed=a;train=tr;test=te;this.output=output;this.membership=membership;
        }
        public long slot(){return calculation/Market.MIN*Market.MIN;}
    }
    public ModelAttemptJournal(Context c,String name){super(c,name,null,2);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE attempts(build TEXT NOT NULL,family TEXT NOT NULL,m TEXT NOT NULL,slot INTEGER NOT NULL,status TEXT NOT NULL,model TEXT NOT NULL,calculation INTEGER NOT NULL,origin INTEGER NOT NULL,observed INTEGER NOT NULL,train INTEGER NOT NULL,test INTEGER NOT NULL,input_sha TEXT NOT NULL,source_count INTEGER NOT NULL,row_count INTEGER NOT NULL,output_sha TEXT,training_sha TEXT,PRIMARY KEY(build,family,m,slot,status)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX attempts_market_slot ON attempts(m,slot)");createMembership(d);
    }
    private static void createMembership(SQLiteDatabase d){d.execSQL("CREATE TABLE membership(sha TEXT PRIMARY KEY,payload TEXT NOT NULL,bytes INTEGER NOT NULL) WITHOUT ROWID");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){d.execSQL("ALTER TABLE attempts ADD COLUMN training_sha TEXT");createMembership(d);return;}throw new IllegalStateException("Unsupported model attempt migration");}
    private static void storeMembership(SQLiteDatabase d,TrainingMembership m){
        if(m==null)return;
        try(Cursor c=d.rawQuery("SELECT payload FROM membership WHERE sha=?",new String[]{m.sha256})){if(c.moveToFirst()){if(!m.payload.equals(c.getString(0)))throw new IllegalStateException("Membership collision");return;}}
        long bytes=m.payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        try(Cursor c=d.rawQuery("SELECT coalesce(sum(bytes),0) FROM membership",null)){if(!c.moveToFirst()||c.getLong(0)+bytes>32L*1024*1024)throw new IllegalStateException("Membership quota; archive retained");}
        ContentValues v=new ContentValues();v.put("sha",m.sha256);v.put("payload",m.payload);v.put("bytes",bytes);d.insertOrThrow("membership",null,v);
    }
    public synchronized void append(List<Event> events,ModelInputIdentity input){
        if(events.isEmpty())return;if(events.size()>32||input==null)throw new IllegalArgumentException("Attempt batch");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            long count;try(Cursor c=d.rawQuery("SELECT count(*) FROM attempts",null)){if(!c.moveToFirst())throw new IllegalStateException("Attempt count unavailable");count=c.getLong(0);}
            for(Event e:events){
                try(Cursor c=d.rawQuery("SELECT 1 FROM attempts WHERE build=? AND family=? AND m=? AND slot=? AND status=?",new String[]{BuildConfig.SOURCE_SHA,e.family,e.market,Long.toString(e.slot()),e.status})){if(c.moveToFirst())continue;}
                if(count>=CAP)throw new IllegalStateException("Model attempt quota; archive retained");
                ContentValues v=new ContentValues();v.put("build",BuildConfig.SOURCE_SHA);v.put("family",e.family);v.put("m",e.market);v.put("slot",e.slot());v.put("status",e.status);v.put("model",e.model);v.put("calculation",e.calculation);v.put("origin",e.origin);v.put("observed",e.observed);v.put("train",e.train);v.put("test",e.test);v.put("input_sha",input.sha256);v.put("source_count",input.markets);v.put("row_count",input.rows);v.put("output_sha",e.output);storeMembership(d,e.membership);if(e.membership!=null)v.put("training_sha",e.membership.sha256);
                d.insertOrThrow("attempts",null,v);count++;
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    public synchronized String report(String id,long now){
        if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}"))throw new IllegalArgumentException("Unknown market");
        StringBuilder s=new StringBuilder("MODEL_INPUT_AUDIT · "+ModelInputIdentity.VERSION+"\n"+id+" · последние 7 суток");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT family,model,status,count(*) FROM attempts WHERE m=? AND slot>=? AND slot<=? GROUP BY family,model,status ORDER BY family,model,status",new String[]{id,Long.toString(now-7*1440*Market.MIN),Long.toString(now)})){
            while(c.moveToNext())s.append("\n").append(c.getString(0)).append(" / ").append(c.getString(1)).append(" · ").append(c.getString(2)).append(": ").append(c.getLong(3));
        }
        try(Cursor c=getReadableDatabase().rawQuery("SELECT build,family,model,origin,status,input_sha,source_count,row_count,train,test,output_sha,training_sha FROM attempts WHERE m=? AND slot<=? ORDER BY slot DESC,observed DESC LIMIT 10",new String[]{id,Long.toString(now)})){
            while(c.moveToNext())s.append("\n\n").append(c.getString(1)).append(" ").append(c.getString(2)).append(" ").append(c.getString(4)).append(" · origin ").append(c.getLong(3)).append("\nbuild ").append(c.getString(0)).append("\ninput ").append(c.getString(5)).append(" · ").append(c.getInt(6)).append(" рынков / ").append(c.getInt(7)).append(" строк · train/test ").append(c.getInt(8)).append("/").append(c.getInt(9)).append("\noutput ").append(c.isNull(10)?"—":c.getString(10)).append("\ntraining membership ").append(c.isNull(11)?"—":c.getString(11));
        }
        return s.append("\n\nПервое наблюдение каждого статуса за минуту, не все попытки и не календарное покрытие. Отпечаток переданного OHLCV-снимка, не доказательство доступности. При наличии training membership сохраняются точные времена примеров split/fit/scored/neighbors; прежние записи остаются без них. Запись после попытки; сбой может оставить пропуск. Отдельная база не входит в .ena. Не подтверждение качества модели.").toString();
    }
}
