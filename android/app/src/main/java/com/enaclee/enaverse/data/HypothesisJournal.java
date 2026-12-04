package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import org.json.*;

/** Bounded append-only job/result registry. Registration precedes worker execution.
 * No retries on the same validation window, including FAILED/interrupted jobs. */
public final class HypothesisJournal extends SQLiteOpenHelper{
    public static final String NAME="hypothesis-research.db";public static final long COOLDOWN=6*60*Market.MIN;
    private static final int MAX_JOBS=128,MAX_QUEUE=64;private static final long MAX_BYTES=64L*1024*1024,MAX_RESULT=8L*1024*1024;
    public HypothesisJournal(Context c){this(c,NAME);}
    public HypothesisJournal(Context c,String name){super(c,name,null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE jobs(id TEXT PRIMARY KEY,market TEXT NOT NULL,scope TEXT NOT NULL,horizon INTEGER NOT NULL,begin INTEGER NOT NULL,end INTEGER NOT NULL,created INTEGER NOT NULL,protocol TEXT NOT NULL,parent TEXT,reason TEXT NOT NULL,state TEXT NOT NULL,finished INTEGER,result TEXT,sha TEXT,error TEXT)");
        d.execSQL("CREATE INDEX job_windows ON jobs(market,scope,begin,end)");
        d.execSQL("CREATE TABLE retests(id TEXT PRIMARY KEY,parent TEXT NOT NULL,market TEXT NOT NULL,scope TEXT NOT NULL,horizon INTEGER NOT NULL,after_end INTEGER NOT NULL,created INTEGER NOT NULL,reason TEXT NOT NULL,state TEXT NOT NULL,job TEXT)");
        d.execSQL("CREATE INDEX retests_pending ON retests(state,market,scope,created)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported hypothesis migration");}
    private static String hash(String s)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
    private static long scalar(SQLiteDatabase d,String q,String... args){return android.database.DatabaseUtils.longForQuery(d,q,args);}
    private static String scope(HypothesisEngine.Input in){return in.peerId!=null?"MULTI":in.hasFlow()?"FLOW":"SINGLE";}
    private static String safe(Exception e){String m=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage());return m.substring(0,Math.min(300,m.length()));}
    private static final class Job{final String id,parent,request;Job(String id,String parent,String request){this.id=id;this.parent=parent;this.request=request;}}
    private Job register(HypothesisEngine.Input in,JSONObject protocol,long now,boolean retest)throws Exception{
        ResearchDataset ds=in.own;String scope=scope(in),id=hash(protocol.toString());SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            try(Cursor c=db.rawQuery("SELECT state FROM jobs WHERE id=?",new String[]{id})){if(c.moveToFirst())throw new IOException("DUPLICATE: "+c.getString(0)+" · "+id);}
            if(scalar(db,"SELECT count(*) FROM jobs WHERE market=? AND scope=? AND begin<? AND end>?",ds.market,scope,Long.toString(ds.validationEnd),Long.toString(ds.trainEnd))>0)throw new IOException("OVERLAPPING_VALIDATION: new window required (all horizons)");
            if(scalar(db,"SELECT count(*) FROM jobs")>=MAX_JOBS||scalar(db,"SELECT coalesce(sum(length(CAST(result AS BLOB))+length(CAST(protocol AS BLOB))),0) FROM jobs WHERE result IS NOT NULL")>MAX_BYTES-MAX_RESULT)throw new IOException("Hypothesis archive quota");
            String parent=null,request=null,reason="NEW_DATA_MANUAL";
            if(retest){
                try(Cursor c=db.rawQuery("SELECT id,parent,reason,after_end,created FROM retests WHERE state='PENDING' AND market=? AND scope=? AND horizon=? ORDER BY created LIMIT 1",new String[]{ds.market,scope,Integer.toString(ds.horizon)})){
                    if(!c.moveToFirst())throw new IOException("No pending retest for this scope/horizon");
                    if(ds.trainEnd<c.getLong(3)||now-c.getLong(4)<COOLDOWN)throw new IOException("RETEST_WAITING_FOR_NEW_WINDOW_OR_COOLDOWN");
                    request=c.getString(0);parent=c.getString(1);reason=c.getString(2);
                }
            }else if(scalar(db,"SELECT count(*) FROM retests WHERE state='PENDING' AND market=? AND scope=? AND horizon=?",ds.market,scope,Integer.toString(ds.horizon))>0)throw new IOException("Pending retest: run retest, not another discovery");
            ContentValues v=new ContentValues();v.put("id",id);v.put("market",ds.market);v.put("scope",scope);v.put("horizon",ds.horizon);v.put("begin",ds.trainEnd);v.put("end",ds.validationEnd);v.put("created",now);v.put("protocol",protocol.toString());v.put("parent",parent);v.put("reason",reason);v.put("state","RUNNING");db.insertOrThrow("jobs",null,v);
            if(request!=null){ContentValues u=new ContentValues();u.put("state","RUNNING");u.put("job",id);if(db.update("retests",u,"id=? AND state='PENDING'",new String[]{request})!=1)throw new IOException("Retest claim lost");}
            db.setTransactionSuccessful();return new Job(id,parent,request);
        }finally{db.endTransaction();}
    }
    private void finish(Job job,HypothesisEngine.Input in,JSONObject result,long now,Exception failure)throws Exception{
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            ContentValues v=new ContentValues();v.put("finished",now);
            if(failure!=null){v.put("state","FAILED");v.put("error",safe(failure));}
            else{
                String payload=result.toString();if(payload.getBytes(StandardCharsets.UTF_8).length>MAX_RESULT)throw new IOException("Hypothesis result quota");
                if(scalar(db,"SELECT coalesce(sum(length(CAST(result AS BLOB))),0) FROM jobs")+payload.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Hypothesis total quota");
                v.put("state","COMPLETED");v.put("result",payload);v.put("sha",hash(payload));
            }
            if(db.update("jobs",v,"id=? AND state='RUNNING'",new String[]{job.id})!=1)throw new IOException("Job completion lost");
            if(job.request!=null){ContentValues u=new ContentValues();u.put("state",failure==null?"COMPLETED":"FAILED");db.update("retests",u,"id=? AND state='RUNNING'",new String[]{job.request});}
            if(failure==null){
                JSONArray needs=result.getJSONObject("graph").getJSONArray("needs_retest");
                if(needs.length()>0){
                    ResearchDataset ds=in.own;String scope=scope(in);String id=hash(job.id+":retest");String state=scalar(db,"SELECT count(*) FROM retests")>=MAX_QUEUE?"QUEUE_QUOTA":"PENDING";
                    if("PENDING".equals(state)){
                        ContentValues q=new ContentValues();q.put("id",id);q.put("parent",job.id);q.put("market",ds.market);q.put("scope",scope);q.put("horizon",ds.horizon);q.put("after_end",ds.validationEnd);q.put("created",now);q.put("reason","NEEDS_RETEST:"+needs.toString());q.put("state",state);db.insertOrThrow("retests",null,q);
                    }
                }
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    /** Called only by stopped maintenance (one worker). Fresh verified archive supplied by caller. */
    public synchronized String run(HypothesisEngine.Input in,boolean retest)throws Exception{
        JSONObject protocol=HypothesisEngine.protocol(in).put("build",BuildConfig.SOURCE_SHA);
        long now=System.currentTimeMillis();Job job=register(in,protocol,now,retest);
        try{
            JSONObject output=HypothesisEngine.evaluate(in);
            JSONObject expected=new JSONObject(protocol.toString());expected.remove("build");
            if(!expected.toString().equals(output.getJSONObject("protocol").toString())||output.getInt("scheduled")!=output.getJSONArray("slots").length())throw new IOException("Protocol or denominator mismatch");
            output.put("graph",ResearchGraph.hypothesisRegistry(job.id,job.parent,output,now)).put("job_id",job.id).put("parent_job",job.parent==null?JSONObject.NULL:job.parent).put("build",BuildConfig.SOURCE_SHA);
            finish(job,in,output,System.currentTimeMillis(),null);
            return HypothesisEngine.report(output)+"\n\nJob "+job.id+"\nГраф: "+output.getJSONObject("graph").getJSONArray("nodes").length()+" узлов; повторная проверка: "+output.getJSONObject("graph").getJSONArray("needs_retest");
        }catch(Exception e){try{finish(job,in,null,System.currentTimeMillis(),e);}catch(Exception ignored){e.addSuppressed(ignored);}throw e;}
    }
    /** Explicit process-restart recovery: preserve abandoned jobs, never silently rerun. */
    public synchronized void recoverInterrupted(){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            ContentValues v=new ContentValues();v.put("state","FAILED");v.put("finished",System.currentTimeMillis());v.put("error","INTERRUPTED_BEFORE_COMMIT");d.update("jobs",v,"state='RUNNING'",null);
            ContentValues r=new ContentValues();r.put("state","FAILED");d.update("retests",r,"state='RUNNING'",null);d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    public synchronized JSONObject result(String id)throws Exception{
        try(Cursor c=getReadableDatabase().rawQuery("SELECT state,result,sha FROM jobs WHERE id=?",new String[]{id})){
            if(!c.moveToFirst()||!"COMPLETED".equals(c.getString(0)))throw new IOException("No completed result");String payload=c.getString(1);if(payload==null||!hash(payload).equals(c.getString(2)))throw new IOException("Hypothesis checksum");return new JSONObject(payload);
        }
    }
    public synchronized String history(String market)throws Exception{
        SQLiteDatabase d=getReadableDatabase();StringBuilder s=new StringBuilder("L09 · Журнал исследований\n");
        try(Cursor c=d.rawQuery("SELECT id,scope,horizon,state,reason,error FROM jobs WHERE market=? ORDER BY created DESC LIMIT 12",new String[]{market})){
            while(c.moveToNext())s.append("\n").append(c.getString(0).substring(0,12)).append(" · ").append(c.getString(1)).append(" +").append(c.getInt(2)).append("м · ").append(c.getString(3)).append(" · ").append(c.getString(4)).append(c.isNull(5)?"":" · "+c.getString(5));
        }
        try(Cursor c=d.rawQuery("SELECT scope,horizon,after_end,created,state,reason FROM retests WHERE market=? ORDER BY created DESC LIMIT 12",new String[]{market})){
            while(c.moveToNext())s.append("\nПовтор: ").append(c.getString(0)).append(" +").append(c.getInt(1)).append("м · ").append(c.getString(4)).append(" · новое окно после ").append(java.time.Instant.ofEpochMilli(c.getLong(2))).append(" · cooldown до ").append(java.time.Instant.ofEpochMilli(c.getLong(3)+COOLDOWN)).append(" · ").append(c.getString(5));
        }
        return s.append("\nНикаких подтверждённых стратегий. Неудачные и незавершённые попытки сохраняются.").toString();
    }
}
