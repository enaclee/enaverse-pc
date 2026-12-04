package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class HypothesisSchedulerTest{
    @Test public void boundedPollAndCooldown(){
        long t=1800000000000L,step=15*Market.MIN;
        assertTrue(HypothesisScheduler.due(t,Long.MIN_VALUE,step));assertFalse(HypothesisScheduler.due(t,t,step));
        assertFalse(HypothesisScheduler.due(t-1,t,step));assertFalse(HypothesisScheduler.due(t+step-1,t,step));assertTrue(HypothesisScheduler.due(t+step,t,step));
        assertFalse(HypothesisScheduler.due(t+step,t,6*60*Market.MIN));
    }
}
