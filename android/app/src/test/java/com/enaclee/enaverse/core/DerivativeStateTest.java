package com.enaclee.enaverse.core;
import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.DerivativeState.Field.*;
import static com.enaclee.enaverse.core.DerivativeState.Quality.*;
public class DerivativeStateTest {
    private static final long T=1800000000000L;
    @Test public void deltaDoesNotRefreshOmittedFields()throws Exception{
        DerivativeState s=new DerivativeState();
        assertFalse(s.accept(false,T,T,1,100d,null,null,null));
        assertTrue(s.accept(true,T,T+10,1,100d,99d,-.0001,30d));
        assertTrue(s.accept(false,T+16000,T+16010,2,101d,null,null,null));
        DerivativeState.Snapshot v=s.snapshot(T+16020);
        assertEquals(101d,v.get(MARK).value,0);assertEquals(STALE,v.get(INDEX).quality);
        assertEquals(T,v.get(INDEX).publishedAt);assertEquals(T,v.get(OPEN_INTEREST).publishedAt);
        assertEquals(FRESH,v.get(OPEN_INTEREST).quality);
        JSONObject json=AssistantContext.derivatives(v);
        assertTrue(json.isNull("index"));assertEquals("STALE",json.getJSONObject("fields").getJSONObject("index").getString("quality"));
        assertTrue(json.getJSONObject("fields").getJSONObject("index").isNull("value"));
    }
    @Test public void invalidSnapshotAndReconnectNeverReuseValues(){
        DerivativeState s=new DerivativeState();s.accept(true,T,T,2,100d,99d,0d,0d);
        assertEquals(FRESH,s.snapshot(T).get(FUNDING).quality);
        assertTrue(s.accept(false,T+1,T+1,3,Double.NaN,null,null,-1d));
        assertEquals(INVALID,s.snapshot(T+1).get(MARK).quality);assertEquals(INVALID,s.snapshot(T+1).get(OPEN_INTEREST).quality);
        assertFalse(s.accept(false,T,T+2,2,200d,null,null,null));
        assertFalse(s.accept(false,T+10000,T+3,4,200d,null,null,null));
        assertTrue(s.accept(true,T+3,T+3,4,102d,null,null,null));
        assertEquals(NOT_OBSERVED,s.snapshot(T+3).get(INDEX).quality);
        assertEquals(CLOCK_SKEW,s.snapshot(T+2).get(MARK).quality);
        s.reset();assertEquals(NOT_OBSERVED,s.snapshot(T+4).get(MARK).quality);
        assertFalse(s.accept(false,T+4,T+4,5,103d,null,null,null));
    }
    @Test public void differentTtlsAndSequenceOrder(){
        DerivativeState s=new DerivativeState();s.accept(true,T,T,10,100d,99d,0d,0d);
        assertFalse(s.accept(false,T+1,T+1,9,200d,null,null,null));
        assertEquals(100d,s.snapshot(T+1).get(MARK).value,0);
        assertEquals(FRESH,s.snapshot(T+120000).get(OPEN_INTEREST).quality);
        assertEquals(STALE,s.snapshot(T+120001).get(OPEN_INTEREST).quality);
        assertEquals(FRESH,s.snapshot(T+900000).get(FUNDING).quality);
        assertEquals(STALE,s.snapshot(T+900001).get(FUNDING).quality);
    }
}
