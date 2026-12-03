package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class PredictionGateTest {
    private static final long T=1800000000000L;
    private static final double[] L={99,99,99,99,99},M={100,100,100,100,100},H={101,101,101,101,101};
    @Test public void exhaustivePublicationWindowAndNonFiniteInputs(){
        for(long offset=-2;offset<=30002;offset++)assertEquals("offset="+offset,offset>=0&&offset<=30000,PredictionGate.valid(T,T+offset,100,L,M,H));
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,0,-1}){
            assertFalse(PredictionGate.valid(T,T,invalid,L,M,H));
            for(int i=0;i<5;i++)for(int k=0;k<3;k++){
                double[][] v={L.clone(),M.clone(),H.clone()};v[k][i]=invalid;
                assertFalse(PredictionGate.valid(T,T,100,v[0],v[1],v[2]));
            }
        }
        for(int i=0;i<5;i++){
            double[] v=M.clone();v[i]=98;assertFalse(PredictionGate.valid(T,T,100,L,v,H));
            v[i]=102;assertFalse(PredictionGate.valid(T,T,100,L,v,H));
        }
        for(long bad:new long[]{-1,0,60000,T+1,Long.MAX_VALUE})assertFalse(PredictionGate.valid(bad,bad,100,L,M,H));
    }
    @Test public void rejectsInvalidTimeAndMalformedPaths(){
        assertTrue(PredictionGate.valid(T,T,100,L,M,H));assertTrue(PredictionGate.valid(T,T+30000,100,L,M,H));
        assertFalse(PredictionGate.valid(T,T-1,100,L,M,H));assertFalse(PredictionGate.valid(T,T+30001,100,L,M,H));
        assertFalse(PredictionGate.valid(T+1,T+1,100,L,M,H));assertFalse(PredictionGate.valid(T,T,Double.NaN,L,M,H));
        assertFalse(PredictionGate.valid(T,T,100,null,M,H));assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100},H));
        assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100,100,100,100,Double.POSITIVE_INFINITY},H));
        assertFalse(PredictionGate.valid(T,T,100,L,new double[]{100,100,100,100,98},H));
    }
}
