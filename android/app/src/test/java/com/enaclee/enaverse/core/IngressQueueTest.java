package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class IngressQueueTest{
    @Test public void burstQuarantinesOnlyAffectedGeneration()throws Exception{
        IngressQueue q=new IngressQueue(3,30,10);
        assertTrue(q.offer("spot",1,"a",1,1));assertTrue(q.offer("linear",1,"b",1,2));assertTrue(q.offer("spot",1,"c",1,3));
        assertFalse(q.offer("spot",1,"d",1,4));assertEquals(3,q.lost());assertFalse(q.offer("spot",1,"e",1,5));assertEquals(4,q.lost());
        IngressQueue.Frame g=q.take();assertTrue(g.gap);assertEquals("spot",g.channel);assertEquals("b",q.take().raw);
        assertTrue(q.offer("spot",2,"f",1,6));assertEquals(2,q.take().generation);q.close();assertNull(q.take());
    }
    @Test public void generationAdvanceRejectsOldFrames()throws Exception{
        IngressQueue q=new IngressQueue(2,8,4);q.advance("spot",1);q.offer("spot",1,"a",1,1);q.advance("spot",2);
        assertFalse(q.offer("spot",1,"old",1,2));assertTrue(q.offer("spot",2,"new",1,3));assertEquals("new",q.take().raw);q.close();
    }
    @Test public void exactRecentPercentilesAndOversize()throws Exception{
        LatencyWindow l=new LatencyWindow(4);assertEquals(-1,l.snapshot().p95);for(long i=1;i<=5;i++)l.add(i);
        assertEquals(5,l.snapshot().count);assertEquals(3,l.snapshot().p50);assertEquals(5,l.snapshot().p99);
        IngressQueue q=new IngressQueue(2,8,4);assertFalse(q.offer("linear",1,"12345",1,1));assertTrue(q.take().gap);q.close();
    }
    @Test public void independentChannelCapacityAndRecovery()throws Exception{
        IngressPartitions p=new IngressPartitions(2,20,10);try{
            IngressQueue a=p.queue("spot"),b=p.queue("linear");a.advance("spot",1);b.advance("linear",1);
            assertTrue(a.offer("spot",1,"a",1,1));assertTrue(a.offer("spot",1,"b",1,2));assertFalse(a.offer("spot",1,"overflow",1,3));
            assertTrue(b.offer("linear",1,"delta1",1,4));assertTrue(b.offer("linear",1,"delta2",1,5));
            assertEquals("delta1",b.take().raw);assertEquals("delta2",b.take().raw);assertTrue(a.take().gap);
            a.advance("spot",2);assertTrue(a.offer("spot",2,"snapshot",1,6));assertEquals(2,a.take().generation);
            assertEquals(0,b.lost());assertEquals(3,a.lost());
        }finally{p.close();}
    }
}
