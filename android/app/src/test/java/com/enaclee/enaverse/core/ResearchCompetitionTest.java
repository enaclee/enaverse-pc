package com.enaclee.enaverse.core;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Synthetic receipt shapes test accounting and chronology; never model-quality evidence. */
public class ResearchCompetitionTest {
    private static final long T=1800000000000L,STEP=30*MIN;
    private static final String C=repeat('a',64), A=repeat('b',64), I=repeat('c',64), H=repeat('d',64), S=repeat('e',64);
    private static String repeat(char c,int n){return new String(new char[n]).replace('\0',c);}
    private static JSONObject fixture(boolean incumbent)throws Exception {
        JSONArray slots=new JSONArray();
        for(int i=0;i<672;i++)slots.put(new JSONObject().put("origin",T+STEP*i).put("state","UNOBSERVED"));
        JSONObject r=new JSONObject().put("version","lifecycle-forward-v1").put("cohort",S)
            .put("candidate",C).put("artifact_sha",A).put("market","linear:BTCUSDT").put("build",repeat('a',40))
            .put("horizon",2).put("start",T).put("end",T+672*STEP).put("cutoff",T+673*STEP).put("sealed_at",T+673*STEP)
            .put("scheduled",672).put("scored",3).put("slots",slots).put("comparator",incumbent?I:JSONObject.NULL)
            .put("reference_revision",incumbent?4:0);
        slot(r,0,"SCORED",10,8,-2,false);
        slot(r,1,"SCORED",-10,-6,-12,true);
        slot(r,2,"SCORED",30,-2,Double.NaN,false);
        slot(r,3,"OOD",0,0,Double.NaN,false);
        slot(r,4,"TARGET_UNAVAILABLE",0,0,1,false);
        slot(r,5,"INPUT_UNVERIFIED",0,0,1,false);
        slot(r,6,"UNCONFIRMED",0,0,1,false);
        if(incumbent)r.put("paired_champion",new JSONObject().put("n",2).put("candidate_mae",3d).put("champion_mae",7d));
        return r;
    }
    private static void slot(JSONObject r,int i,String state,double actual,double candidate,double prior,boolean lateRegime)throws Exception{
        JSONObject s=r.getJSONArray("slots").getJSONObject(i);long o=s.getLong("origin");
        JSONObject a=new JSONObject().put("origin",o).put("cohort",S).put("artifact_sha",A).put("decision",o+5000)
            .put("completed",o+5001).put("state","OOD".equals(state)?"OOD":"ISSUED")
            .put("input_sha",H).put("regime","RANGE").put("regime_sha",H).put("regime_published",o+(lateRegime?5001:5000))
            .put("prediction",new JSONArray().put(candidate-20).put(candidate).put(candidate+20));
        if(!r.isNull("comparator")){
            a.put("comparator_sha",H).put("comparator_state",Double.isFinite(prior)?"ISSUED":"OOD");
            if(Double.isFinite(prior))a.put("comparator_median",prior);
        }
        s.put("observation",a).put("confirmed","UNCONFIRMED".equals(state)?0:o+5002).put("state",state);
        if("SCORED".equals(state))s.put("actual",actual).put("target_received",o+2*MIN).put("target_available",o+2*MIN+1);
    }
    private static JSONObject find(JSONObject r,String regime)throws Exception{
        JSONArray a=r.getJSONArray("by_regime");for(int i=0;i<a.length();i++){
            JSONObject row=a.getJSONObject(i);if(regime.equals(row.getString("regime")))return row;
        }
        throw new AssertionError("Missing regime");
    }
    @Test public void allMetricsShareOriginsAndKeepUnknownDenominators()throws Exception{
        JSONObject r=ResearchCompetition.audit(fixture(true)),all=r.getJSONObject("overall");
        assertEquals("DESCRIPTIVE_PAIRED",r.getString("state"));assertFalse(r.getBoolean("promotion_allowed"));
        assertEquals(672,all.getInt("scheduled"));assertEquals(3,all.getInt("challenger_scored"));assertEquals(2,all.getInt("compared"));
        assertEquals(1,all.getInt("incumbent_unpaired"));assertEquals(665,all.getInt("unobserved"));
        assertEquals(1,all.getInt("target_unavailable"));assertEquals(1,all.getInt("input_unverified"));
        assertEquals(1,all.getInt("unconfirmed"));assertEquals(1,all.getInt("challenger_abstained"));
        assertEquals(1,all.getInt("incumbent_direction_disagreements"));
        assertEquals(3,all.getDouble("challenger_mae_bps"),0);assertEquals(7,all.getDouble("incumbent_mae_bps"),0);
        assertEquals(10,all.getDouble("persistence_mae_bps"),0);
        assertEquals(H,r.getString("incumbent_artifact_sha"));
        JSONObject range=find(r,"RANGE"),unknown=find(r,"UNKNOWN");
        assertEquals(5,range.getInt("scheduled"));assertEquals(1,range.getInt("compared"));
        assertEquals(667,unknown.getInt("scheduled"));assertEquals(1,unknown.getInt("compared"));
        assertFalse(range.getBoolean("ranking_allowed"));
        assertTrue(ResearchCompetition.summary(r).contains("2 / 672"));
    }
    @Test public void noIncumbentUsesSameVerifiedRowsAsPersistence()throws Exception{
        JSONObject r=ResearchCompetition.audit(fixture(false)),all=r.getJSONObject("overall");
        assertEquals("BASELINE_ONLY",r.getString("state"));assertEquals(3,all.getInt("compared"));
        assertEquals(38d/3,all.getDouble("challenger_mae_bps"),1e-8);
        assertEquals(50d/3,all.getDouble("persistence_mae_bps"),1e-8);
        assertTrue(all.isNull("incumbent_mae_bps"));assertTrue(r.isNull("incumbent_artifact_sha"));
    }
    @Test public void firstChallengerCannotOverrideTheRecomputedBaseline()throws Exception{
        JSONObject r=fixture(false).put("state","RESEARCH_REVIEW_REQUIRED").put("mae",38d/3).put("zero_mae",50d/3);
        assertEquals("BASELINE_ONLY",ResearchCompetition.audit(r).getString("state"));
        r.put("mae",0);
        fails(r,"challenger aggregate mismatch");
        r.put("mae",38d/3).put("zero_mae",999);
        fails(r,"challenger aggregate mismatch");
        r.put("zero_mae",50d/3).getJSONArray("slots").getJSONObject(0).put("actual","10");
        fails(r,"actual");
    }
    @Test public void missingHistoricalMetadataDoesNotCreateComparisons()throws Exception{
        JSONObject r=fixture(true);r.getJSONArray("slots").getJSONObject(1).getJSONObject("observation").remove("comparator_sha");
        assertEquals("UNAVAILABLE_FORMAT",ResearchCompetition.audit(r).getString("state"));
        JSONObject unsupported=ResearchCompetition.audit(new JSONObject().put("version","legacy-summary"));
        assertEquals("UNAVAILABLE_FORMAT",unsupported.getString("state"));assertFalse(unsupported.has("overall"));
    }
    @Test public void rejectsMixedArtifactsChronologyAndAggregateMismatch()throws Exception{
        JSONObject r=fixture(true);
        r.getJSONArray("slots").getJSONObject(1).getJSONObject("observation").put("comparator_sha",I);
        fails(r,"incumbent artifact changed");
        r=fixture(true);r.getJSONArray("slots").getJSONObject(0).put("target_received",T+MIN);
        fails(r,"target clocks");
        r=fixture(true);r.getJSONObject("paired_champion").put("candidate_mae",0);
        fails(r,"incumbent aggregate mismatch");
        r=fixture(true);r.getJSONArray("slots").getJSONObject(671).put("origin",T);
        fails(r,"slot origin");
    }
    private static void fails(JSONObject r,String detail)throws Exception{
        try{ResearchCompetition.audit(r);fail("Expected "+detail);}
        catch(IllegalArgumentException ex){assertTrue(ex.getMessage(),ex.getMessage().contains(detail));}
    }
}
