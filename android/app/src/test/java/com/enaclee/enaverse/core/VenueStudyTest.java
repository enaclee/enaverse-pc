package com.enaclee.enaverse.core;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

/** Deterministic fixtures exercise causality and measurement, not live performance. */
public class VenueStudyTest {
    private static final long STEP=VenueMatrix.STEP_MS;
    private static final double NONE=Double.NaN;

    private static double[] path(int length,long seed){
        Random random=new Random(seed);
        double[] price=new double[length];
        price[0]=100;
        for(int i=1;i<length;i++)price[i]=price[i-1]*Math.exp((random.nextDouble()-.5)*.004);
        return price;
    }

    private static void at(VenueStudy study,int t,double ref,double... prices){
        study.observe(t,t*STEP,ref,prices,new long[prices.length]);
    }

    @Test public void lagDirectionsUseTheSameClosedCentresEvenAfterWindowWraps(){
        double[] p=path(310,11);
        VenueStudy s=new VenueStudy(4);
        for(int t=0;t<=300;t++){
            at(s,t,p[t+1],p[t+2],p[t+1],p[t],123);
            if(t==37){
                assertEquals(35,s.link(0).pairs);
                assertTrue(Double.isNaN(s.link(0).before));
            }
            if(t==38)assertEquals(1,s.link(0).before,1e-10);
        }
        for(int i=0;i<4;i++)assertEquals(118,s.link(i).pairs);
        assertEquals(1,s.link(0).before,1e-10);
        assertEquals(1,s.link(1).same,1e-10);
        assertEquals(1,s.link(2).after,1e-10);
        assertTrue(Math.abs(s.link(0).after)<.3);
        assertTrue(Math.abs(s.link(2).before)<.3);
        assertTrue(Double.isNaN(s.link(3).same));
        assertEquals(120,s.score().tests);
    }

    @Test public void forwardErrorsMatchIndependentBatchFitsUsingOnlyResolvedTargets(){
        double[] p=path(200,24),external=path(200,36);
        VenueStudy s=new VenueStudy(3);
        for(int t=0;t<=180;t++){
            // Independent paths. Two identical observations and an alternating outlier.
            at(s,t,p[t],external[t],external[t],t%2==0?1:1e6);
            if(t==25){
                assertEquals(24,s.score().trained);
                assertEquals(0,s.score().tests);
            }
            if(t==60){
                assertEquals(35,s.score().tests);
                assertTrue(Double.isNaN(s.score().extendedMae));
            }
            if(t==61||t==180){
                double[] expected=batchErrors(p,external,t);
                VenueStudy.Score q=s.score();
                assertEquals(Math.min(t-25,120),q.tests);
                assertEquals(expected[0],q.bybitMae,1e-8);
                assertEquals(expected[1],q.extendedMae,1e-8);
                assertEquals(expected[2],q.flatMae,1e-8);
            }
        }
    }

    // Rebuild weighted normal equations from the prefix for each prediction.
    // The label to be scored is outside that prefix, even on the first test.
    private static double[] batchErrors(double[] prices,double[] external,int end){
        double[] r=new double[end+1],e=new double[end],mae=new double[3];
        for(int i=1;i<r.length;i++)r[i]=10_000*Math.log(prices[i]/prices[i-1]);
        for(int i=1;i<e.length;i++)e[i]=10_000*Math.log(external[i]/external[i-1]);
        int start=Math.max(26,end-119);
        for(int target=start;target<=end;target++){
            int origin=target-1;
            double xx=16,zz=16,xz=0,xy=0,zy=0;
            for(int i=1;i<origin;i++){
                double w=Math.pow(.98,origin-1-i);
                double x=r[i],z=e[i],y=r[i+1];
                xx+=w*x*x;zz+=w*z*z;xz+=w*x*z;xy+=w*x*y;zy+=w*z*y;
            }
            double betaZ=(zy-xz*xy/xx)/(zz-xz*xz/xx);
            double betaX=(xy-xz*betaZ)/xx;
            mae[0]+=Math.abs(r[target]-xy/xx*r[origin]);
            mae[1]+=Math.abs(r[target]-(betaX*r[origin]+betaZ*e[origin]));
            mae[2]+=Math.abs(r[target]);
        }
        for(int i=0;i<3;i++)mae[i]/=end-start+1;
        return mae;
    }

    @Test public void newFeaturesCannotRewriteTheForecastBeingScored(){
        double[] p=path(90,19),external=path(90,38);
        VenueStudy a=new VenueStudy(3),b=new VenueStudy(3);
        for(int t=0;t<70;t++)for(VenueStudy s:new VenueStudy[]{a,b})
            at(s,t,p[t],external[t],external[t],external[t]);
        VenueStudy.Score frozen=a.score();
        at(a,70,p[70],9e6,9e6,9e6);
        at(b,70,p[70],NONE,NONE,NONE);
        assertEquals(frozen.tests+1,b.score().tests);
        assertEquals(a.score().tests,b.score().tests);
        assertEquals(a.score().extendedMae,b.score().extendedMae,0);
        assertEquals(a.score().bybitMae,b.score().bybitMae,0);
        VenueStudy.Score settled=b.score();
        at(b,70,1,1,1,1);
        at(b,69,2,2,2,2);
        assertSame(settled,b.score());
        at(b,71,p[71],101,101,101);
        assertEquals(settled.tests,b.score().tests);
    }

    @Test public void missingQuorumExpiresFitButKeepsIndependentLinksAndMeasuredErrors(){
        double[] p=path(240,9);
        VenueStudy s=new VenueStudy(3);
        for(int t=0;t<=70;t++)at(s,t,p[t],p[t],p[t],p[t]);
        VenueStudy.Score before=s.score();
        for(int t=71;t<=85;t++)at(s,t,p[t],p[t],p[t],NONE);
        assertEquals(0,s.score().trained);
        assertEquals(before.tests+1,s.score().tests);
        assertEquals(83,s.link(0).pairs);
        assertEquals(1,s.link(1).same,1e-10);
        assertEquals(69,s.link(2).pairs);
        assertTrue(Double.isFinite(s.score().bybitMae));
        for(int t=86;t<=88;t++)at(s,t,p[t],p[t],p[t],p[t]);
        assertEquals(1,s.score().trained);
        assertEquals(before.tests+1,s.score().tests);
        for(int t=89;t<=220;t++)at(s,t,p[t],p[t],p[t],NONE);
        assertEquals(118,s.link(0).pairs);
        assertEquals(0,s.link(2).pairs);
        assertEquals(0,s.score().tests);
        assertEquals(0,s.score().comparisons);
        assertTrue(Double.isNaN(s.score().bybitMae));
    }

    @Test public void gapsAndJitterDoNotCreateArtificialReturnsOrResolvePendingPredictions(){
        VenueStudy s=new VenueStudy(3);
        double[] p=path(100,91);
        for(int t=0;t<=70;t++)at(s,t,p[t],p[t],p[t],p[t]);
        int scored=s.score().tests;
        at(s,72,p[72],p[72],p[72],p[72]);
        at(s,73,p[73],p[73],p[73],p[73]);
        assertEquals(scored,s.score().tests);
        at(s,74,p[74],p[74],p[74],p[74]);
        assertEquals(scored+1,s.score().tests);
        s.observe(75,75*STEP+1_001,p[75],new double[]{1,1,1},new long[3]);
        assertEquals(scored+1,s.score().tests);
        at(s,76,p[76],1,1,1);
        at(s,77,p[77],1,1,1);
        at(s,78,NONE,2,2,2);
        at(s,79,p[79],3,3,3);
        at(s,80,p[80],4,4,4);
        assertEquals(scored+1,s.score().tests);
        at(s,81,p[81],5,5,5);
        assertEquals(scored+2,s.score().tests);
        at(s,84,p[84],6,6,6);
        assertEquals(0,s.score().tests);
        assertEquals(0,s.link(0).pairs);
        assertEquals(0,s.score().trained);
    }

    @Test public void contradictionsRequireTwoNonzeroDirectionsAndThreeContinuousVenues(){
        VenueStudy s=new VenueStudy(4);
        at(s,0,100,100,100,100,100);
        at(s,1,101,99,99,101,98);
        at(s,2,101,90,90,90,90);
        at(s,3,102,90,90,90,90);
        at(s,4,103,91,91,NONE,Double.POSITIVE_INFINITY);
        at(s,5,104,92,92,92,92);
        assertEquals(1,s.score().comparisons);
        assertEquals(1,s.score().contradictions);
        at(s,6,105,93,93,93,93);
        assertEquals(2,s.score().comparisons);
        assertEquals(1,s.score().contradictions);
    }

    @Test public void replacingAThirdSourceCannotManufactureAContinuousMedian(){
        VenueStudy s=new VenueStudy(4);
        at(s,0,100,100,100,100,NONE);
        at(s,1,101,101,101,101,NONE);
        // C disappears as D comes online. Only A and B span this interval.
        at(s,2,102,102,102,NONE,1);
        assertEquals(1,s.score().comparisons);
        assertEquals(1,s.score().trained);
        at(s,3,103,103,103,NONE,1.1);
        assertEquals(2,s.score().comparisons);
        assertEquals(1,s.score().trained);
        s.observe(4,4*STEP,104,new double[]{104,104,NONE,200},new long[]{0,0,0,1});
        assertEquals(2,s.score().comparisons);
        assertEquals(2,s.score().trained);
        s.observe(5,5*STEP,105,new double[]{105,105,NONE,201},new long[]{0,0,0,1});
        assertEquals(3,s.score().comparisons);
        assertEquals(2,s.score().trained);
    }

    @Test public void flagDeteriorationWhenTheRecentLeadingSignalReverses(){
        double[] p=path(130,53);
        VenueStudy s=new VenueStudy(3);
        for(int t=0;t<108;t++){
            double ext=t<90?p[t+1]:p[90]*p[90]/p[t+1];
            at(s,t,p[t],ext,ext,ext);
            if(t==89){
                assertFalse(s.score().degraded);
                assertTrue(s.score().extendedMae<s.score().bybitMae*.05);
                assertTrue(s.score().extendedMae<s.score().flatMae*.05);
            }
        }
        assertTrue(s.score().degraded);
    }
}
