package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ScalpV2DeviceTest{
    private static final long T=1800000000000L;
    private static final String M="linear:BTCUSDT",P="spot:BTCUSDT",HASH=TestStrings.repeat('a',64);
    private MultiMarketStudy.Dataset fixture(boolean mutateTest,boolean latePeer){
        Map<String,List<ResearchDataset.Row>> rows=new LinkedHashMap<>();for(Market m:Market.defaults())rows.put(m.id,new ArrayList<>());
        for(int i=0;i<4320;i++){
            long t=T+i*MIN;double price=100+Math.sin(i*.07)+.2*Math.sin(i*.23)+(mutateTest&&i>=3456?300:0);
            for(String id:Arrays.asList(M,P)){
                double p=id.equals(P)?price+.1*Math.sin(i*.13):price;
                rows.get(id).add(new ResearchDataset.Row(new Market.Bar(t,p,p+.02,p-.02,p,10+i%7),"WS_CONFIRMED",t+MIN,t+MIN+(latePeer&&id.equals(P)?31000:0),0));
            }
        }
        return new MultiMarketStudy.Dataset(M,T,T+4320*MIN,T+4321*MIN,rows);
    }
    @Test public void actualMatchedAnalogExperimentAndFutureMutation()throws Exception{
        JSONObject a=ScalpV2Study.evaluate(fixture(false,false),HASH),b=ScalpV2Study.evaluate(fixture(true,false),HASH);
        assertEquals(a.toString(),b.toString());
        assertTrue(a.getInt("eligible_inputs")>0);assertTrue(a.getJSONArray("inner_fit_origins").length()>=100);
        assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());assertTrue(a.getInt("scheduled")<=32);
        for(int i=0;i<4;i++){JSONObject m=a.getJSONArray("models").getJSONObject(i);assertEquals("FIT",m.getString("state"));assertEquals(6,m.getJSONArray("inner_trials").length());JSONObject artifact=m.getJSONObject("artifact"),payload=artifact.getJSONObject("payload");assertEquals(RidgeReturnModel.sha(payload.toString()),artifact.getString("sha256"));assertEquals(payload.getInt("n"),payload.getJSONArray("samples").length());assertTrue(Arrays.asList(1d,.5d,2d).contains(m.getDouble("group_weight")));}
        assertEquals(5,a.getJSONArray("train_median").length());
        int issued=0;JSONArray slots=a.getJSONArray("slots");
        for(int i=0;i<slots.length();i++){JSONObject slot=slots.getJSONObject(i);if(!slot.has("candidates"))continue;JSONArray models=slot.getJSONArray("candidates");
            for(int j=0;j<models.length();j++){JSONObject m=models.getJSONObject(j);if(!"ISSUED".equals(m.getString("state")))continue;issued++;JSONArray n=m.getJSONArray("neighbors");assertTrue(n.length()==16||n.length()==32);
                for(int k=0;k<n.length();k++)assertTrue(n.getJSONObject(k).getLong("origin")+10*MIN<=T+2592*MIN);
                JSONArray qs=m.getJSONArray("quantiles");for(int k=0;k<5;k++){JSONArray q=qs.getJSONArray(k);assertTrue(q.getDouble(0)<=q.getDouble(1)&&q.getDouble(1)<=q.getDouble(2));}}
        }assertTrue(issued>0);
        JSONObject late=ScalpV2Study.evaluate(fixture(false,true),HASH);assertEquals(0,late.getInt("eligible_inputs"));assertEquals(0,late.getJSONArray("training_origins").length());
    }
}
