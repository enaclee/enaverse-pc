package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
import java.util.*;
import java.util.concurrent.*;
public class AgentHealthTest {
    @Test public void qualityDoesNotFillGapsOrAcceptFuture(){
        long now=1000*MIN;TreeMap<Long,Bar> h=new TreeMap<>();
        for(int i=1;i<=240;i++)if(i!=3){long t=now-i*MIN;h.put(t,new Bar(t,100,100,100,100,1));}
        DataQuality.Result r=DataQuality.inspect(h,now);assertEquals(239,r.present);assertEquals(1,r.missing);assertEquals(2,r.contiguous);assertEquals("GAPS_OR_WARMUP",r.state);
        h.put(now,new Bar(now,100,100,100,100,1));assertEquals("OPEN_OR_FUTURE",DataQuality.inspect(h,now).state);
        assertEquals("NO_HISTORY",DataQuality.inspect(new TreeMap<>(),now).state);h.clear();h.put(now-5*MIN,new Bar(now-5*MIN,100,100,100,100,1));assertEquals("STALE",DataQuality.inspect(h,now).state);
    }
    @Test public void failureCancellationEmptyAndRecovery(){
        StageMonitor m=new StageMonitor();StageMonitor.Task t=StageMonitor.Task.SCALP;
        for(int i=0;i<3;i++)assertNull(m.run(t,()->{throw new IllegalStateException("fixture");}));
        assertEquals(3,m.health(t).consecutive);assertNull(m.run(t,()->{throw new CancellationException();}));
        assertEquals(1,m.health(t).cancelled);assertEquals(3,m.health(t).consecutive);
        assertNull(m.run(t,()->null));assertEquals(1,m.health(t).empty);assertEquals(0,m.health(t).consecutive);
        assertEquals(7,(int)m.run(t,()->7));assertEquals(6,m.health(t).calls);assertEquals(3,m.health(t).failed);
    }
    @Test public void activeWorkerVisible()throws Exception{
        StageMonitor m=new StageMonitor();CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        ExecutorService ex=Executors.newSingleThreadExecutor();
        try{Future<Integer> future=ex.submit(()->m.run(StageMonitor.Task.CROSS,()->{entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new CancellationException();}return 1;}));
            assertTrue(entered.await(2,TimeUnit.SECONDS));assertEquals(1,m.health(StageMonitor.Task.CROSS).running);release.countDown();assertEquals(1,(int)future.get(2,TimeUnit.SECONDS));assertEquals(0,m.health(StageMonitor.Task.CROSS).running);
        }finally{release.countDown();ex.shutdownNow();}
    }
}
