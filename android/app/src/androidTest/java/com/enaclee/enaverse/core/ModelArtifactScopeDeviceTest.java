package com.enaclee.enaverse.core;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ModelArtifactScopeDeviceTest{
    @Test public void typedScopeAndArtifactMismatchAreRejected()throws Exception{
        long t=1800000000000L;String hash=TestStrings.repeat('a',64),market="linear:BTCUSDT";
        ModelAdapter.Scope s=new ModelAdapter.Scope(market,hash,null,5,t,5,0);
        s.requireMature(t-10*MIN,t-5*MIN);
        try{s.requireMature(t-9*MIN,t-4*MIN);fail();}catch(IllegalArgumentException expected){}
        JSONObject p=ModelArtifactCodec.payload("test-v1",s,100,hash).put("q",new JSONArray().put(-1).put(0).put(1));
        JSONObject a=ModelArtifactCodec.seal(p);assertEquals(100,ModelArtifactCodec.checked(a,"test-v1",s,100,200).getInt("n"));
        assertArrayEquals(new double[]{-1,0,1},ModelArtifactCodec.quantiles(p,"q"),0);
        ModelAdapter.Scope other=new ModelAdapter.Scope(market,hash,null,3,t,3,0);
        try{ModelArtifactCodec.checked(a,"test-v1",other,100,200);fail();}catch(IllegalArgumentException expected){}
        a.getJSONObject("payload").put("n",101);try{ModelArtifactCodec.checked(a,"test-v1",s,100,200);fail();}catch(IllegalArgumentException expected){}
        p.put("q",new JSONArray().put(1).put(0).put(-1));try{ModelArtifactCodec.quantiles(p,"q");fail();}catch(IllegalArgumentException expected){}
    }
}
