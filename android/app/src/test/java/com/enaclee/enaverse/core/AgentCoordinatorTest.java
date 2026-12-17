package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.concurrent.*;
import static org.junit.Assert.*;
public class AgentCoordinatorTest{
    @Test public void slowAnalysisCannotBlockFirstLiveCapture()throws Exception{
        AgentCoordinator coordinator=new AgentCoordinator();
        CountDownLatch running=new CountDownLatch(1),release=new CountDownLatch(1),live=new CountDownLatch(1);
        try{
            coordinator.start(()->{try{if(running.await(2,TimeUnit.SECONDS))live.countDown();}catch(InterruptedException e){Thread.currentThread().interrupt();}},()->{running.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();}},()->{},()->{},()->0);
            assertTrue(running.await(2,TimeUnit.SECONDS));assertTrue(live.await(2,TimeUnit.SECONDS));assertEquals(1,release.getCount());
        }finally{release.countDown();coordinator.close();}
        assertTrue(coordinator.terminated());
    }
    @Test public void liveLaneRecoversAfterRuntimeFailure()throws Exception{
        AgentCoordinator coordinator=new AgentCoordinator();
        java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
        CountDownLatch recovered=new CountDownLatch(1);
        try{
            coordinator.start(()->{
                if(calls.incrementAndGet()==1)throw new IllegalStateException("test failure");
                recovered.countDown();
            },()->{},()->{});
            assertTrue("live lane must continue after failure",recovered.await(5,TimeUnit.SECONDS));
            String report=coordinator.report();
            assertTrue(report.contains("failures=1"));
            assertTrue(report.contains("last failure=java.lang.IllegalStateException"));
        }finally{coordinator.close();}
        assertTrue(coordinator.terminated());
    }
}
