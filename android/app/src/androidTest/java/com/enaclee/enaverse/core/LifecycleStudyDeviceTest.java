package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class LifecycleStudyDeviceTest{
    static final long T=1800000000000L;static final String H=TestStrings.repeat('a',64),M="linear:BTCUSDT";
    public static ResearchDataset fixture(long start,boolean changedTest,boolean delayed,boolean constant){
        List<ResearchDataset.Row> rows=new ArrayList<>();Random rng=new Random(31);double price=100,ret=0;
        for(int i=0;i<7200;i++){
            long t=start+i*MIN;double open=price;
            ret=constant?0:.95*ret+(rng.nextBoolean()?1:-1)*.5;price*=Math.exp(ret/10000);
            double c=price*(changedTest&&i>=5760?2:1),o=open*(changedTest&&i>=5760?2:1);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,o,Math.max(o,c),Math.min(o,c),c,10),"WS_CONFIRMED",t+MIN,t+MIN+(delayed?31000:0),0));
        }
        return new ResearchDataset(M,start,start+7200*MIN,start+7202*MIN,start+4320*MIN,start+5760*MIN,6,1,1,30000,rows);
    }
    @Test public void fixedFitMaturedLabelsAndTestIsolation()throws Exception{
        JSONObject a=LifecycleStudy.evaluate(fixture(T,false,false,false),H),b=LifecycleStudy.evaluate(fixture(T,true,false,false),H);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("scored")>=100);assertFalse(a.getBoolean("promotion_allowed"));
        JSONArray train=a.getJSONArray("train_members");long cut=a.getJSONObject("protocol").getLong("train_end");for(int i=0;i<train.length();i++){JSONArray r=train.getJSONArray(i);assertTrue(r.getLong(2)<=cut);assertTrue(r.getLong(0)+2*MIN<=cut);}
        assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        JSONObject late=LifecycleStudy.evaluate(fixture(T,false,true,false),H);assertEquals("INSUFFICIENT_TRAIN",late.getString("state"));assertEquals(0,late.getInt("issued"));
        JSONObject flat=LifecycleStudy.evaluate(fixture(T,false,false,true),H);assertEquals("HISTORICAL_NOT_BEATEN",flat.getString("state"));
        RidgeReturnModel.Fitted m=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(a.getJSONObject("artifact"));JSONObject cal=LifecycleQualification.calibration(a,m);assertEquals(m.sha256(),cal.getString("artifact_sha"));assertEquals(m.sha256(),LifecycleStudy.verifyTraining(a).sha256());
        JSONObject bad=new JSONObject(a.toString());bad.getJSONArray("train_members").getJSONArray(0).put(4,999);try{LifecycleStudy.verifyTraining(bad);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void calibrationRefusesAlteredEvidence()throws Exception{
        JSONObject a=LifecycleStudy.evaluate(fixture(T,false,false,false),H);
        RidgeReturnModel.Fitted model=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(a.getJSONObject("artifact"));
        JSONObject cal=LifecycleQualification.calibration(a,model);a.put("calibration",cal);
        assertEquals(cal.toString(),LifecycleQualification.verifyCalibration(a,model).toString());
        JSONObject bad=new JSONObject(a.toString());bad.getJSONObject("calibration").getJSONObject("fit").put("expansion_bps",999);
        try{LifecycleQualification.verifyCalibration(bad,model);fail();}catch(IllegalArgumentException expected){}
        bad=new JSONObject(a.toString());bad.put("scheduled",bad.getInt("scheduled")+1);
        try{LifecycleQualification.calibration(bad,model);fail();}catch(IllegalArgumentException expected){}
        bad=new JSONObject(a.toString());JSONArray slots=bad.getJSONArray("slots");boolean changed=false;
        for(int i=0;i<slots.length();i++){JSONObject row=slots.getJSONObject(i);if("SCORED".equals(row.getString("state"))&&row.getLong("origin")+2*MIN<=bad.getJSONObject("protocol").getLong("validation_end")&&row.getLong("available")<=bad.getJSONObject("protocol").getLong("validation_end")){
            row.getJSONArray("prediction").put(1,999);changed=true;break;}}
        assertTrue(changed);try{LifecycleQualification.calibration(bad,model);fail();}catch(IllegalArgumentException expected){}
        bad=new JSONObject(a.toString());bad.getJSONObject("protocol").put("horizon",2);
        try{LifecycleQualification.calibration(bad,model);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void futureWindowAndInsufficientEvidence()throws Exception{
        JSONObject a=LifecycleStudy.evaluate(fixture(T,false,false,false),H);RidgeReturnModel.Fitted m=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(a.getJSONObject("artifact"));JSONObject cal=LifecycleQualification.calibration(a,m);
        assertEquals("FROZEN_DEVELOPMENT_CALIBRATOR",cal.getString("state"));
        long registered=T+7203*MIN,start=LifecycleQualification.startAfter(registered),end=start+LifecycleQualification.SPAN;
        try{LifecycleQualification.evaluate(m,cal,registered,start,end,end,Collections.emptyMap());fail();}catch(IllegalArgumentException expected){}
        JSONObject r=LifecycleQualification.evaluate(m,cal,registered,start,end,end+LifecycleQualification.GRACE,Collections.emptyMap());
        assertEquals("OOS_INSUFFICIENT",r.getString("state"));assertEquals(LifecycleQualification.SLOTS,r.getJSONArray("slots").length());assertEquals(0,r.getInt("scored"));
        assertFalse(ChampionChallenger.eligible(r,null,m.sha256(),null));assertFalse(ChampionChallenger.productionAllowed());
        // Rebase one deterministically issued synthetic fixture window beyond registration.
        // This tests Android JSON round-trip and exact chronology, not performance or source discovery.
        JSONArray development=a.getJSONArray("slots");long sourceOrigin=0;
        for(int i=0;i<development.length()&&sourceOrigin==0;i++){
            JSONObject row=development.getJSONObject(i);
            if("SCORED".equals(row.getString("state")))sourceOrigin=row.getLong("origin");
        }
        assertTrue("fixture must have a known in-distribution window",sourceOrigin>0);
        Map<Long,ResearchDataset.Row> frozen=new TreeMap<>();
        for(ResearchDataset.Row row:fixture(T,false,false,false).rows()){
            Market.Bar old=row.bar;
            if(old.t<sourceOrigin-LifecycleStudy.LOOKBACK*MIN||old.t>sourceOrigin)continue;
            long t=start+old.t-sourceOrigin;
            Market.Bar bar=new Market.Bar(t,old.o,old.h,old.l,old.c,old.v);
            frozen.put(t,new ResearchDataset.Row(bar,"WS_CONFIRMED",t+MIN,t+MIN+5,0));
        }
        assertEquals(LifecycleStudy.LOOKBACK+1,frozen.size());
        long sealedAt=end+LifecycleQualification.GRACE;
        JSONObject report=new JSONObject(LifecycleQualification.evaluate(m,cal,registered,start,end,sealedAt,frozen).toString());
        assertEquals(1,report.getInt("scored"));
        assertEquals("REPRODUCED_LOCAL_HISTORICAL_ONLY",LifecycleQualification.verifySealedReplay(m,cal,registered,sealedAt,report).getString("state"));
        report.getJSONArray("slots").getJSONObject(0).put("available",sealedAt+1);
        try{LifecycleQualification.verifySealedReplay(m,cal,registered,sealedAt,report);fail("Replay accepted a label from the future");}
        catch(IllegalArgumentException expected){}

    }
    /** Synthetic fixed receipts with diagnostic blocks spread over both halves. */
    private static JSONObject referenceFixture(boolean shadow,long start,int n,String incumbent)throws Exception{
        long step=shadow?ChampionChallenger.FORWARD_STEP:LifecycleQualification.STEP;
        int scheduled=shadow?ChampionChallenger.FORWARD_SLOTS:LifecycleQualification.SLOTS;
        long end=start+scheduled*step,cutoff=end+30*MIN;
        JSONArray slots=new JSONArray();
        ValidationStatistics stats=new ValidationStatistics(),pairs=new ValidationStatistics();
        List<DriftMonitor.Row> drift=new ArrayList<>();
        String cohort=TestStrings.repeat('d',64);
        int seen=0;
        for(int i=0;i<scheduled;i++){
            long origin=start+i*step;
            boolean scored=seen*scheduled<(i+1)*n;
            JSONObject row=new JSONObject().put("origin",origin).put("state",scored?"SCORED":shadow?"UNOBSERVED":"INPUT_UNAVAILABLE");
            double hi=seen%5==4?1.5:2;
            if(scored){
                seen++;row.put("actual",2);
                stats.add(origin,2,1);
                JSONObject o=shadow?new JSONObject():row;
                o.put("input_sha",H).put("prediction",new JSONArray().put(0).put(1).put(hi));
                if(shadow){
                    o.put("origin",origin).put("cohort",cohort).put("artifact_sha",H).put("state","ISSUED")
                        .put("decision",origin+5000).put("completed",origin+5500).put("elapsed_ms",20)
                        .put("train_median",0).put("features",new JSONArray().put(1).put(2).put(3)).put("latest",origin);
                    if(incumbent!=null){
                        o.put("comparator_state","ISSUED").put("comparator_sha",TestStrings.repeat('f',64)).put("comparator_median",0);
                        pairs.add(origin,2,1);
                    }
                    row.put("observation",o).put("confirmed",origin+6000).put("target_available",origin+MIN+1).put("target_received",origin+MIN);
                }else row.put("available",origin+MIN+1);
            }
            if(shadow)drift.add(new DriftMonitor.Row(origin,scored?origin+MIN+1:0,scored?new double[]{1,2,3}:null,
                scored,2,0,1,hi,scored,null));
            slots.put(row);
        }
        JSONObject r=new JSONObject().put("version",shadow?ChampionChallenger.FORWARD_VERSION:LifecycleQualification.VERSION)
            .put("artifact_sha",H).put("market",M).put("horizon",1)
            .put("state",shadow?"RESEARCH_REVIEW_REQUIRED":"OOS_RESEARCH_ELIGIBLE")
            .put("start",start).put("end",end).put("cutoff",cutoff).put(shadow?"sealed_at":"evaluated_at",cutoff)
            .put("scheduled",scheduled).put("issued",n).put("scored",n).put("slots",slots).put("promotion_allowed",false)
            .put("statistics",stats.json(scheduled,n,1)).put("mae",1).put("zero_mae",2).put("median_mae",2).put("coverage",.8);
        if(!shadow)return r.put("raw_interval_score",2.9).put("expanded_interval_score",2.9).put("registered",T);
        return r.put("drift",DriftMonitor.evaluate(drift,1,start+(end-start)/2,cutoff)).put("mean_calc_ms",20)
            .put("comparator",incumbent==null?JSONObject.NULL:incumbent).put("reference_revision",incumbent==null?0:1)
            .put("paired_champion",new JSONObject().put("n",pairs.count()).put("candidate_mae",incumbent==null?JSONObject.NULL:1)
                .put("champion_mae",incumbent==null?JSONObject.NULL:2).put("diagnostics",pairs.json(scheduled,pairs.count(),1)))
            .put("cohort",cohort).put("candidate",TestStrings.repeat('c',64)).put("build",TestStrings.repeat('e',40));
    }
    @Test public void researchChampionGateRejectsWeakOrUnmatchedEvidence()throws Exception{
        String old=TestStrings.repeat('b',64),candidate=TestStrings.repeat('c',64),cohort=TestStrings.repeat('d',64),build=TestStrings.repeat('e',40);
        JSONObject q=referenceFixture(false,LifecycleQualification.startAfter(T),350,null);
        long start=q.getLong("end")+2*ChampionChallenger.FORWARD_STEP;
        JSONObject f=new JSONObject(referenceFixture(true,start,400,null).toString());
        assertTrue(ChampionChallenger.eligible(q,f,H,null)); assertFalse(ChampionChallenger.eligible(q,f,H,old));
        assertTrue(ChampionChallenger.forwardBinding(f,cohort,candidate,M,1,build,start,f.getLong("end"),null,0));
        assertFalse(ChampionChallenger.forwardBinding(f,cohort,candidate,"linear:ETHUSDT",1,build,start,f.getLong("end"),null,0));
        assertFalse(ChampionChallenger.forwardBinding(f,cohort,candidate,M,2,build,start,f.getLong("end"),null,0));
        assertFalse(ChampionChallenger.forwardBinding(f,cohort,candidate,M,1,build,start+MIN,f.getLong("end"),null,0));
        f.remove("comparator"); assertFalse(ChampionChallenger.eligible(q,f,H,null));f.put("comparator",JSONObject.NULL);
        f.put("issued",399); assertFalse(ChampionChallenger.eligible(q,f,H,null));f.put("issued",400);
        f.put("scored",399); assertFalse(ChampionChallenger.eligible(q,f,H,null));f.put("scored",400);
        long cutoff=f.getLong("cutoff");f.put("sealed_at",cutoff-1);assertFalse(ChampionChallenger.eligible(q,f,H,null));f.put("sealed_at",cutoff);
        JSONObject overlap=referenceFixture(true,q.getLong("end"),400,null);
        assertFalse(ChampionChallenger.eligible(q,overlap,H,null));
        JSONObject row=f.getJSONArray("slots").getJSONObject(0);row.put("target_available",cutoff+1);assertFalse(ChampionChallenger.eligible(q,f,H,null));row.put("target_available",start+MIN+1);
        assertFalse(ChampionChallenger.eligible(q,f,H,null,1)); // fitted median mismatch
        f.put("median_mae",.5);assertFalse(ChampionChallenger.eligible(q,f,H,null));f.put("median_mae",2);
        f.getJSONObject("statistics").put("skill",.9);assertFalse(ChampionChallenger.eligible(q,f,H,null));f.getJSONObject("statistics").put("skill",.5);
        row.getJSONObject("observation").put("elapsed_ms",500);assertFalse(ChampionChallenger.eligible(q,f,H,null));
        // A self-consistent tie with persistence cannot pass on the stored positive state.
        f=referenceFixture(true,start,400,null);
        for(int i=0;i<672;i++){
            JSONObject obs=f.getJSONArray("slots").getJSONObject(i).optJSONObject("observation");
            if(obs!=null)obs.getJSONArray("prediction").put(1,0);
        }
        f.put("mae",2);assertFalse(ChampionChallenger.eligible(q,f,H,null));
        f=referenceFixture(true,start,400,old);
        assertTrue(ChampionChallenger.eligible(q,f,H,old));assertFalse(ChampionChallenger.eligible(q,f,H,candidate));
        f.getJSONObject("paired_champion").put("n",401);assertFalse(ChampionChallenger.eligible(q,f,H,old));
        f.getJSONObject("paired_champion").put("n",400).put("candidate_mae",2);assertFalse(ChampionChallenger.eligible(q,f,H,old));
        assertFalse(ChampionChallenger.revisionMatches(Long.MAX_VALUE,Long.MAX_VALUE));assertFalse(ChampionChallenger.productionAllowed());
    }
    @Test public void controlledDriftAndDelayedLabels()throws Exception{
        List<DriftMonitor.Row> rows=new ArrayList<>();long step=30*MIN,split=T+336*step,now=T+672*step;
        for(int i=0;i<672;i++){long o=T+i*step;boolean shifted=i>=336;double actual=shifted?20:5,mid=shifted?-20:4;
            rows.add(new DriftMonitor.Row(o,o+MIN,new double[]{shifted?12:0,1,2},true,actual,mid-3,mid,mid+3));}
        JSONObject d=DriftMonitor.evaluate(rows,1,split,now);assertEquals("REVIEW_REQUIRED",d.getString("state"));assertTrue(d.getJSONArray("warnings").toString().contains("FEATURE_SHIFT"));assertTrue(d.getJSONArray("warnings").toString().contains("PAIRED_SKILL_WARNING"));
        List<DriftMonitor.Row> missing=new ArrayList<>();for(int i=0;i<672;i++){long o=T+i*step;missing.add(new DriftMonitor.Row(o,now+MIN,i<336?new double[]{1,2,3}:null,true,5,0,4,8));}
        JSONObject m=DriftMonitor.evaluate(missing,1,split,now);assertEquals(0,m.getJSONObject("recent").getInt("scored"));assertTrue(m.getJSONArray("warnings").toString().contains("INPUT_MISSINGNESS"));assertFalse(m.getBoolean("promotion_allowed"));assertTrue(d.getJSONArray("gain_change_block_ci").getDouble(1)<0);
        List<DriftMonitor.Row> unknown=new ArrayList<>();for(int i=0;i<672;i++){long o=T+i*step;unknown.add(new DriftMonitor.Row(o,o+MIN,null,true,5,0,4,8,false,null));}
        JSONObject u=DriftMonitor.evaluate(unknown,1,split,now);assertTrue(u.getJSONObject("recent").isNull("input_coverage"));assertFalse(u.getJSONArray("warnings").toString().contains("INPUT_MISSINGNESS"));
    }

    @Test public void datasetBoundVerificationRejectsSelfConsistentWrongTraining()throws Exception{
        ResearchDataset d=fixture(T,false,false,false);
        JSONObject report=LifecycleStudy.evaluate(d,H);
        assertEquals(LifecycleStudy.verifyTraining(report).sha256(),LifecycleStudy.verifyTrainingFromDataset(d,H,report).sha256());
        assertEquals(LifecycleStudy.verifyTraining(report).sha256(),LifecycleStudy.verifyTrainingFromDataset(fixture(T,true,false,false),H,report).sha256());
        JSONObject other=LifecycleStudy.evaluate(fixture(T,false,false,true),H);
        assertNotNull(LifecycleStudy.verifyTraining(other)); // internally coherent, but from a different source
        try{LifecycleStudy.verifyTrainingFromDataset(d,H,other);fail();}catch(IllegalArgumentException expected){}
        try{LifecycleStudy.verifyTrainingFromDataset(d,TestStrings.repeat('b',64),report);fail();}catch(IllegalArgumentException expected){}
        JSONObject bad=new JSONObject(report.toString());bad.put("train_scheduled",bad.getInt("train_scheduled")+1);
        try{LifecycleStudy.verifyTrainingFromDataset(d,H,bad);fail();}catch(IllegalArgumentException expected){}
    }
}
