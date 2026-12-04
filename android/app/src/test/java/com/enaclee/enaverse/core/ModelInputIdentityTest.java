package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ModelInputIdentityTest {
    @Test public void actualSnapshotOrderTimeAndValuesAffectDigest(){
        long t=1800000000000L;Map<String,NavigableMap<Long,Market.Bar>> h=new LinkedHashMap<>();
        NavigableMap<Long,Market.Bar> a=new TreeMap<>(),b=new TreeMap<>();a.put(t,new Market.Bar(t,100,100,100,100,1));b.put(t,new Market.Bar(t,101,101,101,101,1));h.put("linear:BTCUSDT",a);h.put("spot:BTCUSDT",b);
        ModelInputIdentity x=ModelInputIdentity.capture(Collections.emptyMap(),h,t+Market.MIN);assertEquals(2,x.rows);assertEquals(2,x.markets);
        assertEquals(x.sha256,ModelInputIdentity.capture(Collections.emptyMap(),h,t+Market.MIN).sha256);
        assertNotEquals(x.sha256,ModelInputIdentity.capture(Collections.emptyMap(),h,t+Market.MIN+1).sha256);
        Map<String,NavigableMap<Long,Market.Bar>> reverse=new LinkedHashMap<>();reverse.put("spot:BTCUSDT",b);reverse.put("linear:BTCUSDT",a);
        assertNotEquals(x.sha256,ModelInputIdentity.capture(Collections.emptyMap(),reverse,t+Market.MIN).sha256);
        a.put(t,new Market.Bar(t,100,100,100,100,2));assertNotEquals(x.sha256,ModelInputIdentity.capture(Collections.emptyMap(),h,t+Market.MIN).sha256);
        double[] p={100,100,100,100,100},q={100,100,100,100,101};
        assertNotEquals(ModelInputIdentity.output(100,p,p,p),ModelInputIdentity.output(100,p,p,q));
    }
}
