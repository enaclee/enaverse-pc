package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
public class NativeAgentsTest {
    @Test public void batchTiesAndShapes(){double[] m=new double[32*6];int[] a=NativeKnn.batch(m,new double[12],6,32);for(int i=0;i<64;i++)assertEquals(i%32,a[i]);try{NativeKnn.batch(new double[]{Double.NaN},new double[]{0},1,1);fail();}catch(IllegalArgumentException expected){}}
    @Test public void featureCacheParity(){
        Map<String,Market> markets=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> h=new LinkedHashMap<>();Random r=new Random(71);long start=MIN*100;
        for(Market m:Market.defaults()){markets.put(m.id,m);NavigableMap<Long,Bar> b=new TreeMap<>();double p=100;for(int i=0;i<150;i++){p*=Math.exp((r.nextDouble()-.5)/100);if(r.nextInt(13)>0)b.put(start+i*MIN,new Bar(start+i*MIN,p,p,p,p,1));}h.put(m.id,b);}
        FeatureCache cache=new FeatureCache(markets,h);for(int i=3;i<150;i++)for(Market m:markets.values())assertEquals(CrossMarket.bucket(markets,h,m,start+i*MIN),cache.bucket(m,start+i*MIN));
    }
}
