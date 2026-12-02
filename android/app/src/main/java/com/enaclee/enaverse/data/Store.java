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
    public Store(Context c){this(c,"enacore7.db");}
    public Store(Context c,String name){super(c,name,null,2);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE bars(m TEXT NOT NULL,t INTEGER NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,PRIMARY KEY(m,t)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE forecasts(m TEXT NOT NULL,origin INTEGER NOT NULL,created INTEGER NOT NULL,path TEXT NOT NULL,lo TEXT,hi TEXT,expected REAL,actual REAL,actual_at INTEGER,PRIMARY KEY(m,origin)) WITHOUT ROWID");
        createPoints(d);
    }
    private void createPoints(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS forecast_points(m TEXT NOT NULL,origin INTEGER NOT NULL,h INTEGER NOT NULL,anchor REAL NOT NULL,median REAL NOT NULL,lo REAL NOT NULL,hi REAL NOT NULL,actual REAL,PRIMARY KEY(m,origin,h)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX IF NOT EXISTS forecast_points_due ON forecast_points(m,h,origin)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){createPoints(d);return;}throw new IllegalStateException("Missing non-destructive migration "+old+"->"+next);}
    public synchronized NavigableMap<Long,Market.Bar> load(String id){
        TreeMap<Long,Market.Bar> out=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,o,h,l,c,v FROM bars WHERE m=? ORDER BY t DESC LIMIT 4500",new String[]{id})){
            while(c.moveToNext()){try{Market.Bar b=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));out.put(b.t,b);}catch(IllegalArgumentException ignored){}}
        }return out;
    }
    public synchronized void write(String id,Collection<Market.Bar> bars){
        if(bars.isEmpty())return;SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{for(Market.Bar b:bars){ContentValues v=new ContentValues();v.put("m",id);v.put("t",b.t);v.put("o",b.o);v.put("h",b.h);v.put("l",b.l);v.put("c",b.c);v.put("v",b.v);d.insertWithOnConflict("bars",null,v,SQLiteDatabase.CONFLICT_IGNORE);
            }
            // Resolve only outstanding prospective observations, once per batch, against immutable closed bars.
            d.execSQL("UPDATE forecasts SET actual=(SELECT b.c FROM bars b WHERE b.m=forecasts.m AND b.t=forecasts.origin+240000),actual_at=origin+300000 WHERE m=? AND actual IS NULL AND created<origin+300000 AND EXISTS(SELECT 1 FROM bars b WHERE b.m=forecasts.m AND b.t=forecasts.origin+240000)",new Object[]{id});
            d.execSQL("UPDATE forecast_points SET actual=(SELECT b.c FROM bars b WHERE b.m=forecast_points.m AND b.t=forecast_points.origin+(forecast_points.h-1)*60000) WHERE m=? AND actual IS NULL AND EXISTS(SELECT 1 FROM bars b WHERE b.m=forecast_points.m AND b.t=forecast_points.origin+(forecast_points.h-1)*60000)",new Object[]{id});
            // Only memory window is capped at 4500; local closed history is retained for later research.
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private static String array(double[] a){JSONArray j=new JSONArray();for(double x:a)try{j.put(x);}catch(Exception e){throw new IllegalArgumentException(e);}return j.toString();}
    public synchronized boolean forecast(String id,Forecast.Result f,long now,double anchor){
        if(!f.available()||now<f.origin||now-f.origin>30000||!Market.positive(anchor))return false;
        ContentValues v=new ContentValues();v.put("m",id);v.put("origin",f.origin);v.put("created",now);v.put("path",array(f.median));v.put("lo",array(f.low));v.put("hi",array(f.high));v.put("expected",f.median[Forecast.H-1]);
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            if(d.insertWithOnConflict("forecasts",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1)return false;
            for(int i=0;i<Forecast.H;i++){
                ContentValues point=new ContentValues();point.put("m",id);point.put("origin",f.origin);point.put("h",i+1);point.put("anchor",anchor);point.put("median",f.median[i]);point.put("lo",f.low[i]);point.put("hi",f.high[i]);d.insertOrThrow("forecast_points",null,point);
            }
            d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    public synchronized String score(String id){
        StringBuilder s=new StringBuilder("Проверка по каждому горизонту (не калибровка)");int n=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT h,count(*),avg(abs(actual-median)/anchor*10000),avg(abs(actual-anchor)/anchor*10000),avg(CASE WHEN actual BETWEEN lo AND hi THEN 1.0 ELSE 0.0 END) FROM forecast_points WHERE m=? AND actual IS NOT NULL GROUP BY h ORDER BY h",new String[]{id})){
            while(c.moveToNext()){n++;s.append(String.format(Locale.US,"\n+%dм: n=%d · MAE %.2f / baseline %.2f bps · покрытие %.1f%%",c.getInt(0),c.getInt(1),c.getDouble(2),c.getDouble(3),100*c.getDouble(4)));}
        }
        return n==0?"0 оценённых прогнозов":s.toString();
    }
}
