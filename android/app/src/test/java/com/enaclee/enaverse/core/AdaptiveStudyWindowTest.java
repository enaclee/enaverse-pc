package com.enaclee.enaverse.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AdaptiveStudyWindowTest {
    private static final long T = 1800000000000L, M = 60000L;

    @Test public void delayedSealAndOldPendingRowsCannotReachIntoPast() {
        AdaptiveStudyWindow w = new AdaptiveStudyWindow(T, T + 120 * M + 1);
        assertEquals(T + 121 * M, w.start);
        assertFalse(w.ready(T + 20160 * M));
        assertFalse(w.ready(w.end - 1));
        assertTrue(w.ready(w.end));
        assertEquals(T + 121 * M, new AdaptiveStudyWindow(T,T+120*M+1).start);
        assertEquals(T + 2*M, new AdaptiveStudyWindow(T+M, T).start);
    }

    @Test public void delayedRunMustUseSameFourteenDaysAndPartitions() {
        AdaptiveStudyWindow w = new AdaptiveStudyWindow(T, T);
        assertEquals(T+M,w.start);
        assertTrue(w.matches(w.start,w.trainEnd,w.validationEnd,w.end,6,2,2,30000,w.end,w.end+10*M));
        assertFalse(w.matches(w.start+M,w.trainEnd+M,w.validationEnd+M,w.end+M,6,2,2,30000,w.end+M,w.end+10*M));
        assertFalse(w.matches(w.start,w.trainEnd+M,w.validationEnd,w.end,6,2,2,30000,w.end,w.end));
        assertFalse(w.matches(w.start,w.trainEnd,w.validationEnd,w.end,6,2,1,30000,w.end,w.end));
        assertFalse(w.matches(w.start,w.trainEnd,w.validationEnd,w.end,6,2,2,30000,w.end+1,w.end));
    }

    @Test public void invalidAndOverflowClocksFailClosed() {
        try { new AdaptiveStudyWindow(0,T); fail(); } catch(IllegalArgumentException expected) {}
        try { new AdaptiveStudyWindow(T,Long.MAX_VALUE); fail(); } catch(ArithmeticException expected) {}
    }
}
