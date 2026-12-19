package com.enaclee.enaverse.core;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import static com.enaclee.enaverse.core.Market.MIN;
import static org.junit.Assert.*;

/** Synthetic chronology fixtures test software behavior only, never model skill. */
public class SealedQualificationReplayTest {
    private static final String MARKET = "linear:BTCUSDT";
    private static final long TRAIN_END = 1_800_000_000_000L;
    private static final long REGISTERED = TRAIN_END + 1440*MIN + 1234;
    private static final long START = LifecycleQualification.startAfter(REGISTERED);
    private static final long END = START + LifecycleQualification.SPAN;
    private static final long CUTOFF = END + LifecycleQualification.GRACE;
    private static final int H = 2;

    private static final class Fixture {
        final RidgeReturnModel.Fitted model;
        final JSONObject calibration;
        final JSONObject sealed;
        Fixture() throws Exception {
            List<ModelAdapter.Example> train = new ArrayList<>();
            for (int i = 0; i < ModelAdapter.MIN_TRAIN; i++) {
                long t = TRAIN_END-(3L+2L*(ModelAdapter.MIN_TRAIN-i))*MIN;
                train.add(new ModelAdapter.Example(new ModelAdapter.Snapshot(MARKET,t,t+30000,H,
                        new double[]{i%5,(i%7)-3,i%9}),t+H*MIN+1,i%11-4));
            }
            model = (RidgeReturnModel.Fitted)new RidgeReturnModel()
                    .fit(MARKET,"a".repeat(64),H,TRAIN_END,H,train);
            // The caller supplies development calibration already verified against its training archive.
            calibration = new JSONObject().put("artifact_sha",model.sha256()).put("state","FROZEN_DEVELOPMENT_CALIBRATOR")
                    .put("fit",new JSONObject().put("start",TRAIN_END).put("end",TRAIN_END+600*MIN).put("expansion_bps",2));
            Map<Long,ResearchDataset.Row> rows = new TreeMap<>();
            for (int k = 0; k < 3; k++) {
                long o = START+k*LifecycleQualification.STEP;
                for (int i = 1; i <= LifecycleStudy.LOOKBACK; i++) {
                    long t = o-i*MIN;
                    long delay = k == 1 && i == 1 ? 30001 : 15;
                    rows.put(t,row(t,100+i*.002,t+MIN,t+MIN+delay));
                }
                long target = o+(H-1)*MIN, available = k == 2 ? CUTOFF+1 : target+MIN+1;
                rows.put(target,row(target,100.02,target+MIN,available));
            }
            long unused = START+12*MIN;
            rows.put(unused,row(unused,125,unused+MIN,unused+MIN)); // outside all windows
            sealed = LifecycleQualification.evaluate(model,calibration,REGISTERED,START,END,CUTOFF+2,rows);
        }
        JSONObject verify(JSONObject report) throws Exception {
            return LifecycleQualification.verifySealedReplay(model,calibration,REGISTERED,CUTOFF+2,report);
        }
        JSONObject copy() throws Exception { return new JSONObject(sealed.toString()); }
    }
    private static ResearchDataset.Row row(long t, double price, long received, long available) {
        return new ResearchDataset.Row(new Market.Bar(t,price,price,price,price,1d),"WS_CONFIRMED",received,available,0);
    }
    private static void rehash(JSONObject report) throws Exception {
        report.put("source_sha",RidgeReturnModel.sha(report.getJSONArray("source_rows").toString()));
    }

    @Test public void reproducesAllSlotsWithoutStoreOrAdditionalHistory() throws Exception {
        Fixture f = new Fixture();
        JSONObject copied = f.copy(), result = f.verify(copied);
        assertEquals("REPRODUCED_LOCAL_HISTORICAL_ONLY",result.getString("state"));
        assertFalse(result.getBoolean("prospective"));
        assertFalse(result.getBoolean("promotion_allowed"));
        assertFalse(result.getBoolean("external_attestation"));
        assertEquals("OOS_INSUFFICIENT",copied.getString("state"));
        assertEquals(2,copied.getInt("issued"));
        assertEquals(1,result.getInt("scored"));
        assertEquals(LifecycleQualification.SLOTS,result.getInt("scheduled"));
        assertEquals(21,copied.getJSONArray("source_rows").length());
        JSONArray slots = copied.getJSONArray("slots");
        assertEquals("SCORED",slots.getJSONObject(0).getString("state"));
        assertEquals("INPUT_UNAVAILABLE",slots.getJSONObject(1).getString("state"));
        assertEquals("TARGET_UNAVAILABLE",slots.getJSONObject(2).getString("state"));
        assertEquals("INPUT_UNAVAILABLE",slots.getJSONObject(3).getString("state"));
    }

    @Test public void rejectsPromotionFlagsMetricsOrMissingDenominator() throws Exception {
        Fixture f = new Fixture();
        JSONObject promotion = f.copy().put("promotion_allowed",true);
        assertThrows(IllegalArgumentException.class,() -> f.verify(promotion));
        JSONObject metric = f.copy().put("mae",123456);
        assertThrows(IllegalArgumentException.class,() -> f.verify(metric));
        JSONObject omitted = f.copy();
        omitted.getJSONArray("slots").remove(1);
        assertThrows(IllegalArgumentException.class,() -> f.verify(omitted));
        JSONObject outcome = f.copy();
        outcome.getJSONArray("slots").getJSONObject(0).put("available",CUTOFF+1);
        assertThrows(IllegalArgumentException.class,() -> f.verify(outcome));
    }

    @Test public void rejectsRehashedSourceChangingLineageOrScope() throws Exception {
        Fixture f = new Fixture();
        JSONObject changed = f.copy();
        changed.getJSONArray("source_rows").getJSONArray(0).put(8,START+30001);
        rehash(changed);
        assertThrows(IllegalArgumentException.class,() -> f.verify(changed));

        JSONObject misplaced = f.copy();
        misplaced.getJSONArray("source_rows").getJSONArray(6).put(0,START+2*MIN);
        rehash(misplaced);
        assertThrows(IllegalArgumentException.class,() -> f.verify(misplaced));

        JSONObject repeated = f.copy();
        JSONArray rows = repeated.getJSONArray("source_rows");
        rows.put(1,rows.getJSONArray(0));
        rehash(repeated);
        assertThrows(IllegalArgumentException.class,() -> f.verify(repeated));

        JSONObject wrongHash = f.copy().put("source_sha","b".repeat(64));
        assertThrows(IllegalArgumentException.class,() -> f.verify(wrongHash));
    }

    @Test public void checksIndependentRegistrationClockAndCalibrationBoundary() throws Exception {
        Fixture f = new Fixture();
        JSONObject registered = f.copy().put("registered",REGISTERED+1); // same slot alignment, wrong actual commitment
        assertThrows(IllegalArgumentException.class,() -> f.verify(registered));
        JSONObject future = f.copy();
        assertThrows(IllegalArgumentException.class,() -> LifecycleQualification.verifySealedReplay(
                f.model,f.calibration,REGISTERED,CUTOFF+1,future));
        JSONObject expanded = new JSONObject(f.calibration.toString());
        expanded.getJSONObject("fit").put("end",START);
        JSONObject overlap = f.copy().put("calibration",expanded);
        assertThrows(IllegalArgumentException.class,() -> LifecycleQualification.verifySealedReplay(
                f.model,expanded,REGISTERED,CUTOFF+2,overlap));
    }
}
