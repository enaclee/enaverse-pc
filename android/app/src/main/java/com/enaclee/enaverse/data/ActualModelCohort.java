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
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Local, registered actual legacy-model cohort. No historical backdating, no execution.
 * All slots remain in denominator; the model selection policy is unchanged.
 * Local post-market-commit observation is not external timestamp attestation. */
public final class ActualModelCohort extends SQLiteOpenHelper {
    public static final String NAME="actual-model-cohort.db",VERSION="actual-model-cohort-v1";
    private static final int CAP=12000,MAX=4*1024*1024,MAX_COMPRESSED=1024*1024;
    public ActualModelCohort(Context c,String name){super(c,name,null,2);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE plan(id INTEGER PRIMARY KEY CHECK(id=1),m TEXT NOT NULL,build TEXT NOT NULL,registered INTEGER NOT NULL,start INTEGER NOT NULL,end INTEGER NOT NULL,protocol TEXT NOT NULL DEFAULT 'actual-24h-v1')");
        d.execSQL("CREATE TABLE observations(origin INTEGER NOT NULL,family TEXT NOT NULL,model TEXT NOT NULL,status TEXT NOT NULL,calculation INTEGER NOT NULL,attempt_origin INTEGER NOT NULL,created INTEGER NOT NULL,confirmed INTEGER NOT NULL,input_sha TEXT,training_sha TEXT,output_sha TEXT,PRIMARY KEY(origin,family,status)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE seal(id INTEGER PRIMARY KEY CHECK(id=1),payload BLOB NOT NULL,sha TEXT NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){d.execSQL("ALTER TABLE plan ADD COLUMN protocol TEXT NOT NULL DEFAULT 'actual-24h-v1'");return;}throw new IllegalStateException("Unsupported actual cohort migration");}
    public synchronized ActualCohortPlan plan(){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT m,build,registered,start,end,protocol FROM plan WHERE id=1",null)){
            return c.moveToFirst()?new ActualCohortPlan(c.getString(0),c.getString(1),c.getString(5),c.getLong(2),c.getLong(3),c.getLong(4)):null;
        }
    }
    public synchronized void register(String market){
        if(plan()!=null)throw new IllegalStateException("Когорта уже зарегистрирована");
        long now=System.currentTimeMillis();ActualCohortPlan p=ActualCohortPlan.create(market,BuildConfig.SOURCE_SHA,now);
        ContentValues v=new ContentValues();v.put("id",1);v.put("m",p.market);v.put("build",p.build);v.put("registered",p.registered);v.put("start",p.start);v.put("end",p.end);v.put("protocol",p.protocol);getWritableDatabase().insertOrThrow("plan",null,v);
    }
    /** Called after the real market journal transaction returned, not on simulated/replayed paths. */
    public synchronized void observe(ActualCohortPlan p,ModelAttemptJournal.Event e,ModelInputIdentity input){
        if(p==null||!p.build.equals(BuildConfig.SOURCE_SHA)||!p.market.equals(e.market))return;
        boolean published="PUBLISHED".equals(e.status);long slot=published?e.origin:e.slot(),now=System.currentTimeMillis();
        if(!p.slot(slot)||now<slot||now>slot+30000||e.observed<slot||e.observed>now)return;
        if(published&&(input==null||e.membership==null||e.output==null))return;
        SQLiteDatabase d=getWritableDatabase();
        try(Cursor c=d.rawQuery("SELECT 1 FROM observations WHERE origin=? AND family=? AND status=?",new String[]{Long.toString(slot),e.family,e.status})){if(c.moveToFirst())return;}
        try(Cursor c=d.rawQuery("SELECT count(*) FROM observations",null)){c.moveToFirst();if(c.getLong(0)>=CAP)throw new IllegalStateException("Actual cohort quota");}
        ContentValues v=new ContentValues();v.put("origin",slot);v.put("family",e.family);v.put("model",e.model);v.put("status",e.status);v.put("calculation",e.calculation);v.put("attempt_origin",e.origin);v.put("created",e.observed);v.put("confirmed",now);
        if(input!=null)v.put("input_sha",input.sha256);if(e.membership!=null)v.put("training_sha",e.membership.sha256);v.put("output_sha",e.output);
        d.insertOrThrow("observations",null,v);
    }
    private static String sha(byte[] b)throws Exception{return ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(b));}
    private String payload()throws Exception{
        try(Cursor c=getReadableDatabase().rawQuery("SELECT payload,sha FROM seal WHERE id=1",null)){
            if(!c.moveToFirst())return null;
            byte[] compressed=c.getBlob(0);if(compressed.length>MAX_COMPRESSED)throw new IOException("Seal limit");
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(InputStream in=new GZIPInputStream(new ByteArrayInputStream(compressed))){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>MAX)throw new IOException("Seal limit");out.write(b,0,n);}}
            byte[] raw=out.toByteArray();if(!sha(raw).equals(c.getString(1)))throw new IOException("Seal damaged");
            return new String(raw,StandardCharsets.UTF_8);
        }
    }
    private void save(JSONObject result)throws Exception{
        byte[] raw=result.toString().getBytes(StandardCharsets.UTF_8);if(raw.length>MAX)throw new IOException("Seal limit");
        ByteArrayOutputStream out=new ByteArrayOutputStream();try(GZIPOutputStream gzip=new GZIPOutputStream(out)){gzip.write(raw);}
        if(out.size()>MAX_COMPRESSED)throw new IOException("Seal compressed limit");
        ContentValues v=new ContentValues();v.put("id",1);v.put("payload",out.toByteArray());v.put("sha",sha(raw));getWritableDatabase().insertOrThrow("seal",null,v);
    }
    /** L05 read-only; missing seal, wrong market, and a pre-seal as-of are indistinguishable. */
    public synchronized ContradictionMemory.Index contradictionMemory(String market,long asOfMs)throws Exception{
        if(asOfMs<0||asOfMs>System.currentTimeMillis())throw new IllegalArgumentException("Invalid memory as-of");
        String raw=payload();
        if(raw==null)return ContradictionMemory.empty();
        return ContradictionMemory.project(new JSONObject(raw),sha(raw.getBytes(StandardCharsets.UTF_8)),market,asOfMs);
    }
    public synchronized byte[] exportEvidence()throws Exception{
        String s=payload();if(s==null)throw new IllegalStateException("Сначала зафиксируй итог");
        CohortAudit.verify(new JSONObject(s));
        return ("ENAVERSE-ACTUAL-COHORT-1\n"+s+"\nSHA256 "+sha(s.getBytes(StandardCharsets.UTF_8))+"\n").getBytes(StandardCharsets.UTF_8);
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
        synchronized(store){synchronized(this){
            String old=payload();if(old!=null)return report(new JSONObject(old));
            ActualCohortPlan p=plan();if(p==null)throw new IllegalStateException("Сначала зарегистрируй когорту");
            long now=System.currentTimeMillis(),cutoff=p.end+ProspectiveEvaluation.GRACE;
            if(now<cutoff)throw new IllegalStateException("Итог доступен после окончания + 30 минут");
            Metrics[][] stats=new Metrics[3][5];for(int i=0;i<3;i++)for(int h=0;h<5;h++)stats[i][h]=new Metrics();
            JSONArray slots=new JSONArray();
            for(long o=p.start;o<p.end;o+=p.step){
                if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Cohort interrupted");
                JSONObject slot=new JSONObject().put("origin",o);
                for(String family:new String[]{"FORECAST","CSCALP"}){
                    JSONArray events=new JSONArray();String model=null,input=null,training=null,output=null;long calculated=0,created=0,confirmed=0;
                    try(Cursor c=getReadableDatabase().rawQuery("SELECT model,status,calculation,attempt_origin,created,confirmed,input_sha,training_sha,output_sha FROM observations WHERE origin=? AND family=? ORDER BY confirmed,status",new String[]{Long.toString(o),family})){
                        while(c.moveToNext()){
                            events.put(new JSONObject().put("model",c.getString(0)).put("status",c.getString(1)).put("calculation",c.getLong(2)).put("attempt_origin",c.getLong(3)).put("created",c.getLong(4)).put("confirmed",c.getLong(5)));
                            if("PUBLISHED".equals(c.getString(1))&&c.getLong(3)==o&&c.getLong(2)<=c.getLong(4)&&c.getLong(4)>=o&&c.getLong(5)>=c.getLong(4)&&c.getLong(5)<=o+30000){
                                model=c.getString(0);calculated=c.getLong(2);created=c.getLong(4);confirmed=c.getLong(5);input=c.getString(6);training=c.getString(7);output=c.getString(8);
                            }
                        }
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
            JSONObject metrics=new JSONObject();for(int i=0;i<3;i++){JSONArray a=new JSONArray();for(Metrics m:stats[i])a.put(m.json(p.slots));metrics.put(GROUPS[i],a);}
            JSONObject result=new JSONObject().put("version",VERSION).put("protocol",p.protocol).put("schedule_slots",p.slots).put("step_minutes",p.step/MIN).put("statistics",ValidationStatistics.VERSION).put("market",p.market).put("build",p.build).put("registered",p.registered).put("start",p.start).put("end",p.end).put("cutoff",cutoff).put("sealed_at",now).put("slots",slots).put("metrics",metrics)
                .put("limits","All registered slots per horizon; CScalp own/peer selected dynamically, not independent simultaneous candidates. Paired persistence only; no external timestamp, full feature availability, significance, or promotion. Unobserved is not a known abstention; device stopped/late/skipped may cause it. Current known conflicts quarantined. No execution returns.");
            CohortAudit.verify(result);save(result);return report(new JSONObject(Objects.requireNonNull(payload())));
        }}
    }
    private static String report(JSONObject result)throws JSONException{
        StringBuilder s=new StringBuilder("ACTUAL_MODEL_COHORT · итог зафиксирован\n").append(result.getString("market"));
        JSONObject m=result.getJSONObject("metrics");for(String name:GROUPS){s.append("\n\n").append(name);JSONArray a=m.getJSONArray(name);
            for(int i=0;i<5;i++){JSONObject x=a.getJSONObject(i);s.append("\n+").append(i+1).append("м · ").append(x.getInt("issued")).append("/").append(x.getInt("scheduled")).append(" подтверждённых · ").append(x.getInt("scored")).append(" оценено · MAE ").append(x.get("mae")).append(" / база ").append(x.get("baseline_mae")).append(" · skill ").append(x.get("skill"));}
        }
        s.append("\n\n").append(CohortAudit.pairedReport(result));
        return s.append("\n\n").append(result.getString("limits")).toString();
    }
    /** Existing sealed actual model evidence, grouped by exact build, model and horizon.
     * Full input features, measured runtime and regime at issuance were not recorded by this cohort. */
    public synchronized String lifecycleDrift(String market)throws Exception{
        String raw=payload();if(raw==null)return "L06 · нет запечатанной actual-когорты; оценка деградации недоступна";
        JSONObject r=new JSONObject(raw);if(!market.equals(r.getString("market")))return "L06 · запечатанная когорта относится к "+r.getString("market");
        long split=r.getLong("start")+(r.getLong("end")-r.getLong("start"))/2,cutoff=r.getLong("cutoff");JSONArray slots=r.getJSONArray("slots");
        StringBuilder text=new StringBuilder("L06 · версионная диагностика ").append(market).append("\nBuild ").append(r.getString("build"));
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
    public synchronized String status()throws Exception{
        String s=payload();if(s!=null)return report(new JSONObject(s));ActualCohortPlan p=plan();if(p==null)return "Когорта не зарегистрирована.";
        return "ACTUAL_MODEL_COHORT · "+p.market+"\nНачало UTC "+java.time.Instant.ofEpochMilli(p.start)+"\nКонец UTC "+java.time.Instant.ofEpochMilli(p.end)+"\nBuild "+p.build+"\n"+p.protocol+" · "+p.slots+" фиксированных окон, шаг "+p.step/MIN+" мин, 1–5 горизонты. Сбор только в этой сборке; CScalp должен оставаться выбран на этом рынке. "+(p.build.equals(BuildConfig.SOURCE_SHA)?"":"Сбор остановлен из-за смены версии. ")+"Итог только после окончания +30 минут.";
    }
}
