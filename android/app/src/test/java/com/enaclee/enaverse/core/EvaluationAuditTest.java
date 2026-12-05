package com.enaclee.enaverse.core;
import org.junit.Test;
import org.json.JSONObject;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class EvaluationAuditTest{
    @Test public void admittedRunsAndDeduplicatedJournalAreDifferentDenominators()throws Exception{
        EvaluationAudit a=new EvaluationAudit();EvaluationAudit.Family f=EvaluationAudit.Family.CSCALP;
        a.begin(f);a.begin(f);a.decision(f,"QUOTE_UNAVAILABLE");a.decision(f,"QUOTE_UNAVAILABLE");
        a.write(f,1,false,false);a.end(f,EvaluationAudit.Exit.DECISION_STAGE_FINISHED);
        JSONObject mid=a.json().getJSONObject("families").getJSONObject("CSCALP");
        assertEquals(2,mid.getLong("started_computations"));assertEquals(1,mid.getLong("running"));assertTrue(mid.getBoolean("balanced"));
        assertEquals(2,mid.getJSONObject("decision_events_before_minute_dedup").getLong("QUOTE_UNAVAILABLE"));
        assertEquals(1,mid.getLong("journal_failed_events"));
        a.end(f,EvaluationAudit.Exit.DISCARDED_BEFORE_DECISION);
        a.begin(f);a.write(f,1,false,true);a.end(f,EvaluationAudit.Exit.INTERRUPTED);
        a.begin(f);a.write(f,1,true,false);a.end(f,EvaluationAudit.Exit.DECISION_STAGE_FINISHED);
        JSONObject end=a.json().getJSONObject("families").getJSONObject("CSCALP");
        assertEquals(4,end.getLong("completed_computations"));assertEquals(0,end.getLong("running"));assertTrue(end.getBoolean("balanced"));
        assertEquals(1,end.getLong("journal_submitted_events"));assertEquals(1,end.getLong("journal_skipped_events"));
        assertEquals(1,end.getJSONObject("exit_counts").getLong("DISCARDED_BEFORE_DECISION"));
    }
    @Test public void membershipHashDoesNotProveTimeOrder(){
        long t=1800000000000L;
        TrainingMembership good=TrainingMembership.create(Arrays.asList(t-30*MIN,t-20*MIN),Collections.singletonList(t-10*MIN),Collections.singletonList(t-20*MIN),Collections.singletonList(t-10*MIN),Collections.emptyList());
        assertTrue(good.chronological(t,5));assertTrue(TrainingMembership.parse(good.payload).chronological(t,5));
        TrainingMembership overlap=TrainingMembership.create(Collections.singletonList(t-12*MIN),Collections.singletonList(t-10*MIN),Collections.emptyList(),Collections.emptyList(),Collections.emptyList());
        assertFalse(overlap.chronological(t,5));
        TrainingMembership future=TrainingMembership.create(Collections.singletonList(t-20*MIN),Collections.singletonList(t-2*MIN),Collections.emptyList(),Collections.emptyList(),Collections.emptyList());
        assertFalse(future.chronological(t,5));
    }
    @Test public void latencyEmptyAndRecentSamplesAreExplicit()throws Exception{
        LatencyWindow w=new LatencyWindow(2);assertTrue(w.snapshot().json().isNull("p95_ns"));
        w.add(100);w.add(200);w.add(300);JSONObject j=w.snapshot().json();
        assertEquals(3,j.getLong("count"));assertEquals(2,j.getInt("recent_samples"));assertEquals(200,j.getLong("p50_ns"));assertEquals(300,j.getLong("p95_ns"));
    }
}
