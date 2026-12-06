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
}
