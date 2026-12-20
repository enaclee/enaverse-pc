package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class MarketSamplingTest {
    @Test public void everySubscribedMarketGetsSameCadenceWithoutUiSelection(){
        List<String> ids=new ArrayList<>();for(Market m:Market.defaults())ids.add(m.id);
        for(int i=ids.size();i<32;i++)ids.add("linear:XAUTUSDT-"+i);
        MarketSampling scheduler=new MarketSampling();Map<String,Integer> counts=new HashMap<>();Map<String,Long> last=new HashMap<>();
        for(long now=0;now<60000;now+=50){String id=scheduler.next(ids,now);if(id==null)continue;
            if(last.containsKey(id))assertEquals(5000,now-last.get(id));
            last.put(id,now);counts.merge(id,1,Integer::sum);
        }
        assertEquals(32,counts.size());for(int n:counts.values())assertEquals(12,n);
    }
    @Test public void newAndRemovedMarketsAndClockResetDoNotStarvePeers(){
        MarketSampling s=new MarketSampling();List<String> ids=new ArrayList<>(Arrays.asList("ETH","BTC"));
        assertEquals("ETH",s.next(ids,100));assertEquals("BTC",s.next(ids,150));assertNull(s.next(ids,200));
        ids.add("GOLD");assertEquals("GOLD",s.next(ids,250));ids.remove("ETH");
        assertEquals("BTC",s.next(ids,6000));assertEquals("GOLD",s.next(ids,6050));
        assertEquals("BTC",s.next(ids,0));assertEquals("GOLD",s.next(ids,50));
    }
    @Test public void overloadVisitsOldestMarketAndNeverInventsCatchupSamples(){
        MarketSampling s=new MarketSampling();List<String> ids=Arrays.asList("A","B","C");
        assertEquals("A",s.next(ids,0));assertEquals("B",s.next(ids,9000));assertEquals("C",s.next(ids,18000));
        assertEquals("A",s.next(ids,27000));assertEquals("B",s.next(ids,27050));assertEquals("C",s.next(ids,27100));assertNull(s.next(ids,27150));
    }
    @Test public void auditDoesNotHideOneMarketsGapBehindAnotherMarketsTraffic()throws Exception{
        AutoScalpAudit a=new AutoScalpAudit("fixture",10000);
        a.attempt("BTC",10000);a.skip();a.attempt("ETH",15000);a.skip();a.attempt("BTC",20000);a.skip();
        assertEquals(1,a.json(20000).getLong("uncaptured_intervening_5s_buckets"));
        assertEquals(0,a.json(20000).getLong("in_flight_or_unaccounted"));
    }
    @Test public void allDefaultMarketsLearnIndependentlyWithEqualEvidence(){
        Map<String,AutoScalp> models=new LinkedHashMap<>();for(Market m:Market.defaults())models.put(m.id,new AutoScalp());
        Map<String,AutoScalp.Frame> frames=new HashMap<>();long start=1800000000000L;
        for(int i=0;i<=30;i++)for(Map.Entry<String,AutoScalp> e:models.entrySet()){
            long at=start+i*5000;double price=100+i*.01;
            frames.put(e.getKey(),QuoteFixtures.tick(e.getValue(),at,new AutoScalp.Sample(at,price,price+.01,.5,.5,LiveMarketState.Direction.UP),false));
        }
        int n=frames.get("linear:BTCUSDT").scores.get(2).n;assertTrue(n>0);
        for(AutoScalp.Frame f:frames.values())assertEquals(n,f.scores.get(2).n);
        models.get("linear:BTCUSDT").breakContinuity();long at=start+155000;
        for(Map.Entry<String,AutoScalp> e:models.entrySet()){
            AutoScalp.Frame f=QuoteFixtures.tick(e.getValue(),at,new AutoScalp.Sample(at,101,101.01,.5,.5,LiveMarketState.Direction.UP),false);
            assertEquals(e.getKey().equals("linear:BTCUSDT"),f.outcomes.stream().anyMatch(o->o.status.equals("GAP_OR_INVALID")));
        }
    }
}
