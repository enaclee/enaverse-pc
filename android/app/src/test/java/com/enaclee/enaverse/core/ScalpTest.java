package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
public class ScalpTest {
    private static final long T=1800000000000L;
    private static NavigableMap<Long,Bar> data(int n){
        NavigableMap<Long,Bar> a=new TreeMap<>();double prior=100;
        for(int i=0;i<n;i++){double c=100+Math.sin(i*.17)*1.5+Math.sin(i*.071)*.8;long t=T+i*MIN;a.put(t,new Bar(t,prior,Math.max(prior,c)+.2,Math.min(prior,c)-.2,c,10+i%13));prior=c;}return a;
    }
    @Test public void analogFanUsesChronologicalHistoryAndFinitePrices(){
        NavigableMap<Long,Bar> a=data(1400);long now=a.lastKey()+MIN;
        ScalpStudy.Result r=ScalpStudy.compute(a,a,now);assertTrue(r.available());assertEquals(32,r.neighbors);assertEquals(now,r.origin);assertTrue(r.peer);assertTrue(r.test>=40);
        for(int j=0;j<5;j++){assertTrue(positive(r.low[j]));assertTrue(r.low[j]<=r.median[j]);assertTrue(r.median[j]<=r.high[j]);}
        assertTrue(Double.isFinite(r.mae));assertTrue(r.coverage>=0&&r.coverage<=1);
        assertEquals(5,r.horizonScores().size());boolean all=true;
        for(int h=0;h<5;h++){ScalpStudy.HorizonScore score=r.horizonScores().get(h);assertEquals(h+1,score.minutes);assertEquals(r.test,score.n);assertTrue(Double.isFinite(score.mae));assertTrue(score.coverage>=0&&score.coverage<=1);all&=score.passed;}
        assertEquals(r.mae,r.horizonScores().get(4).mae,0);assertEquals(r.passed,r.horizonScores().get(4).passed);assertEquals(all,r.historicalPathPassed());
        assertTrue(r.horizonReport().contains("+1m"));assertTrue(r.horizonReport().contains("+5m"));
    }
    @Test public void oneHorizonCannotInheritAnotherHorizonsPass(){
        ScalpStudy.HorizonScore pass=new ScalpStudy.HorizonScore(5,100,50,100,100,80,100,75);
        ScalpStudy.HorizonScore fail=new ScalpStudy.HorizonScore(1,100,101,100,100,80,100,75);
        assertTrue(pass.passed);assertFalse(fail.passed);
        assertFalse(new ScalpStudy.HorizonScore(1,59,1,100,100,47,59,59).passed);
        assertFalse(new ScalpStudy.HorizonScore(1,100,1,100,100,100,100,100).passed);
    }
    @Test public void insufficientOrFutureHistoryDoesNotProducePaths(){
        NavigableMap<Long,Bar> a=data(100);assertFalse(ScalpStudy.compute(a,null,a.lastKey()+MIN).available());
        a=data(1400);assertFalse(ScalpStudy.compute(a,null,a.lastKey()).available());
    }
    @Test public void structureEventsNeverPrecedeAvailableBar(){
        NavigableMap<Long,Bar> a=data(180);ScalpStructure.Result r=ScalpStructure.compute(a);assertTrue(r.events.size()<=18);
        for(ScalpStructure.Event e:r.events){assertTrue(e.at>=a.firstKey()+MIN);assertTrue(e.at<=a.lastKey()+MIN);assertEquals(0,e.at%MIN);}
    }
    @Test public void archivedFlowUsesActualAvailability(){
        FlowResearch.Observation o=new FlowResearch.Observation(T,T+2*MIN+1000,10,1);
        assertEquals(T+3*MIN,FlowResearch.origin(o));assertEquals(-1,FlowResearch.origin(new FlowResearch.Observation(T,T+MIN,10,1)));
        assertEquals(-1,FlowResearch.origin(new FlowResearch.Observation(T,T+5*MIN,10,1)));
        FlowResearch.Result r=FlowResearch.compute(Collections.singletonList(o),data(10),T+10*MIN);assertFalse(r.passed);assertTrue(Double.isNaN(r.mae));
    }
    @Test public void quoteDepthDistinguishesL1AndL50(){
        Quote l1=new Quote(T,T,100,101,.2,1),l50=new Quote(T,T,100,101,.2);
        assertEquals(1,l1.depth);assertEquals(50,l50.depth);assertTrue(l1.fresh(T+3000));assertFalse(l1.fresh(T+6000));
    }
    @Test public void missingForecastMetricsAreNotZeros(){
        Market m=new Market("BTC","linear","BTCUSDT",true);
        Forecast.Result r=Forecast.compute(Collections.emptyMap(),Collections.emptyMap(),m,T,null);assertFalse(r.available());assertTrue(Double.isNaN(r.mae));assertTrue(Double.isNaN(r.zeroMae));
    }
}
