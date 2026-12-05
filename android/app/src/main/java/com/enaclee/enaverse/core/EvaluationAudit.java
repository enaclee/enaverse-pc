package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Current process accounting, not an expected schedule or a forecast validation cohort. */
public final class EvaluationAudit{
    public enum Family{FORECAST,CSCALP}
    public enum Exit{DECISION_STAGE_FINISHED,DISCARDED_BEFORE_DECISION,INTERRUPTED,FAILED}
    private static final class Counts{
        long started,running,writeBatches,writeEvents,writeFailed,writeFailedEvents,writeSkippedEvents;
        final EnumMap<Exit,Long> exits=new EnumMap<>(Exit.class);
        final TreeMap<String,Long> decisions=new TreeMap<>();
    }
    private final EnumMap<Family,Counts> families=new EnumMap<>(Family.class);
    public EvaluationAudit(){for(Family f:Family.values())families.put(f,new Counts());}
    public synchronized void begin(Family f){Counts c=families.get(f);c.started++;c.running++;}
    public synchronized void end(Family f,Exit exit){Counts c=families.get(f);if(c.running<=0)throw new IllegalStateException("Unpaired computation exit");c.running--;c.exits.merge(exit,1L,Long::sum);}
    public synchronized void decision(Family f,String status){
        Counts c=families.get(f);String key=status!=null&&status.matches("[A-Z0-9_]{1,80}")?status:"INVALID_STATUS";
        if(!c.decisions.containsKey(key)&&c.decisions.size()>=64)key="OTHER";c.decisions.merge(key,1L,Long::sum);
    }
    public synchronized void write(Family f,int events,boolean ok,boolean skipped){
        if(events<=0)return;Counts c=families.get(f);
        if(skipped)c.writeSkippedEvents+=events;else if(ok){c.writeBatches++;c.writeEvents+=events;}else{c.writeFailed++;c.writeFailedEvents+=events;}
    }
    public synchronized JSONObject json()throws JSONException{
        JSONObject out=new JSONObject();
        for(Family f:Family.values()){
            Counts c=families.get(f);JSONObject exits=new JSONObject(),decisions=new JSONObject();long finished=0;
            for(Exit e:Exit.values()){long n=c.exits.getOrDefault(e,0L);finished+=n;exits.put(e.name(),n);}
            for(Map.Entry<String,Long> x:c.decisions.entrySet())decisions.put(x.getKey(),x.getValue());
            out.put(f.name(),new JSONObject().put("started_computations",c.started).put("running",c.running).put("completed_computations",finished).put("balanced",c.started==finished+c.running).put("exit_counts",exits).put("decision_events_before_minute_dedup",decisions).put("journal_successful_batches",c.writeBatches).put("journal_submitted_events",c.writeEvents).put("journal_failed_batches",c.writeFailed).put("journal_failed_events",c.writeFailedEvents).put("journal_skipped_events",c.writeSkippedEvents));
        }
        return new JSONObject().put("version","evaluation-session-v1").put("families",out).put("scope","Admitted computation calls in current process session; FORECAST is a multi-market batch, CSCALP selected market. Decision events are not unique origins or scheduled slots. Running at checkpoint is unknown final outcome. Successful append may deduplicate. No exchange-wide coverage or promotion.");
    }
}
