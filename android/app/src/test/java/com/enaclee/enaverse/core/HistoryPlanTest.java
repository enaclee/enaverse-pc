package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class HistoryPlanTest {
    @Test public void fixedPagesNeverOverlapOrSkipAndResumeExactly(){
        long m=Market.MIN,end=1800000000000L;HistoryPlan p=HistoryPlan.start(end+1000,0,0);
        assertEquals(129600,p.totalMinutes());int n=0,pages=0;
        while(!p.done()){
            long a=p.pageStart(),b=p.cursor;assertTrue(p.accepts(a));assertTrue(p.accepts(b-m));assertFalse(p.accepts(b));assertFalse(p.accepts(a-m));
            n+=(int)((b-a)/m);pages++;HistoryPlan restored=new HistoryPlan(p.floor,p.end,p.cursor);assertEquals(p.advance().cursor,restored.advance().cursor);p=p.advance();
        }
        assertEquals(129600,n);assertEquals(130,pages);assertEquals(n,p.attemptedMinutes());
        HistoryPlan dated=HistoryPlan.start(end,end-1500*m+1,end-100*m+1);assertEquals(end-1499*m,dated.floor);assertEquals(end-100*m,dated.end);assertEquals(1399,dated.totalMinutes());
    }
}
