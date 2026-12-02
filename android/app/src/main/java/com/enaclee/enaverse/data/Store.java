package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import org.json.JSONArray;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.Forecast;
public final class Store extends SQLiteOpenHelper {
    public Store(Context c){super(c,"enacore7.db",null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE bars(m TEXT NOT NULL,t INTEGER NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,PRIMARY KEY(m,t)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE forecasts(m TEXT NOT NULL,origin INTEGER NOT NULL,created INTEGER NOT NULL,path TEXT NOT NULL,lo TEXT,hi TEXT,expected REAL,actual REAL,actual_at INTEGER,PRIMARY KEY(m,origin)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE paper(id INTEGER PRIMARY KEY AUTOINCREMENT,m TEXT NOT NULL,opened INTEGER NOT NULL,origin INTEGER NOT NULL,direction INTEGER NOT NULL,entry REAL NOT NULL,stop REAL NOT NULL,target REAL NOT NULL,deadline INTEGER NOT NULL,closed INTEGER,exit REAL,net REAL,reason TEXT,UNIQUE(m,origin))");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Missing non-destructive migration "+old+"->"+next);}
    public synchronized NavigableMap<Long,Market.Bar> load(String id){
        TreeMap<Long,Market.Bar> out=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,o,h,l,c,v FROM bars WHERE m=? ORDER BY t DESC LIMIT 4500",new String[]{id})){
            while(c.moveToNext()){try{Market.Bar b=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));out.put(b.t,b);}catch(IllegalArgumentException ignored){}}
        }return out;
    }
    public synchronized void write(String id,Collection<Market.Bar> bars){
        if(bars.isEmpty())return;SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{for(Market.Bar b:bars){ContentValues v=new ContentValues();v.put("m",id);v.put("t",b.t);v.put("o",b.o);v.put("h",b.h);v.put("l",b.l);v.put("c",b.c);v.put("v",b.v);d.insertWithOnConflict("bars",null,v,SQLiteDatabase.CONFLICT_IGNORE);
                ContentValues actual=new ContentValues();actual.put("actual",b.c);actual.put("actual_at",b.t+Market.MIN);
                d.update("forecasts",actual,"m=? AND origin=? AND actual IS NULL AND created < ?",new String[]{id,Long.toString(b.t-4*Market.MIN),Long.toString(b.t+Market.MIN)});
            }
            // Only memory window is capped at 4500; local closed history is retained for later research.
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private static String array(double[] a){JSONArray j=new JSONArray();for(double x:a)try{j.put(x);}catch(Exception e){throw new IllegalArgumentException(e);}return j.toString();}
    public synchronized boolean forecast(String id,Forecast.Result f,long now){
        if(!f.available()||now<f.origin||now-f.origin>30000)return false;
        ContentValues v=new ContentValues();v.put("m",id);v.put("origin",f.origin);v.put("created",now);v.put("path",array(f.median));v.put("lo",array(f.low));v.put("hi",array(f.high));v.put("expected",f.median[Forecast.H-1]);
        return getWritableDatabase().insertWithOnConflict("forecasts",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;
    }
    public synchronized String score(String id){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*),avg(abs(actual-expected)/actual*10000) FROM forecasts WHERE m=? AND actual IS NOT NULL",new String[]{id})){
            return c.moveToFirst()&&c.getInt(0)>0?String.format(Locale.US,"%d оценено · MAE %.2f bps",c.getInt(0),c.getDouble(1)):"0 оценённых прогнозов";
        }
    }
    public static final class Position{
        public final long id,opened,origin,deadline;public final String market;public final int direction;public final double entry,stop,target;
        Position(Cursor c){id=c.getLong(0);market=c.getString(1);opened=c.getLong(2);origin=c.getLong(3);direction=c.getInt(4);entry=c.getDouble(5);stop=c.getDouble(6);target=c.getDouble(7);deadline=c.getLong(8);}
    }
    public synchronized Position position(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,m,opened,origin,direction,entry,stop,target,deadline FROM paper WHERE closed IS NULL ORDER BY id LIMIT 1",null)){return c.moveToFirst()?new Position(c):null;}
    }
    public synchronized boolean open(String m,long now,long origin,int dir,double entry,double stop,double target,long deadline){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{if(position()!=null)return false;ContentValues v=new ContentValues();v.put("m",m);v.put("opened",now);v.put("origin",origin);v.put("direction",dir);v.put("entry",entry);v.put("stop",stop);v.put("target",target);v.put("deadline",deadline);
            boolean ok=d.insertWithOnConflict("paper",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1;d.setTransactionSuccessful();return ok;
        }finally{d.endTransaction();}
    }
    public synchronized void exit(long id,long now,double price,double net,String reason){ContentValues v=new ContentValues();v.put("closed",now);v.put("exit",price);v.put("net",net);v.put("reason",reason);getWritableDatabase().update("paper",v,"id=? AND closed IS NULL",new String[]{Long.toString(id)});}
    public synchronized String paperScore(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*),coalesce(sum(net),0),coalesce(sum(CASE WHEN net>0 THEN 1 ELSE 0 END),0) FROM paper WHERE closed IS NOT NULL",null)){
            return c.moveToFirst()?String.format(Locale.US,"%d сделок · %d прибыльных · %.4f USD (модель)",c.getInt(0),c.getInt(2),c.getDouble(1)):"Нет сделок";
        }
    }
}
