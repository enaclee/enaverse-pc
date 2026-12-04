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
    }
    @Test public void researchChampionGateRejectsWeakOrUnmatchedEvidence()throws Exception{
        JSONObject q=new JSONObject().put("artifact_sha",H).put("state","OOS_RESEARCH_ELIGIBLE").put("end",T);
        JSONObject f=new JSONObject().put("artifact_sha",H).put("state","RESEARCH_REVIEW_REQUIRED").put("start",T+MIN).put("scored",400).put("drift",new JSONObject().put("state","NO_WARNING")).put("mean_calc_ms",20).put("coverage",.8).put("comparator",JSONObject.NULL);
        assertTrue(ChampionChallenger.eligible(q,f,H,null));assertFalse(ChampionChallenger.eligible(q,f,H,"old"));
        f.put("comparator","old").put("paired_champion",new JSONObject().put("n",400).put("candidate_mae",1).put("champion_mae",2).put("diagnostics",new JSONObject().put("state","REPLICATION_REQUIRED")));
        assertTrue(ChampionChallenger.eligible(q,f,H,"old"));assertFalse(ChampionChallenger.eligible(q,f,H,"other"));
        f.getJSONObject("paired_champion").put("candidate_mae",2);assertFalse(ChampionChallenger.eligible(q,f,H,"old"));
        f.put("comparator",JSONObject.NULL).put("scored",30);assertFalse(ChampionChallenger.eligible(q,f,H,null));assertFalse(ChampionChallenger.productionAllowed());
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
