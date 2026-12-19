package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.CohortAudit;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import static com.enaclee.enaverse.core.Market.MIN;

/** L05/v1: an immutable diagnostic view over a locally verified, sealed evaluation cohort.
 * No table is rewritten, no live prediction changed, and no held-out row is a training row.
 * Only future work on separate TRAIN data may be triggered by an observed contradiction. */
public final class ContradictionMemory {
    private ContradictionMemory() {}
    public static final String VERSION = "sealed-contradiction-memory-v1";
    public static final int WRONG_DIRECTION = 1, OUTSIDE_INTERVAL = 2;
    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private static final String[] FAMILIES = {"FORECAST","CSCALP"};

    // Bounds are inclusive; no direction failure for a flat target or an abstention.
    static int reasons(double lo, double mid, double hi, double actual) {
        if (!Double.isFinite(lo) || !Double.isFinite(mid) || !Double.isFinite(hi)
                || !Double.isFinite(actual) || lo > mid || mid > hi)
            throw new IllegalArgumentException("Invalid prediction path");
        return ((mid > 0 && actual < 0 || mid < 0 && actual > 0) ? WRONG_DIRECTION : 0)
                | ((actual < lo || actual > hi) ? OUTSIDE_INTERVAL : 0);
    }

    /** Fields in a single horizon are not independent samples of model skill. */
    public static final class Episode {
        public final long origin, calculation, published, confirmed, targetEnd, received, available;
        public final int horizon, reasons;
        public final String family, model, inputSha, trainingSha, outputSha;
        public final double anchor, lo, median, hi, actual, targetPrice;
        private Episode(long o, String family, JSONObject f, JSONObject event, JSONObject p, int flags)
                throws JSONException {
            this.family = family; origin = o; model = f.getString("model"); horizon = p.getInt("h");
            reasons = flags; calculation = event.getLong("calculation"); published = event.getLong("created");
            confirmed = event.getLong("confirmed"); targetEnd = Math.addExact(o, horizon * MIN);
            received = p.getLong("target_received"); available = p.getLong("target_available");
            anchor = f.getDouble("anchor"); targetPrice = p.getDouble("target_price");
            lo = p.getDouble("lo"); median = p.getDouble("median"); hi = p.getDouble("hi");
            actual = p.getDouble("actual"); inputSha = f.getString("input_sha");
            trainingSha = f.getString("training_sha"); outputSha = f.getString("output_sha");
        }
    }

    /** Identity is (VERSION, sourceSha, family, origin, horizon); impossible to promote or train here.
     * Common seal identity/clocks are stored once rather than duplicated in each Episode. */
    public static final class Index {
        public final boolean available;
        public final String sourceSha, build, market, protocol;
        public final long registeredAt, windowStart, windowEnd, cutoff, sealedAt;
        public final int scored, lateInputScores, distinctContradictionOrigins;
        public final List<Episode> episodes;
        private Index() {
            available = false; market = build = protocol = sourceSha = "";
            registeredAt = windowStart = windowEnd = cutoff = sealedAt = 0;
            scored = lateInputScores = distinctContradictionOrigins = 0; episodes = Collections.emptyList();
        }
        private Index(JSONObject root, String sha, int scored, int late, int origins, List<Episode> rows)
                throws JSONException {
            available = true; sourceSha = sha; build = root.getString("build"); market = root.getString("market");
            protocol = root.getString("protocol"); registeredAt = root.getLong("registered");
            windowStart = root.getLong("start"); windowEnd = root.getLong("end");
            cutoff = root.getLong("cutoff"); sealedAt = root.getLong("sealed_at");
            this.scored = scored; lateInputScores = late; distinctContradictionOrigins = origins;
            episodes = Collections.unmodifiableList(new ArrayList<>(rows));
        }
        public String summary() {
            if (!available) return "L05 · Память противоречий: для этого рынка ещё нет доступного закрытого отчёта.";
            return "L05 · Противоречия: " + episodes.size() + " из " + scored + " проверенных горизонтов, "
                    + distinctContradictionOrigins + " разных моментов. Исключено из-за времени входа: " + lateInputScores
                    + ". Только диагностика; эта выборка не используется для обучения.";
        }
    }

    static Index empty() { return new Index(); }
    private static void require(boolean ok, String field) {
        if (!ok) throw new IllegalArgumentException("Contradiction memory: " + field);
    }
    // Called only with the payload read via ActualModelCohort.payload() (bounded size & digest checked).
    static Index project(JSONObject root, String sha, String market, long asOf) throws JSONException {
        if (!root.getString("market").equals(market) || root.getLong("sealed_at") > asOf) return empty();
        CohortAudit.verify(root);  // validates schedule, all denominators, price/return, target clocks and metrics
        require(sha != null && SHA.matcher(sha).matches(), "source identity");
        List<Episode> failures = new ArrayList<>();
        int scored = 0, late = 0, origins = 0;
        JSONArray slots = root.getJSONArray("slots");
        for (int i = 0; i < slots.length(); i++) {
            JSONObject slot = slots.getJSONObject(i);
            long origin = slot.getLong("origin");
            int before = failures.size();
            for (String family : FAMILIES) {
                JSONObject f = slot.getJSONObject(family);
                if (!"CONFIRMED".equals(f.getString("state"))) continue;
                for (String key : new String[]{"input_sha","training_sha","output_sha"})
                    require(SHA.matcher(f.getString(key)).matches(), key);
                JSONObject publication = null;
                JSONArray events = f.getJSONArray("observations");
                for (int j = 0; j < events.length(); j++) {
                    JSONObject e = events.getJSONObject(j);
                    if (!"PUBLISHED".equals(e.getString("status"))) continue;
                    require(publication == null && f.getString("model").equals(e.getString("model"))
                            && origin == e.getLong("attempt_origin"), "ambiguous publication");
                    publication = e;
                }
                require(publication != null, "missing publication");
                long calculated = publication.getLong("calculation"), anchorAt = f.getLong("anchor_available");
                require(calculated > 0 && anchorAt >= origin, "input clocks");
                JSONArray points = f.getJSONArray("points");
                for (int j = 0; j < points.length(); j++) {
                    JSONObject p = points.getJSONObject(j);
                    if (!"SCORED".equals(p.getString("state"))) continue;
                    // Legacy cohorts verify anchor at publication; memory requires it at calculation too.
                    if (anchorAt > calculated) { late++; continue; }
                    scored++;
                    int flags = reasons(p.getDouble("lo"),p.getDouble("median"),p.getDouble("hi"),p.getDouble("actual"));
                    if (flags != 0) failures.add(new Episode(origin,family,f,publication,p,flags));
                }
            }
            if (failures.size() != before) origins++;
        }
        return new Index(root,sha,scored,late,origins,failures);
    }
}
