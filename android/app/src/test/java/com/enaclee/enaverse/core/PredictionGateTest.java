package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class PredictionGateTest {
    private static final long T=1800000000000L;
    private static final double[] L={99,99,99,99,99},M={100,100,100,100,100},H={101,101,101,101,101};
    @Test public void rejectsInvalidTimeAndMalformedPaths(){
        assertTrue(PredictionGate.valid(T,T,100,L,M,H));assertTrue(PredictionGate.valid(T,T+30000,100,L,M,H));
        assertFalse(PredictionGate.valid(T,T-1,100,L,M,H));assertFalse(PredictionGate.valid(T,T+30001,100,L,M,H));
        assertFalse(PredictionGate.valid(T+1,T+1,100,L,M,H));assertFalse(PredictionGate.valid(T,T,Double.NaN,L,M,H));
        assertFalse(PredictionGate.valid(T,T,100,null,M,H));assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100},H));
        assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100,100,100,100,Double.POSITIVE_INFINITY},H));
        assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100,100,100,100,98},H));
    }
}
