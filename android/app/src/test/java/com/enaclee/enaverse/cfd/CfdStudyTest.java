package com.enaclee.enaverse.cfd;

import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic arithmetic fixtures only. No broker prices or model skill are asserted. */
public class CfdStudyTest {
    private static CfdQuote point(int second,double mid,double spread){
        return new CfdQuote(1700000000000L+second*1000L,mid-spread/2,mid+spread/2,second*1000L,0);
    }
    private static CfdStudy fixture(double spread) {
        CfdStudy study=new CfdStudy();
        double price=2000;
        study.observe(point(0,price,spread));
        for(int i=0;i<21;i++){
            int move=i==20?10:i%2==0?2:1;
            for(int j=1;j<=15;j++){
                study.observe(point(15*i+j,price+move*j/15.,spread));
                if(i<20)assertFalse(study.view(true,(15*i+j)*1000L).visible);
            }
            price+=move;
        }
        return study;
    }
    @Test public void delayedOutcomesImmutableEndpointAndIndependentBaselines(){
        CfdStudy study=fixture(.2);
        CfdStudy.View s=study.view(true,315000);
        assertEquals(20,s.count);assertEquals(20,s.resolved);assertEquals(21,s.issued);
        assertEquals(1.15,s.error,.0001);assertEquals(1.9,s.flat,.0001);assertEquals(1.4,s.continuation,.0001);
        assertTrue(s.visible);assertEquals(2040,s.start,0);assertEquals(2045,s.estimate,0);assertEquals(1.5,s.radius,.00001);
        assertFalse(study.view(false,315000).visible);
        for(int t=316;t<330;t++)study.observe(point(t,2080,.2));
        assertEquals(2045,study.view(true,329999).estimate,0);
        assertFalse(study.view(true,330000).visible);
        study.observe(point(330,2060,.2));
        assertEquals(21,study.view(true,330000).resolved);
        assertEquals(20,s.resolved);assertEquals(2045,s.estimate,0);
    }
    @Test public void noProjectionForWideSpreadOrBetterBaseline(){
        assertFalse(fixture(12).view(true,315000).visible);
        CfdStudy study=new CfdStudy();
        for(int i=0;i<=990;i++)study.observe(point(i,2000+i,.1));
        CfdStudy.View v=study.view(true,990000);
        assertEquals(40,v.count);assertEquals(65,v.resolved);
        assertEquals(0,v.continuation,0);assertFalse(v.visible);
    }
    @Test public void interruptionDiscardsPendingButKeepsCounts(){
        CfdStudy study=fixture(.2);
        study.interrupt();study.interrupt();
        CfdStudy.View s=study.view(true,316000);
        assertEquals(1,s.missed);assertEquals(0,s.count);assertEquals(20,s.resolved);
        assertFalse(s.visible);assertTrue(Double.isNaN(s.estimate));
        CfdStudy separate=new CfdStudy();assertEquals(0,separate.view(true,316000).issued);
    }
    @Test public void delayedGapDuplicatesAndStaleTicksCannotConfirmForecast(){
        CfdStudy study=fixture(.2);
        for(int i=0;i<100;i++)study.observe(point(315,2040,.2));
        study.observe(point(318,2045,.2));
        CfdStudy.View s=study.view(true,318000);
        assertEquals(1,s.missed);assertEquals(0,s.count);assertFalse(s.visible);
        CfdStudy stale=fixture(.2);
        stale.observe(new CfdQuote(1700000316000L,2044.9,2045.1,316000,2001));
        assertEquals(1,stale.view(false,316000).missed);
    }
}
