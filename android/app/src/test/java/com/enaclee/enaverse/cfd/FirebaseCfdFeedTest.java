package com.enaclee.enaverse.cfd;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class FirebaseCfdFeedTest {
    private static Map<String,Object> frame(long seq,long t){
        Map<String,Object> m=new HashMap<>();m.put("schema",1);m.put("symbol","XAUUSD.s");m.put("source","synthetic");m.put("seq",seq);m.put("eventMs",t);m.put("publishedMs",t);m.put("bid",2500.0);m.put("ask",2500.2);return m;
    }
    @Test public void acceptsOnlyFreshAndNeverRefreshesDuplicate(){
        FirebaseCfdFeed f=new FirebaseCfdFeed();f.connection(true);
        assertTrue(f.accept(frame(1,10000),10000,1000));assertTrue(f.snapshot(1000).fresh);
        assertFalse(f.accept(frame(1,10000),11000,2000));assertFalse(f.snapshot(3001).fresh);
    }
    @Test public void rejectsWrongSourceSymbolOldAndReordered(){
        FirebaseCfdFeed f=new FirebaseCfdFeed();f.connection(true);
        Map<String,Object> m=frame(1,10000);m.put("source","bybit");assertFalse(f.accept(m,10000,1000));
        m=frame(1,10000);m.put("symbol","XAUTUSDT");assertFalse(f.accept(m,10000,1000));
        assertFalse(f.accept(frame(1,5000),10000,1000));
        assertTrue(f.accept(frame(2,10000),10000,1000));assertFalse(f.accept(frame(1,10001),10001,1001));
        assertEquals(4,f.snapshot(1001).rejected);
    }
    @Test public void disconnectHidesPriceAndChart(){
        FirebaseCfdFeed f=new FirebaseCfdFeed();f.connection(true);assertTrue(f.accept(frame(1,10000),10000,1000));
        f.connection(false);assertFalse(f.snapshot(1001).fresh);assertTrue(f.snapshot(1001).points.isEmpty());
        assertFalse(f.accept(frame(2,10001),10001,1001));
        f.connection(true);assertFalse(f.snapshot(1002).fresh);
        assertFalse(f.accept(frame(1,10000),10002,1002));assertFalse(f.snapshot(1002).fresh);
        assertTrue(f.accept(frame(2,10003),10003,1003));assertTrue(f.snapshot(1003).fresh);
    }
    @Test public void activeMarketsExcludeLegacyGold(){
        assertEquals(12,com.enaclee.enaverse.core.Market.activeDefaults().size());
        assertTrue(com.enaclee.enaverse.core.Market.activeDefaults().stream().noneMatch(m->m.asset.equals("GOLD")));
    }
}
