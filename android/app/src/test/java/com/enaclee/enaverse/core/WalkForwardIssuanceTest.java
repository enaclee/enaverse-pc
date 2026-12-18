package com.enaclee.enaverse.core;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

public class WalkForwardIssuanceTest {
    private static final long START = 1799992800000L;
    private static final String HASH = "a".repeat(64);

    // Synthetic one-minute labels. Minute 299 is the final validation outcome.
    private JSONObject evaluate(int train, int omitted, int conflict) throws Exception {
        List<ResearchDataset.Row> rows = new ArrayList<>();
        for (int i = 0; i < 360; i++) {
            if (i == omitted) continue;
            long t = START + i * MIN;
            double p = 100 + Math.sin(i * .15);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),
                "WS_CONFIRMED", t + MIN, t + MIN, i == conflict ? t + MIN : 0));
        }
        ResearchDataset dataset = new ResearchDataset("linear:BTCUSDT", START, START + 360*MIN,
            START + 361*MIN, START + train*MIN, START + 300*MIN, 2, 1, 1, rows);
        return new JSONObject(WalkForward.evaluate(dataset, HASH).toString());
    }

    private JSONObject last(JSONObject result) throws Exception {
        JSONArray slots = result.getJSONArray("slots");
        JSONObject slot = slots.getJSONObject(slots.length() - 1);
        assertEquals(START + 299*MIN, slot.getLong("origin"));
        return slot;
    }

    @Test public void missingOrConflictedOutcomePreservesIssuedQuantilesWithoutScoring() throws Exception {
        JSONObject full = evaluate(240, -1, -1);
        JSONObject scored = last(full);
        assertEquals("SCORED", scored.getString("state"));
        assertEquals(57, full.getInt("common_pairs"));
        JSONArray expected = scored.getJSONArray("predictions");
        assertEquals(5, expected.length());
        for (JSONObject result : new JSONObject[]{evaluate(240, 299, -1), evaluate(240, -1, 299)}) {
            JSONObject slot = last(result);
            assertEquals("TARGET_UNAVAILABLE", slot.getString("state"));
            assertFalse(slot.has("actual"));
            assertEquals(expected.toString(), slot.getJSONArray("predictions").toString());
            assertEquals(56, result.getInt("common_pairs"));
            assertEquals(0, result.getInt("scalp_issued"));
            JSONArray candidates = result.getJSONObject("protocol").getJSONArray("candidates");
            for (int i = 0; i < 5; i++) {
                assertEquals(3, expected.getJSONArray(i).length());
                JSONObject model = result.getJSONObject("metrics").getJSONObject(candidates.getString(i));
                JSONObject evidence = model.getJSONObject("evidence");
                assertEquals(57, evidence.getInt("scheduled"));
                assertEquals(57, evidence.getInt("issued"));
                assertEquals(56, evidence.getInt("scored"));
                assertEquals(56, model.getInt("n"));
            }
        }
    }

    @Test public void missingInputOrShortTrainingCannotCreatePredictions() throws Exception {
        JSONObject missing = last(evaluate(240, 298, -1));
        assertEquals("INPUT_UNAVAILABLE", missing.getString("state"));
        assertFalse(missing.has("predictions"));
        JSONObject shortFit = last(evaluate(30, -1, -1));
        assertEquals("INSUFFICIENT_TRAIN_TUNE", shortFit.getString("state"));
        assertFalse(shortFit.has("predictions"));
        JSONObject neither = last(evaluate(30, 299, -1));
        assertEquals("TARGET_UNAVAILABLE", neither.getString("state"));
        assertFalse(neither.has("predictions"));
    }

    @Test public void reportUsesStoredProtocolVersion() throws Exception {
        JSONObject result = evaluate(240, -1, -1);
        JSONObject protocol = result.getJSONObject("protocol");
        assertEquals("walk-forward-development-v5", protocol.getString("protocol"));
        protocol.put("protocol", "walk-forward-development-v4");
        assertTrue(WalkForward.report(result).startsWith("WALK_FORWARD · walk-forward-development-v4\n"));
    }
}
