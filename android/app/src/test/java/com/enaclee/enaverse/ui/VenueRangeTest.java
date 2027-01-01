package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.VenueMatrix;
import org.junit.Test;
import static org.junit.Assert.*;

public class VenueRangeTest {
    @Test public void decimalMedianAndIndependentBarsCannotBecomeBybitTraining(){
        VenueMatrix m=new VenueMatrix("linear:BTCUSDT",new String[]{"a","b","c","d","early","old"});
        long t=1730000000000L;
        m.trade("a",51003,t,t,10000);
        m.trade("b",51033.4,t,t,10000);
        m.trade("c",51033.8,t,t,10000);
        m.trade("d",51041.1,t,t,10000);
        m.trade("early",51030,t+2,t,10000);
        m.trade("old",51050,t-2001,t,10000);
        VenueMatrix.Frame f=m.sample(null,t,10000);
        VenueRange r=VenueRange.observed(f,t,10000);
        assertEquals(4,r.count);
        assertEquals("51033.6",Double.toString(r.median));
        assertEquals((51003/51033.6-1)*10000,r.versusMedian(f.rows.get(0).print,t,10000),1e-10);
        assertTrue(r.versusMedian(f.rows.get(3).print,t,10000)>0);
        assertTrue(Double.isNaN(r.versusMedian(f.rows.get(4).print,t,10000)));
        assertTrue(Double.isNaN(r.versusMedian(f.rows.get(5).print,t,10000)));
        assertTrue(Double.isNaN(r.versusMedian(null,t,10000)));
        assertTrue(Double.isNaN(f.rows.get(0).gapBps));
        assertEquals(0,f.count);
        assertEquals(0,f.score.trained);
    }
    @Test public void keepsSubTickMedianForLowPriceTokens(){
        VenueMatrix m=new VenueMatrix("spot:DOGEUSDT",new String[]{"a","b","c","d"});
        long t=1730000000000L;
        m.trade("a",.01731,t,t,10000);
        m.trade("b",.01732,t,t,10000);
        m.trade("c",.01733,t,t,10000);
        m.trade("d",.01734,t,t,10000);
        VenueRange r=VenueRange.observed(m.sample(null,t,10000),t,10000);
        assertEquals(.017325,r.median,0);
    }

    @Test public void gapNeverBecomesBybitQuoteAndStaleOrFutureDoNotCount(){
        VenueMatrix m=new VenueMatrix("linear:BTCUSDT",new String[]{"a","b","c","d","e"});
        long t=1730000000000L;
        m.trade("a",105,t-1900,t-1900,8100);
        m.trade("b",107,t,t,10000);
        m.trade("c",101,t,t,10000);
        m.trade("d",88,t-2500,t-2500,7500);
        m.trade("e",144,t+600,t,10000);
        VenueMatrix.Frame f=m.sample(null,t,10000);
        VenueRange range=VenueRange.observed(f,t,10000);
        assertEquals(3,range.count);
        assertEquals(105,range.median,0);
        assertEquals(101,range.low,0);
        assertEquals(107,range.high,0);
        assertEquals(0,f.count);
        assertNull(f.bybit);
        assertTrue(Double.isNaN(f.medianBps));
        assertTrue(Double.isNaN(VenueRange.observed(f,t+120,10120).median));
        assertEquals(2,VenueRange.observed(f,t+599,10599).count);
        assertEquals(3,VenueRange.observed(f,t+600,10600).count);
        assertEquals(107,VenueRange.observed(f,t+600,10600).median,0);
        assertEquals(0,VenueRange.observed(f,t+1620,11620).count);
    }
}
