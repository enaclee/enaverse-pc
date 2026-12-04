package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class HypothesisEngineDeviceTest{
    static final long T=1800000000000L;
    static final String HASH=TestStrings.repeat('a',64),M="linear:BTCUSDT";
    public static ResearchDataset fixture(long start,boolean nullOuter,boolean mutateTest,boolean late){
        // Alternating independent signs and volumes: following return magnitude depends on previous signed volume.
        // Price-only return is deliberately less informative. This is a synthetic fixture, not market evidence.
        Random rng=new Random(4242);List<ResearchDataset.Row> rows=new ArrayList<>();double price=100,prev=0;
        for(int i=0;i<7200;i++){
            long t=start+i*MIN;double open=price;
            double sign=rng.nextBoolean()?1:-1;double vol=rng.nextBoolean()?10:100;
            double r=i==0?1:prev;
            if(nullOuter&&i>=4320&&i<5760)r=(rng.nextDouble()-.5)*8;
            price*=Math.exp(r/10000);
            // Signed volume of current bar is known before next origin. Next return depends on it.
            prev=Math.signum(r)*(vol==100?8:-8);
            double c=price*(mutateTest&&i>=5760?3:1),o=open*(mutateTest&&i>=5760?3:1);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,o,Math.max(o,c),Math.min(o,c),c,vol),"WS_CONFIRMED",t+MIN,t+MIN+(late?31000:0),0));
        }
        return new ResearchDataset(M,start,start+7200*MIN,start+7202*MIN,start+4320*MIN,start+5760*MIN,31,1,1,30000,rows);
    }
    @Test public void plantedVolumeEffectAndNullHoldout()throws Exception{
        JSONObject a=HypothesisEngine.evaluate(HypothesisEngine.Input.single(fixture(T,false,false,false),HASH));
        JSONObject v=a.getJSONObject("results").getJSONObject("volume-v1");
        assertTrue(v.getInt("scored")>=100);assertEquals("NEEDS_RETEST",v.getString("state"));assertTrue(v.getDouble("mae_augmented")<v.getDouble("mae_base"));
        JSONObject b=HypothesisEngine.evaluate(HypothesisEngine.Input.single(fixture(T,true,false,false),HASH));
        assertEquals("NOT_REPLICATED",b.getJSONObject("results").getJSONObject("volume-v1").getString("state"));
        assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());assertEquals(13,a.getJSONObject("results").length());
    }
    private MultiMarketStudy.Dataset peerFixture(boolean lateFactor){
        Map<String,List<ResearchDataset.Row>> rows=new LinkedHashMap<>();for(Market m:Market.defaults())rows.put(m.id,new ArrayList<>());
        Random rng=new Random(987);double own=100,peer=100,factor=100;double[] shocks=new double[4320],factors=new double[4320];
        for(int i=0;i<4320;i++){
            long t=T+i*MIN;shocks[i]=rng.nextBoolean()?8:-8;factors[i]=rng.nextBoolean()?4:-4;
            double rr=i<2?0:shocks[i-2]+factors[i-1]*.5;
            double[] rets={rr,shocks[i]+.5*factors[i],factors[i]},prices={own,peer,factor};String[] ids={M,"spot:BTCUSDT","spot:ETHUSDT"};
            for(int j=0;j<3;j++){double p=prices[j]*Math.exp(rets[j]/10000);rows.get(ids[j]).add(new ResearchDataset.Row(new Market.Bar(t,prices[j],Math.max(prices[j],p),Math.min(prices[j],p),p,10),"WS_CONFIRMED",t+MIN,t+MIN+(lateFactor&&j==2?31000:0),0));prices[j]=p;}
            own=prices[0];peer=prices[1];factor=prices[2];
        }
        return new MultiMarketStudy.Dataset(M,T,T+4320*MIN,T+4322*MIN,rows);
    }
    @Test public void matchedLeadLagControlsFixedFactor()throws Exception{
        JSONObject a=HypothesisEngine.evaluate(HypothesisEngine.Input.multi(peerFixture(false),HASH,1));
        assertEquals("spot:ETHUSDT",a.getJSONObject("protocol").getString("factor_proxy"));assertEquals(1,a.getInt("selected_lag_train_only"));
        JSONArray l=a.getJSONArray("matched_lead_lag");assertTrue(l.getJSONObject(1).getInt("matched_n")>100);assertEquals(l.getJSONObject(0).getInt("matched_n"),l.getJSONObject(1).getInt("matched_n"));
        assertTrue(l.getJSONObject(1).getDouble("mae")<l.getJSONObject(0).getDouble("mae"));
        JSONObject b=HypothesisEngine.evaluate(HypothesisEngine.Input.multi(peerFixture(true),HASH,1));
        assertTrue(b.isNull("selected_lag_train_only"));assertEquals("SOURCE_BLOCKED",b.getJSONObject("results").getJSONObject("peer_lag1-v1").getString("state"));
    }
    @Test public void missingSourcesAndTestMutation()throws Exception{
        JSONObject a=HypothesisEngine.evaluate(HypothesisEngine.Input.single(fixture(T,false,false,false),HASH)),b=HypothesisEngine.evaluate(HypothesisEngine.Input.single(fixture(T,false,true,false),HASH));
        assertEquals(a.toString(),b.toString());assertEquals("SOURCE_BLOCKED",a.getJSONObject("results").getJSONObject("peer-lag1-v1".replace("-lag","_lag")).getString("state"));
        JSONObject late=HypothesisEngine.evaluate(HypothesisEngine.Input.single(fixture(T,false,false,true),HASH));
        assertEquals(0,late.getJSONObject("results").getJSONObject("volume-v1").getInt("issued"));
        try{CandidateGenerator.parseDraft("SELECT * FROM bars");fail();}catch(IllegalArgumentException expected){}
    }
}
