package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import org.json.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.FeedTelemetry.*;
public class FeedTelemetryTest {
    private static Observation find(FeedTelemetry f,Topic t,long now){for(Observation o:f.snapshot(now))if(o.topic==t)return o;throw new AssertionError();}
    @Test public void acknowledgementDoesNotImplyMarketData()throws Exception{
        FeedTelemetry f=new FeedTelemetry(false);assertEquals(4,f.snapshot(0).size());f.request(Topic.L1,100);f.ack(Topic.L1,Ack.CONFIRMED,105);
        Observation a=find(f,Topic.L1,110);assertEquals(Ack.CONFIRMED,a.ack);assertEquals(5,a.ackDelayMs);assertEquals(-1,a.messageAgeMs);
        Batch b=new Batch();b.add(Outcome.IGNORED);f.message(Topic.L1,1010,1000,111,113,b);
        a=find(f,Topic.L1,114);assertEquals(1,a.messages);assertEquals(1,a.ignored);assertEquals(-1,a.appliedAgeMs);assertEquals(-10,a.wallDeltaMs);assertEquals(2,a.processingMs);assertTrue(a.summary().contains("wallOffset=-10ms"));assertTrue(a.compact().contains("applied=—"));assertTrue(a.compact().length()<a.summary().length());
        JSONArray j=AssistantContext.feedHealth(f.snapshot(114));assertTrue(j.getJSONObject(0).isNull("applied_age_ms"));assertEquals(-10,j.getJSONObject(0).getLong("receive_minus_publish_wall_ms"));
    }
    @Test public void repairAndDisconnectPreserveCountersNotFreshness(){
        FeedTelemetry f=new FeedTelemetry(true);assertEquals(6,f.snapshot(0).size());f.request(Topic.L1,1);f.request(Topic.L50,1);f.ack(Topic.L50,Ack.CONFIRMED,2);
        Batch b=new Batch();b.add(Outcome.APPLIED);b.add(Outcome.REJECTED);b.malformed=true;b.processingFailure=true;
        f.message(Topic.L50,1000,1010,5,8,b);f.request(Topic.L1,9);
        assertEquals(5,find(f,Topic.L50,10).appliedAgeMs);assertEquals(-1,find(f,Topic.L1,10).appliedAgeMs);
        f.ack(Topic.L1,Ack.TIMEOUT,30010);f.ack(Topic.L1,Ack.CONFIRMED,30011);
        assertEquals(Ack.TIMEOUT,find(f,Topic.L1,30011).ack);f.disconnected();
        Observation a=find(f,Topic.L50,30012);assertEquals(Ack.DISCONNECTED,a.ack);assertEquals(-1,a.appliedAgeMs);assertEquals(1,a.applied);assertEquals(1,a.rejected);assertEquals(1,a.malformed);assertEquals(1,a.processingFailures);assertEquals(3,a.maxProcessingMs);
    }
    @Test public void requestCorrelationTimeoutAndGeneration(){
        SubscriptionTracker t=new SubscriptionTracker();SubscriptionTracker.Request a=t.begin("spot:A",Arrays.asList(Topic.L1,Topic.L50),100);
        assertTrue(t.pending("spot:A",Topic.L50));
        assertNull(t.acknowledge(a.id,"true",101));assertNull(t.acknowledge(a.id,true,99));assertTrue(t.pending("spot:A",Topic.L50));
        try{t.begin("spot:A",Collections.singletonList(Topic.L50),101);fail();}catch(IllegalStateException expected){}assertTrue(t.expire(30099).isEmpty());assertEquals(a,t.expire(30100).get(0));assertNull(t.finish(a.id));assertNull(t.acknowledge(a.id,true,30101));
        SubscriptionTracker.Request b=t.begin("spot:A",Collections.singletonList(Topic.L1),30101);assertNotEquals(a.id,b.id);t.reset();assertNull(t.finish(b.id));
        SubscriptionTracker.Request c=t.begin("spot:B",Collections.singletonList(Topic.M1),30200);assertNotEquals(b.id,c.id);t.remove("spot:B");assertNull(t.finish(c.id));
        SubscriptionTracker.Request d=t.begin("spot:B",Collections.singletonList(Topic.M1),30201);assertSame(d,t.acknowledge(d.id,false,30202));assertNull(t.acknowledge(d.id,true,30203));
        assertEquals(Topic.L50,Topic.parse("orderbook.50.BTCUSDT","BTCUSDT"));assertNull(Topic.parse("orderbook.50.BTCUSDT.extra","BTCUSDT"));
    }
}
