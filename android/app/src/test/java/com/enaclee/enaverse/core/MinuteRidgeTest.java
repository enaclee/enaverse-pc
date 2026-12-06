package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class MinuteRidgeTest {
    @Test public void learnsPlantedRelationAndKeepsBoundedHistory(){
        MinuteRidge m=new MinuteRidge();double[] x=new double[MinuteRidge.DIM];x[0]=1;x[1]=1;
        assertEquals(0,m.predict(x),0);assertFalse(m.ready());
        for(int i=0;i<600;i++){double[] row=new double[MinuteRidge.DIM];row[0]=1;row[1]=i%2==0?1:-1;m.learn(row,2+8*row[1]);}
        assertTrue(m.ready());assertEquals(512,m.n());assertEquals(10,m.predict(x),.5);double sum=0;for(double v:m.contributions(x))sum+=v;assertEquals(m.predict(x),sum,1e-9);x[1]=-1;assertEquals(-6,m.predict(x),.5);
    }
    @Test public void absentContextIsDistinguishedFromObservedZero(){
        AutoScalp.Sample s=new AutoScalp.Sample(1000,99.99,100.01,.5,.5,LiveMarketState.Direction.UP);
        double n=Double.NaN;double[] missing=MinuteRidge.features(s,n,n,n,n,n,n,n,n,n);
        double[] observed=MinuteRidge.features(s,n,n,n,n,n,n,0,n,n);
        assertEquals(0,missing[22],0);assertEquals(1,observed[22],0);assertEquals(0,observed[21],0);
        double[] copy=s.features();copy[0]=0;assertEquals(1,s.features()[0],0);
    }
}
