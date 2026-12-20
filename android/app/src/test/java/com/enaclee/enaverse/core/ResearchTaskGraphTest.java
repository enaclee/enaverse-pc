package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
public class ResearchTaskGraphTest{
    @Test public void actualOrderResourceAndFailure(){
        ResearchTaskGraph g=new ResearchTaskGraph();List<String> order=new ArrayList<>();
        g.run(()->0,()->order.add("validator"),()->order.add("state"),()->order.add("shadow"),()->order.add("research"),()->order.add("memory"));
        assertEquals(Arrays.asList("validator","state","shadow","research","memory"),order);
        order.clear();g.run(()->1,()->order.add("validator"),()->order.add("state"),()->order.add("shadow"),()->fail(),()->fail());
        assertEquals(Arrays.asList("validator","state","shadow"),order);assertEquals(ResearchTaskGraph.State.RESOURCE_DEFERRED,g.state(ResearchTaskGraph.Node.RESEARCH));
        g.run(()->0,()->{},()->{},()->{},()->{throw new IllegalStateException("fixture");},()->fail());
        assertEquals(ResearchTaskGraph.State.FAILED,g.state(ResearchTaskGraph.Node.RESEARCH));assertEquals(ResearchTaskGraph.State.DEPENDENCY,g.state(ResearchTaskGraph.Node.MEMORY));
    }
    @Test public void hardPauseDuringCycleAndUnknownPolicyFailClosed(){
        ResearchTaskGraph g=new ResearchTaskGraph();java.util.concurrent.atomic.AtomicInteger mode=new java.util.concurrent.atomic.AtomicInteger();
        List<String> order=new ArrayList<>();
        g.run(mode::get,()->{order.add("validator");mode.set(2);},()->fail(),()->fail(),()->fail(),()->fail());
        assertEquals(Collections.singletonList("validator"),order);
        for(ResearchTaskGraph.Node n:ResearchTaskGraph.Node.values())assertEquals(n==ResearchTaskGraph.Node.VALIDATOR?ResearchTaskGraph.State.COMPLETED:ResearchTaskGraph.State.RESOURCE_DEFERRED,g.state(n));
        g.run(()->{throw new IllegalStateException("fixture");},()->fail(),()->fail(),()->fail(),()->fail(),()->fail());
        for(ResearchTaskGraph.Node n:ResearchTaskGraph.Node.values())assertEquals(ResearchTaskGraph.State.RESOURCE_DEFERRED,g.state(n));
        g.run(()->-1,()->fail(),()->fail(),()->fail(),()->fail(),()->fail());
        for(ResearchTaskGraph.Node n:ResearchTaskGraph.Node.values())assertEquals(ResearchTaskGraph.State.RESOURCE_DEFERRED,g.state(n));
        g.run(()->0,()->{},()->{},()->{},()->{},()->{});
        assertEquals(ResearchTaskGraph.State.COMPLETED,g.state(ResearchTaskGraph.Node.MEMORY));
    }
    @Test public void cooperativeCancellationStopsCycleButAllowsNextCycle(){
        ResearchTaskGraph g=new ResearchTaskGraph();
        g.run(()->0,()->{},()->{throw new java.util.concurrent.CancellationException("fixture");},()->fail(),()->fail(),()->fail());
        assertEquals(ResearchTaskGraph.State.COMPLETED,g.state(ResearchTaskGraph.Node.VALIDATOR));
        for(ResearchTaskGraph.Node n:ResearchTaskGraph.Node.values())if(n!=ResearchTaskGraph.Node.VALIDATOR)assertEquals(ResearchTaskGraph.State.CANCELLED,g.state(n));
        assertFalse(Thread.currentThread().isInterrupted());
        g.run(()->0,()->{},()->{},()->{},()->{},()->{});
        assertEquals(ResearchTaskGraph.State.COMPLETED,g.state(ResearchTaskGraph.Node.MEMORY));
    }
    @Test public void interruptedWorkRestoresFlagAndStopsRemainingNodes(){
        ResearchTaskGraph g=new ResearchTaskGraph();
        try{
            g.run(()->0,()->{throw new InterruptedException("fixture");},()->fail(),()->fail(),()->fail(),()->fail());
            assertTrue(Thread.currentThread().isInterrupted());
            for(ResearchTaskGraph.Node n:ResearchTaskGraph.Node.values())assertEquals(ResearchTaskGraph.State.CANCELLED,g.state(n));
        }finally{Thread.interrupted();}
    }
    @Test public void actualShadowOutcomeIsNeverPromotedByNormalReturn(){
        ResearchTaskGraph graph=new ResearchTaskGraph();
        for(ResearchTaskGraph.State state:Arrays.asList(ResearchTaskGraph.State.NO_PLAN,
                ResearchTaskGraph.State.WAITING_WINDOW,ResearchTaskGraph.State.DATA_UNAVAILABLE,
                ResearchTaskGraph.State.RECORDED,ResearchTaskGraph.State.ALREADY_RECORDED)){
            graph.runObserved(()->0,()->{},()->{},()->state,()->{},()->{});
            assertEquals(state,graph.state(ResearchTaskGraph.Node.SHADOW));
        }
        graph.runObserved(()->0,()->{},()->{},()->{throw new java.io.IOException("storage");},()->{},()->{});
        assertEquals(ResearchTaskGraph.State.FAILED,graph.state(ResearchTaskGraph.Node.SHADOW));
        assertEquals(ResearchTaskGraph.State.COMPLETED,graph.state(ResearchTaskGraph.Node.RESEARCH));
        graph.runObserved(()->0,()->{},()->{},()->null,()->{},()->{});
        assertEquals(ResearchTaskGraph.State.FAILED,graph.state(ResearchTaskGraph.Node.SHADOW));
    }
}
