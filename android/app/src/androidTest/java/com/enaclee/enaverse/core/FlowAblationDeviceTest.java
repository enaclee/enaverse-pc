package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class FlowAblationDeviceTest{
    private static final long T=1800000000000L;private static final String HASH=TestStrings.repeat('a',64);
    private ResearchDataset fixture(double change){
        List<ResearchDataset.Row> r=new ArrayList<>();for(int i=0;i<1200;i++){long t=T+i*MIN;double p=100+(i>=960?change:0);r.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),"WS_CONFIRMED",t+MIN,t+MIN,0));}
        return new ResearchDataset("linear:BTCUSDT",T,T+1200*MIN,T+1201*MIN,T+720*MIN,T+960*MIN,2,1,1,0,r);
    }
    @Test public void actualFlowAblationCausalMatchedAndTestInvariant()throws Exception{
        ResearchDataset d=fixture(0);List<FlowResearch.Observation> flow=new ArrayList<>();
        for(int i=0;i<1200;i++){long t=T+i*MIN;flow.add(new FlowResearch.Observation(t,t+2*MIN,10+i%5,11));}
        JSONArray a=FlowAblationStudy.evidence(d,flow);JSONObject r=FlowAblationStudy.evaluate(d,HASH,a),s=FlowAblationStudy.evaluate(fixture(100),HASH,a);
        assertEquals(r.toString(),s.toString());assertTrue(r.getInt("scored")>0);assertEquals(r.getInt("scheduled"),r.getJSONArray("slots").length());
        for(String name:new String[]{"persistence","train-median","price-only","price-plus-flow"})assertEquals(0,r.getJSONObject("metrics").getJSONObject(name).getDouble("mae"),1e-10);
        JSONArray slots=r.getJSONArray("slots");for(int i=0;i<slots.length();i++){JSONObject x=slots.getJSONObject(i);if(x.has("recorded_available_at"))assertTrue(x.getLong("recorded_available_at")+MIN<=x.getLong("origin"));}
        JSONObject empty=FlowAblationStudy.evaluate(d,HASH,new JSONArray());assertEquals(0,empty.getInt("issued"));
    }
}
