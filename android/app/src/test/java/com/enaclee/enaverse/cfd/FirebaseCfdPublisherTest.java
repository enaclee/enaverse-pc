package com.enaclee.enaverse.cfd;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
public class FirebaseCfdPublisherTest{
    @Test public void boundedSyntheticFrames()throws Exception{
        long base=1797000000000L;
        for(int i=0;i<FirebaseCfdPublisher.LIMIT;i++){
            JSONObject f=FirebaseCfdPublisher.frame(base+i*1000,i);
            assertEquals("synthetic",f.getString("source"));assertEquals("XAUUSD.s",f.getString("symbol"));
            assertEquals(base+i*1000,f.getLong("seq"));assertEquals(f.getLong("seq"),f.getLong("eventMs"));
            assertEquals("timestamp",f.getJSONObject("publishedMs").getString(".sv"));
            assertTrue(f.getDouble("bid")>0);assertTrue(f.getDouble("ask")>=f.getDouble("bid"));
        }
    }
    @Test(expected=IllegalArgumentException.class)public void boundedCount()throws Exception{FirebaseCfdPublisher.frame(1797000000000L,120);}
}
