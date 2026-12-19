package com.enaclee.enaverse.core;

/** Immutable UTC window for a request-triggered research candidate. The trigger is not a label. */
public final class AdaptiveStudyWindow {
    public static final String VERSION = "prospective-adaptive-window-v1";
    private static final long MINUTE = 60000L;
    public final long start, trainEnd, validationEnd, end;

    public AdaptiveStudyWindow(long evidenceThrough, long requestedAt) {
        if (evidenceThrough <= 0 || requestedAt <= 0)
            throw new IllegalArgumentException("Invalid trigger chronology");
        long boundary = Math.max(evidenceThrough, requestedAt);
        start = Math.addExact(boundary - boundary % MINUTE, MINUTE);
        trainEnd = Math.addExact(start, 12096 * MINUTE);
        validationEnd = Math.addExact(start, 16128 * MINUTE);
        end = Math.addExact(start, 20160 * MINUTE);
    }

    public boolean ready(long now) { return now >= end; }

    /** Reject short, shifted, refitted or retrospectively chosen partitions. */
    public boolean matches(long from, long train, long validation, long to,
                           int lookback, int horizon, int embargo, int delay, long frozen, long now) {
        return ready(now) && from == start && train == trainEnd && validation == validationEnd &&
            to == end && frozen >= end && frozen <= now && lookback == 6 &&
            horizon >= 1 && horizon <= 5 && embargo == horizon && delay == 30000;
    }
}
