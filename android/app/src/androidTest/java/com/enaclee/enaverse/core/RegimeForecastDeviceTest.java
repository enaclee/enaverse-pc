package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class RegimeForecastDeviceTest{
    private static final long T=1800000000000L;private static final String HASH=TestStrings.repeat('a',64),M="linear:BTCUSDT";
    private ResearchDataset fixture(boolean mutate,boolean late){
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<4800;i++){
            long t=T+i*MIN;double p=100+i*.01+(mutate&&i>=3840?500:0);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p+.001,p-.001,p,10),"WS_CONFIRMED",t+MIN,t+MIN+(late?31000:0),0));
        }
        return new ResearchDataset(M,T,T+4800*MIN,T+4801*MIN,T+2880*MIN,T+3840*MIN,525,5,5,30000,rows);
    }
    @Test public void actualRegimeForecastCausalFitAndTestMutation()throws Exception{
        JSONObject a=RegimeForecastStudy.evaluate(fixture(false,false),HASH),b=RegimeForecastStudy.evaluate(fixture(true,false),HASH);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("eligible_inputs")>0);assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        JSONObject common=a.getJSONObject("common_four");int n=common.getJSONObject("forecast-v2-m1").getJSONObject("evidence").getInt("scored");assertTrue(n>0);
        assertEquals(n,common.getJSONObject("forecast-v2-m15").getJSONObject("evidence").getInt("scored"));
        assertEquals(n,common.getJSONObject("train-median").getJSONObject("evidence").getInt("scored"));
        JSONArray f=a.getJSONArray("folds");for(int i=0;i<f.length();i++){
            JSONObject art=f.getJSONObject(i),p=art.getJSONObject("payload");assertEquals(RidgeReturnModel.sha(p.toString()),art.getString("sha256"));assertEquals(M,p.getString("market"));assertEquals(HASH,p.getString("dataset_sha"));assertEquals(5,p.getInt("horizon"));assertTrue(p.getString("training_sha").matches("[0-9a-f]{64}"));
            JSONArray ids=p.getJSONObject("global").getJSONArray("origins");for(int j=0;j<ids.length();j++)assertTrue(ids.getLong(j)+10*MIN<=p.getLong("cutoff"));
        }
        JSONObject late=RegimeForecastStudy.evaluate(fixture(false,true),HASH);assertEquals(0,late.getInt("eligible_inputs"));assertEquals(0,late.getJSONObject("separate").getJSONObject("forecast-v2-m15").getJSONObject("evidence").getInt("scored"));
    }
}
