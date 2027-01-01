package com.enaclee.enaverse.core;

import com.enaclee.enaverse.core.VenueMatrix.Frame;
import com.enaclee.enaverse.core.VenueMatrix.Print;
import org.junit.Test;
import static org.junit.Assert.*;

/** Explicit exchange, receipt and monotonic clocks. No network or sleeping. */
public class VenueMatrixTest {
    private static final long T=1_800_000_000_000L,E=100_000L;
    private static final String[] NAMES={"A","B","C","D"};
    private final VenueMatrix matrix=new VenueMatrix("spot:BTCUSDT",NAMES);

    private static Print reference(long offset){
        return new Print(100,T+offset,T+offset,E+offset);
    }

    private Frame tick(int t){
        long dt=t*VenueMatrix.STEP_MS;
        for(String name:NAMES)matrix.trade(name,100+t,T+dt,T+dt,E+dt);
        return matrix.sample(new Print(100+t,T+dt,T+dt,E+dt),T+dt,E+dt);
    }

    @Test public void freshnessRequiresBothClocksAndActualReceipt(){
        Print p=new Print(100,T-500,T,E);
        assertEquals(500,p.age(T,E));
        assertEquals(5_000,p.age(T+4_500,E+4_500));
        assertEquals(5_001,p.age(T+4_501,E+4_501));
        assertEquals(Long.MAX_VALUE,p.age(T-1,E));
        assertEquals(Long.MAX_VALUE,p.age(T,E-1));
        assertEquals(Long.MAX_VALUE,p.age(T+1_001,E));
        assertEquals(Long.MAX_VALUE,p.age(T,E+1_001));
        assertEquals(Long.MAX_VALUE,new Print(1,T+1_001,T,E).age(T,E));
        assertEquals(Long.MAX_VALUE,new Print(Double.NaN,T,T,E).age(T,E));
        Frame f=matrix.sample(reference(1),T,E);
        assertNull(f.bybit);
        assertTrue(f.current(T+1_600,E+1_600));
        assertFalse(f.current(T+1_601,E+1_601));
        assertFalse(f.current(T+1_001,E));
        assertFalse(f.current(T-1,E));
    }

    @Test public void oldOrMalformedTradesNeverReplaceLastGoodPrint(){
        matrix.trade("A",101,T,T,E);
        matrix.trade("unknown",200,T,T,E);
        for(double invalid:new double[]{0,-1,Double.NaN,Double.POSITIVE_INFINITY})
            matrix.trade("A",invalid,T,T,E);
        matrix.trade("A",102,T-1,T,E);
        matrix.trade("A",103,T,T-1,E);
        matrix.trade("A",104,T,T,E-1);
        matrix.trade("A",105,T+1_001,T,E);
        matrix.trade("B",106,T-5_001,T,E);
        Frame first=matrix.sample(reference(0),T,E);
        assertEquals(4,first.rows.size());
        assertEquals(1,first.count);
        assertEquals(101,first.rows.get(0).print.price,0);
        assertNull(first.rows.get(1).print);
        assertTrue(Double.isNaN(first.medianBps));
        assertThrows(UnsupportedOperationException.class,first.rows::clear);
        matrix.status("A","offline");
        Frame lost=matrix.sample(reference(0),T+1,E+1);
        assertEquals(0,lost.count);
        assertEquals("offline",lost.rows.get(0).reason);
        assertNull(lost.rows.get(0).print);
        assertEquals(100,first.rows.get(0).gapBps,1e-9);
    }

    @Test public void compareOnlyTimeAlignedTradesAndNeverSubstituteMissingBase(){
        // Event skew, receipt skew, elapsed skew, exactly at the accepted boundary.
        matrix.trade("A",99,T-2_001,T,E);
        matrix.trade("B",99,T-2_000,T-2_001,E-2_000);
        matrix.trade("C",99,T-2_000,T-2_000,E-2_001);
        matrix.trade("D",99,T-2_000,T-2_000,E-2_000);
        Frame f=matrix.sample(reference(0),T,E);
        assertEquals(1,f.count);
        for(int i=0;i<3;i++){
            assertNotNull(f.rows.get(i).print);
            assertTrue(Double.isNaN(f.rows.get(i).gapBps));
            assertEquals("Разные моменты",f.rows.get(i).reason);
        }
        assertEquals(-100,f.rows.get(3).gapBps,1e-9);
        Frame noBase=matrix.sample(null,T+1,E+1);
        assertEquals(0,noBase.count);
        assertEquals("Нет базы Bybit",noBase.rows.get(3).reason);
        assertTrue(Double.isNaN(noBase.rows.get(3).gapBps));
        Frame expired=matrix.sample(reference(0),T+5_001,E+5_001);
        assertNull(expired.bybit);
        for(VenueMatrix.Row row:expired.rows)assertNull(row.print);
    }

    @Test public void medianKeepsOutlierVisibleButDoesNotFollowIt(){
        matrix.trade("A",99,T,T,E);
        matrix.trade("B",101,T,T,E);
        assertTrue(Double.isNaN(matrix.sample(reference(0),T,E).medianBps));
        matrix.trade("C",10_000,T,T,E);
        Frame odd=matrix.sample(reference(0),T,E);
        assertEquals(100,odd.medianBps,1e-9);
        assertEquals(990_000,odd.rows.get(2).gapBps,1e-9);
        matrix.trade("D",100,T,T,E);
        Frame even=matrix.sample(reference(0),T,E);
        assertEquals(4,even.count);
        assertEquals(50,even.medianBps,1e-9);
        assertEquals(100,odd.medianBps,1e-9);
    }

    @Test public void freezeOnlyOncePerSlotAndNeverBackfillLateData(){
        Frame first=matrix.sample(reference(0),T,E);
        assertTrue(first.sample);
        assertEquals(0,first.count);
        Frame retry=tick(0);
        assertFalse(retry.sample);
        assertEquals(4,retry.count);
        assertEquals(0,tick(1).score.comparisons);
        assertEquals(1,tick(2).score.comparisons);
        assertFalse(matrix.sample(reference(16_200),T+16_200,E+16_200).sample);
        Frame resumed=tick(4);
        assertTrue(resumed.sample);
        assertEquals(0,resumed.score.trained);
        assertEquals(1,resumed.score.comparisons);
    }

    @Test public void displayableStalePricesCannotTrainTheModel(){
        for(int t=0;t<=45;t++){
            long dt=t*VenueMatrix.STEP_MS;
            for(int i=0;i<4;i++){
                long delay=i==0?0:i==1?1_000:i==2?1_001:1_501;
                matrix.trade(NAMES[i],100+t,T+dt-delay,T+dt-delay,E+dt-delay);
            }
            Frame f=matrix.sample(new Print(100+t,T+dt,T+dt,E+dt),T+dt,E+dt);
            assertEquals(4,f.count);
            assertEquals(0,f.score.trained);
            assertEquals(0,f.score.comparisons);
            if(t==45){
                assertEquals(43,f.rows.get(0).link.pairs);
                assertEquals(43,f.rows.get(1).link.pairs);
                assertEquals(0,f.rows.get(2).link.pairs);
                assertEquals(0,f.rows.get(3).link.pairs);
            }
        }
    }

    @Test public void reconnectBetweenSamplesBreaksOnlyThatVenuesReturn(){
        for(int t=0;t<45;t++)tick(t);
        matrix.status("A","reconnecting");
        Frame back=tick(45);
        assertEquals(4,back.count);
        Frame settled=tick(46);
        assertEquals(43,settled.rows.get(0).link.pairs);
        assertEquals(44,settled.rows.get(1).link.pairs);
        assertEquals(45,settled.score.trained);
        assertEquals(46,settled.score.comparisons);
    }

    @Test public void withdrawnReferenceBetweenSamplesCannotSettleAcrossAnOutage(){
        for(int t=0;t<70;t++)tick(t);
        Frame before=tick(70);
        long dt=70*VenueMatrix.STEP_MS+400;
        assertFalse(matrix.sample(null,T+dt,E+dt).sample);
        Frame back=tick(71);
        assertEquals(4,back.count);
        assertEquals(before.score.tests,back.score.tests);
        assertEquals(before.score.comparisons,back.score.comparisons);
        assertEquals(before.rows.get(0).link.pairs,back.rows.get(0).link.pairs);
        assertEquals(before.score.tests,tick(72).score.tests);
        assertEquals(before.score.tests+1,tick(73).score.tests);
    }

    @Test public void alignedButOldTradesAreForDisplayOnly(){
        for(int t=0;t<=6;t++){
            long dt=t*VenueMatrix.STEP_MS;
            long age=t<=2?1_500:1_501;
            for(String name:NAMES)matrix.trade(name,100+t,T+dt-age,T+dt-age,E+dt-age);
            Frame f=matrix.sample(new Print(100+t,T+dt-age,T+dt-age,E+dt-age),T+dt,E+dt);
            assertEquals(4,f.count);
            if(t>=2){
                assertEquals(1,f.score.trained);
                assertEquals(2,f.score.comparisons);
            }
        }
    }

    @Test public void pauseStartsANewSeriesWithFreshPrintsAlreadyReceived(){
        tick(0);tick(1);assertEquals(1,tick(2).score.trained);
        long dt=25_000;
        matrix.trade("B",101,T+dt,T+dt,E+dt);
        Frame resumed=matrix.sample(reference(dt),T+dt,E+dt);
        assertEquals(0,resumed.score.trained);
        assertEquals(1,resumed.count);
        assertNull(resumed.rows.get(0).print);
        assertEquals(101,resumed.rows.get(1).print.price,0);
        assertEquals(0,tick(6).score.trained);
    }

    @Test public void wallClockCorrectionCannotReissueTheSameMonotonicSlot(){
        tick(0);tick(1);assertEquals(1,tick(2).score.trained);
        Frame corrected=matrix.sample(new Print(101,T+8_000,T+8_000,E+10_001),T+8_000,E+10_001);
        assertFalse(corrected.sample);
        assertEquals(0,corrected.count);
        assertEquals(0,corrected.score.trained);
        for(VenueMatrix.Row r:corrected.rows)assertEquals("Смена часов",r.reason);
    }
}
