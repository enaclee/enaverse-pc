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
import static com.enaclee.enaverse.core.Market.MIN;

/** Separate local lifecycle registry. Production publication is deliberately NOT connected.
 * A candidate is frozen before prospective collection. Missing slots are never backfilled. */
public final class ModelLifecycle extends SQLiteOpenHelper{
    public static final String NAME="model-lifecycle.db";
    public static final long STEP=ChampionChallenger.FORWARD_STEP,GRACE=ChampionChallenger.FORWARD_GRACE;
    public static final int SLOTS=ChampionChallenger.FORWARD_SLOTS,MAX_CANDIDATES=32,CHUNK=32768,MAX_REPORT=4*1024*1024;
    private static final long DISK_RESERVE=128L*1024*1024;
    private final File location;private final Context app;
    public ModelLifecycle(Context c){this(c,NAME);}
    public ModelLifecycle(Context c,String name){super(c,name,null,1);app=c.getApplicationContext();location=c.getDatabasePath(name);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE candidates(id TEXT PRIMARY KEY,market TEXT NOT NULL,horizon INTEGER NOT NULL,build TEXT NOT NULL,created INTEGER NOT NULL,train_start INTEGER NOT NULL,validation_end INTEGER NOT NULL,protocol TEXT NOT NULL,artifact TEXT,report_sha TEXT,state TEXT NOT NULL,error TEXT)");
        d.execSQL("CREATE TABLE evidence(id TEXT NOT NULL,kind TEXT NOT NULL,part INTEGER NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(id,kind,part)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE qualifications(candidate TEXT PRIMARY KEY,start INTEGER NOT NULL,end INTEGER NOT NULL,state TEXT NOT NULL,sha TEXT,error TEXT)");
        d.execSQL("CREATE TABLE cohorts(id TEXT PRIMARY KEY,candidate TEXT NOT NULL UNIQUE,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,state TEXT NOT NULL,seal_sha TEXT,comparator TEXT,revision INTEGER NOT NULL)");
        d.execSQL("CREATE TABLE observations(cohort TEXT NOT NULL,origin INTEGER NOT NULL,payload TEXT NOT NULL,sha TEXT NOT NULL,PRIMARY KEY(cohort,origin)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE confirmations(cohort TEXT NOT NULL,origin INTEGER NOT NULL,confirmed INTEGER NOT NULL,PRIMARY KEY(cohort,origin)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE retrain_requests(id TEXT PRIMARY KEY,market TEXT NOT NULL,horizon INTEGER NOT NULL,created INTEGER NOT NULL,after_end INTEGER NOT NULL,reason TEXT NOT NULL,state TEXT NOT NULL,candidate TEXT)");
        d.execSQL("CREATE TABLE champions(market TEXT NOT NULL,horizon INTEGER NOT NULL,candidate TEXT NOT NULL,revision INTEGER NOT NULL,previous TEXT,PRIMARY KEY(market,horizon)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE events(seq INTEGER PRIMARY KEY,id TEXT NOT NULL,at INTEGER NOT NULL,kind TEXT NOT NULL,detail TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported lifecycle migration");}
    private static String hash(String s)throws GeneralSecurityException{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
    private static long scalar(SQLiteDatabase d,String q,String... a){return android.database.DatabaseUtils.longForQuery(d,q,a);}
    private static void event(SQLiteDatabase d,String id,String kind,String detail,long at){
        java.io.File disk=new java.io.File(d.getPath()).getAbsoluteFile().getParentFile();
        if(!DeviceBudget.hasSpace(disk,DISK_RESERVE,0))throw new IllegalStateException("Lifecycle storage reserve");
        ContentValues v=new ContentValues();v.put("id",id);v.put("at",at);v.put("kind",kind);v.put("detail",detail);d.insertOrThrow("events",null,v);
    }
    private void budget(SQLiteDatabase d,long add){
        if(!DeviceBudget.hasSpace(location.getParentFile(),DISK_RESERVE,add))throw new IllegalStateException("Lifecycle storage reserve");
    }
    private String save(SQLiteDatabase d,String id,String kind,JSONObject report)throws Exception{
        String raw=report.toString();int bytes=raw.getBytes(StandardCharsets.UTF_8).length;if(bytes>MAX_REPORT)throw new IOException("Report quota");budget(d,bytes);
        int part=0;for(int a=0;a<raw.length();){int b=Math.min(raw.length(),a+CHUNK);if(b<raw.length()&&Character.isHighSurrogate(raw.charAt(b-1)))b--;ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("part",part++);v.put("payload",raw.substring(a,b));d.insertOrThrow("evidence",null,v);a=b;}
        return hash(raw);
    }
    private JSONObject read(SQLiteDatabase d,String id,String kind,String sha)throws Exception{
        StringBuilder s=new StringBuilder();int part=0;try(Cursor c=d.rawQuery("SELECT part,payload FROM evidence WHERE id=? AND kind=? ORDER BY part",new String[]{id,kind})){
            while(c.moveToNext()){String p=c.getString(1);if(c.getInt(0)!=part++||p.length()>CHUNK||s.length()+p.length()>MAX_REPORT)throw new IOException("Evidence chunks");s.append(p);}
        }
        String raw=s.toString();if(part==0||raw.getBytes(StandardCharsets.UTF_8).length>MAX_REPORT||!hash(raw).equals(sha))throw new IOException("Evidence checksum");return new JSONObject(raw);
    }
    public synchronized String train(DatasetArchive.Verified v)throws Exception{return train(v,null);}
    public synchronized String train(DatasetArchive.Verified v,String request)throws Exception{
        return train(v.dataset,v.sha256,request,null);
    }
    private static String developmentConflict(SQLiteDatabase d,String market,int horizon,long from,long until){
        String end=Long.toString(until),begin=Long.toString(from);
        if(scalar(d,"SELECT count(*) FROM candidates WHERE market=? AND horizon=? AND train_start<? AND validation_end>?",market,Integer.toString(horizon),end,begin)>0)return "BLOCKED_TRAIN_OVERLAP";
        // Android binds rawQuery selection arguments as TEXT. Cast the boundary explicitly
        // because a SQLite arithmetic expression loses the column's INTEGER affinity.
        if(scalar(d,"SELECT count(*) FROM qualifications q JOIN candidates a ON q.candidate=a.id WHERE a.market=? AND q.start<CAST(? AS INTEGER)+360000 AND q.end>?",market,end,begin)>0)return "BLOCKED_OOS_OVERLAP";
        if(scalar(d,"SELECT count(*) FROM cohorts q JOIN candidates a ON q.candidate=a.id WHERE a.market=? AND q.start<CAST(? AS INTEGER)+360000 AND q.end>?",market,end,begin)>0)return "BLOCKED_SHADOW_OVERLAP";
        return null;
    }
    private static final class ReservationConflict extends IOException{
        final String code;
        ReservationConflict(String code){super(code);this.code=code;}
    }
    private String train(ResearchDataset ds,String sha,String request,File archiveAfterClaim)throws Exception{
        JSONObject protocol=LifecycleStudy.protocol(ds,sha,request!=null).put("build",BuildConfig.SOURCE_SHA);String id;long now=System.currentTimeMillis();SQLiteDatabase d=getWritableDatabase();
        if(ds.frozen>now)throw new IOException("Dataset frozen in future");
        try(HoldoutRegistry held=new HoldoutRegistry(app,HoldoutRegistry.NAME)){
            if(held.overlaps(ds.market,ds.start,ds.validationEnd))throw new ReservationConflict("BLOCKED_TEST_OVERLAP");
        }
        d.beginTransaction();try{
            String conflict=developmentConflict(d,ds.market,ds.horizon,ds.start,ds.validationEnd);
            if(conflict!=null)throw new ReservationConflict(conflict);
            if(request!=null){
                Retrain r=readRequest(d,request,"PENDING",null);
                if(!r.accepts(ds,now))throw new IOException("Dataset differs from the frozen adaptive request");
                if(scalar(d,"SELECT count(*) FROM events WHERE id=? AND kind='AUTO_ADAPTIVE_REQUEST'",request)>0){
                    if(archiveAfterClaim==null||!automatic(r))throw new IOException("Automatic request identity mismatch");
                }
                protocol.put("adaptive_request",r.binding());
            }
            id=hash(protocol.toString());
            // Candidate history is durable; the fixed forward protocol and overlap rules remain.
            budget(d,MAX_REPORT);ContentValues a=new ContentValues();a.put("id",id);a.put("market",ds.market);a.put("horizon",ds.horizon);a.put("build",BuildConfig.SOURCE_SHA);a.put("created",now);a.put("train_start",ds.start);a.put("validation_end",ds.validationEnd);a.put("protocol",protocol.toString());a.put("state","TRAINING");d.insertOrThrow("candidates",null,a);if(request!=null){ContentValues q=new ContentValues();q.put("state","RUNNING");q.put("candidate",id);if(d.update("retrain_requests",q,"id=? AND state='PENDING'",new String[]{request})!=1)throw new IOException("Retrain claim race");}event(d,id,"REGISTERED",sha,now);d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        try{
            // Claim and content identity are durable before publishing a file. A crash consumes
            // the reservation under recoverInterrupted(), never another freeze of this request.
            if(archiveAfterClaim!=null){
                File saved=DatasetArchive.save(archiveAfterClaim,ds);
                DatasetArchive.Verified verified=DatasetArchive.open(archiveAfterClaim,saved.getName());
                if(!sha.equals(verified.sha256))throw new IOException("Adaptive archive identity changed");
                ds=verified.dataset;
            }
            JSONObject report=LifecycleStudy.evaluate(ds,sha,request!=null);
            if(!report.isNull("artifact")){RidgeReturnModel.Fitted fit=LifecycleStudy.verifyTraining(report);report.put("calibration",LifecycleQualification.calibration(report,fit));if("SHADOW_ELIGIBLE_RESEARCH".equals(report.getString("state")))report.put("state","FROZEN_DEVELOPMENT_CALIBRATOR".equals(report.getJSONObject("calibration").getString("state"))?"OOS_PENDING":"CALIBRATION_INSUFFICIENT");}JSONObject expected=new JSONObject(protocol.toString());expected.remove("build");
            if(expected.has("adaptive_request"))report.put("adaptive_request",expected.remove("adaptive_request"));
            if(!expected.toString().equals(report.getJSONObject("protocol").toString()))throw new IOException("Protocol mismatch");
            if("OOS_PENDING".equals(report.getString("state"))&&System.currentTimeMillis()>=LifecycleQualification.startAfter(now))report.put("state","OOS_REGISTRATION_TOO_LATE");
            d.beginTransaction();try{
                if("OOS_PENDING".equals(report.getString("state"))){
                    long start=LifecycleQualification.startAfter(now),end=start+LifecycleQualification.SPAN;
                    if(System.currentTimeMillis()>=start)report.put("state","OOS_REGISTRATION_TOO_LATE");
                    else if(reserved(d,ds.market,start-6*MIN,end,id))report.put("state","OOS_WINDOW_CONFLICT");
                    else{
                        ContentValues q=new ContentValues();q.put("candidate",id);q.put("start",start);q.put("end",end);q.put("state","RESERVED");d.insertOrThrow("qualifications",null,q);
                        report.put("oos_start",start).put("oos_end",end);event(d,id,"OOS_PRECOMMITTED",start+":"+end,System.currentTimeMillis());
                    }
                }
                ContentValues a=new ContentValues();a.put("state",report.getString("state"));a.put("report_sha",save(d,id,"TRAIN",report));if(!report.isNull("artifact"))a.put("artifact",report.getJSONObject("artifact").toString());
                if(d.update("candidates",a,"id=? AND state='TRAINING'",new String[]{id})!=1)throw new IOException("Candidate state changed");if(request!=null){ContentValues q=new ContentValues();q.put("state","COMPLETED");if(d.update("retrain_requests",q,"id=? AND state='RUNNING'",new String[]{request})!=1)throw new IOException("Adaptive request completion race");}event(d,id,"TRAIN_RESULT",report.getString("state"),System.currentTimeMillis());d.setTransactionSuccessful();
            }finally{d.endTransaction();}
            return "L10 · "+id+"\n"+report.getString("state")+"\nMAE "+report.get("mae")+" / persistence "+report.get("zero_mae")+" / median "+report.get("median_mae")+"\nОценено "+report.getInt("scored")+"/"+report.getInt("scheduled")+calibrationSummary(report)+"\nИсторический экран, не независимый OOS.";
        }catch(Exception e){ContentValues a=new ContentValues();a.put("state","FAILED");a.put("error",e.getClass().getSimpleName());d.beginTransaction();try{d.update("candidates",a,"id=? AND state='TRAINING'",new String[]{id});if(request!=null){ContentValues q=new ContentValues();q.put("state","FAILED");d.update("retrain_requests",q,"id=? AND state='RUNNING'",new String[]{request});}d.setTransactionSuccessful();}finally{d.endTransaction();}throw e;}
    }
    private static String calibrationSummary(JSONObject report)throws JSONException{
        if(report.isNull("calibration"))return "\nКалибровка: модель не обучена.";
        JSONObject c=report.getJSONObject("calibration");
        String text="\nКалибровка интервала: "+("FROZEN_DEVELOPMENT_CALIBRATOR".equals(c.getString("state"))?"зафиксирована для исследования":"недостаточно доказательств")+" · n="+c.getInt("n");
        if(!c.isNull("fit"))text+=" · расширение "+String.format(java.util.Locale.US,"%.3f",c.getJSONObject("fit").getDouble("expansion_bps"))+" б.п.";
        return text+"\nЦель покрытия отдельного горизонта 80%; фактическое будущее покрытие пока не подтверждено.";
    }
    public synchronized void recoverInterrupted(){ContentValues a=new ContentValues();a.put("state","FAILED");a.put("error","INTERRUPTED_BEFORE_COMMIT");SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{d.update("candidates",a,"state='TRAINING' OR state='OOS_RUNNING'",null);d.update("qualifications",a,"state='RUNNING'",null);ContentValues r=new ContentValues();r.put("state","FAILED");d.update("retrain_requests",r,"state='RUNNING'",null);d.setTransactionSuccessful();}finally{d.endTransaction();}}
    private RidgeReturnModel.Fitted artifact(SQLiteDatabase d,String id)throws Exception{
        try(Cursor c=d.rawQuery("SELECT artifact,protocol FROM candidates WHERE id=?",new String[]{id})){
            if(!c.moveToFirst()||c.isNull(0)||!hash(c.getString(1)).equals(id))throw new IOException("Candidate artifact unavailable");
            JSONObject p=new JSONObject(c.getString(1));
            if(p.has("adaptive_request")){
                JSONObject bound=p.getJSONObject("adaptive_request");
                Retrain trigger=readRequest(d,bound.getString("id"),"COMPLETED",id);
                if(!bound.toString().equals(trigger.binding().toString()))
                    throw new IOException("Adaptive request replay mismatch");
            }
            RidgeReturnModel.Fitted f=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(new JSONObject(c.getString(0)));
            if(!LifecycleStudy.VERSION.equals(p.getString("version"))||!p.getString("market").equals(f.market)||p.getInt("horizon")!=f.horizon||!p.getString("dataset_sha").equals(f.datasetSha)||p.getLong("train_end")!=f.cutoff||p.getInt("embargo")!=f.embargo)throw new IOException("Artifact scope mismatch");return f;
        }
    }
    /** Read-only explicit local reproducibility check, never a new fit candidate or OOS admission. */
    public synchronized String verifyLatestTraining(File datasets,String market,int horizon)throws Exception{
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||horizon<1||horizon>5)throw new IllegalArgumentException("Invalid research scope");
        SQLiteDatabase d=getReadableDatabase();String id,state,build,rawProtocol;
        try(Cursor c=d.rawQuery("SELECT id,state,build,protocol FROM candidates WHERE market=? AND horizon=? AND artifact IS NOT NULL AND report_sha IS NOT NULL ORDER BY created DESC,id DESC LIMIT 1",new String[]{market,Integer.toString(horizon)})){
            if(!c.moveToFirst())return "Нет сохранённой модели для проверки.";
            id=c.getString(0);state=c.getString(1);build=c.getString(2);rawProtocol=c.getString(3);
        }
        if(!hash(rawProtocol).equals(id))throw new IOException("Candidate protocol identity mismatch");
        JSONObject registered=new JSONObject(rawProtocol);
        if(!market.equals(registered.getString("market"))||horizon!=registered.getInt("horizon")||!build.equals(registered.getString("build")))throw new IOException("Candidate registry scope mismatch");
        registered.remove("build");
        JSONObject adaptive=registered.has("adaptive_request")?registered.getJSONObject("adaptive_request"):null;
        registered.remove("adaptive_request");
        RidgeReturnModel.Fitted stored=artifact(d,id);JSONObject report=trainingReport(d,id);
        if(!registered.toString().equals(report.getJSONObject("protocol").toString()))throw new IOException("Training report protocol mismatch");
        DatasetArchive.Verified source=verifyDevelopment(datasets,stored,report);
        if(adaptive!=null){
            Retrain trigger=readRequest(d,adaptive.getString("id"),"COMPLETED",id);
            if(!adaptive.toString().equals(trigger.binding().toString()) ||
                !adaptive.toString().equals(report.getJSONObject("adaptive_request").toString()) ||
                !trigger.accepts(source.dataset,source.dataset.frozen))throw new IOException("Adaptive request replay mismatch");
        }else if(report.has("adaptive_request"))throw new IOException("Unregistered adaptive request");
        return "Локальная воспроизводимость подтверждена\nРынок: "+market+" · +"+horizon+"м\nСостояние: "+state+"\nИсходная сборка: "+build+"\nКандидат: "+id+"\nДатасет SHA-256: "+source.sha256+"\nМодель SHA-256: "+stored.sha256()+"\nОбучающих примеров: "+stored.n+"\nПроверены архив, протокол, точное членство TRAIN, параметры, VALIDATION и локальная калибровка. Сборка проверки: "+BuildConfig.SOURCE_SHA+"\nНе проверяет прибыльность, независимый OOS или production; указатель модели не изменён.";
    }
    /** One deterministic source replay, not two independent fits of identical training rows. */
    private static DatasetArchive.Verified verifyDevelopment(File datasets,RidgeReturnModel.Fitted stored,JSONObject report)throws Exception{
        DatasetArchive.Verified source=DatasetArchive.open(datasets,"dataset-"+stored.datasetSha+".end");
        JSONObject reproduced=LifecycleStudy.evaluate(source.dataset,source.sha256,report.has("adaptive_request"));
        if(reproduced.isNull("artifact"))throw new IOException("Source cannot reproduce fitted model");
        RidgeReturnModel.Fitted rebuilt=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(reproduced.getJSONObject("artifact"));
        if(!stored.sha256().equals(rebuilt.sha256()))throw new IOException("Stored artifact differs from reconstructed training");
        // State alone may be changed by lifecycle reservation results.
        for(Iterator<String> keys=reproduced.keys();keys.hasNext();){
            String key=keys.next();if("state".equals(key))continue;
            if(!report.has(key)||!new JSONObject().put("v",reproduced.get(key)).toString().equals(new JSONObject().put("v",report.get(key)).toString()))throw new IOException("Development evidence mismatch: "+key);
        }
        JSONObject calibration=LifecycleQualification.calibration(reproduced,rebuilt);
        if(!calibration.toString().equals(report.getJSONObject("calibration").toString()))throw new IOException("Calibration reproducibility mismatch");
        return source;
    }
    private File datasets(){return new File(app.getFilesDir(),"research-datasets");}
    private JSONObject trainingReport(SQLiteDatabase d,String id)throws Exception{
        try(Cursor c=d.rawQuery("SELECT report_sha FROM candidates WHERE id=?",new String[]{id})){if(!c.moveToFirst()||c.isNull(0))throw new IOException("Missing training report");return read(d,id,"TRAIN",c.getString(0));}
    }
    private double expansion(SQLiteDatabase d,String id,RidgeReturnModel.Fitted model)throws Exception{return LifecycleQualification.expansion(LifecycleQualification.verifyCalibration(trainingReport(d,id),model),model);}
    /** Exclusive lifecycle evaluation ranges across horizons and builds for a market. */
    private static boolean reserved(SQLiteDatabase d,String market,long begin,long end,String except){
        String[] a={market,except,Long.toString(end),Long.toString(begin)};
        return scalar(d,"SELECT count(*) FROM qualifications q JOIN candidates c ON q.candidate=c.id WHERE c.market=? AND c.id<>? AND q.start<CAST(? AS INTEGER)+360000 AND q.end>?",a)>0||
            scalar(d,"SELECT count(*) FROM cohorts q JOIN candidates c ON q.candidate=c.id WHERE c.market=? AND c.id<>? AND q.start<CAST(? AS INTEGER)+360000 AND q.end>?",a)>0||
            scalar(d,"SELECT count(*) FROM candidates c WHERE c.market=? AND c.id<>? AND c.train_start<? AND c.validation_end>?",a)>0;
    }
    public synchronized String qualify(Store store,String market,int horizon)throws Exception{
        return qualify(store,market,horizon,null);
    }
    synchronized String qualify(Store store,String market,int horizon,String expectedId)throws Exception{
        if(expectedId!=null&&!automaticCandidate(expectedId))throw new IOException("Automatic request identity mismatch");
        SQLiteDatabase d=getWritableDatabase();String id;long registered;long now=System.currentTimeMillis();
        try(Cursor c=d.rawQuery("SELECT id,created FROM candidates WHERE market=? AND horizon=? AND build=? AND state='OOS_PENDING' AND (?='' OR id=?) ORDER BY created DESC,id LIMIT 1",new String[]{market,Integer.toString(horizon),BuildConfig.SOURCE_SHA,expectedId==null?"":expectedId,expectedId==null?"":expectedId})){if(!c.moveToFirst())throw new IOException("No candidate awaiting OOS");id=c.getString(0);registered=c.getLong(1);}
        long start=LifecycleQualification.startAfter(registered),end=start+LifecycleQualification.SPAN;if(now<end+LifecycleQualification.GRACE)throw new IOException("OOS window matures at "+java.time.Instant.ofEpochMilli(end+LifecycleQualification.GRACE));
        RidgeReturnModel.Fitted model=artifact(d,id);JSONObject training=trainingReport(d,id);verifyDevelopment(datasets(),model,training);JSONObject cal=LifecycleQualification.verifyCalibration(training,model);
        try(HoldoutRegistry held=new HoldoutRegistry(app,HoldoutRegistry.NAME)){held.requireUnused(market,start-6*MIN,end);}
        d.beginTransaction();try{
            budget(d,MAX_REPORT);ContentValues r=new ContentValues();r.put("state","RUNNING");if(d.update("qualifications",r,"candidate=? AND start=? AND end=? AND state='RESERVED'",new String[]{id,Long.toString(start),Long.toString(end)})!=1)throw new IOException("Missing precommitted OOS reservation");
            ContentValues a=new ContentValues();a.put("state","OOS_RUNNING");if(d.update("candidates",a,"id=? AND state='OOS_PENDING'",new String[]{id})!=1)throw new IOException("OOS reservation race");event(d,id,"OOS_RESERVED",Long.toString(start),now);d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        try{
            JSONObject report=LifecycleQualification.evaluate(model,cal,registered,start,end,now,store.lifecycleRows(market,start-6*MIN,end));
            d.beginTransaction();try{String sha=save(d,id,"OOS",report);ContentValues q=new ContentValues();q.put("state","SEALED");q.put("sha",sha);if(d.update("qualifications",q,"candidate=? AND state='RUNNING'",new String[]{id})!=1)throw new IOException("OOS seal race");
                ContentValues a=new ContentValues();a.put("state",report.getString("state"));if(d.update("candidates",a,"id=? AND state='OOS_RUNNING'",new String[]{id})!=1)throw new IOException("OOS candidate race");event(d,id,"OOS_SEALED",sha,System.currentTimeMillis());d.setTransactionSuccessful();
            }finally{d.endTransaction();}
            return report.getString("state")+"\nОценено "+report.getInt("scored")+"/"+report.getInt("scheduled")+"\nMAE "+report.get("mae")+" / "+report.get("zero_mae")+"\nПокрытие "+report.get("coverage")+"\n"+report.getString("limits");
        }catch(Exception e){d.beginTransaction();try{ContentValues a=new ContentValues();a.put("state","FAILED");a.put("error",e.getClass().getSimpleName());d.update("candidates",a,"id=? AND state='OOS_RUNNING'",new String[]{id});d.update("qualifications",a,"candidate=? AND state='RUNNING'",new String[]{id});d.setTransactionSuccessful();}finally{d.endTransaction();}throw e;}
    }
    private JSONObject qualification(SQLiteDatabase d,String id,RidgeReturnModel.Fitted model)throws Exception{
        try(Cursor c=d.rawQuery("SELECT q.sha,q.start,q.end,c.created FROM qualifications q JOIN candidates c ON c.id=q.candidate WHERE q.candidate=? AND q.state='SEALED'",new String[]{id})){
            if(!c.moveToFirst())throw new IOException("OOS not sealed");JSONObject r=read(d,id,"OOS",c.getString(0));
            if(!model.sha256().equals(r.getString("artifact_sha"))||r.getLong("start")!=c.getLong(1)||r.getLong("end")!=c.getLong(2)||!"OOS_RESEARCH_ELIGIBLE".equals(r.getString("state")))throw new IOException("OOS qualification failed");
            JSONObject cal=LifecycleQualification.verifyCalibration(trainingReport(d,id),model);
            if(!cal.toString().equals(r.getJSONObject("calibration").toString()))throw new IOException("OOS calibration identity mismatch");
            LifecycleQualification.verifySealedReplay(model,cal,c.getLong(3),System.currentTimeMillis(),r);return r;
        }
    }
    public static final class Plan{
        public final String id,candidate,market,build,comparator;public final int horizon;public final long start,end,revision;
        Plan(String id,String candidate,String market,String build,int h,long start,long end,String comparator,long revision){this.id=id;this.candidate=candidate;this.market=market;this.build=build;horizon=h;this.start=start;this.end=end;this.comparator=comparator;this.revision=revision;}
        public boolean slot(long o){return o>=start&&o<end&&o%STEP==0;}
    }
    public synchronized Plan plan(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT c.id,c.candidate,a.market,a.build,a.horizon,c.start,c.end,c.comparator,c.revision FROM cohorts c JOIN candidates a ON a.id=c.candidate WHERE c.state='COLLECTING' ORDER BY c.registered LIMIT 1",null)){
            return c.moveToFirst()?new Plan(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4),c.getLong(5),c.getLong(6),c.getString(7),c.getLong(8)):null;
        }
    }
    public synchronized int observedCount(Plan p){
        return p==null?0:(int)scalar(getReadableDatabase(),"SELECT count(*) FROM observations WHERE cohort=?",p.id);
    }
    private static final String RECEIPTS="SELECT o.origin,o.payload,o.sha,c.confirmed FROM observations o "+
        "LEFT JOIN confirmations c ON c.cohort=o.cohort AND c.origin=o.origin WHERE o.cohort=?";
    private static String receiptState(Plan p,Cursor c){
        long origin=c.getLong(0),confirmed=c.getLong(3);
        try{
            String raw=c.getString(1);
            if(!p.slot(origin)||!hash(raw).equals(c.getString(2)))return "INVALID";
            JSONObject o=new JSONObject(raw);
            if(!p.id.equals(o.getString("cohort"))||origin!=o.getLong("origin"))return "INVALID";
            long decision=o.getLong("decision"),completed=o.getLong("completed");
            if(decision<origin+5000||completed<decision||confirmed<completed||confirmed>origin+30000)return "UNCONFIRMED";
            if(!"ISSUED".equals(o.getString("state")))return "ABSTAINED";
            return ForecastDecisionGate.quantiles(vec(o.getJSONArray("prediction")))?"CONFIRMED":"INVALID";
        }catch(JSONException|IllegalArgumentException|GeneralSecurityException ex){return "INVALID";}
    }
    public synchronized String observationState(Plan p,long origin){
        if(p==null||!p.slot(origin))return "OUTSIDE_PLAN";
        try(Cursor c=getReadableDatabase().rawQuery(RECEIPTS+" AND o.origin=?",new String[]{p.id,Long.toString(origin)})){
            return c.moveToFirst()?receiptState(p,c):"UNOBSERVED";
        }
    }
    /** Receipt accounting only. Input verification and target evaluation belong to seal(). */
    public synchronized int confirmedPredictions(Plan p){
        if(p==null)return 0;
        int n=0;
        try(Cursor c=getReadableDatabase().rawQuery(RECEIPTS+" AND c.confirmed IS NOT NULL",new String[]{p.id})){
            while(c.moveToNext())if("CONFIRMED".equals(receiptState(p,c)))n++;
        }
        return n;
    }
    public synchronized String register(String market,int h)throws Exception{
        return register(market,h,null);
    }
    synchronized String register(String market,int h,String expectedId)throws Exception{
        if(expectedId!=null&&!automaticCandidate(expectedId))throw new IOException("Automatic request identity mismatch");
        long now=System.currentTimeMillis();SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            if(plan()!=null)throw new IOException("Existing unsealed shadow cohort");
            String id,reportSha;try(Cursor c=d.rawQuery("SELECT id,report_sha FROM candidates WHERE market=? AND horizon=? AND state='OOS_RESEARCH_ELIGIBLE' AND build=? AND (?='' OR id=?) ORDER BY created DESC,id LIMIT 1",new String[]{market,Integer.toString(h),BuildConfig.SOURCE_SHA,expectedId==null?"":expectedId,expectedId==null?"":expectedId})){if(!c.moveToFirst())throw new IOException("No OOS-qualified candidate in current build");id=c.getString(0);reportSha=c.getString(1);}
            JSONObject r=read(d,id,"TRAIN",reportSha);RidgeReturnModel.Fitted f=artifact(d,id);if(!LifecycleStudy.verifyTraining(r).sha256().equals(f.sha256())||!"OOS_PENDING".equals(r.getString("state"))||!f.sha256().equals(r.getJSONObject("artifact").getString("sha256")))throw new IOException("Train evidence mismatch");
            verifyDevelopment(datasets(),f,r);JSONObject oos=qualification(d,id,f);long start=(now/STEP+2)*STEP,end=start+SLOTS*STEP;if(start-6*MIN<oos.getLong("end")||reserved(d,market,start-6*MIN,end,id))throw new IOException("Shadow overlaps reserved evaluation or development");Champion reference=champion(d,market,h);if(reference.id!=null)artifact(d,reference.id);String cohort=hash(id+":"+start+":"+end+":"+reference.id+":"+reference.revision);
            ContentValues a=new ContentValues();a.put("id",cohort);a.put("candidate",id);a.put("registered",now);a.put("start",start);a.put("end",end);a.put("state","COLLECTING");a.put("comparator",reference.id);a.put("revision",reference.revision);d.insertOrThrow("cohorts",null,a);
            ContentValues u=new ContentValues();u.put("state","SHADOW_PENDING");if(d.update("candidates",u,"id=? AND state='OOS_RESEARCH_ELIGIBLE'",new String[]{id})!=1)throw new IOException("Candidate race");
            event(d,id,"SHADOW_REGISTERED",cohort,now);d.setTransactionSuccessful();return "14 суток · 672 окна · "+market+" +"+h+"м\n"+java.time.Instant.ofEpochMilli(start)+" — "+java.time.Instant.ofEpochMilli(end)+"\nФиксированная версия; без торговых операций.";
        }finally{d.endTransaction();}
    }
    private static final class Frozen{
        final String cohort;final RidgeReturnModel.Fitted model,comparator;final double expansion;
        Frozen(String c,RidgeReturnModel.Fitted m,RidgeReturnModel.Fitted p,double e){cohort=c;model=m;comparator=p;expansion=e;}
    }
    private Frozen frozen;
    private Frozen frozen(SQLiteDatabase d,Plan p)throws Exception{
        if(frozen!=null&&frozen.cohort.equals(p.id))return frozen;
        RidgeReturnModel.Fitted m=artifact(d,p.candidate);qualification(d,p.candidate,m);
        frozen=new Frozen(p.id,m,p.comparator==null?null:artifact(d,p.comparator),expansion(d,p.candidate,m));return frozen;
    }
    /** Called on research lane; actual clock only. No target access before committing. */
    public synchronized void observe(Store store,Plan p)throws Exception{observe(store,p,null);}
    public synchronized void observe(Store store,Plan p,RegimeDetector.Snapshot regime)throws Exception{
        if(p==null||!BuildConfig.SOURCE_SHA.equals(p.build)||Thread.currentThread().isInterrupted())return;long now=System.currentTimeMillis(),o=now/MIN*MIN;
        if(!p.slot(o)||now-o<5000||now-o>30000)return;SQLiteDatabase d=getWritableDatabase();
        if(scalar(d,"SELECT count(*) FROM observations WHERE cohort=? AND origin=?",p.id,Long.toString(o))>0)return;
        if(scalar(d,"SELECT count(*) FROM cohorts WHERE id=? AND state=\'COLLECTING\'",p.id)!=1)return;
        long began=System.nanoTime();Frozen fit=frozen(d,p);RidgeReturnModel.Fitted model=fit.model;Map<Long,ResearchDataset.Row> rows=new TreeMap<>();
        for(int i=1;i<=LifecycleStudy.LOOKBACK;i++){ResearchDataset.Row r=store.prospectiveRow(p.market,o-i*MIN);if(r!=null)rows.put(r.bar.t,r);}
        LifecycleStudy.Frame frame=LifecycleStudy.frame(p.market,p.horizon,o,now,rows);ModelAdapter.Prediction pred=frame==null?ModelAdapter.Prediction.abstain("INPUT_UNAVAILABLE"):model.predict(frame.snapshot);
        double[] expanded=pred.issued()?LifecycleQualification.expanded(pred,fit.expansion):null;
        RidgeReturnModel.Fitted comparator=fit.comparator;
        ModelAdapter.Prediction prior=frame==null||comparator==null?null:comparator.predict(frame.snapshot);
        long completed=System.currentTimeMillis();if(completed<now||completed-o>30000)return;
        // A stored target, even with late lineage, prevents prospective commitment.
        if(store.prospectiveRow(p.market,o+(p.horizon-1)*MIN)!=null)return;
        JSONObject a=new JSONObject().put("cohort",p.id).put("origin",o).put("decision",now).put("completed",completed).put("artifact_sha",model.sha256()).put("state",pred.state).put("elapsed_ms",Math.max(0,(System.nanoTime()-began)/1000000));
        if(regime!=null&&p.market.equals(regime.market)&&"LIVE_OBSERVED".equals(regime.scope)&&regime.publishedAt<=now&&regime.publishedAt>=o&&regime.origin==o&&!regime.tracks.isEmpty())a.put("regime",regime.tracks.get(0).confirmed.name()).put("regime_published",regime.publishedAt).put("regime_sha",regime.inputHash);
        if(frame!=null)a.put("input_sha",frame.hash).put("latest",frame.latest).put("anchor",frame.anchor).put("features",LifecycleStudy.vector(new double[]{frame.snapshot.feature(0),frame.snapshot.feature(1),frame.snapshot.feature(2)}));
        if(pred.issued()){if(expanded==null)a.put("state","INVALID_EXPANDED");else a.put("prediction",LifecycleStudy.vector(expanded)).put("train_median",model.baseline().median);}
        if(comparator!=null){a.put("comparator_sha",comparator.sha256()).put("comparator_state",prior==null?"INPUT_UNAVAILABLE":prior.state);if(prior!=null&&prior.issued())a.put("comparator_median",prior.median);}
        a.put("elapsed_ms",Math.max(0,(System.nanoTime()-began)/1000000));
        String payload=a.toString();if(payload.length()>16384)throw new IOException("Observation quota");budget(d,32768);ContentValues v=new ContentValues();v.put("cohort",p.id);v.put("origin",o);v.put("payload",payload);v.put("sha",hash(payload));d.insertOrThrow("observations",null,v);
        long confirmed=System.currentTimeMillis();if(confirmed<completed||confirmed-o>30000)return;
        ContentValues proof=new ContentValues();proof.put("cohort",p.id);proof.put("origin",o);proof.put("confirmed",confirmed);d.insertOrThrow("confirmations",null,proof);
    }
    private static double[] vec(JSONArray a)throws JSONException{if(a.length()!=3)throw new IllegalArgumentException("Vector shape");return new double[]{a.getDouble(0),a.getDouble(1),a.getDouble(2)};}
    private JSONObject score(Store store,Plan p,long now)throws Exception{
        SQLiteDatabase d=getReadableDatabase();RidgeReturnModel.Fitted model=artifact(d,p.candidate);double expansion=expansion(d,p.candidate,model);RidgeReturnModel.Fitted comparator=p.comparator==null?null:artifact(d,p.comparator);long cutoff=p.end+GRACE;
        if(now<cutoff)throw new IOException("Forward collection pending");
        JSONArray slots=new JSONArray();List<DriftMonitor.Row> drift=new ArrayList<>();int n=0,issued=0,covered=0;double err=0,zero=0,median=0,cost=0,pairedCandidate=0,pairedChampion=0;int pairedN=0;ValidationStatistics stats=new ValidationStatistics(),pairedStats=new ValidationStatistics();
        for(long o=p.start;o<p.end;o+=STEP){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Lifecycle interrupted");
            JSONObject a=null;long confirmed=0;
            try(Cursor c=d.rawQuery("SELECT x.payload,x.sha,c.confirmed FROM observations x LEFT JOIN confirmations c ON c.cohort=x.cohort AND c.origin=x.origin WHERE x.cohort=? AND x.origin=?",new String[]{p.id,Long.toString(o)})){
                if(c.moveToFirst()){String raw=c.getString(0);if(!hash(raw).equals(c.getString(1)))throw new IOException("Observation checksum");a=new JSONObject(raw);confirmed=c.getLong(2);}
            }
            JSONObject slot=new JSONObject().put("origin",o);double[] f=null,q=null;double actual=Double.NaN;long known=0;boolean valid=false;String regime=null;boolean inputObserved=false;
            if(a==null)slot.put("state","UNOBSERVED");
            else{
                slot.put("observation",a).put("confirmed",confirmed);
                if(!p.id.equals(a.getString("cohort"))||a.getLong("origin")!=o||!model.sha256().equals(a.getString("artifact_sha")))throw new IOException("Observation binding");
                long decision=a.getLong("decision"),completed=a.getLong("completed");
                if(decision<o+5000||completed<decision||confirmed<completed||confirmed>o+30000)slot.put("state","UNCONFIRMED");
                else if(!"ISSUED".equals(a.getString("state"))){
                    slot.put("state",a.getString("state"));inputObserved="INPUT_UNAVAILABLE".equals(a.getString("state"));
                    if(a.has("input_sha")){
                        Map<Long,ResearchDataset.Row> rows=new TreeMap<>();for(int i=1;i<=6;i++){ResearchDataset.Row r=store.prospectiveRow(p.market,o-i*MIN);if(r!=null)rows.put(r.bar.t,r);}
                        LifecycleStudy.Frame frame=LifecycleStudy.frame(p.market,p.horizon,o,decision,rows);
                        if(frame!=null&&frame.hash.equals(a.getString("input_sha"))&&frame.latest==a.getLong("latest")&&Double.compare(frame.anchor,a.getDouble("anchor"))==0){
                            double[] x={frame.snapshot.feature(0),frame.snapshot.feature(1),frame.snapshot.feature(2)};
                            if(!Arrays.equals(x,vec(a.getJSONArray("features"))))throw new IOException("Abstention feature mismatch");
                            ModelAdapter.Prediction pred=model.predict(frame.snapshot);String state=pred.issued()&&LifecycleQualification.expanded(pred,expansion)==null?"INVALID_EXPANDED":pred.state;
                            if(!state.equals(a.getString("state")))throw new IOException("Abstention state mismatch");f=x;inputObserved=true;
                        }else slot.put("state","INPUT_UNVERIFIED");
                    }
                    if(a.has("regime")&&a.getLong("regime_published")<=decision&&a.getLong("regime_published")>=o&&a.getString("regime_sha").matches("[0-9a-f]{64}"))regime=RegimeDetector.State.valueOf(a.getString("regime")).name();
                }
                else{
                    Map<Long,ResearchDataset.Row> rows=new TreeMap<>();for(int i=1;i<=6;i++){ResearchDataset.Row r=store.prospectiveRow(p.market,o-i*MIN);if(r!=null)rows.put(r.bar.t,r);}
                    LifecycleStudy.Frame frame=LifecycleStudy.frame(p.market,p.horizon,o,decision,rows);
                    q=vec(a.getJSONArray("prediction"));
                    if(frame==null||!frame.hash.equals(a.getString("input_sha"))||frame.latest!=a.getLong("latest")||Double.compare(frame.anchor,a.getDouble("anchor"))!=0)slot.put("state","INPUT_UNVERIFIED");
                    else{
                        f=new double[]{frame.snapshot.feature(0),frame.snapshot.feature(1),frame.snapshot.feature(2)};inputObserved=true;
                        if(a.has("regime")&&a.getLong("regime_published")<=decision&&a.getLong("regime_published")>=o&&a.getString("regime_sha").matches("[0-9a-f]{64}"))regime=RegimeDetector.State.valueOf(a.getString("regime")).name();
                        ModelAdapter.Prediction pred=model.predict(frame.snapshot);if(!pred.issued()||!Arrays.equals(q,LifecycleQualification.expanded(pred,expansion))||!Arrays.equals(f,vec(a.getJSONArray("features"))))throw new IOException("Prediction mismatch");
                        valid=true;issued++;cost+=a.getLong("elapsed_ms");
                        ResearchDataset.Row y=store.prospectiveRow(p.market,o+(p.horizon-1)*MIN);
                        if(LifecycleStudy.eligible(y,cutoff)&&y.received>confirmed&&y.available>confirmed){
                            double x=LifecycleStudy.log(y.bar.c,frame.anchor);if(ModelAdapter.bounded(x)){actual=x;known=y.available;n++;err+=Math.abs(x-q[1]);zero+=Math.abs(x);median+=Math.abs(x-model.baseline().median);if(x>=q[0]&&x<=q[2])covered++;stats.add(o,x,q[1]);}
                        }
                        if(known==0)slot.put("state","TARGET_UNAVAILABLE");else{
                            slot.put("state","SCORED").put("actual",actual).put("target_available",known).put("target_received",y.received);
                            if(comparator!=null){
                                if(!comparator.sha256().equals(a.getString("comparator_sha")))throw new IOException("Comparator identity");
                                ModelAdapter.Prediction prior=comparator.predict(frame.snapshot);
                                if(!prior.state.equals(a.getString("comparator_state")))throw new IOException("Comparator state");
                                if(prior.issued()){
                                    if(Double.compare(prior.median,a.getDouble("comparator_median"))!=0)throw new IOException("Comparator prediction");
                                    pairedN++;pairedCandidate+=Math.abs(actual-q[1]);pairedChampion+=Math.abs(actual-prior.median);pairedStats.add(o,actual-prior.median,q[1]-prior.median);
                                }
                            }
                        }
                    }
                }
            }
            drift.add(new DriftMonitor.Row(o,known,f,valid,actual,q==null?Double.NaN:q[0],q==null?Double.NaN:q[1],q==null?Double.NaN:q[2],inputObserved,regime));slots.put(slot);
        }
        JSONObject evidence=stats.json(SLOTS,issued,1),monitor=DriftMonitor.evaluate(drift,p.horizon,p.start+(p.end-p.start)/2,cutoff);
        String state=n<336?"FORWARD_INSUFFICIENT":err>=.95*Math.min(zero,median)||!"REPLICATION_REQUIRED".equals(evidence.getString("state"))?"FORWARD_NOT_BEATEN":covered/(double)n<.70||covered/(double)n>.90?"FORWARD_CALIBRATION_REJECTED":!"NO_WARNING".equals(monitor.getString("state"))?"DRIFT_REVIEW_REQUIRED":"RESEARCH_REVIEW_REQUIRED";
        return new JSONObject().put("version","lifecycle-forward-v1").put("cohort",p.id).put("candidate",p.candidate).put("artifact_sha",model.sha256()).put("market",p.market).put("build",p.build).put("horizon",p.horizon).put("start",p.start).put("end",p.end).put("cutoff",cutoff).put("sealed_at",now)
            .put("state",state).put("scheduled",SLOTS).put("issued",issued).put("scored",n).put("slots",slots).put("mae",n==0?JSONObject.NULL:err/n).put("zero_mae",n==0?JSONObject.NULL:zero/n).put("median_mae",n==0?JSONObject.NULL:median/n).put("coverage",n==0?JSONObject.NULL:covered/(double)n).put("mean_calc_ms",issued==0?JSONObject.NULL:cost/issued)
            .put("comparator",p.comparator==null?JSONObject.NULL:p.comparator).put("reference_revision",p.revision).put("paired_champion",new JSONObject().put("n",pairedN).put("candidate_mae",pairedN==0?JSONObject.NULL:pairedCandidate/pairedN).put("champion_mae",pairedN==0?JSONObject.NULL:pairedChampion/pairedN).put("diagnostics",pairedStats.json(SLOTS,pairedN,1)))
            .put("statistics",evidence).put("drift",monitor).put("independent_oos",false).put("calibrated",false).put("promotion_allowed",false).put("limits","Frozen actual shadow, local confirmation after commit, fixed development calibrator and local later-window qualification; no independent attestation or live promotion.");
    }
    public synchronized String seal(Store store)throws Exception{
        Plan p=plan();if(p==null)throw new IOException("No collecting cohort");JSONObject report=score(store,p,System.currentTimeMillis());SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{String sha=save(d,p.id,"FORWARD",report);ContentValues v=new ContentValues();v.put("state","SEALED");v.put("seal_sha",sha);if(d.update("cohorts",v,"id=? AND state='COLLECTING'",new String[]{p.id})!=1)throw new IOException("Seal race");
            ContentValues a=new ContentValues();a.put("state",report.getString("state"));if(d.update("candidates",a,"id=? AND state='SHADOW_PENDING'",new String[]{p.candidate})!=1)throw new IOException("Candidate race");event(d,p.candidate,"FORWARD_SEALED",sha,System.currentTimeMillis());
            JSONObject drift=report.getJSONObject("drift");if("REVIEW_REQUIRED".equals(drift.getString("state"))){
                enqueue(d,p.id,p.market,p.horizon,Math.max(report.getLong("sealed_at"),report.getLong("cutoff")),System.currentTimeMillis(),
                    new JSONObject().put("kind","SEALED_DRIFT").put("source_sha",sha).put("warnings",drift.getJSONArray("warnings")));
                event(d,p.candidate,"RETRAIN_QUEUED",p.id,System.currentTimeMillis());
            }d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        frozen=null;return latestForward(p.market);
    }
    private String forwardReport(JSONObject r)throws JSONException{
        String base=r.getString("state")+"\n"+r.getString("market")+" +"+r.getInt("horizon")+"м\nОценено "+r.getInt("scored")+"/"+r.getInt("scheduled")
            +"\nMAE "+r.get("mae")+" / baseline "+r.get("zero_mae")+"\nПокрытие "+r.get("coverage")+"\nDrift "+r.getJSONObject("drift").getString("state")+"\n"+r.getString("limits");
        try{return base+"\n\n"+ResearchCompetition.summary(ResearchCompetition.audit(r));}
        catch(IllegalArgumentException|JSONException bad){return base+"\n\nL07 · Сопоставимость закрытого отчёта не подтверждена.";}
    }
    public synchronized String latestForward(String market)throws Exception{
        SQLiteDatabase d=getReadableDatabase();try(Cursor c=d.rawQuery("SELECT c.id,c.seal_sha FROM cohorts c JOIN candidates a ON a.id=c.candidate WHERE a.market=? AND c.state='SEALED' ORDER BY c.registered DESC LIMIT 1",new String[]{market})){return c.moveToFirst()?forwardReport(read(d,c.getString(0),"FORWARD",c.getString(1))):"Нет запечатанной будущей проверки";}
    }
    public static final class Champion{
        public final String id,previous;public final long revision;
        Champion(String id,String previous,long revision){this.id=id;this.previous=previous;this.revision=revision;}
    }
    private Champion champion(SQLiteDatabase d,String market,int h){
        try(Cursor c=d.rawQuery("SELECT candidate,previous,revision FROM champions WHERE market=? AND horizon=?",new String[]{market,Integer.toString(h)})){return c.moveToFirst()?new Champion(c.getString(0),c.getString(1),c.getLong(2)):new Champion(null,null,0);}
    }
    public synchronized Champion champion(String market,int h){return champion(getReadableDatabase(),market,h);}
    private JSONObject forward(SQLiteDatabase d,String id,String market,int horizon)throws Exception{
        try(Cursor c=d.rawQuery("SELECT c.id,c.seal_sha,c.start,c.end,c.comparator,c.revision,c.registered,a.market,a.horizon,a.build FROM cohorts c JOIN candidates a ON a.id=c.candidate WHERE c.candidate=? AND c.state='SEALED'",new String[]{id})){
            if(!c.moveToFirst())throw new IOException("No sealed shadow");
            String cohort=c.getString(0),sealSha=c.getString(1),comparator=c.getString(4),build=c.getString(9);
            long start=c.getLong(2),end=c.getLong(3),revision=c.getLong(5),registered=c.getLong(6);
            if(!market.equals(c.getString(7))||horizon!=c.getInt(8)||registered<=0||start!=(registered/STEP+2)*STEP
                ||!hash(id+":"+start+":"+end+":"+comparator+":"+revision).equals(cohort)||c.moveToNext())
                throw new IOException("Shadow registry scope mismatch");
            JSONObject report=read(d,cohort,"FORWARD",sealSha);
            if(!ChampionChallenger.forwardBinding(report,cohort,id,market,horizon,build,start,end,comparator,revision))
                throw new IOException("Shadow evidence identity mismatch");
            JSONObject competition=ResearchCompetition.audit(report);
            if(comparator==null){
                if(!"BASELINE_ONLY".equals(competition.optString("state")))throw new IOException("No verified comparison with persistence");
            }else if(!"DESCRIPTIVE_PAIRED".equals(competition.optString("state"))
                    ||!artifact(d,comparator).sha256().equals(competition.optString("incumbent_artifact_sha"))){
                throw new IOException("No verified same-origin comparator evidence");
            }
            return report;
        }
    }
    /** Transactional pointer primitive, callable only after the evidence/approval gate.
     * Package visibility permits an isolated database CAS fixture without synthetic production evidence. */
    static void writeReference(SQLiteDatabase d,String market,int h,Champion expected,ContentValues v)throws IOException{
        Long next=v.getAsLong("revision");
        if(!d.inTransaction()||!ChampionChallenger.revisionMatches(expected.revision,expected.revision)||next==null||next!=expected.revision+1)throw new IOException("Invalid reference transaction");
        if(expected.id==null){v.put("market",market);v.put("horizon",h);d.insertOrThrow("champions",null,v);}
        else if(d.update("champions",v,"market=? AND horizon=? AND revision=? AND candidate=?",new String[]{market,Integer.toString(h),Long.toString(expected.revision),expected.id})!=1)throw new IOException("Reference race");
    }
    /** Explicit owner action; pointer only, never market publication. Compare-and-set guards against stale UI. */
    public synchronized String selectResearchChampion(String market,int h,long expected,boolean approved)throws Exception{
        if(!approved)throw new IOException("Owner approval required");SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            if(plan()!=null)throw new IOException("Freeze reference during shadow");
            Champion current=champion(d,market,h);if(!ChampionChallenger.revisionMatches(current.revision,expected))throw new IOException("Reference revision changed");
            String id;try(Cursor c=d.rawQuery("SELECT id FROM candidates WHERE market=? AND horizon=? AND state='RESEARCH_REVIEW_REQUIRED' AND build=? ORDER BY created DESC LIMIT 1",new String[]{market,Integer.toString(h),BuildConfig.SOURCE_SHA})){if(!c.moveToFirst())throw new IOException("No eligible research challenger");id=c.getString(0);}
            RidgeReturnModel.Fitted model=artifact(d,id);JSONObject q=qualification(d,id,model),f=forward(d,id,market,h);verifyDevelopment(datasets(),model,trainingReport(d,id));
            if(f.getLong("reference_revision")!=expected||!ChampionChallenger.eligible(q,f,model.sha256(),current.id,model.baseline().median))throw new IOException("Evidence or matched challenger gate failed");
            ContentValues v=new ContentValues();v.put("candidate",id);v.put("previous",current.id);v.put("revision",expected+1);
            writeReference(d,market,h,current,v);
            event(d,id,"RESEARCH_REFERENCE_SELECTED",referenceEvent(current.id,id,expected+1,model,f),System.currentTimeMillis());d.setTransactionSuccessful();return "Исследовательский champion: "+id+" · revision "+(expected+1)+"\nProduction не изменён.";
        }finally{d.endTransaction();}
    }
    public synchronized String rollbackResearchChampion(String market,int h,long expected,boolean approved)throws Exception{
        if(!approved)throw new IOException("Owner approval required");SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            if(plan()!=null)throw new IOException("Freeze reference during shadow");
            Champion c=champion(d,market,h);if(c.previous==null||c.previous.equals(c.id)||!ChampionChallenger.revisionMatches(c.revision,expected))throw new IOException("No verified previous reference or stale revision");
            RidgeReturnModel.Fitted model=artifact(d,c.previous);JSONObject q=qualification(d,c.previous,model),f=forward(d,c.previous,market,h);verifyDevelopment(datasets(),model,trainingReport(d,c.previous));
            if(!ChampionChallenger.eligible(q,f,model.sha256(),f.isNull("comparator")?null:f.getString("comparator"),model.baseline().median))throw new IOException("Previous evidence invalid");
            ContentValues v=new ContentValues();v.put("candidate",c.previous);v.putNull("previous");v.put("revision",expected+1);
            writeReference(d,market,h,c,v);
            event(d,c.previous,"RESEARCH_REFERENCE_ROLLBACK",referenceEvent(c.id,c.previous,expected+1,model,f),System.currentTimeMillis());d.setTransactionSuccessful();return "Возврат к проверенному исследовательскому артефакту "+c.previous+"\nProduction не изменён.";
        }finally{d.endTransaction();}
    }
    private static String referenceEvent(String from,String to,long revision,RidgeReturnModel.Fitted model,JSONObject forward)throws JSONException{
        return new JSONObject().put("from",from==null?JSONObject.NULL:from).put("to",to).put("revision",revision)
            .put("artifact_sha",model.sha256()).put("forward_cohort",forward.getString("cohort"))
            .put("owner_approved",true).put("production",false).toString();
    }
    /** Fail closed: no locally manufactured independent certification. No existing production artifact is replaced. */
    public synchronized String promotionStatus(String market,int h){
        return "PROMOTION_BLOCKED · "+market+" +"+h+"м\nНужны независимая OOS-проверка, подтверждённая калибровка конкретного artifact, завершённый shadow, контроль ресурсов и разрешение пользователя. Действующие модели не изменены.";
    }
    /** Research triggers contain only sealed evidence identity and diagnostic counts. Never targets or features. */
    private static void enqueue(SQLiteDatabase db,String id,String market,int horizon,long evidenceThrough,long created,JSONObject trigger)throws Exception{
        if(evidenceThrough>created)throw new IOException("Trigger not yet available");
        AdaptiveStudyWindow w=new AdaptiveStudyWindow(evidenceThrough,created);
        JSONObject reason=new JSONObject().put("version",AdaptiveStudyWindow.VERSION).put("trigger",trigger)
            .put("start",w.start).put("train_end",w.trainEnd).put("validation_end",w.validationEnd).put("end",w.end);
        ContentValues row=new ContentValues();row.put("id",id);row.put("market",market);row.put("horizon",horizon);
        row.put("created",created);row.put("after_end",evidenceThrough);row.put("reason",reason.toString());row.put("state","PENDING");
        db.insertOrThrow("retrain_requests",null,row);
    }
    public synchronized String queueContradictionStudy(ActualModelCohort source,String market,int horizon)throws Exception{
        if(horizon<1||horizon>5||!Market.validId(market))throw new IllegalArgumentException("Invalid adaptive scope");
        long now=System.currentTimeMillis();ContradictionMemory.Index x=source.contradictionMemory(market,now);
        if(!x.available)return "L06 · нет доступного закрытого отчёта, исследование не назначено.";
        Queued result=queueStudy(x,market,horizon,0,now);
        if(result==null)return "L06 · для этого горизонта нет доказанного противоречия; исследование не назначено.";
        if(!result.created)return "L06 · запрос по этому отчёту уже зарегистрирован.";
        AdaptiveStudyWindow w=new AdaptiveStudyWindow(x.sealedAt,now);
        return "L06 · зарегистрировано новое исследование до "+java.time.Instant.ofEpochMilli(w.end)+". Исходы исходной когорты не обучают модель.";
    }
    /** One immutable request per sealed source and horizon. Manual work is never silently adopted. */
    public synchronized String queueAutomaticStudy(ContradictionMemory.Index x,long planId,int horizon)throws Exception{
        if(planId<=0||horizon<1||horizon>5)throw new IllegalArgumentException("Invalid automatic request");
        if(x==null||!x.available)return null;
        Queued result=queueStudy(x,x.market,horizon,planId,System.currentTimeMillis());
        return result==null?null:result.id;
    }
    private static final class Queued{
        final String id;final boolean created;
        Queued(String id,boolean created){this.id=id;this.created=created;}
    }
    private Queued queueStudy(ContradictionMemory.Index x,String market,int horizon,long planId,long now)throws Exception{
        if(!market.equals(x.market)||x.windowEnd>x.cutoff||x.cutoff>x.sealedAt||x.sealedAt>now)
            throw new IOException("Contradiction source scope or clock mismatch");
        Set<Long> origins=new HashSet<>();int episodes=0;
        for(ContradictionMemory.Episode e:x.episodes)if(e.horizon==horizon&&e.reasons!=0){origins.add(e.origin);episodes++;}
        if(episodes==0)return null;
        String id=hash("L05-trigger-v1:"+market+":"+horizon+":"+x.sourceSha);
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            if(scalar(d,"SELECT count(*) FROM retrain_requests WHERE id=?",id)>0)return new Queued(id,false);
            JSONObject trigger=new JSONObject().put("kind","SEALED_CONTRADICTIONS").put("memory_version",ContradictionMemory.VERSION)
                .put("source_sha",x.sourceSha).put("source_build",x.build).put("source_protocol",x.protocol)
                .put("source_end",x.windowEnd).put("source_cutoff",x.cutoff).put("source_sealed_at",x.sealedAt)
                .put("episodes",episodes).put("distinct_origins",origins.size());
            if(planId>0)trigger.put("source_plan",planId);
            enqueue(d,id,market,horizon,x.sealedAt,now,trigger);
            event(d,id,"ADAPTIVE_REQUEST",x.sourceSha,now);
            if(planId>0)event(d,id,"AUTO_ADAPTIVE_REQUEST",hash(readRequest(d,id,"PENDING",null).binding().toString()),now);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        return new Queued(id,true);
    }
    public static final class Retrain{
        public final String id,market,reason;public final int horizon;public final long afterEnd,created;
        Retrain(String id,String market,int h,long after,long created,String reason){this.id=id;this.market=market;horizon=h;afterEnd=after;this.created=created;this.reason=reason;}
        private boolean legacy(){return reason!=null&&reason.startsWith("[");}
        private AdaptiveStudyWindow window()throws Exception{
            if(legacy())throw new IOException("Legacy retrain lacks a prospective window; re-arm before fitting");
            JSONObject r=new JSONObject(reason);AdaptiveStudyWindow w=new AdaptiveStudyWindow(afterEnd,created);
            if(!Market.validId(market)||horizon<1||horizon>5||afterEnd>created||!AdaptiveStudyWindow.VERSION.equals(r.getString("version"))||!r.getJSONObject("trigger").getString("source_sha").matches("[0-9a-f]{64}")
                    ||r.getLong("start")!=w.start||r.getLong("train_end")!=w.trainEnd||r.getLong("validation_end")!=w.validationEnd||r.getLong("end")!=w.end)
                throw new IOException("Changed adaptive window");
            return w;
        }
        public boolean ready(long now){try{return window().ready(now);}catch(Exception e){return false;}}
        public long readyAt()throws Exception{return window().end;}
        private boolean accepts(ResearchDataset ds,long now)throws Exception{
            return market.equals(ds.market)&&horizon==ds.horizon&&window().matches(ds.start,ds.trainEnd,ds.validationEnd,ds.end,
                ds.lookback,ds.horizon,ds.embargo,ds.decisionDelayMs,ds.frozen,now);
        }
        private JSONObject binding()throws Exception{
            window();return new JSONObject().put("id",id).put("version",AdaptiveStudyWindow.VERSION).put("market",market).put("horizon",horizon)
                .put("requested_at",created).put("evidence_through",afterEnd).put("reason_sha",hash(reason));
        }
    }
    private static Retrain readRequest(SQLiteDatabase db,String id,String state,String candidate)throws IOException{
        try(Cursor c=db.rawQuery("SELECT market,horizon,after_end,created,reason,state,candidate FROM retrain_requests WHERE id=?",new String[]{id})){
            if(!c.moveToFirst()||!state.equals(c.getString(5))||!Objects.equals(candidate,c.getString(6)))throw new IOException("Research request not in expected state");
            return new Retrain(id,c.getString(0),c.getInt(1),c.getLong(2),c.getLong(3),c.getString(4));
        }
    }
    public synchronized Retrain pendingRetrain(String market)throws Exception{
        Selection s=selectPending(market,false,System.currentTimeMillis());
        return s.ready!=null?s.ready:s.legacy!=null?s.legacy:s.waiting;
    }
    /** Explicit Run on an old request records a new, prospective schedule. Original identity retained, no fit. */
    private String rearm(Retrain r,long now)throws Exception{
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            readRequest(d,r.id,"PENDING",null);
            String sha;try(Cursor c=d.rawQuery("SELECT seal_sha FROM cohorts WHERE id=? AND state='SEALED'",new String[]{r.id})){
                if(!c.moveToFirst())throw new IOException("Legacy trigger has no sealed source");sha=c.getString(0);
            }
            JSONObject src=read(d,r.id,"FORWARD",sha);
            if(!r.market.equals(src.getString("market"))||r.horizon!=src.getInt("horizon")||!r.id.equals(src.getString("cohort"))
                ||!r.reason.equals(src.getJSONObject("drift").getJSONArray("warnings").toString())||!"REVIEW_REQUIRED".equals(src.getJSONObject("drift").getString("state")))
                throw new IOException("Legacy trigger evidence mismatch");
            long through=Math.max(r.created,Math.max(src.getLong("sealed_at"),src.getLong("cutoff")));
            String id=hash("re-arm-v1:"+r.id);enqueue(d,id,r.market,r.horizon,through,now,
                new JSONObject().put("kind","LEGACY_DRIFT_REARMED").put("old_id",r.id).put("source_sha",sha));
            ContentValues old=new ContentValues();old.put("state","REARMED");
            if(d.update("retrain_requests",old,"id=? AND state='PENDING'",new String[]{r.id})!=1)throw new IOException("Re-arm race");
            event(d,id,"LEGACY_REARMED",r.id,now);d.setTransactionSuccessful();
            return "L06 · старый запрос сохранён. Зарегистрировано новое 14-дневное окно до "+java.time.Instant.ofEpochMilli(new AdaptiveStudyWindow(through,now).end)+". Модель не обучалась.";
        }finally{d.endTransaction();}
    }
    /** A fixed window can never stop overlapping a consumed reservation. Preserve its
     * original trigger bytes and make the rejection durable without opening a dataset. */
    private void block(Retrain r,String code)throws IOException{
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            ContentValues v=new ContentValues();v.put("state",code);
            if(d.update("retrain_requests",v,"id=? AND state='PENDING' AND reason=? AND candidate IS NULL",new String[]{r.id,r.reason})!=1)
                throw new IOException("Adaptive request changed while checking reservations");
            event(d,r.id,"RETRAIN_BLOCKED",code,System.currentTimeMillis());d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private String conflict(String market,int horizon,long start,long validationEnd){
        String code=developmentConflict(getReadableDatabase(),market,horizon,start,validationEnd);
        if(code!=null)return code;
        try(HoldoutRegistry held=new HoldoutRegistry(app,HoldoutRegistry.NAME)){
            return held.overlaps(market,start,validationEnd)?"BLOCKED_TEST_OVERLAP":null;
        }
    }
    private static final String AUTO_IDS="(SELECT id FROM events WHERE kind='AUTO_ADAPTIVE_REQUEST')";
    private boolean automatic(Retrain r)throws Exception{
        return scalar(getReadableDatabase(),"SELECT count(*) FROM events WHERE id=? AND kind='AUTO_ADAPTIVE_REQUEST' AND detail=? AND at=?",
            r.id,hash(r.binding().toString()),Long.toString(r.created))==1;
    }
    synchronized boolean automaticCandidate(String candidate)throws Exception{
        SQLiteDatabase db=getReadableDatabase();
        try(Cursor c=db.rawQuery("SELECT r.id,c.protocol FROM retrain_requests r JOIN candidates c ON c.id=r.candidate "+
                "WHERE r.candidate=? AND r.state='COMPLETED' AND r.market=c.market AND r.horizon=c.horizon",new String[]{candidate})){
            if(!c.moveToFirst())return false;
            String id=c.getString(0),protocol=c.getString(1);
            if(c.moveToNext()||!candidate.equals(hash(protocol)))return false;
            Retrain r=readRequest(db,id,"COMPLETED",candidate);
            return automatic(r)&&r.binding().toString().equals(new JSONObject(protocol).getJSONObject("adaptive_request").toString());
        }
    }
    private static final class Selection{
        Retrain ready,legacy,waiting;
        String lastBlocked;
    }
    private Selection selectPending(String market,boolean auto,long now)throws Exception{
        SQLiteDatabase d=getReadableDatabase();Selection result=new Selection();
        String sql="SELECT id,market,horizon,after_end,created,reason FROM retrain_requests WHERE market=? AND state='PENDING'"+
            (auto?" AND id IN ":" AND id NOT IN ")+AUTO_IDS+" ORDER BY created,id";
        // Close the read cursor before changing queue membership. No LIMIT on the number of
        // blocked predecessors, and no operator-only legacy re-arm in unattended work.
        List<Retrain> pending=new ArrayList<>();
        try(Cursor c=d.rawQuery(sql,new String[]{market})){
            while(c.moveToNext())pending.add(new Retrain(c.getString(0),c.getString(1),c.getInt(2),c.getLong(3),c.getLong(4),c.getString(5)));
        }
        for(Retrain r:pending){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Adaptive queue interrupted");
            if(!auto&&r.legacy()){if(result.legacy==null)result.legacy=r;continue;}
            AdaptiveStudyWindow w;
            try{w=r.window();}
            catch(IOException|JSONException|IllegalArgumentException|ArithmeticException invalid){
                block(r,result.lastBlocked="BLOCKED_INVALID_REQUEST");continue;
            }
            if(auto&&!automatic(r)){block(r,result.lastBlocked="BLOCKED_CHANGED_TRIGGER");continue;}
            // Valid plans all start in the minute after creation, with a fixed 14-day span.
            // Later requests in this ordered snapshot cannot have matured earlier.
            if(!w.ready(now)){result.waiting=r;break;}
            String code=conflict(r.market,r.horizon,w.start,w.validationEnd);
            if(code!=null){block(r,code);result.lastBlocked=code;continue;}
            result.ready=r;break;
        }
        return result;
    }
    public synchronized Retrain nextAutomaticStudy(String market)throws Exception{
        Selection s=selectPending(market,true,System.currentTimeMillis());
        return s.ready!=null?s.ready:s.waiting;
    }
    public synchronized String trainFresh(Store store,File dir,String market,int horizon)throws Exception{
        if(!Market.validId(market)||horizon<1||horizon>5)throw new IllegalArgumentException("Invalid training scope");
        long end=System.currentTimeMillis()/MIN*MIN,start=end-20160*MIN,validationEnd=start+16128*MIN;
        String code=conflict(market,horizon,start,validationEnd);
        if(code!=null)throw new ReservationConflict(code);
        return freezeAndTrain(store,dir,market,horizon,start,start+12096*MIN,validationEnd,end,null);
    }
    private String freezeAndTrain(Store store,File dir,Retrain r)throws Exception{
        AdaptiveStudyWindow w=r.window();
        return freezeAndTrain(store,dir,r.market,r.horizon,w.start,w.trainEnd,w.validationEnd,w.end,r.id);
    }
    private String freezeAndTrain(Store store,File dir,String market,int horizon,long start,long trainEnd,long validationEnd,long end,String request)throws Exception{
        if(dir==null)throw new IOException("Missing adaptive archive directory");
        ResearchDataset ds=store.freezeDataset(market,start,end,trainEnd,validationEnd,LifecycleStudy.LOOKBACK,horizon,horizon,30000);
        // No temporary archive until the transaction in train() has won the request claim.
        String sha=DatasetArchive.write(ds,new OutputStream(){
            @Override public void write(int b){}
            @Override public void write(byte[] b,int off,int len){}
        });
        return train(ds,sha,request,dir);
    }
    public synchronized String executeAutomaticStudy(Store store,File dir,String market,String requestId)throws Exception{
        Retrain r=readRequest(getReadableDatabase(),requestId,"PENDING",null);
        if(!market.equals(r.market)||!automatic(r))throw new IOException("Not an automatic request for this market");
        AdaptiveStudyWindow w=r.window();
        if(!w.ready(System.currentTimeMillis()))return "WAITING_FOR_DATA";
        String code=conflict(r.market,r.horizon,w.start,w.validationEnd);
        if(code!=null){block(r,code);return code;}
        try{freezeAndTrain(store,dir,r);return "COMPLETED";}
        catch(ReservationConflict race){block(r,race.code);return race.code;}
    }
    public synchronized String executeRetrain(Store store,File dir,String market)throws Exception{
        String last=null;
        for(;;){
            long now=System.currentTimeMillis();Selection s=selectPending(market,false,now);
            if(s.lastBlocked!=null)last=s.lastBlocked;
            if(s.ready!=null){
                try{return freezeAndTrain(store,dir,s.ready);}
                catch(ReservationConflict race){block(s.ready,race.code);last=race.code;continue;}
            }
            if(s.legacy!=null)return rearm(s.legacy,now);
            if(s.waiting!=null)return "L06 · ожидаем новые данные до "+java.time.Instant.ofEpochMilli(s.waiting.readyAt())+". Модель не менялась.";
            if(last!=null)return "L06 · "+last+". Причина сохранена в реестре. Модель не менялась.";
            return "L06 · нет ожидающих ручных заданий на переобучение.";
        }
    }
    public synchronized JSONArray workspaceRows(String market)throws Exception{
        SQLiteDatabase d=getReadableDatabase();JSONArray rows=new JSONArray();
        try(Cursor c=d.rawQuery("SELECT id,horizon,state,build,created,train_start,validation_end,error,report_sha FROM candidates WHERE market=? ORDER BY created DESC LIMIT 16",new String[]{market})){
            while(c.moveToNext()){
                JSONObject x=new JSONObject().put("id",c.getString(0)).put("kind","model").put("horizon",c.getInt(1)).put("state",c.getString(2)).put("build",c.getString(3)).put("created",c.getLong(4)).put("start",c.getLong(5)).put("end",c.getLong(6)).put("error",c.isNull(7)?JSONObject.NULL:c.getString(7));
                if(!c.isNull(8))try{
                    JSONObject r=read(d,c.getString(0),"TRAIN",c.getString(8));
                    x.put("protocol",r.getJSONObject("protocol")).put("training",metricSummary(r));
                    try(Cursor q=d.rawQuery("SELECT sha FROM qualifications WHERE candidate=? AND state='SEALED'",new String[]{c.getString(0)})){if(q.moveToFirst())x.put("oos",metricSummary(read(d,c.getString(0),"OOS",q.getString(0))));}
                    try(Cursor q=d.rawQuery("SELECT id,seal_sha FROM cohorts WHERE candidate=? AND state='SEALED'",new String[]{c.getString(0)})){if(q.moveToFirst())x.put("forward",metricSummary(read(d,q.getString(0),"FORWARD",q.getString(1))));}
                }catch(Exception e){x.put("state","EVIDENCE_UNAVAILABLE").put("error",e.getClass().getSimpleName());}
                rows.put(x);
            }
        }return rows;
    }
    private static JSONObject metricSummary(JSONObject r)throws JSONException{
        JSONObject out=new JSONObject();for(String k:new String[]{"state","scheduled","issued","scored","mae","zero_mae","median_mae","coverage","statistics","diagnostics","drift","start","end","artifact_sha","limits","calibration"})if(r.has(k))out.put(k,r.get(k));return out;
    }
    public synchronized String history(String market)throws Exception{
        SQLiteDatabase d=getReadableDatabase();StringBuilder b=new StringBuilder("L10 · Реестр моделей\n");
        try(Cursor c=d.rawQuery("SELECT id,horizon,state,build,error FROM candidates WHERE market=? ORDER BY created DESC LIMIT 16",new String[]{market})){while(c.moveToNext())b.append("\n").append(c.getString(0).substring(0,12)).append(" +").append(c.getInt(1)).append("м · ").append(c.getString(2)).append(" · ").append(c.getString(3).substring(0,8)).append(c.isNull(4)?"":" · "+c.getString(4));}
        Plan p=plan();if(p!=null)b.append("\n\nShadow ").append(p.market).append(" +").append(p.horizon).append("м · ").append(java.time.Instant.ofEpochMilli(p.end)).append("\nЗаписано ").append(scalar(d,"SELECT count(*) FROM observations WHERE cohort=?",p.id)).append("/").append(SLOTS);
        try(Cursor c=d.rawQuery("SELECT horizon,state,after_end,reason FROM retrain_requests WHERE market=? ORDER BY created DESC LIMIT 10",new String[]{market})){while(c.moveToNext())b.append("\nRetrain +").append(c.getInt(0)).append("м · ").append(c.getString(1)).append(" · fresh data after ").append(java.time.Instant.ofEpochMilli(c.getLong(2))).append(" · ").append(c.getString(3));}
        for(int h=1;h<=5;h++){Champion c=champion(d,market,h);if(c.id!=null)b.append("\nResearch champion +").append(h).append("м · ").append(c.id).append(" · revision ").append(c.revision);}
        return b.append("\nАктивная production-версия не меняется.").toString();
    }
}
