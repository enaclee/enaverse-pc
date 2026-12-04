package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.IOException;
/** Publication provenance is committed in the same SQLite transaction as the five prediction points.
 * This proves recorded identity/atomicity only, not complete point-in-time input availability. */
public final class PredictionProvenance {
    private PredictionProvenance(){}
    public static final long PAYLOAD_LIMIT=32L*1024*1024;
    public static final int RECORD_LIMIT=100000;
    static void create(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS prediction_membership(sha TEXT PRIMARY KEY,payload TEXT NOT NULL,bytes INTEGER NOT NULL CHECK(bytes>0)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE IF NOT EXISTS prediction_provenance(m TEXT NOT NULL,origin INTEGER NOT NULL,family TEXT NOT NULL,model TEXT NOT NULL,build TEXT NOT NULL,calculation INTEGER NOT NULL,created INTEGER NOT NULL,input_sha TEXT NOT NULL,training_sha TEXT NOT NULL,output_sha TEXT NOT NULL,source_count INTEGER NOT NULL,row_count INTEGER NOT NULL,train INTEGER NOT NULL,test INTEGER NOT NULL,PRIMARY KEY(m,origin,family)) WITHOUT ROWID");
    }
    static boolean insert(SQLiteDatabase d,String id,String family,String model,long origin,long calculated,long created,ModelInputIdentity input,TrainingMembership member,int train,int test,double anchor,double[] lo,double[] mid,double[] hi){
        if(!d.inTransaction())throw new IllegalStateException("Publication requires transaction");
        if(input==null||member==null||calculated<=0||calculated>created||!BuildConfig.SOURCE_SHA.matches("[0-9a-f]{40}")||train<0||test<0)return false;
        long count;try(Cursor c=d.rawQuery("SELECT count(*) FROM prediction_provenance",null)){c.moveToFirst();count=c.getLong(0);}
        if(count>=RECORD_LIMIT)return false;
        boolean known;
        try(Cursor c=d.rawQuery("SELECT payload FROM prediction_membership WHERE sha=?",new String[]{member.sha256})){
            known=c.moveToFirst();if(known&&!member.payload.equals(c.getString(0)))throw new IllegalStateException("Membership collision");
        }
        if(!known){
            long bytes=member.payload.length();
            try(Cursor c=d.rawQuery("SELECT coalesce(sum(bytes),0) FROM prediction_membership",null)){c.moveToFirst();if(c.getLong(0)+bytes>PAYLOAD_LIMIT)return false;}
            ContentValues v=new ContentValues();v.put("sha",member.sha256);v.put("payload",member.payload);v.put("bytes",bytes);d.insertOrThrow("prediction_membership",null,v);
        }
        ContentValues v=new ContentValues();v.put("m",id);v.put("origin",origin);v.put("family",family);v.put("model",model);v.put("build",BuildConfig.SOURCE_SHA);
        v.put("calculation",calculated);v.put("created",created);v.put("input_sha",input.sha256);v.put("training_sha",member.sha256);v.put("output_sha",ModelInputIdentity.output(anchor,lo,mid,hi));v.put("source_count",input.markets);v.put("row_count",input.rows);v.put("train",train);v.put("test",test);
        d.insertOrThrow("prediction_provenance",null,v);return true;
    }
    /** Recompute the published path fingerprint from actual points; never trust an imported hash alone. */
    static void verify(SQLiteDatabase d)throws IOException{
        try(Cursor c=d.rawQuery("SELECT count(*),coalesce(sum(bytes),0) FROM prediction_membership",null)){
            c.moveToFirst();if(c.getLong(0)>RECORD_LIMIT||c.getLong(1)>PAYLOAD_LIMIT)throw new IOException("Membership quota");
        }
        try(Cursor c=d.rawQuery("SELECT sha,payload,bytes FROM prediction_membership",null)){
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Provenance audit interrupted");
                String payload=c.getString(1);
                try{
                    if(c.getLong(2)!=payload.getBytes(java.nio.charset.StandardCharsets.UTF_8).length||!TrainingMembership.parse(payload).sha256.equals(c.getString(0)))throw new IOException("Membership payload mismatch");
                }catch(IllegalArgumentException ex){throw new IOException("Invalid membership payload",ex);}
            }
        }
        try(Cursor c=d.rawQuery("SELECT count(*) FROM prediction_provenance",null)){c.moveToFirst();if(c.getLong(0)>RECORD_LIMIT)throw new IOException("Provenance quota");}
        try(Cursor c=d.rawQuery("SELECT a.m,a.origin,a.family,a.model,a.created,a.output_sha,b.sha FROM prediction_provenance a LEFT JOIN prediction_membership b ON a.training_sha=b.sha",null)){
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Provenance audit interrupted");
                if(c.isNull(6))throw new IOException("Missing membership");
                if(!Arrays.asList("FORECAST","CSCALP").contains(c.getString(2)))throw new IOException("Unknown provenance family");
                boolean scalp="CSCALP".equals(c.getString(2));String table=scalp?"scalp_points":"forecast_points",parent=scalp?"":" JOIN forecasts f ON f.m=p.m AND f.origin=p.origin";
                String created=scalp?"p.created":"f.created",model=scalp?"p.model":"'forecast-legacy'";
                double[] lo=new double[5],mid=new double[5],hi=new double[5];double anchor=0;int n=0;
                try(Cursor q=d.rawQuery("SELECT p.h,p.anchor,p.lo,p.median,p.hi,"+created+","+model+" FROM "+table+" p"+parent+" WHERE p.m=? AND p.origin=? ORDER BY p.h",new String[]{c.getString(0),Long.toString(c.getLong(1))})){
                    while(q.moveToNext()){
                        if(n>=5||q.getInt(0)!=n+1||q.getLong(5)!=c.getLong(4)||!c.getString(3).equals(q.getString(6)))throw new IOException("Provenance point mismatch");
                        if(n==0)anchor=q.getDouble(1);else if(Double.compare(anchor,q.getDouble(1))!=0)throw new IOException("Provenance anchor mismatch");
                        lo[n]=q.getDouble(2);mid[n]=q.getDouble(3);hi[n]=q.getDouble(4);n++;
                    }
                }
                if(n!=5||!c.getString(5).equals(ModelInputIdentity.output(anchor,lo,mid,hi)))throw new IOException("Provenance output mismatch");
            }
        }
        try(Cursor c=d.rawQuery("SELECT 1 FROM prediction_membership b WHERE NOT EXISTS(SELECT 1 FROM prediction_provenance p WHERE p.training_sha=b.sha) LIMIT 1",null)){if(c.moveToFirst())throw new IOException("Orphan membership");}
    }
}
