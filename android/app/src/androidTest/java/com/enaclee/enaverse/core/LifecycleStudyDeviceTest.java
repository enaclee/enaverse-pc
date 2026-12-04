package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class LifecycleStudyDeviceTest{
    static final long T=1800000000000L;static final String H="a".repeat(64),M="linear:BTCUSDT";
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
        RidgeReturnModel.Fitted m=(RidgeReturnModel.Fitted)new RidgeReturnModel().restore(a.getJSONObject("artifact"));JSONObject cal=LifecycleQualification.calibration(a,m);assertEquals(m.sha256(),cal.getString("artifact_sha"));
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
    @Test public void controlledDriftAndDelayedLabels()throws Exception{
        List<DriftMonitor.Row> rows=new ArrayList<>();long step=30*MIN,split=T+336*step,now=T+672*step;
        for(int i=0;i<672;i++){long o=T+i*step;boolean shifted=i>=336;double actual=shifted?20:5,mid=shifted?-20:4;
            rows.add(new DriftMonitor.Row(o,o+MIN,new double[]{shifted?12:0,1,2},true,actual,mid-3,mid,mid+3));}
        JSONObject d=DriftMonitor.evaluate(rows,1,split,now);assertEquals("REVIEW_REQUIRED",d.getString("state"));assertTrue(d.getJSONArray("warnings").toString().contains("FEATURE_SHIFT"));assertTrue(d.getJSONArray("warnings").toString().contains("PAIRED_SKILL_WARNING"));
        List<DriftMonitor.Row> missing=new ArrayList<>();for(int i=0;i<672;i++){long o=T+i*step;missing.add(new DriftMonitor.Row(o,now+MIN,i<336?new double[]{1,2,3}:null,true,5,0,4,8));}
        JSONObject m=DriftMonitor.evaluate(missing,1,split,now);assertEquals(0,m.getJSONObject("recent").getInt("scored"));assertTrue(m.getJSONArray("warnings").toString().contains("INPUT_MISSINGNESS"));assertFalse(m.getBoolean("promotion_allowed"));
    }
}
