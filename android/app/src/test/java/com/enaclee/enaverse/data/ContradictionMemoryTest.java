package com.enaclee.enaverse.data;

import org.junit.Test;
import static org.junit.Assert.*;

public class ContradictionMemoryTest {
    @Test public void separatesDirectionFromCoverage() {
        assertEquals(0, ContradictionMemory.reasons(-2,1,2,2));
        assertEquals(1, ContradictionMemory.reasons(-2,1,2,-2));
        assertEquals(2, ContradictionMemory.reasons(-2,1,2,3));
        assertEquals(3, ContradictionMemory.reasons(-2,1,2,-3));
    }

    @Test public void tiesAndAbstentionAreNotDirectionalFailures() {
        assertEquals(0, ContradictionMemory.reasons(-1,1,1,0));
        assertEquals(0, ContradictionMemory.reasons(-1,0,1,-1));
        assertEquals(2, ContradictionMemory.reasons(1,2,3,0));
        assertEquals(2, ContradictionMemory.reasons(-1,0,1,4));
        assertEquals(0, ContradictionMemory.reasons(0,0,0,0));
    }

    @Test public void invalidValuesNeverBecomeEvidence() {
        for(double[] row:new double[][]{{3,1,2,0},{0,1,0,0},{0,1,2,Double.NaN},{0,1,Double.POSITIVE_INFINITY,0}}){
            try { ContradictionMemory.reasons(row[0], row[1], row[2], row[3]); fail(); }
            catch (IllegalArgumentException expected) { }
        }
        ContradictionMemory.Index absent=ContradictionMemory.empty();
        assertFalse(absent.available); assertEquals(0,absent.sealedAt);
        assertEquals("",absent.sourceSha); assertTrue(absent.episodes.isEmpty());
    }
}
