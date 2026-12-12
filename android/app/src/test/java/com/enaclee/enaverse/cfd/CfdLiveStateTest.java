package com.enaclee.enaverse.cfd;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class CfdLiveStateTest {
    private static Map<String,Object> frame(long t,long s,String source,double bid){
        Map<String,Object> m=new HashMap<>();m.put("schema",1);m.put("symbol","XAUUSD.s");m.put("source",source);m.put("eventMs",t);m.put("publishedMs",t);m.put("seq",s);m.put("bid",bid);m.put("ask",bid+.2);return m;
    }
    @Test public void archiveIsNotLiveAndNoSynthetic(){
        CfdLiveState f=new CfdLiveState();f.connection(true);
        assertFalse(f.accept(frame(60000,1,"synthetic",100),60000,1000));assertNull(f.last());
        assertTrue(f.accept(frame(60000,1,"bybit-cfd",100),600000,1000));assertFalse(f.fresh(600000,1000));
        assertEquals(1,f.candles().size());f.connection(false);assertNotNull(f.last());
        assertEquals(1,f.candles().size());
    }
    @Test public void noRefreshOnDuplicateAndCacheIsArchive(){
        CfdLiveState f=new CfdLiveState();f.connection(true);
        Map<String,Object> m=frame(60000,1,"bybit-cfd",100);
        assertTrue(f.accept(m,60000,1000));assertTrue(f.fresh(60000,1000));
        assertFalse(f.accept(m,61000,2000));assertFalse(f.fresh(62001,3001));
        f.connection(false);f.connection(true);assertFalse(f.accept(m,60001,4000));assertFalse(f.fresh(60001,4000));
        CfdLiveState restored=new CfdLiveState();restored.restore(f.cache(),70000);restored.connection(true);
        assertNotNull(restored.last());assertFalse(restored.fresh(60000,1000));
        assertTrue(restored.accept(frame(71000,2,"bybit-cfd",101),71000,1000));assertTrue(restored.fresh(71000,1000));
    }
    @Test public void candlesKeepGapsAndMidpoint(){
        CfdLiveState f=new CfdLiveState();f.connection(true);
        assertTrue(f.accept(frame(60000,1,"bybit-cfd",100),60000,1000));
        assertTrue(f.accept(frame(61000,2,"bybit-cfd",101),61000,2000));
        assertTrue(f.accept(frame(180000,3,"bybit-cfd",99),180000,3000));
        assertEquals(2,f.candles().size());assertEquals(120000,f.candles().get(1).minute-f.candles().get(0).minute);
        assertEquals(100.1,f.candles().get(0).open,.0001);assertEquals(101.1,f.candles().get(0).close,.0001);
        assertFalse(f.accept(frame(61000,2,"bybit-cfd",101),180001,3001));assertFalse(f.fresh(180001,3001));
    }
}
