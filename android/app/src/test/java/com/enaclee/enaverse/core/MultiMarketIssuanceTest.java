package com.enaclee.enaverse.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

public class MultiMarketIssuanceTest {
    private static final long START = 1800000000000L, END = START + 1440*MIN;
    private static final String OWN = "linear:BTCUSDT", MODEL = "forecast-legacy";
    private static final int ORIGIN = 1140;

    // Synthetic oscillation for Forecast. Only the last scheduled validation slot has an
    // anchor, with four minutes of context, too few for either 21-minute scalp query.
    private MultiMarketStudy.Dataset dataset(boolean missing, boolean conflict) {
        Map<String,List<ResearchDataset.Row>> rows = new LinkedHashMap<>();
        for (Market m : Market.defaults()) {
            List<ResearchDataset.Row> series = new ArrayList<>();
            rows.put(m.id, series);
            if ("GOLD".equals(m.asset)) continue;
            for (int i = 0; i < ORIGIN + 5; i++) {
                if (i >= 820 && i < ORIGIN - 4) continue;
                boolean third = i == ORIGIN + 2 && OWN.equals(m.id);
                if (third && missing) continue;
                long t = START + i*MIN;
                double price = 100 + .01 * Math.abs(i % 80 - 40);
                series.add(new ResearchDataset.Row(new Market.Bar(t,price,price,price,price,1),
                    "WS_CONFIRMED", t + MIN, t + MIN, third && conflict ? t + MIN : 0));
            }
        }
        return new MultiMarketStudy.Dataset(OWN, START, END, END, rows);
    }

    private JSONObject evaluate(boolean missing, boolean conflict) throws Exception {
        return new JSONObject(MultiMarketStudy.evaluate(dataset(missing, conflict), "a".repeat(64)).toString());
    }

    private JSONObject last(JSONObject result) throws org.json.JSONException {
        JSONArray slots = result.getJSONArray("slots");
        JSONObject slot = slots.getJSONObject(slots.length() - 1);
        assertEquals(START + ORIGIN*MIN, slot.getLong("origin"));
        assertTrue(slot.getJSONArray("candidates").getJSONObject(0).getBoolean("issued"));
        return slot;
    }

    @Test public void unavailableOutcomeRetainsQuantilesAndSkipsOnlyThatScore() throws Exception {
        JSONObject full = evaluate(false, false);
        JSONObject reference = last(full);
        assertEquals(1, full.getJSONObject("paired_persistence").getJSONArray(MODEL).getJSONObject(2).getInt("n"));
        for (JSONObject result : new JSONObject[]{evaluate(true, false), evaluate(false, true)}) {
            JSONObject slot = last(result);
            assertEquals(reference.getString("input_sha"), slot.getString("input_sha"));
            assertEquals(reference.getJSONArray("candidates").getJSONObject(0).getString("output_sha"),
                slot.getJSONArray("candidates").getJSONObject(0).getString("output_sha"));
            JSONObject regime = result.getJSONObject("by_m15_raw_state").getJSONObject(slot.getString("regime_m15_raw"));
            for (int i = 0; i < 5; i++) {
                JSONObject target = slot.getJSONArray("targets").getJSONObject(i);
                assertEquals(i == 2 ? "TARGET_UNAVAILABLE" : "OBSERVED", target.getString("state"));
                assertEquals(i != 2, target.has("actual"));
                assertEquals(i != 2, target.has("available"));
                JSONArray values = target.getJSONArray("predictions");
                assertEquals(reference.getJSONArray("targets").getJSONObject(i).getJSONArray("predictions").toString(), values.toString());
                assertEquals(3, values.length());
                assertEquals(3, values.getJSONArray(0).length());
                assertTrue(values.isNull(1) && values.isNull(2));
                for (JSONObject group : new JSONObject[]{result.getJSONObject("paired_persistence"), regime}) {
                    JSONObject metrics = group.getJSONArray(MODEL).getJSONObject(i);
                    assertEquals(1, metrics.getInt("issued"));
                    assertEquals(i == 2 ? 0 : 1, metrics.getInt("n"));
                    assertEquals(metrics.getInt("n"), metrics.getJSONObject("evidence").getInt("scored"));
                }
                assertEquals(0, result.getJSONObject("common_three_models").getJSONArray(MODEL).getJSONObject(i).getInt("issued"));
            }
        }
    }

    @Test public void allDecisionReadersEnforceOuterValidationEvenAtOverflow() {
        MultiMarketStudy.Dataset ds = dataset(false, false);
        assertTrue(ds.origin(ds.trainEnd + MultiMarketStudy.EMBARGO*MIN));
        assertTrue(ds.origin(ds.validationEnd - 5*MIN));
        for (long o : new long[]{ds.trainEnd, ds.validationEnd - 4*MIN, ds.validationEnd + MIN,
                                 Long.MAX_VALUE / MIN * MIN}) {
            assertFalse(ds.origin(o));
            assertThrows(IllegalArgumentException.class, () -> ds.asOf(o));
            assertThrows(IllegalArgumentException.class, () -> ds.regimeFrame(o));
            assertThrows(IllegalArgumentException.class, () -> ds.target(o, 1));
        }
    }

    @Test public void reportKeepsArchivedProtocolIdentity() throws Exception {
        JSONObject result = evaluate(false, false);
        assertEquals("multi-market-development-v4", result.getString("version"));
        result.put("version", "multi-market-development-v3");
        assertTrue(MultiMarketStudy.report(result).contains("multi-market-development-v3"));
    }
}
