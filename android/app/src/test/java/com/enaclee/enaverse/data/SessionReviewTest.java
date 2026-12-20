package com.enaclee.enaverse.data;
import org.junit.Test;
import org.json.*;
import com.enaclee.enaverse.core.*;
import static org.junit.Assert.*;
public class SessionReviewTest {
    @Test public void noFalseFinalStatusOrMissingMarketWins()throws Exception{
        JSONObject q=new JSONObject().put("status","STOPPED_SNAPSHOT").put("agent_lanes_quiesced",true)
            .put("captured_ms",100).put("autoscalp_audit",new AutoScalpAudit("s",10).json(100));
        assertEquals("LAST_SAVED_SESSION",ResearchZip.review(q,"",200).getString("scope"));
        assertEquals("SESSION_MISMATCH",ResearchZip.review(q,"other",200).getString("scope"));
        JSONObject r=ResearchZip.review(q,"s",200);
        assertTrue(r.getBoolean("verified_stop"));assertEquals(12,r.getJSONArray("markets").length());
        assertEquals(0,r.getInt("markets_with_samples"));
        assertTrue(r.getJSONArray("markets").getJSONObject(0).getJSONObject("learning").getJSONObject("nonoverlap_60s").isNull("mae_bps"));
        q.put("status","RUNNING_CHECKPOINT");
        assertFalse(ResearchZip.review(q,"s",200).getBoolean("verified_stop"));
    }
    @Test public void distinctCohortsAndNoTrainingOnMissingLabels()throws Exception{
        AutoScalpAudit a=new AutoScalpAudit("s",1);AutoScalp m=new AutoScalp();
        for(int i=0;i<=600;i++){
            long t=1000+i*5000L;
            AutoScalp.Frame f=QuoteFixtures.tick(m,t,new AutoScalp.Sample(t,99.99,100.01,.8,.8,LiveMarketState.Direction.UP),false);
            a.attempt("spot:BTCUSDT",t);a.saved("spot:BTCUSDT",1,f,1,false);
        }
        a.saved("spot:BTCUSDT",1,QuoteFixtures.tick(m,3100000,null,false),1,false,AutoScalpAudit.inputGap(true,false,true,null));
        JSONObject row=a.json(3100000).getJSONArray("markets").getJSONObject(0);
        JSONObject independent=row.getJSONObject("nonoverlap_60s");
        assertEquals(1,row.getJSONObject("no_input_reasons").getInt("UNCERTAIN_TRADES"));
        assertEquals(10,row.getJSONObject("by_model").getJSONObject("category-shrink-v1").getInt("eligible"));
        assertEquals(50,independent.getInt("matured"));assertEquals(1,independent.getInt("missing"));
        assertEquals(10,independent.getInt("eligible"));assertEquals(0,independent.getDouble("mae_bps"),0);
        assertTrue(row.getJSONObject("rolling_60s").getInt("matured")>50);
    }
}
