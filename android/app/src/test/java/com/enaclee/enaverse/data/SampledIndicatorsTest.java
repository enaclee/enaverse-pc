package com.enaclee.enaverse.data;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SampledIndicatorsTest{
    static final long T=1800000000000L;
    static JSONObject row(String cat,String base,String contract,long observed,long published,double mid,double oi)throws Exception{
        JSONObject s=new JSONObject().put("category",cat).put("symbol","BTCUSDT").put("base",base).put("quote","USDT").put("settle","USDT").put("contract",contract).put("status","Trading").put("fresh",true).put("observed_at_ms",T-1000);
        JSONObject q=new JSONObject().put("bid",mid-.01).put("ask",mid+.01).put("published_ms",published).put("received_ms",observed);
        JSONObject o=new JSONObject().put("quality","FRESH").put("value",oi).put("published_ms",published).put("received_ms",observed);
        JSONObject payload=new JSONObject().put("schema","market-sample-v1").put("observed_at_ms",observed).put("instrument",new JSONObject().put("fetch","FOUND").put("spec",s)).put("quote",q).put("derivatives",new JSONObject().put("OPEN_INTEREST",o));
        return new JSONObject().put("market",cat+":BTCUSDT").put("kind",MarketObservationArchive.MARKET).put("bucket_ms",observed/60000*60000).put("observed_at_ms",observed).put("archive_attempt_at_ms",observed).put("payload",payload);
    }
    @Test public void alignedBasisRejectsSkewAndWrongBase()throws Exception{
        JSONObject spot=row("spot","BTC","Spot",T+3000,T+2000,100,0);
        JSONObject perp=row("linear","BTC","LinearPerpetual",T+4000,T+3000,101,42);
        List<SampledIndicators.Point> a=SampledIndicators.basis("BTCUSDT",Collections.singletonList(spot),Collections.singletonList(perp),T+5000);
        assertEquals(1,a.size());assertEquals(100,a.get(0).value,1e-8);assertEquals(T+3000,a.get(0).at);
        JSONObject skew=row("linear","BTC","LinearPerpetual",T+7000,T+6000,101,42);
        JSONObject wrong=row("linear","ETH","LinearPerpetual",T+4000,T+3000,101,42);
        for(JSONObject b:Arrays.asList(skew,wrong))assertTrue(SampledIndicators.basis("BTCUSDT",Collections.singletonList(spot),Collections.singletonList(b),T+8000).isEmpty());
    }
    @Test public void pairedPathsAndLagRequireAlignedSamples()throws Exception{
        List<JSONObject> spot=new ArrayList<>(),perp=new ArrayList<>();double s=0,p=0,previous=0;
        for(int i=0;i<25;i++){
            if(i>0){double r=((i*7)%11-5)*.0001;s+=r;p+=previous;previous=r;}
            long at=T+i*60000L+3000;
            spot.add(row("spot","BTC","Spot",at,at-1000,100*Math.exp(s),0));
            perp.add(row("linear","BTC","LinearPerpetual",at,at-1000,100*Math.exp(p),42));
        }
        List<SampledIndicators.Point> aligned=SampledIndicators.basis("BTCUSDT",spot,perp,T+25*60000L);
        assertEquals(25,aligned.size());
        com.enaclee.enaverse.ui.PairDynamics.Result r=com.enaclee.enaverse.ui.PairDynamics.capture(aligned,T,T+25*60000L);
        assertEquals(25,r.points.size());assertEquals(23,r.lagPairs);assertEquals(1,r.spotLeads,1e-8);
        assertEquals(0,r.points.get(0).spotBps,0);assertEquals(0,r.points.get(0).perpBps,0);
        List<SampledIndicators.Point> broken=new ArrayList<>(aligned);broken.remove(10);
        assertTrue(com.enaclee.enaverse.ui.PairDynamics.capture(broken,T,T+25*60000L).lagPairs<r.lagPairs);
        assertTrue(Double.isNaN(com.enaclee.enaverse.ui.PairDynamics.capture(aligned,T,T+10*60000L).spotLeads));
    }
    @Test public void oiDedupAndConflictingTimestamp()throws Exception{
        JSONObject a=row("linear","BTC","LinearPerpetual",T+3000,T+2000,101,42);
        JSONObject b=row("linear","BTC","LinearPerpetual",T+4000,T+2000,101,43);
        assertEquals(1,SampledIndicators.oi("linear:BTCUSDT",Arrays.asList(a,a),T+5000).size());
        assertTrue(SampledIndicators.oi("linear:BTCUSDT",Arrays.asList(a,b,a),T+5000).isEmpty());
        assertTrue(SampledIndicators.oi("spot:BTCUSDT",Arrays.asList(a),T+5000).isEmpty());
    }
}
