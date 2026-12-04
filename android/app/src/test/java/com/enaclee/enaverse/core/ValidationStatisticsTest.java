package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class ValidationStatisticsTest{
    @Test public void neutralClassesAndMissingClassAreExplicit(){
        ValidationStatistics a=new ValidationStatistics();long t=1800000000000L;
        assertEquals(1,ValidationStatistics.direction(-1));assertEquals(1,ValidationStatistics.direction(1));
        a.add(t,-2,-2);a.add(t+MIN,0,2);assertTrue(Double.isNaN(a.balancedAccuracy()));
        a.add(t+2*MIN,2,2);assertEquals(2d/3,a.balancedAccuracy(),1e-12);
        assertTrue(Double.isNaN(a.interval(0,15)[0]));
    }
    @Test public void sameTimeObservationsShareBlocksAndFixedSeedIsDeterministic(){
        ValidationStatistics a=new ValidationStatistics();long t=1800000000000L;
        for(int i=0;i<20;i++)for(int j=0;j<5;j++)a.add(t+i*12*60*MIN,2,2);
        assertEquals(100,a.count());assertEquals(20,a.blocks(2));assertArrayEquals(new double[]{2,2},a.interval(2,15),1e-12);
        assertArrayEquals(a.interval(2,15),a.interval(2,15),0);
    }
}
