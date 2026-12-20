package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.ActualCohortPlan;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.ProspectiveEvaluation;
import java.util.ArrayList;
import java.util.List;

/** Only Forecast targets publish independently of the visible screen. */
final class ResearchSchedule {
    private ResearchSchedule() {}
    enum Step { REGISTER, WAIT_START, OBSERVE, WAIT_OUTCOMES, BUILD_CHANGED, SEAL, REVIEW }
    static List<String> targets(List<Market> markets, long now) {
        List<String> ids = new ArrayList<>();
        for (Market m : markets)
            if (m.target && (m.deliveryAt == 0 || m.deliveryAt > now) && !ids.contains(m.id))
                ids.add(m.id);
        return ids;
    }
    static String next(List<String> targets, String last) {
        return targets.isEmpty() ? null : targets.get((targets.indexOf(last) + 1) % targets.size());
    }
    /** Protect the full inclusive publication window. Never begin a fit or seal here. */
    static boolean publicationWindow(long start, long end, long step, long now) {
        return start <= now && now < end && (now - start) % step <= 30_000L;
    }
    static Step step(ActualCohortPlan p, boolean sealed, boolean reviewed, String build, long now) {
        if (p == null) return Step.REGISTER;
        if (sealed) return reviewed ? Step.REGISTER : Step.REVIEW;
        if (now >= Math.addExact(p.end, ProspectiveEvaluation.GRACE)) return Step.SEAL;
        if (now >= p.end) return Step.WAIT_OUTCOMES;
        if (!p.build.equals(build)) return Step.BUILD_CHANGED;
        return now < p.start ? Step.WAIT_START : Step.OBSERVE;
    }
}
