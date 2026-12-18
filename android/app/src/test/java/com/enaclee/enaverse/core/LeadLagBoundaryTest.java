package com.enaclee.enaverse.core;

import java.util.NavigableMap;
import java.util.Random;
import java.util.TreeMap;
import org.junit.Test;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

public class LeadLagBoundaryTest {
    private static final long NOW = 1800000000000L;

    private Market.Bar bar(long t, double p) {
        return new Market.Bar(t,p,p,p,p,1);
    }

    // Synthetic copies of the same series, shifted by a known number of minutes.
    private NavigableMap<Long,Market.Bar> series(int delay) {
        NavigableMap<Long,Market.Bar> out = new TreeMap<>();
        Random random = new Random(42);
        for (int i = 320; i > delay; i--) {
            long t = NOW - (i - delay)*MIN;
            out.put(t, bar(t, 100 + random.nextDouble()));
        }
        return out;
    }

    private void same(LeadLagStudy.Result expected, LeadLagStudy.Result result) {
        assertEquals(expected.state, result.state);
        assertEquals(expected.end, result.end);
        assertEquals(expected.lag, result.lag);
        assertEquals(expected.trainPairs, result.trainPairs);
        assertEquals(expected.testPairs, result.testPairs);
        assertEquals(expected.trainR, result.trainR, 0);
        assertEquals(expected.trainZero, result.trainZero, 0);
        assertEquals(expected.testR, result.testR, 0);
        assertEquals(expected.testZero, result.testZero, 0);
    }

    @Test public void formingAndFutureSuffixCannotChangeEitherDirection() {
        NavigableMap<Long,Market.Bar> a = series(0), b = series(2);
        LeadLagStudy.Result forward = LeadLagStudy.compute(a, b, NOW);
        LeadLagStudy.Result reverse = LeadLagStudy.compute(b, a, NOW);
        assertEquals("HISTORICAL_HYPOTHESIS_SUPPORTED", forward.state);
        assertEquals(2, forward.lag);
        assertEquals(-2, reverse.lag);
        assertEquals(120, forward.trainPairs);
        assertEquals(120, forward.testPairs);
        a.put(NOW, bar(NOW, 200));
        b.put(NOW + MIN, bar(NOW + MIN, 1));
        same(forward, LeadLagStudy.compute(a, b, NOW));
        same(reverse, LeadLagStudy.compute(b, a, NOW));
    }

    @Test public void onlySharedClosedReturnsCountAndFreshnessIsMeasuredFromClose() {
        NavigableMap<Long,Market.Bar> a = series(0), b = series(2);
        a.remove(NOW - 2*MIN);
        b.remove(NOW - MIN);
        assertEquals(NOW - 3*MIN, LeadLagStudy.compute(a, b, NOW).end);
        LeadLagStudy.Result stale = LeadLagStudy.compute(a, b, NOW + 1);
        assertEquals("STALE_OR_OPEN", stale.state);
        assertEquals(0, stale.testPairs);
        assertEquals(0, stale.trainPairs);
    }

    @Test public void misplacedFutureCandleBehavesExactlyLikeAGap() {
        NavigableMap<Long,Market.Bar> a = series(0), b = series(2);
        long missing = NOW - 50*MIN;
        a.remove(missing);
        LeadLagStudy.Result gap = LeadLagStudy.compute(a, b, NOW);
        assertEquals(116, gap.testPairs);
        a.put(missing, bar(NOW + MIN, 10000));
        same(gap, LeadLagStudy.compute(a, b, NOW));
    }

    @Test public void removingHoldoutPairsDoesNotReselectTheTrainingLag() {
        NavigableMap<Long,Market.Bar> a = series(0), b = series(2);
        LeadLagStudy.Result full = LeadLagStudy.compute(a, b, NOW);
        b.subMap(NOW - 100*MIN, true, NOW - 50*MIN, false).clear();
        LeadLagStudy.Result sparse = LeadLagStudy.compute(a, b, NOW);
        assertEquals("INSUFFICIENT_HOLDOUT", sparse.state);
        assertEquals(full.lag, sparse.lag);
        assertEquals(full.trainPairs, sparse.trainPairs);
        assertEquals(full.trainR, sparse.trainR, 0);
        assertEquals(full.trainZero, sparse.trainZero, 0);
        assertTrue(sparse.testPairs < 80);
    }
}
