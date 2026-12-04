package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class WalkForwardDeviceTest{
    private ResearchDataset fixture(int mutateFrom){
        long start=1800000000000L;List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<2400;i++){
            long t=start+i*MIN;double p=100+Math.sin(i*.15)+(i>=mutateFrom?500:0);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),"WS_CONFIRMED",t+MIN,t+MIN,0));
        }
        return new ResearchDataset("linear:BTCUSDT",start,start+2400*MIN,start+2401*MIN,start+1400*MIN,start+2000*MIN,2,5,5,0,rows);
    }
    @Test public void testPartitionMutationCannotChangeWalkForwardAndTrainIsPurged()throws Exception{
        String hash=TestStrings.repeat('a',64);JSONObject a=WalkForward.evaluate(fixture(2400),hash),b=WalkForward.evaluate(fixture(2000),hash);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("common_pairs")>0);
        JSONObject later=WalkForward.evaluate(fixture(1800),hash);JSONArray before=a.getJSONArray("slots"),after=later.getJSONArray("slots");long limit=1800000000000L+1800*MIN;
        for(int i=0;i<before.length();i++){JSONObject v=before.getJSONObject(i);if(v.getLong("origin")+5*MIN<=limit)assertEquals(v.toString(),after.getJSONObject(i).toString());}
        JSONArray folds=a.getJSONArray("folds");
        for(int i=0;i<folds.length();i++){JSONObject f=folds.getJSONObject(i);long cut=f.getLong("fold_start");JSONArray train=f.getJSONArray("train_origins");for(int j=0;j<train.length();j++)assertTrue(train.getLong(j)+10*MIN<=cut);}
        assertTrue(a.getInt("scalp_scheduled")<=32);
        assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        assertEquals(a.getInt("common_pairs"),a.getJSONObject("metrics").getJSONObject("inner-selected").getInt("n"));
    }
}
