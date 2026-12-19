package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

public class AdaptiveLifecycleCutoffTest {
    private static final long T=1800000000000L;
    private static final String H=new String(new char[64]).replace('\0','a');
    private static ResearchDataset fixture(long lateAt) {
        long train=T+1200*MIN,validation=T+1600*MIN,end=T+2000*MIN;
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<2000;i++){
            long t=T+i*MIN;Market.Bar b=new Market.Bar(t,100,100,100,100,1);
            rows.add(new ResearchDataset.Row(b,"WS_CONFIRMED",t+MIN,t==lateAt?validation+1:t+MIN,0));
        }
        return new ResearchDataset("linear:BTCUSDT",T,end,end,train,validation,6,1,1,30000,rows);
    }
    @Test public void aValidationLabelFirstSeenDuringTestCannotScoreAnAdaptiveCandidate() throws Exception {
        ResearchDataset base=fixture(-1);
        JSONObject reference=LifecycleStudy.evaluate(base,H);
        JSONArray slots=reference.getJSONArray("slots");long origin=-1;
        for(int i=0;i<slots.length();i++)if("SCORED".equals(slots.getJSONObject(i).getString("state"))){
            origin=slots.getJSONObject(i).getLong("origin");break;
        }
        assertTrue(origin>=base.trainEnd);
        ResearchDataset delayed=fixture(origin);
        JSONObject legacy=LifecycleStudy.evaluate(delayed,H),adaptive=LifecycleStudy.evaluate(delayed,H,true);
        assertEquals(legacy.getInt("scored")-1,adaptive.getInt("scored"));
        assertEquals(delayed.validationEnd,adaptive.getJSONObject("protocol").getLong("adaptive_validation_cutoff"));
        assertFalse(legacy.getJSONObject("protocol").has("adaptive_validation_cutoff"));
        assertEquals(legacy.getJSONArray("train_members").toString(),adaptive.getJSONArray("train_members").toString());
        assertEquals(legacy.getJSONObject("artifact").getString("sha256"),LifecycleStudy.verifyTrainingFromDataset(delayed,H,adaptive).sha256());
        assertFalse(adaptive.getBoolean("promotion_allowed"));
    }
}
