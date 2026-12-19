package com.enaclee.enaverse.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.math.BigDecimal;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import static com.enaclee.enaverse.core.Market.MIN;

/** L08: reproducibility of the local historical OOS qualification, not prospective shadow evidence.
 * Caller must authenticate its own stored report/registry, frozen artifact and development calibrator.
 * No live input, refit, new holdout selection, execution or model promotion occurs here. */
final class SealedQualificationReplay {
    static final String VERSION = "sealed-oos-replay-audit-v1";
    private SealedQualificationReplay() {}

    static JSONObject verify(RidgeReturnModel.Fitted model, JSONObject calibration,
            long registeredAt, long asOf, JSONObject sealed) throws JSONException {
        require(LifecycleQualification.VERSION.equals(sealed.getString("version")), "unknown report version");
        require(model.sha256().equals(sealed.getString("artifact_sha"))
                && model.market.equals(sealed.getString("market"))
                && model.horizon == integer(sealed.get("horizon")), "model scope");
        require(same(calibration,sealed.getJSONObject("calibration")), "calibration identity");
        require(registeredAt > 0 && registeredAt == integer(sealed.get("registered")), "registry registration");
        long start = Math.multiplyExact(registeredAt/LifecycleQualification.STEP + 2, LifecycleQualification.STEP);
        long end = Math.addExact(start, LifecycleQualification.SPAN);
        long cutoff = Math.addExact(end, LifecycleQualification.GRACE);
        long evaluated = integer(sealed.get("evaluated_at"));
        long inputStart = start - LifecycleStudy.LOOKBACK*MIN;
        JSONObject fit = calibration.getJSONObject("fit");
        long calStart = integer(fit.get("start")), calEnd = integer(fit.get("end"));
        require(model.cutoff == calStart && calEnd > calStart && calEnd <= registeredAt && calEnd <= inputStart,
                "development and OOS overlap");
        require(start == integer(sealed.get("start")) && end == integer(sealed.get("end"))
                && cutoff == integer(sealed.get("cutoff")) && evaluated >= cutoff && evaluated <= asOf, "OOS clocks");
        int scheduled = LifecycleQualification.SLOTS;
        require(integer(sealed.get("scheduled")) == scheduled && sealed.getJSONArray("slots").length() == scheduled,
                "OOS denominator");

        JSONArray rows = sealed.getJSONArray("source_rows");
        require(rows.length() <= scheduled*(LifecycleStudy.LOOKBACK + 1), "source row quota");
        require(RidgeReturnModel.sha(rows.toString()).equals(sealed.getString("source_sha")), "source digest");
        Set<Long> included = new TreeSet<>();
        for (long o = start; o < end; o += LifecycleQualification.STEP) {
            for (int i = 1; i <= LifecycleStudy.LOOKBACK; i++) included.add(o - i*MIN);
            included.add(o + (model.horizon - 1)*MIN);
        }
        Map<Long,ResearchDataset.Row> source = new TreeMap<>();
        long previous = 0;
        for (int i = 0; i < rows.length(); i++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException("Qualification replay interrupted");
            JSONArray x = rows.getJSONArray(i);
            require(x.length() == 10, "source shape");
            long t = integer(x.get(0));
            require(t > previous && included.contains(t), "duplicate, out-of-order or unscheduled source row");
            Object label = x.get(6);
            require(label == JSONObject.NULL || label instanceof String, "lineage source type");
            Market.Bar bar = new Market.Bar(t, number(x.get(1)), number(x.get(2)), number(x.get(3)),
                    number(x.get(4)), number(x.get(5)));
            source.put(t,new ResearchDataset.Row(bar,label == JSONObject.NULL ? null : (String)label,
                    integer(x.get(7)),integer(x.get(8)),integer(x.get(9))));
            previous = t;
        }

        JSONObject replay = LifecycleQualification.evaluate(model,calibration,registeredAt,start,end,evaluated,source);
        // Includes all states, origin order, paired baselines, intervals and promotion flags.
        require(same(replay,sealed), "slot results or statistics do not reproduce");
        return new JSONObject().put("version",VERSION).put("state","REPRODUCED_LOCAL_HISTORICAL_ONLY")
                .put("source_sha",sealed.getString("source_sha")).put("artifact_sha",model.sha256())
                .put("scheduled",scheduled).put("scored",replay.getInt("scored"))
                .put("prospective",false).put("external_attestation",false).put("promotion_allowed",false);
    }

    private static double number(Object x) {
        require(x instanceof Number && Double.isFinite(((Number)x).doubleValue()), "numeric source field");
        return ((Number)x).doubleValue();
    }
    private static long integer(Object x) {
        require(x instanceof Number, "integer field");
        return new BigDecimal(x.toString()).longValueExact();
    }
    private static void require(boolean ok, String field) {
        if (!ok) throw new IllegalArgumentException("Qualification replay: " + field);
    }
    private static boolean same(Object a, Object b) throws JSONException {
        if (a == JSONObject.NULL || b == JSONObject.NULL) return a == b;
        if (a instanceof Number && b instanceof Number)
            return new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) == 0;
        if (a instanceof JSONObject && b instanceof JSONObject) {
            JSONObject x = (JSONObject)a, y = (JSONObject)b;
            if (x.length() != y.length()) return false;
            Iterator<String> keys = x.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if (!y.has(k) || !same(x.get(k),y.get(k))) return false;
            }
            return true;
        }
        if (a instanceof JSONArray && b instanceof JSONArray) {
            JSONArray x = (JSONArray)a, y = (JSONArray)b;
            if (x.length() != y.length()) return false;
            for (int i = 0; i < x.length(); i++) if (!same(x.get(i),y.get(i))) return false;
            return true;
        }
        return a.equals(b);
    }
}
