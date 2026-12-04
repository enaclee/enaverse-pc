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
}
