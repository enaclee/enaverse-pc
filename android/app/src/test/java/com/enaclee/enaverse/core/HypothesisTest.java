package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
import java.util.*;
public class HypothesisTest {
    private static NavigableMap<Long,Bar> history(double[] changes){TreeMap<Long,Bar> map=new TreeMap<>();double p=100;for(int i=0;i<changes.length;i++){p*=Math.exp(changes[i]);long t=(100L+i)*MIN;map.put(t,new Bar(t,p,p,p,p,1));}return map;}
    @Test public void disjointHoldoutAndMissingData(){
        Random r=new Random(71);double[] x=new double[500],y=new double[500],z=new double[500];for(int i=0;i<x.length;i++){x[i]=(r.nextDouble()-.5)*.002;z[i]=(r.nextDouble()-.5)*.002;if(i>=2)y[i]=x[i-2];}
        NavigableMap<Long,Bar> a=history(x),b=history(y);long now=a.lastKey()+MIN;LeadLagStudy.Result v=LeadLagStudy.compute(a,b,now);assertEquals(2,v.lag);assertEquals("HISTORICAL_HYPOTHESIS_SUPPORTED",v.state);
        ResearchGraph graph=ResearchGraph.build("linear:BTCUSDT","spot:BTCUSDT",now,null,null,v,Collections.emptyList());assertEquals(2,graph.nodes);assertEquals(2,graph.links.size());assertEquals(ResearchGraph.Relation.LAG_HYPOTHESIS,graph.links.get(1).relation);assertEquals(0,graph.retests);
        for(int i=380;i<500;i++)y[i]=z[i];v=LeadLagStudy.compute(a,history(y),now);assertEquals(2,v.lag);assertEquals("NOT_REPLICATED",v.state);
        assertEquals("STALE_OR_OPEN",LeadLagStudy.compute(a,b,now+3*MIN).state);
        for(int i=0;i<200;i+=2)b.remove((100L+i+256)*MIN);assertNotEquals("HISTORICAL_HYPOTHESIS_SUPPORTED",LeadLagStudy.compute(a,b,now).state);
    }
}
