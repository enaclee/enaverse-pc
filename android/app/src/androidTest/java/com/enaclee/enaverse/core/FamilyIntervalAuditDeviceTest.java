package com.enaclee.enaverse.core;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class FamilyIntervalAuditDeviceTest{
    @Test public void earlyOnlyExpansionAndLaterMetrics()throws Exception{
        long start=1800000000000L,split=start+720*MIN,end=start+1440*MIN;JSONObject baseProtocol=new JSONObject().put("version","fixture");
        JSONObject p=new JSONObject().put("base_protocol",baseProtocol).put("calibration_end",split).put("embargo",1);
        JSONArray slots=new JSONArray();
        for(int i=0;i<240;i++){long o=start+i*6*MIN;JSONArray preds=new JSONArray();for(int m=0;m<6;m++)preds.put(new JSONArray().put(-1).put(0).put(1));
            slots.put(new JSONObject().put("origin",o).put("state","SCORED").put("predictions",preds).put("fit_sha","fixture").put("actual",i<120?2:100).put("target_available",o+MIN));}
        JSONObject base=new JSONObject().put("protocol",baseProtocol).put("scheduled",slots.length()).put("slots",slots);
        JSONObject a=FamilyIntervalAudit.evaluateBase(p,base,FamilyIntervalAudit.Family.REGRESSION,1,1,start,end);
        JSONObject h=a.getJSONObject("audits").getJSONArray("ridge-fixed").getJSONObject(0);
        assertEquals(1,h.getJSONObject("calibration").getDouble("expansion_bps"),0);assertTrue(h.getBoolean("calibration_healthy"));assertTrue(h.getInt("scored")>0);
        assertEquals(0,h.getJSONObject("expanded_paired").getDouble("coverage"),0);
        for(int i=120;i<slots.length();i++)slots.getJSONObject(i).put("actual",0);
        JSONObject b=FamilyIntervalAudit.evaluateBase(p,base,FamilyIntervalAudit.Family.REGRESSION,1,1,start,end),j=b.getJSONObject("audits").getJSONArray("ridge-fixed").getJSONObject(0);
        assertEquals(h.getJSONObject("calibration").toString(),j.getJSONObject("calibration").toString());assertEquals(1,j.getJSONObject("expanded_paired").getDouble("coverage"),0);
        assertEquals(j.getInt("scheduled"),j.getJSONArray("decisions").length());assertFalse(j.getBoolean("promotion_allowed"));
    }
    @Test public void insufficientCalibrationRefusesAllHorizons()throws Exception{
        long start=1800000000000L,split=start+720*MIN,end=start+1440*MIN;JSONObject baseProtocol=new JSONObject().put("version","fixture");
        JSONObject p=new JSONObject().put("base_protocol",baseProtocol).put("calibration_end",split).put("embargo",5);
        JSONArray slots=new JSONArray();for(int i=0;i<24;i++)slots.put(new JSONObject().put("origin",start+i*60*MIN).put("state","MATCHED_INPUT_UNAVAILABLE"));
        JSONObject base=new JSONObject().put("protocol",baseProtocol).put("scheduled",slots.length()).put("slots",slots);
        JSONObject a=FamilyIntervalAudit.evaluateBase(p,base,FamilyIntervalAudit.Family.SCALP,1,5,start,end);
        JSONArray h=a.getJSONObject("audits").getJSONArray("cscalp-v2-own-equal");assertEquals(5,h.length());
        for(int i=0;i<5;i++){JSONObject r=h.getJSONObject(i);assertFalse(r.getBoolean("calibration_healthy"));assertEquals(0,r.getInt("issued"));assertTrue(r.getJSONObject("expanded_paired").isNull("coverage"));}
    }
}
