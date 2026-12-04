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
    private static final int MAX_JOBS=128,MAX_QUEUE=64,CHUNK=32768;private final java.io.File location;private static final long MAX_BYTES=64L*1024*1024,MAX_RESULT=8L*1024*1024;
    public HypothesisJournal(Context c){this(c,NAME);}
    public HypothesisJournal(Context c,String name){super(c,name,null,1);location=c.getDatabasePath(name);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE jobs(id TEXT PRIMARY KEY,market TEXT NOT NULL,scope TEXT NOT NULL,horizon INTEGER NOT NULL,begin INTEGER NOT NULL,end INTEGER NOT NULL,created INTEGER NOT NULL,protocol TEXT NOT NULL,parent TEXT,reason TEXT NOT NULL,state TEXT NOT NULL,finished INTEGER,result TEXT,sha TEXT,error TEXT)");
        d.execSQL("CREATE TABLE result_chunks(job TEXT NOT NULL,part INTEGER NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(job,part)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX job_windows ON jobs(market,scope,begin,end)");
        d.execSQL("CREATE TABLE retests(id TEXT PRIMARY KEY,parent TEXT NOT NULL,market TEXT NOT NULL,scope TEXT NOT NULL,horizon INTEGER NOT NULL,after_end INTEGER NOT NULL,created INTEGER NOT NULL,reason TEXT NOT NULL,state TEXT NOT NULL,job TEXT)");
        d.execSQL("CREATE INDEX retests_pending ON retests(state,market,scope,created)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported hypothesis migration");}
    private static String hash(String s)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
    private static long scalar(SQLiteDatabase d,String q,String... args){return android.database.DatabaseUtils.longForQuery(d,q,args);}
    private static String scope(HypothesisEngine.Input in){return in.peerId!=null?"MULTI":in.hasFlow()?"FLOW":"SINGLE";}
    private static long used(SQLiteDatabase d){return scalar(d,"SELECT coalesce(sum(length(CAST(protocol AS BLOB))),0) FROM jobs")+scalar(d,"SELECT coalesce(sum(length(CAST(payload AS BLOB))),0) FROM result_chunks");}
    private static String safe(Exception e){String m=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage());return m.substring(0,Math.min(300,m.length()));}
    private static final class Job{final String id,parent,request;Job(String id,String parent,String request){this.id=id;this.parent=parent;this.request=request;}}
    private Job register(HypothesisEngine.Input in,JSONObject protocol,long now,boolean retest)throws Exception{
        ResearchDataset ds=in.own;String scope=scope(in),id=hash(protocol.toString());SQLiteDatabase db=getWritableDatabase();db.beginTransaction();
        try{
            try(Cursor c=db.rawQuery("SELECT state FROM jobs WHERE id=?",new String[]{id})){if(c.moveToFirst())throw new IOException("DUPLICATE: "+c.getString(0)+" · "+id);}
            if(scalar(db,"SELECT count(*) FROM jobs WHERE market=? AND scope=? AND begin<? AND end>?",ds.market,scope,Long.toString(ds.validationEnd),Long.toString(ds.trainEnd))>0)throw new IOException("OVERLAPPING_VALIDATION: new window required (all horizons)");
            if(scalar(db,"SELECT count(*) FROM jobs")>=MAX_JOBS||used(db)+protocol.toString().getBytes(StandardCharsets.UTF_8).length>MAX_BYTES-MAX_RESULT||location.getParentFile()==null||location.getParentFile().getUsableSpace()<128L*1024*1024+2*MAX_RESULT)throw new IOException("Hypothesis archive quota");
            String parent=null,request=null,reason="NEW_DATA_MANUAL";
            if(retest){
                try(Cursor c=db.rawQuery("SELECT id,parent,reason,after_end,created FROM retests WHERE state='PENDING' AND market=? AND scope=? AND horizon=? ORDER BY created LIMIT 1",new String[]{ds.market,scope,Integer.toString(ds.horizon)})){
                    if(!c.moveToFirst())throw new IOException("No pending retest for this scope/horizon");
                    if(ds.trainEnd<c.getLong(3)||now<c.getLong(4)||now-c.getLong(4)<COOLDOWN)throw new IOException("RETEST_WAITING_FOR_NEW_WINDOW_OR_COOLDOWN");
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
                if(used(db)+payload.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw new IOException("Hypothesis total quota");
                v.put("state","COMPLETED");v.put("sha",hash(payload));
                int part=0;for(int a=0;a<payload.length();){int b=Math.min(payload.length(),a+CHUNK);if(b<payload.length()&&Character.isHighSurrogate(payload.charAt(b-1)))b--;ContentValues chunk=new ContentValues();chunk.put("job",job.id);chunk.put("part",part++);chunk.put("payload",payload.substring(a,b));db.insertOrThrow("result_chunks",null,chunk);a=b;}
            }
            if(db.update("jobs",v,"id=? AND state='RUNNING'",new String[]{job.id})!=1)throw new IOException("Job completion lost");
            if(job.request!=null){ContentValues u=new ContentValues();u.put("state",failure==null?"COMPLETED":"FAILED");db.update("retests",u,"id=? AND state='RUNNING'",new String[]{job.request});}
            if(failure==null){
                JSONArray needs=result.getJSONObject("graph").getJSONArray("needs_retest");
                if(needs.length()>0&&job.parent==null){
                    ResearchDataset ds=in.own;String scope=scope(in);String id=hash(job.id+":retest");String state=scalar(db,"SELECT count(*) FROM retests")>=MAX_QUEUE?"QUEUE_QUOTA":"PENDING";
                    if("PENDING".equals(state)){
                        ContentValues q=new ContentValues();q.put("id",id);q.put("parent",job.id);q.put("market",ds.market);q.put("scope",scope);q.put("horizon",ds.horizon);q.put("after_end",ds.validationEnd);q.put("created",now);q.put("reason","NEEDS_RETEST:"+needs.toString());q.put("state",state);db.insertOrThrow("retests",null,q);
                    }else{ContentValues warning=new ContentValues();warning.put("error","RETEST_QUEUE_QUOTA");db.update("jobs",warning,"id=?",new String[]{job.id});}
                }
            }
            db.setTransactionSuccessful();
        }finally{db.endTransaction();}
    }
    /** Compare only the hypotheses that triggered the parent retest. Never chain more automatic jobs. */
    private JSONObject replication(Job job,JSONObject output)throws Exception{
        JSONObject out=new JSONObject();if(job.parent==null)return out;
        JSONObject previous=result(job.parent),current=output.getJSONObject("results"),prior=previous.getJSONObject("results");JSONArray requested=previous.getJSONObject("graph").getJSONArray("needs_retest");
        for(int i=0;i<requested.length();i++){
            String id=requested.getString(i);JSONObject a=prior.getJSONObject(id),b=current.getJSONObject(id);
            String state=b.getString("state");boolean comparable="NEEDS_RETEST".equals(state);
            // Unconstrained templates must also keep the sign of their fitted feature coefficient.
            int index=-1;CandidateGenerator.Template[] ts=CandidateGenerator.Template.values();for(int k=0;k<ts.length;k++)if(ts[k].id().equals(id))index=k;
            if(index<0)throw new IOException("Retest template mismatch");
            double old=previous.getJSONArray("artifacts").getJSONObject(index).getJSONObject("payload").getDouble("feature_beta"),next=output.getJSONArray("artifacts").getJSONObject(index).getJSONObject("payload").getDouble("feature_beta");
            String status=comparable&&Math.signum(old)==Math.signum(next)?"REPLICATED_DEVELOPMENT":comparable?"SIGN_CHANGED":state;
            out.put(id,new JSONObject().put("state",status).put("parent_state",a.getString("state")).put("current_state",state).put("parent_skill",a.get("incremental_skill")).put("current_skill",b.get("incremental_skill")).put("parent_beta",old).put("current_beta",next).put("promotion_allowed",false));
        }
        return out;
    }
    /** Called by stopped maintenance or existing bounded research lane. Fresh verified archive supplied by caller. */
    public synchronized String run(HypothesisEngine.Input in,boolean retest)throws Exception{return runAt(in,retest,System.currentTimeMillis());}
    // Package-private clock injection for deterministic device tests; production uses wall clock.
    synchronized String runAt(HypothesisEngine.Input in,boolean retest,long now)throws Exception{
        JSONObject protocol=HypothesisEngine.protocol(in).put("build",BuildConfig.SOURCE_SHA);
        Job job=register(in,protocol,now,retest);
        try{
            JSONObject output=HypothesisEngine.evaluate(in);
            JSONObject expected=new JSONObject(protocol.toString());expected.remove("build");
            if(!expected.toString().equals(output.getJSONObject("protocol").toString())||output.getInt("scheduled")!=output.getJSONArray("slots").length())throw new IOException("Protocol or denominator mismatch");
            output.put("replication",replication(job,output));
            output.put("graph",ResearchGraph.hypothesisRegistry(job.id,job.parent,output,now)).put("job_id",job.id).put("parent_job",job.parent==null?JSONObject.NULL:job.parent).put("build",BuildConfig.SOURCE_SHA);
            finish(job,in,output,Math.max(now,System.currentTimeMillis()),null);
            output=result(job.id);
            return HypothesisEngine.report(output)+"\n\nJob "+job.id+"\nГраф: "+output.getJSONObject("graph").getJSONArray("nodes").length()+" узлов; повторная проверка: "+output.getJSONObject("graph").getJSONArray("needs_retest")+(job.parent==null?"":"\nПовторная проверка: "+output.getJSONObject("replication"));
        }catch(Exception e){try{finish(job,in,null,Math.max(now,System.currentTimeMillis()),e);}catch(Exception ignored){e.addSuppressed(ignored);}throw e;}
    }
    /** Explicit process-restart recovery: preserve abandoned jobs, never silently rerun. */
    public synchronized void recoverInterrupted(){
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            ContentValues v=new ContentValues();v.put("state","FAILED");v.put("finished",System.currentTimeMillis());v.put("error","INTERRUPTED_BEFORE_COMMIT");d.update("jobs",v,"state='RUNNING'",null);
            ContentValues r=new ContentValues();r.put("state","FAILED");d.update("retests",r,"state='RUNNING'",null);d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    public synchronized JSONObject result(String id)throws Exception{
        SQLiteDatabase db=getReadableDatabase();String expected,manifest,parent;
        try(Cursor c=db.rawQuery("SELECT state,sha,protocol,parent FROM jobs WHERE id=?",new String[]{id})){if(!c.moveToFirst()||!"COMPLETED".equals(c.getString(0)))throw new IOException("No completed result");expected=c.getString(1);manifest=c.getString(2);parent=c.getString(3);}
        if(!hash(manifest).equals(id))throw new IOException("Protocol checksum");
        StringBuilder payload=new StringBuilder();int part=0;
        try(Cursor c=db.rawQuery("SELECT part,payload FROM result_chunks WHERE job=? ORDER BY part",new String[]{id})){
            while(c.moveToNext()){if(c.getInt(0)!=part++||c.getString(1).length()>CHUNK||payload.length()+c.getString(1).length()>MAX_RESULT)throw new IOException("Hypothesis chunk sequence/size");payload.append(c.getString(1));}
        }
        String text=payload.toString();if(part==0||text.getBytes(StandardCharsets.UTF_8).length>MAX_RESULT||!hash(text).equals(expected))throw new IOException("Hypothesis checksum");
        JSONObject out=new JSONObject(text),p=new JSONObject(manifest);String build=p.getString("build");p.remove("build");
        if((parent==null?!out.isNull("parent_job"):!parent.equals(out.getString("parent_job")))||!id.equals(out.getString("job_id"))||!build.equals(out.getString("build"))||!p.toString().equals(out.getJSONObject("protocol").toString())||out.getInt("scheduled")!=out.getJSONArray("slots").length())throw new IOException("Hypothesis report binding");
        return out;
    }
    public static final class Pending{
        public final String scope;public final int horizon;public final long afterEnd,created;
        Pending(String scope,int horizon,long afterEnd,long created){this.scope=scope;this.horizon=horizon;this.afterEnd=afterEnd;this.created=created;}
    }
    public synchronized Pending pending(String market){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT scope,horizon,after_end,created FROM retests WHERE market=? AND state='PENDING' ORDER BY created LIMIT 1",new String[]{market})){
            return c.moveToFirst()?new Pending(c.getString(0),c.getInt(1),c.getLong(2),c.getLong(3)):null;
        }
    }
    public synchronized String latest(String market)throws Exception{
        String id;try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM jobs WHERE market=? AND state='COMPLETED' ORDER BY created DESC LIMIT 1",new String[]{market})){if(!c.moveToFirst())return "Нет завершённых исследований";id=c.getString(0);}
        return HypothesisEngine.report(result(id))+"\nПроверенный архив: "+id;
    }
    /** Read-only summaries of immutable reports, preserving rejected and incomplete jobs. */
    public synchronized JSONArray workspaceRows(String market)throws Exception{
        JSONArray rows=new JSONArray();List<String> ids=new ArrayList<>();SQLiteDatabase d=getReadableDatabase();
        try(Cursor c=d.rawQuery("SELECT id,scope,horizon,state,created,begin,end,reason,error FROM jobs WHERE market=? ORDER BY created DESC LIMIT 12",new String[]{market})){
            while(c.moveToNext()){String id=c.getString(0);ids.add(id);rows.put(new JSONObject().put("id",id).put("kind","hypothesis").put("scope",c.getString(1)).put("horizon",c.getInt(2)).put("state",c.getString(3)).put("created",c.getLong(4)).put("start",c.getLong(5)).put("end",c.getLong(6)).put("reason",c.getString(7)).put("error",c.isNull(8)?JSONObject.NULL:c.getString(8)));}
        }
        for(int i=0;i<rows.length();i++){JSONObject row=rows.getJSONObject(i);if(!"COMPLETED".equals(row.getString("state")))continue;try{JSONObject verified=result(ids.get(i));row.put("protocol",verified.getJSONObject("protocol")).put("metrics",verified.getJSONObject("results")).put("scheduled",verified.getInt("scheduled")).put("build",verified.getString("build")).put("replication",verified.opt("replication")).put("limits",verified.getString("limits"));}catch(Exception e){row.put("state","EVIDENCE_UNAVAILABLE").put("error",e.getClass().getSimpleName());}}
        return rows;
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
