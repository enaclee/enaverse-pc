package com.enaclee.enaverse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.zip.*;
import java.time.Clock;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Local, registered actual legacy-model cohort. No historical backdating, no execution.
 * All slots remain in denominator; the model selection policy is unchanged.
 * Local post-market-commit observation is not external timestamp attestation. */
public final class ActualModelCohort extends SQLiteOpenHelper {
    public static final String NAME="actual-model-cohort.db",VERSION="actual-model-cohort-v1";
    private static final int CAP=12000,MAX=4*1024*1024,MAX_COMPRESSED=1024*1024;
    private static final String PLANS="SELECT p.id,p.m,p.build,p.protocol,p.registered,p.start,p.end,p.automatic FROM cohort_plan p";
    private static final String OPEN=" LEFT JOIN cohort_seal s ON s.id=p.id WHERE s.id IS NULL";
    private static final String CLOSED=" JOIN cohort_seal s ON s.id=p.id";
    private final Clock clock;
    public ActualModelCohort(Context c,String name){this(c,name,Clock.systemUTC());}
    ActualModelCohort(Context c,String name,Clock clock){
        super(c,name,null,3);this.clock=Objects.requireNonNull(clock);setWriteAheadLoggingEnabled(true);
    }
    @Override public void onConfigure(SQLiteDatabase d){d.setForeignKeyConstraintsEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE cohort_plan(id INTEGER PRIMARY KEY AUTOINCREMENT,m TEXT NOT NULL,build TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,protocol TEXT NOT NULL DEFAULT 'actual-24h-v1',automatic INTEGER NOT NULL DEFAULT 0 CHECK(automatic IN (0,1)))");
        d.execSQL("CREATE INDEX cohort_market ON cohort_plan(m,id)");
        d.execSQL("CREATE TABLE cohort_observations(cohort INTEGER NOT NULL REFERENCES cohort_plan(id),origin INTEGER NOT NULL,family TEXT NOT NULL,model TEXT NOT NULL,status TEXT NOT NULL,calculation INTEGER NOT NULL,attempt_origin INTEGER NOT NULL,created INTEGER NOT NULL,confirmed INTEGER NOT NULL,input_sha TEXT,training_sha TEXT,output_sha TEXT,PRIMARY KEY(cohort,origin,family,status)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE cohort_seal(id INTEGER PRIMARY KEY REFERENCES cohort_plan(id),payload BLOB NOT NULL,sha TEXT NOT NULL,sealed_at INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){
        if((old!=1&&old!=2)||next!=3)throw new IllegalStateException("Unsupported actual cohort migration");
        // SQLiteOpenHelper wraps this in one transaction. Retain all original tables, including the
        // exact compressed evidence. v1 had no protocol. Legacy seal times remain in the hashed bytes.
        onCreate(d);
        String protocol=old==1?"'actual-24h-v1'":"protocol";
        d.execSQL("INSERT INTO cohort_plan(id,m,build,registered,start,end,protocol) SELECT id,m,build,registered,start,end,"+protocol+" FROM plan");
        d.execSQL("INSERT INTO cohort_observations SELECT 1,origin,family,model,status,calculation,attempt_origin,created,confirmed,input_sha,training_sha,output_sha FROM observations");
        d.execSQL("INSERT INTO cohort_seal(id,payload,sha) SELECT id,payload,sha FROM seal");
    }
    private static ActualCohortPlan readPlan(Cursor c){
        return new ActualCohortPlan(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4),c.getLong(5),c.getLong(6),c.getInt(7)!=0);
    }
    private ActualCohortPlan first(String clause,String... args){
        try(Cursor c=getReadableDatabase().rawQuery(PLANS+clause+" ORDER BY p.id DESC LIMIT 1",args)){
            return c.moveToFirst()?readPlan(c):null;
        }
    }
    /** For single-series callers only. Multi-market callers must select their market or series id. */
    public synchronized ActualCohortPlan plan(){return first("");}
    public synchronized ActualCohortPlan plan(String market){return first(" WHERE p.m=?",market);}
    public synchronized ActualCohortPlan plan(long id){return first(" WHERE p.id=?",Long.toString(id));}
    public synchronized List<ActualCohortPlan> history(String market){
        List<ActualCohortPlan> plans=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery(PLANS+" WHERE p.m=? ORDER BY p.id DESC",new String[]{market})){
            while(c.moveToNext())plans.add(readPlan(c));
        }
        return Collections.unmodifiableList(plans);
    }
    /** Includes plans awaiting their cutoff or seal. Collection still requires matching build and slot. */
    public synchronized Map<String,ActualCohortPlan> activePlans(){return openPlans(true);}
    public synchronized Map<String,ActualCohortPlan> manualPlans(){return openPlans(false);}
    private Map<String,ActualCohortPlan> openPlans(boolean includeAutomatic){
        Map<String,ActualCohortPlan> plans=new LinkedHashMap<>();
        try(Cursor c=getReadableDatabase().rawQuery(PLANS+OPEN+(includeAutomatic?"":" AND p.automatic=0")+" ORDER BY p.id",null)){
            while(c.moveToNext()){
                ActualCohortPlan p=readPlan(c);
                if(plans.put(p.market,p)!=null)throw new IllegalStateException("Duplicate active cohort");
            }
        }
        return Collections.unmodifiableMap(plans);
    }
    public synchronized List<Long> sealedIds(){
        List<Long> ids=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id FROM cohort_seal ORDER BY id",null)){
            while(c.moveToNext())ids.add(c.getLong(0));
        }
        return Collections.unmodifiableList(ids);
    }
    public synchronized boolean isSealed(long id){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM cohort_seal WHERE id=?",new String[]{Long.toString(id)})){
            return c.moveToFirst();
        }
    }
    public synchronized int observedSlots(long id){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(DISTINCT origin) FROM cohort_observations WHERE cohort=?",new String[]{Long.toString(id)})){
            if(!c.moveToFirst())throw new IllegalStateException("Observation count unavailable");
            return c.getInt(0);
        }
    }
    public synchronized ActualCohortPlan register(String market){return register(market,false);}
    public synchronized ActualCohortPlan registerAutomatic(String market){return register(market,true);}
    private long previousSealTime(ActualCohortPlan previous){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT sealed_at FROM cohort_seal WHERE id=?",new String[]{Long.toString(previous.id)})){
            if(!c.moveToFirst())throw new IllegalStateException("Сначала зафиксируй итог серии №"+previous.id+" на "+previous.market);
            if(!c.isNull(0))return c.getLong(0);
        }
        // A legacy seal has no timestamp column. Do not start a later series before it was known.
        try{return Objects.requireNonNull(payload(previous)).root.getLong("sealed_at");}
        catch(Exception e){throw new IllegalStateException("Не удалось проверить время закрытия старой серии",e);}
    }
    private ActualCohortPlan register(String market,boolean automatic){
        SQLiteDatabase d=getWritableDatabase();
        // Serialize the check and insert across helpers, including a scheduler racing a manual start.
        d.beginTransactionNonExclusive();
        try{
            long now=clock.millis();
            ActualCohortPlan p=ActualCohortPlan.create(market,BuildConfig.SOURCE_SHA,now);
            ActualCohortPlan previous=plan(market);
            if(previous!=null&&(now<previousSealTime(previous)||now<previous.end+ProspectiveEvaluation.GRACE))
                throw new IllegalStateException("Проверь время устройства");
            ContentValues v=new ContentValues();v.put("automatic",automatic);
            v.put("m",p.market);v.put("build",p.build);v.put("registered",p.registered);v.put("start",p.start);v.put("end",p.end);v.put("protocol",p.protocol);
            long id=d.insertOrThrow("cohort_plan",null,v);
            ActualCohortPlan saved=new ActualCohortPlan(id,p.market,p.build,p.protocol,p.registered,p.start,p.end,automatic);
            d.setTransactionSuccessful();
            return saved;
        }finally{d.endTransaction();}
    }
    /** Called after the real market journal transaction returned, not on simulated/replayed paths. */
    public synchronized void observe(ActualCohortPlan p,ModelAttemptJournal.Event e,ModelInputIdentity input){
        if(p==null||p.id<=0||!p.build.equals(BuildConfig.SOURCE_SHA)||!p.market.equals(e.market))return;
        boolean published="PUBLISHED".equals(e.status);long slot=published?e.origin:e.slot(),now=clock.millis();
        if(!p.slot(slot)||now<slot||now>slot+30000||e.observed<slot||e.observed>now)return;
        if(published&&(input==null||e.membership==null||e.output==null))return;
        SQLiteDatabase d=getWritableDatabase();String key=Long.toString(p.id);
        d.beginTransactionNonExclusive();
        try{
            if(!p.sameRegistration(first(OPEN+" AND p.id=?",key)))return;
            try(Cursor c=d.rawQuery("SELECT 1 FROM cohort_observations WHERE cohort=? AND origin=? AND family=? AND status=?",new String[]{key,Long.toString(slot),e.family,e.status})){if(c.moveToFirst())return;}
            try(Cursor c=d.rawQuery("SELECT count(*) FROM cohort_observations WHERE cohort=?",new String[]{key})){c.moveToFirst();if(c.getLong(0)>=CAP)throw new IllegalStateException("Actual cohort quota");}
            ContentValues v=new ContentValues();v.put("cohort",p.id);v.put("origin",slot);v.put("family",e.family);v.put("model",e.model);v.put("status",e.status);v.put("calculation",e.calculation);v.put("attempt_origin",e.origin);v.put("created",e.observed);v.put("confirmed",now);
            if(input!=null)v.put("input_sha",input.sha256);if(e.membership!=null)v.put("training_sha",e.membership.sha256);v.put("output_sha",e.output);
            d.insertOrThrow("cohort_observations",null,v);
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private static String sha(byte[] b)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(b));}
    private static final class Evidence {
        final String raw,digest;
        final JSONObject root;
        Evidence(ActualCohortPlan p,byte[] bytes,String digest,Long sealedAt)throws Exception{
            this.digest=digest;
            if(!sha(bytes).equals(digest))throw new IOException("Seal damaged");
            raw=new String(bytes,StandardCharsets.UTF_8);
            root=new JSONObject(raw);
            if(!p.market.equals(root.getString("market"))||!p.build.equals(root.getString("build"))
                    ||!p.protocol.equals(root.getString("protocol"))||p.registered!=root.getLong("registered")
                    ||p.start!=root.getLong("start")||p.end!=root.getLong("end")
                    ||(sealedAt!=null&&(p.id!=root.getLong("series_id")||p.automatic!=root.getBoolean("automatic")||sealedAt!=root.getLong("sealed_at")))
                    ||(sealedAt==null&&(p.id!=1||root.has("series_id"))))
                throw new IOException("Seal does not match cohort");
        }
    }
    private Evidence payload(ActualCohortPlan p)throws Exception{
        if(p==null)return null;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT payload,sha,sealed_at FROM cohort_seal WHERE id=?",new String[]{Long.toString(p.id)})){
            if(!c.moveToFirst())return null;
            byte[] compressed=c.getBlob(0);if(compressed.length>MAX_COMPRESSED)throw new IOException("Seal limit");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=new GZIPInputStream(new ByteArrayInputStream(compressed))){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>MAX)throw new IOException("Seal limit");out.write(b,0,n);}}
            return new Evidence(p,out.toByteArray(),c.getString(1),c.isNull(2)?null:c.getLong(2));
        }
    }
    private void save(ActualCohortPlan p,JSONObject result)throws Exception{
        byte[] raw=result.toString().getBytes(StandardCharsets.UTF_8);if(raw.length>MAX)throw new IOException("Seal limit");
        ByteArrayOutputStream out=new ByteArrayOutputStream();try(GZIPOutputStream gzip=new GZIPOutputStream(out)){gzip.write(raw);}
        if(out.size()>MAX_COMPRESSED)throw new IOException("Seal compressed limit");
        ContentValues v=new ContentValues();v.put("id",p.id);v.put("payload",out.toByteArray());v.put("sha",sha(raw));v.put("sealed_at",result.getLong("sealed_at"));
        getWritableDatabase().insertOrThrow("cohort_seal",null,v);
    }
    private ActualCohortPlan latestClosed(String market,long asOfMs){
        return first(CLOSED+" WHERE p.m=? AND (s.sealed_at<=? OR s.sealed_at IS NULL)",market,Long.toString(asOfMs));
    }
    /** L05 reads the latest closed series for this market at the requested time, even during a new run. */
    public synchronized ContradictionMemory.Index contradictionMemory(String market,long asOfMs)throws Exception{
        return memory(latestClosed(market,asOfMs),market,asOfMs);
    }
    public synchronized ContradictionMemory.Index contradictionMemory(long id,String market,long asOfMs)throws Exception{
        return memory(plan(id),market,asOfMs);
    }
    private ContradictionMemory.Index memory(ActualCohortPlan p,String market,long asOfMs)throws Exception{
        if(asOfMs<0||asOfMs>clock.millis())throw new IllegalArgumentException("Invalid memory as-of");
        if(p==null||!p.market.equals(market))return ContradictionMemory.empty();
        Evidence saved=payload(p);
        if(saved==null)return ContradictionMemory.empty();
        return ContradictionMemory.project(saved.root,saved.digest,market,asOfMs);
    }
    public synchronized byte[] exportEvidence()throws Exception{
        ActualCohortPlan p=first(CLOSED);
        if(p==null)throw new IllegalStateException("Сначала зафиксируй итог");
        return exportEvidence(p.id);
    }
    public synchronized byte[] exportEvidence(long id)throws Exception{
        Evidence saved=payload(plan(id));if(saved==null)throw new IllegalStateException("Сначала зафиксируй итог");
        CohortAudit.verify(saved.root);
        return ("ENAVERSE-ACTUAL-COHORT-1\n"+saved.raw+"\nSHA256 "+saved.digest+"\n").getBytes(StandardCharsets.UTF_8);
    }
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double x,double anchor){return (Math.log(x)-Math.log(anchor))*10000;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static final class Metrics{
        int issued,scored,up,down,hitUp,hitDown,flat,abstain,covered;double abs,sq,base,bias,width,interval;double[] pin=new double[3];
        final ValidationStatistics evidence=new ValidationStatistics();
        void add(long o,double y,double lo,double mid,double hi){
            evidence.add(o,y,mid);
            double e=mid-y;scored++;abs+=Math.abs(e);sq+=e*e;base+=Math.abs(y);bias+=e;width+=hi-lo;
            if(y>=lo&&y<=hi)covered++;interval+=hi-lo+10*Math.max(0,lo-y)+10*Math.max(0,y-hi);
            double[] v={lo,mid,hi},q={.1,.5,.9};for(int i=0;i<3;i++){double r=y-v[i];pin[i]+=r>=0?q[i]*r:(q[i]-1)*r;}
            if(y>0){up++;if(mid>0)hitUp++;}else if(y<0){down++;if(mid<0)hitDown++;}else flat++;if(y!=0&&mid==0)abstain++;
        }
        JSONObject json(int scheduled)throws JSONException{
            JSONArray p=new JSONArray();for(double x:pin)p.put(avg(x,scored));
            return new JSONObject().put("evidence",evidence.json(scheduled,issued,15)).put("scheduled",scheduled).put("issued",issued).put("scored",scored).put("mae",avg(abs,scored)).put("baseline_mae",avg(base,scored))
                .put("rmse",scored==0?JSONObject.NULL:Math.sqrt(sq/scored)).put("bias",avg(bias,scored)).put("skill",base>0?1-abs/base:JSONObject.NULL)
                .put("pinball",p).put("coverage",avg(covered,scored)).put("width",avg(width,scored)).put("interval_score",avg(interval,scored))
                .put("balanced_direction",up>0&&down>0?.5*(hitUp/(double)up+hitDown/(double)down):JSONObject.NULL)
                .put("up",up).put("down",down).put("flat",flat).put("correct_up",hitUp).put("correct_down",hitDown).put("direction_abstain",abstain);
        }
    }
    private static final String[] GROUPS={"forecast-legacy","cscalp-knn-v1-own","cscalp-knn-v1-peer"};
    /** Re-read real committed path and provenance; do not score unconfirmed or changed outputs. */
    private static double[][] proof(Store store,ActualCohortPlan p,long o,String family,String model,long calculation,long created,String input,String training,String output)throws Exception{
        SQLiteDatabase d=store.getReadableDatabase();
        try(Cursor c=d.rawQuery("SELECT model,build,calculation,created,input_sha,training_sha,output_sha FROM prediction_provenance WHERE m=? AND origin=? AND family=?",new String[]{p.market,Long.toString(o),family})){
            if(!c.moveToFirst()||!model.equals(c.getString(0))||!p.build.equals(c.getString(1))||calculation!=c.getLong(2)||created!=c.getLong(3)||!Objects.equals(input,c.getString(4))||!Objects.equals(training,c.getString(5))||!Objects.equals(output,c.getString(6)))return null;
        }
        try(Cursor c=d.rawQuery("SELECT payload FROM prediction_membership WHERE sha=?",new String[]{training})){
            if(!c.moveToFirst())return null;TrainingMembership membership=TrainingMembership.parse(c.getString(0));
            if(!training.equals(membership.sha256)||!membership.chronological(o,5))return null;
        }
        boolean scalp="CSCALP".equals(family);
        String sql=scalp?"SELECT h,anchor,lo,median,hi,created,model FROM scalp_points WHERE m=? AND origin=? ORDER BY h":"SELECT p.h,p.anchor,p.lo,p.median,p.hi,f.created,'forecast-legacy' FROM forecast_points p JOIN forecasts f ON f.m=p.m AND f.origin=p.origin WHERE p.m=? AND p.origin=? ORDER BY p.h";
        double[][] a=new double[4][5];int n=0;
        try(Cursor c=d.rawQuery(sql,new String[]{p.market,Long.toString(o)})){
            while(c.moveToNext()){
                if(n>=5||c.getInt(0)!=n+1||c.getLong(5)!=created||!model.equals(c.getString(6)))return null;
                for(int i=0;i<4;i++)a[i][n]=c.getDouble(i+1);if(n>0&&Double.compare(a[0][n],a[0][0])!=0)return null;n++;
            }
        }
        if(n!=5||!output.equals(ModelInputIdentity.output(a[0][0],a[1],a[2],a[3])))return null;
        return a;
    }
    public String seal(Store store)throws Exception{
        ActualCohortPlan p=plan();if(p==null)throw new IllegalStateException("Сначала зарегистрируй когорту");
        return seal(store,p.id);
    }
    public String seal(Store store,long id)throws Exception{
        synchronized(store){synchronized(this){
            ActualCohortPlan p=plan(id);if(p==null)throw new IllegalStateException("Неизвестная серия");
            Evidence old=payload(p);if(old!=null)return report(p,old.root);
            long now=clock.millis(),cutoff=p.end+ProspectiveEvaluation.GRACE;
            if(now<cutoff)throw new IllegalStateException("Итог доступен после окончания + 30 минут");
            Metrics[][] stats=new Metrics[3][5];for(int i=0;i<3;i++)for(int h=0;h<5;h++)stats[i][h]=new Metrics();
            JSONArray slots=new JSONArray();
            // One ordered scan per series, including simultaneous markets and empty slots.
            try(Cursor c=getReadableDatabase().rawQuery("SELECT model,status,calculation,attempt_origin,created,confirmed,input_sha,training_sha,output_sha,origin,family FROM cohort_observations WHERE cohort=? ORDER BY origin,family,confirmed,status",new String[]{Long.toString(id)})){
                boolean more=c.moveToFirst();
                for(long o=p.start;o<p.end;o+=p.step){
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Cohort interrupted");
                    JSONObject slot=new JSONObject().put("origin",o);
                    for(String family:new String[]{"CSCALP","FORECAST"}){
                        JSONArray events=new JSONArray();String model=null,input=null,training=null,output=null;long calculated=0,created=0,confirmed=0;
                        while(more&&c.getLong(9)==o&&family.equals(c.getString(10))){
                            events.put(new JSONObject().put("model",c.getString(0)).put("status",c.getString(1)).put("calculation",c.getLong(2)).put("attempt_origin",c.getLong(3)).put("created",c.getLong(4)).put("confirmed",c.getLong(5)));
                            if("PUBLISHED".equals(c.getString(1))&&c.getLong(3)==o&&c.getLong(2)<=c.getLong(4)&&c.getLong(4)>=o&&c.getLong(5)>=c.getLong(4)&&c.getLong(5)<=o+30000){
                                model=c.getString(0);calculated=c.getLong(2);created=c.getLong(4);confirmed=c.getLong(5);input=c.getString(6);training=c.getString(7);output=c.getString(8);
                            }
                            more=c.moveToNext();
                        }
                        JSONObject result=new JSONObject().put("observations",events);
                        slot.put(family,result);
                        if(model==null){result.put("state",events.length()==0?"UNOBSERVED":"NO_CONFIRMED_PUBLICATION");continue;}
                        int group=Arrays.asList(GROUPS).indexOf(model);
                        if(group<0||("FORECAST".equals(family)!=(group==0))||input==null||training==null||output==null){result.put("state","PROVENANCE_INVALID");continue;}
                        result.put("model",model).put("input_sha",input).put("training_sha",training).put("output_sha",output);
                        double[][] path=proof(store,p,o,family,model,calculated,created,input,training,output);
                        if(path==null){result.put("state","PROVENANCE_INVALID");continue;}
                        for(Metrics a:stats[group])a.issued++;
                        ResearchDataset.Row anchor=store.prospectiveRow(p.market,o-MIN);
                        if(!eligible(anchor,created)||Double.compare(anchor.bar.c,path[0][0])!=0){result.put("state","ANCHOR_UNVERIFIED");continue;}
                        result.put("state","CONFIRMED").put("anchor",anchor.bar.c).put("anchor_available",anchor.available);
                        JSONArray points=new JSONArray();for(int h=1;h<=5;h++){
                            ResearchDataset.Row y=store.prospectiveRow(p.market,o+(h-1)*MIN);
                            double lo=log(path[1][h-1],anchor.bar.c),mid=log(path[2][h-1],anchor.bar.c),hi=log(path[3][h-1],anchor.bar.c);
                            JSONObject point=new JSONObject().put("h",h).put("lo",lo).put("median",mid).put("hi",hi);
                            if(eligible(y,cutoff)&&y.received>confirmed&&y.available>confirmed){
                                double actual=log(y.bar.c,anchor.bar.c);stats[group][h-1].add(o,actual,lo,mid,hi);
                                point.put("state","SCORED").put("actual",actual).put("target_price",y.bar.c).put("target_received",y.received).put("target_available",y.available);
                            }else point.put("state",y==null?"TARGET_MISSING":"TARGET_UNVERIFIED");
                            points.put(point);
                        }result.put("points",points);
                    }slots.put(slot);
                }
                if(more)throw new IOException("Observation outside registered schedule");
            }
            JSONObject metrics=new JSONObject();for(int i=0;i<3;i++){JSONArray a=new JSONArray();for(Metrics m:stats[i])a.put(m.json(p.slots));metrics.put(GROUPS[i],a);}
            JSONObject result=new JSONObject().put("version",VERSION).put("series_id",p.id).put("automatic",p.automatic).put("protocol",p.protocol).put("schedule_slots",p.slots).put("step_minutes",p.step/MIN).put("statistics",ValidationStatistics.VERSION).put("market",p.market).put("build",p.build).put("registered",p.registered).put("start",p.start).put("end",p.end).put("cutoff",cutoff).put("sealed_at",now).put("slots",slots).put("metrics",metrics)
                .put("limits","All registered slots per horizon; CScalp own/peer selected dynamically, not independent simultaneous candidates. Paired persistence only; no external timestamp, full feature availability, significance, or promotion. Unobserved is not a known abstention; device stopped/late/skipped may cause it. Current known conflicts quarantined. No execution returns.");
            CohortAudit.verify(result);
            // A second helper may have completed the same seal. Never overwrite the winner.
            try{save(p,result);}catch(SQLiteConstraintException race){if(!isSealed(p.id))throw race;}
            return report(p,Objects.requireNonNull(payload(p)).root);
        }}
    }
    private static String report(ActualCohortPlan p,JSONObject result)throws JSONException{
        StringBuilder s=new StringBuilder("ACTUAL_MODEL_COHORT · серия №").append(p.id).append(" · итог зафиксирован\n").append(p.market)
                .append(" · ").append(java.time.Instant.ofEpochMilli(p.start)).append(" — ").append(java.time.Instant.ofEpochMilli(p.end))
                .append("\nBuild ").append(p.build);
        JSONObject m=result.getJSONObject("metrics");for(String name:GROUPS){s.append("\n\n").append(name);JSONArray a=m.getJSONArray(name);
            for(int i=0;i<5;i++){JSONObject x=a.getJSONObject(i);s.append("\n+").append(i+1).append("м · ").append(x.getInt("issued")).append("/").append(x.getInt("scheduled")).append(" подтверждённых · ").append(x.getInt("scored")).append(" оценено · MAE ").append(x.get("mae")).append(" / база ").append(x.get("baseline_mae")).append(" · skill ").append(x.get("skill"));}
        }
        s.append("\n\n").append(CohortAudit.pairedReport(result));
        return s.append("\n\n").append(result.getString("limits")).toString();
    }
    /** Existing sealed actual model evidence, grouped by exact build, model and horizon.
     * Full input features, measured runtime and regime at issuance were not recorded by this cohort. */
    public synchronized String lifecycleDrift(String market)throws Exception{
        long now=clock.millis();ActualCohortPlan p=latestClosed(market,now);
        Evidence saved=payload(p);
        if(saved==null||saved.root.getLong("sealed_at")>now)return "L06 · для "+market+" нет закрытой серии для оценки деградации";
        JSONObject r=saved.root;CohortAudit.verify(r);
        long split=r.getLong("start")+(r.getLong("end")-r.getLong("start"))/2,cutoff=r.getLong("cutoff");JSONArray slots=r.getJSONArray("slots");
        StringBuilder text=new StringBuilder("L06 · версионная диагностика ").append(market).append(" · серия №").append(p.id).append("\nBuild ").append(r.getString("build"));
        for(String group:GROUPS)for(int h=1;h<=5;h++){
            List<DriftMonitor.Row> rows=new ArrayList<>();
            for(int i=0;i<slots.length();i++){
                JSONObject slot=slots.getJSONObject(i),family=slot.getJSONObject("forecast-legacy".equals(group)?"FORECAST":"CSCALP");
                long origin=slot.getLong("origin"),known=0;boolean issued=false;double lo=Double.NaN,mid=Double.NaN,hi=Double.NaN,y=Double.NaN;
                if(group.equals(family.optString("model"))&&"CONFIRMED".equals(family.getString("state"))){
                    JSONObject q=family.getJSONArray("points").getJSONObject(h-1);issued=true;lo=q.getDouble("lo");mid=q.getDouble("median");hi=q.getDouble("hi");
                    if("SCORED".equals(q.getString("state"))){known=q.getLong("target_available");y=q.getDouble("actual");}
                }
                rows.add(new DriftMonitor.Row(origin,known,null,issued,y,lo,mid,hi,false,null));
            }
            JSONObject x=DriftMonitor.evaluate(rows,h,split,cutoff);text.append("\n").append(group).append(" +").append(h).append("м · ").append(x.getString("state")).append(" · ").append(x.getJSONObject("reference").getInt("scored")).append("/").append(x.getJSONObject("recent").getInt("scored")).append(" · ").append(x.getJSONArray("warnings"));
        }
        return text.append("\nНаблюдаемые исходы, не сертифицированный drift. Исторические признаки/режим/стоимость отсутствуют; не подменены. Legacy champion не изменяется.").toString();
    }
    public synchronized String status()throws Exception{return status(plan());}
    public synchronized String status(String market)throws Exception{return status(plan(market));}
    public synchronized String status(long id)throws Exception{return status(plan(id));}
    private String status(ActualCohortPlan p)throws Exception{
        if(p==null)return "Когорта не зарегистрирована.";
        Evidence saved=payload(p);if(saved!=null)return report(p,saved.root);
        return "ACTUAL_MODEL_COHORT · "+p.market+" · серия №"+p.id+(p.automatic?" · автоматическая":" · ручная")
                +"\nОкон с наблюдениями "+observedSlots(p.id)+"/"+p.slots
                +"\nНачало UTC "+java.time.Instant.ofEpochMilli(p.start)+"\nКонец UTC "+java.time.Instant.ofEpochMilli(p.end)
                +"\nBuild "+p.build+"\n"+p.protocol+" · "+p.slots+" фиксированных окон, шаг "+p.step/MIN+" мин, горизонты 1–5 мин."
                +"\nForecast учитывается отдельно. Для наблюдения CScalp выбери этот рынок."
                +(p.build.equals(BuildConfig.SOURCE_SHA)?"":" Сбор остановлен из-за смены версии.")
                +" Итог доступен через 30 минут после окончания.";
    }
}
