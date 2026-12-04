package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ModelLibraryDeviceTest {
    private static final long T=1800000000000L;private static final String M="linear:BTCUSDT",HASH=TestStrings.repeat('a',64);
    @Test public void deterministicArtifactCausalFitAndOod()throws Exception{
        ModelAdapter model=new RidgeReturnModel();List<ModelAdapter.Example> train=new ArrayList<>();long cutoff=T+200*MIN;
        for(int i=0;i<100;i++){long o=T+i*MIN;train.add(new ModelAdapter.Example(new ModelAdapter.Snapshot(M,o,o,1,new double[]{1,2,3}),o+MIN,3));}
        ModelAdapter.Artifact a=model.fit(M,HASH,1,cutoff,1,train),b=model.restore(new JSONObject(a.serialize().toString()));
        assertEquals(a.sha256(),b.sha256());assertEquals(a.sha256(),model.fit(M,HASH,1,cutoff,1,train).sha256());
        ModelAdapter.Prediction p=b.predict(new ModelAdapter.Snapshot(M,cutoff,cutoff,1,new double[]{1,2,3}));
        assertTrue(p.issued());assertEquals(3,p.low,1e-10);assertEquals(3,p.median,1e-10);assertEquals(3,p.high,1e-10);
        assertEquals("OOD",b.predict(new ModelAdapter.Snapshot(M,cutoff,cutoff,1,new double[]{100,2,3})).state);
        assertEquals("INCOMPATIBLE_SNAPSHOT",b.predict(new ModelAdapter.Snapshot(M,cutoff-MIN,cutoff-MIN,1,new double[]{1,2,3})).state);
        train.set(99,new ModelAdapter.Example(train.get(99).snapshot,cutoff+MIN,3));
        try{model.fit(M,HASH,1,cutoff,1,train);fail();}catch(IllegalArgumentException expected){}
        JSONObject bad=a.serialize();bad.getJSONObject("payload").put("intercept",200);try{model.restore(bad);fail();}catch(IllegalArgumentException expected){}
    }
    private ResearchDataset fixture(double mutation){
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<2400;i++){long t=T+i*MIN;double p=100+Math.sin(i*.15)+(i>=1900?mutation:0);rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),"WS_CONFIRMED",t+MIN,t+MIN,0));}
        return new ResearchDataset(M,T,T+2400*MIN,T+2401*MIN,T+1400*MIN,T+1900*MIN,6,5,5,0,rows);
    }
    @Test public void libraryDagDoesNotUseTestAndRetainsDenominator()throws Exception{
        JSONObject a=ModelLibraryStudy.evaluate(fixture(0),HASH),b=ModelLibraryStudy.evaluate(fixture(500),HASH);
        assertEquals(a.toString(),b.toString());assertTrue(a.getInt("scored")>0);assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());
        JSONObject m=a.getJSONObject("metrics");for(String name:new String[]{"persistence","train_median",RidgeReturnModel.ID})assertEquals(a.getInt("scored"),m.getJSONObject(name).getJSONObject("evidence").getInt("scored"));
        JSONArray f=a.getJSONArray("folds");for(int i=0;i<f.length();i++){JSONObject fold=f.getJSONObject(i);if(!fold.has("artifact"))continue;JSONArray ids=fold.getJSONArray("training_origins");for(int j=0;j<ids.length();j++)assertTrue(ids.getLong(j)+10*MIN<=fold.getLong("cutoff"));}
    }

    @Test public void trainOnlyOnDeviceExcludesTestAndRefusesEmpty()throws Exception{
        ResearchDataset d=fixture(0);
        JSONObject a=ModelLibraryStudy.trainOnly(d,HASH),b=ModelLibraryStudy.trainOnly(fixture(500),HASH);
        assertEquals("FIT",a.getString("state"));assertEquals(a.toString(),b.toString());
        JSONArray ids=a.getJSONArray("training_origins");assertEquals(a.getInt("n"),ids.length());assertTrue(ids.length()>=ModelAdapter.MIN_TRAIN);
        long prior=0;for(int i=0;i<ids.length();i++){long o=ids.getLong(i);assertTrue(o>prior);assertEquals(ResearchDataset.Partition.TRAIN,d.partition(o));assertTrue(o+10*MIN<=d.trainEnd);prior=o;}
        assertEquals(a.getString("artifact_sha"),new RidgeReturnModel().restore(a.getJSONObject("artifact")).sha256());
        ResearchDataset empty=new ResearchDataset(M,T,T+60*MIN,T+61*MIN,T+30*MIN,T+45*MIN,6,1,1,0,Collections.emptyList());
        JSONObject refused=ModelLibraryStudy.trainOnly(empty,HASH);assertEquals("INSUFFICIENT_TRAIN",refused.getString("state"));assertTrue(refused.isNull("artifact"));
    }
}
