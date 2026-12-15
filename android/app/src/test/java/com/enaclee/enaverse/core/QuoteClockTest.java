package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.Quote;
public class QuoteClockTest {
    private static final long T=1800000000000L,E=100000;
    private static final double[][] B={{100,2}},A={{101,3}},EMPTY=new double[0][0];
    @Test public void heartbeatKeepsMatchingClockAndRenewedReceipt(){
        TopBook book=new TopBook();
        Quote first=book.apply(10,40,T,T-10,T+5,E,B,A);
        Quote heartbeat=book.apply(10,40,T+3000,T-10,T+3005,E+3000,B,A);
        assertEquals(first.matchingAt,heartbeat.matchingAt);assertEquals(T+3000,heartbeat.publishedAt);assertEquals(10,heartbeat.updateId);
        assertTrue(heartbeat.fresh(T+6000,E+6000));assertFalse(heartbeat.fresh(T+8001,E+8001));
        assertFalse(heartbeat.fresh(T+3010,E+8001));assertFalse(heartbeat.fresh(T+3004,E+3001));
    }
    @Test public void l1ReorderAndServiceRestart(){
        TopBook book=new TopBook();book.apply(10,40,T,T,T,E,B,A);
        assertNull(book.apply(9,39,T+1,T,T+1,E+1,B,A));
        Quote reset=book.apply(1,2,T+2,T+2,T+2,E+2,new double[][]{{99,2}},A);
        assertEquals(T+2,reset.sequenceResetAt);assertEquals(99,reset.bid,0);
        try{book.apply(1,2,T+3,T+2,T+3,E+3,B,A);fail();}catch(IllegalArgumentException expected){}
        assertNotNull(book.apply(2,3,T+4,T+4,T+4,E+4,B,A));
    }
    @Test public void depthOrderingAndFlowClock(){
        Book book=new Book();assertNull(book.apply(false,2,2,T,T,T,E,B,A));
        Quote depth=book.apply(true,10,40,T,T-1,T,E,B,A);
        for(int i=0;i<2;i++){
            try{
                book.apply(false,11,i==0?39:41,i==0?T+1:T-1,T-1,T+1,E+1,new double[][]{{100,0}},EMPTY);
                fail("A newer ambiguous change must invalidate depth");
            }catch(IllegalArgumentException expected){}
            assertNull(book.apply(false,12,42,T+2,T,T+2,E+2,EMPTY,A));
            assertNull(book.levels(T+2,E+2));
            assertNotNull(book.apply(true,10,40,T,T-1,T,E,B,A));
            assertNull(book.apply(false,10,40,T,T-1,T,E,B,EMPTY));
        }
        Quote delta=book.apply(false,11,41,T+1,T,T+1,E+1,new double[][]{{100,4}},EMPTY);
        assertEquals(41,delta.sequence);assertNotNull(book.flow(T+1,E+1));
        book.apply(false,12,42,T+2,0,T+2,E+2,new double[][]{{100,5}},EMPTY);
        assertNull("do not mix matching and publication OFI clocks",book.flow(T+2,E+2));
        Quote reset=book.apply(true,1,1,T+3,T+3,T+3,E+3,B,A);
        assertEquals(T+3,reset.sequenceResetAt);assertNull(book.flow(T+3,E+3));
        assertEquals(40,depth.sequence);
    }
    @Test public void individualRepairCannotCompareUnknownSequenceGeneration(){
        TopBook top=new TopBook();Book book=new Book();
        Quote l50=book.apply(true,8,90,T,T,T,E,B,A);
        top.resetForRepair();
        Quote repaired=top.apply(5,2,T+1,T+1,T+1,E+1,B,A);
        assertEquals(T+1,repaired.sequenceResetAt);assertSame(repaired,Quote.prefer(l50,repaired,T+1,E+1));
        book.resetForRepair();Quote rebuilt=book.apply(true,1,2,T+2,T+2,T+2,E+2,B,A);
        assertEquals(T+2,rebuilt.sequenceResetAt);assertSame(rebuilt,Quote.prefer(rebuilt,repaired,T+2,E+2));
    }
    @Test public void selectDepthBySequenceOnlyInComparableGeneration(){
        TopBook top=new TopBook();Book book=new Book();
        Quote l50=book.apply(true,8,90,T+5,T,T+5,E+5,B,A);
        Quote l1=top.apply(10,91,T,T,T,E,B,A);
        assertSame(l1,Quote.prefer(l50,l1,T+6,E+6));
        Quote reset=top.apply(1,1,T+7,T+7,T+7,E+7,B,A);
        assertSame(reset,Quote.prefer(l50,reset,T+7,E+7));
        assertNull(Quote.prefer(l50,reset,T+9,E+6000));
    }
}
