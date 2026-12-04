package com.enaclee.enaverse.core;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class HistoryProgressTest {
    private static final long T=1800000000000L;
    @Test public void resumeFixedWindowWithMissingAndCachedPages(){
        HistoryProgress p=HistoryProgress.start(T+1000,0,0);
        assertEquals(20160,p.plan.totalMinutes());int sum=0,pages=0;
        while(!p.plan.done()){
            int n=(int)((p.plan.cursor-p.plan.pageStart())/MIN);
            boolean cached=pages%3==0;int stored=cached?n:n/2;int returned=cached?0:n/3;
            HistoryProgress next=p.advance(stored,cached,returned);
            assertEquals(p.plan.pageStart(),next.plan.cursor);sum+=stored;pages++;
            p=new HistoryProgress(new HistoryPlan(next.plan.floor,next.plan.end,next.plan.cursor),next.storedSlots,next.requests,next.cachedPages,next.emptyResponses);
        }
        assertEquals(21,pages);assertEquals(20160,p.plan.attemptedMinutes());assertEquals(sum,p.storedSlots);
        assertTrue(p.storedSlots<p.plan.totalMinutes());assertEquals(21,p.requests+p.cachedPages);
    }
    @Test public void emptyPageIsNotCoverageAndFailureDoesNotAdvance(){
        HistoryProgress p=HistoryProgress.start(T,0,0);long old=p.plan.cursor;
        try{p.advance(1001,false,0);fail();}catch(IllegalArgumentException expected){}
        assertEquals(old,p.plan.cursor);HistoryProgress next=p.advance(0,false,0);
        assertEquals(1000,next.plan.attemptedMinutes());assertEquals(0,next.storedSlots);assertEquals(1,next.emptyResponses);
        try{p.advance(999,true,0);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void listingDeliveryAndClockBoundaries(){
        assertNull(HistoryProgress.start(T,T-1,0));assertNull(HistoryProgress.start(T,T+MIN,0));
        HistoryProgress p=HistoryProgress.start(T,T-1500*MIN+1,T-100*MIN+1);
        assertEquals(1399,p.plan.totalMinutes());assertTrue(p.compatible(T,T-1500*MIN+1,T-100*MIN+1));
        assertFalse(p.compatible(T,T-1498*MIN,T-100*MIN+1));assertFalse(p.compatible(T-101*MIN,0,0));
        assertFalse(p.compatible(T,0,T-101*MIN));
    }
    @Test public void rotatingCursorSurvivesRestartAndRemovedMarkets(){
        List<String> active=Arrays.asList("spot:C","linear:B","spot:A","linear:A","spot:B");
        List<String> rotated=HistoryProgress.rotate(active,"linear:B");assertEquals(Arrays.asList("spot:A","spot:B","spot:C","linear:A","linear:B"),rotated);
        assertEquals(Arrays.asList("spot:C","linear:A","linear:B","spot:A"),HistoryProgress.rotate(Arrays.asList("spot:C","linear:A","linear:B","spot:A"),"spot:B"));
        assertTrue(HistoryProgress.rotate(Collections.emptyList(),"spot:B").isEmpty());
    }
}
