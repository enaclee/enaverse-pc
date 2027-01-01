package com.enaclee.enaverse.data;

import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;

public class AppHealthTest {
    @Test public void delayedReportsAreNotInventedFrames() throws Exception {
        AppHealth.Counters c = new AppHealth.Counters();
        assertTrue(c.copy().isNull("max_ms"));
        c.add(-1, 2);
        c.add(32_000_000, 0);
        c.add(32_000_001, 1);
        c.add(700_000_000, 0);
        JSONObject earlier = c.copy();
        c.add(701_000_000, 0);
        JSONObject f = c.copy();
        assertEquals(4, f.getInt("samples"));
        assertEquals(3, f.getInt("missed_reports"));
        assertEquals(3, f.getInt("over_32_ms"));
        assertEquals(1, f.getInt("over_700_ms"));
        assertEquals(701, f.getDouble("max_ms"), .001);
        assertEquals(0, earlier.getInt("over_700_ms"));
    }
}
