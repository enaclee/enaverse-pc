package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class RegressionMathTest{
    @Test public void regularizedNonconstantResponseHasAnalyticSlope(){
        double[][] x={{1,-1},{1,1}};double[] y={-2,2};
        double[] ridge=RegressionFamilyStudy.optimize(x,y,0,.5),huber=RegressionFamilyStudy.optimize(x,y,1,.5);
        assertEquals(0,ridge[0],1e-10);assertEquals(2/1.1,ridge[1],1e-8);
        assertEquals(0,huber[0],1e-10);assertEquals(2/1.1,huber[1],1e-6);
        double[] quantile=RegressionFamilyStudy.optimize(x,new double[]{2,2},2,.5);
        assertEquals(2,quantile[0],.1);assertEquals(0,quantile[1],1e-10);
    }
}
