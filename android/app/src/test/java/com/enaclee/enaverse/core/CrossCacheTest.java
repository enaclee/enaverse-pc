package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
import java.util.*;
public class CrossCacheTest {
    @Test public void allPairsAndLagsMatchReference(){
        Random rng=new Random(271);Map<String,Market> ms=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> history=new LinkedHashMap<>();
        long base=1000*MIN;for(Market m:Market.defaults()){ms.put(m.id,m);NavigableMap<Long,Bar> h=new TreeMap<>();double p=100;for(int i=0;i<300;i++){p*=Math.exp((rng.nextDouble()-.5)*.004);if(rng.nextInt(8)!=0)h.put(base+i*MIN,new Bar(base+i*MIN,p,p,p,p,1));}history.put(m.id,h);}
        FeatureCache cache=new FeatureCache(ms,history);List<String> ids=new ArrayList<>(ms.keySet());long end=base+299*MIN;
        for(int i=0;i<ids.size();i++)for(int j=i+1;j<ids.size();j++){
            String a=ids.get(i),b=ids.get(j);for(int lag=-3;lag<=3;lag++)assertEquals(CrossMarket.correlation(history.get(a),history.get(b),end,lag),cache.correlation(a,b,end,lag),0);
            CrossMarket.Edge x=CrossMarket.edge(history.get(a),history.get(b),end),y=cache.edge(a,b,end);
            if(x==null)assertNull(y);else{assertNotNull(y);assertEquals(x.zero,y.zero,0);assertEquals(x.best,y.best,0);assertEquals(x.lag,y.lag);}
        }
        assertTrue(Double.isNaN(cache.correlation("missing",ids.get(0),end,0)));
    }
    @Test public void gapsAndConstantReturnsAbstain(){
        Map<String,Market> ms=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> h=new LinkedHashMap<>();long t=1000*MIN;
        for(Market m:Market.defaults()){ms.put(m.id,m);TreeMap<Long,Bar> bars=new TreeMap<>();for(int i=0;i<200;i+=2)bars.put(t+i*MIN,new Bar(t+i*MIN,100,100,100,100,1));h.put(m.id,bars);}
        FeatureCache cache=new FeatureCache(ms,h);assertNull(cache.edge("linear:BTCUSDT","spot:BTCUSDT",t+199*MIN));
    }
}
