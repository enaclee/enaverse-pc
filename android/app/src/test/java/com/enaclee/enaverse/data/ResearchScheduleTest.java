package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.ActualCohortPlan;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.ProspectiveEvaluation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static com.enaclee.enaverse.data.ResearchSchedule.Step.*;
import static org.junit.Assert.*;

public class ResearchScheduleTest {
    private static final String BUILD = "12abcd3412abcd3412abcd3412abcd3412abcd34";
    private static final ActualCohortPlan PLAN = ActualCohortPlan.create("linear:BTCUSDT", BUILD, 1700000000000L);

    @Test public void visitsEveryEligibleTargetAndHandlesExpiry() {
        List<Market> markets = new ArrayList<>(Market.activeDefaults());
        markets.add(new Market("TEST", "linear", "TESTUSDT", true, PLAN.start));
        markets.addAll(Market.activeDefaults());
        List<String> ids = ResearchSchedule.targets(markets, PLAN.start);
        assertEquals(6, ids.size());
        String current = null;
        Set<String> visited = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            current = ResearchSchedule.next(ids, current);
            assertTrue(current.startsWith("linear:"));
            assertTrue(visited.add(current));
        }
        assertEquals(ids.get(0), ResearchSchedule.next(ids, current));
        assertEquals(ids.get(0), ResearchSchedule.next(ids, "linear:TESTUSDT"));
        assertNull(ResearchSchedule.next(Collections.emptyList(), current));
    }

    @Test public void outcomesWaitThroughGraceAndReviewBeforeNextRegistration() {
        long cutoff = PLAN.end + ProspectiveEvaluation.GRACE;
        assertEquals(REGISTER, ResearchSchedule.step(null, false, false, BUILD, PLAN.registered));
        assertEquals(WAIT_START, ResearchSchedule.step(PLAN, false, false, BUILD, PLAN.start - 1));
        assertEquals(OBSERVE, ResearchSchedule.step(PLAN, false, false, BUILD, PLAN.start));
        assertEquals(BUILD_CHANGED, ResearchSchedule.step(PLAN, false, false, "other", PLAN.start));
        assertEquals(WAIT_OUTCOMES, ResearchSchedule.step(PLAN, false, false, BUILD, PLAN.end));
        assertEquals(WAIT_OUTCOMES, ResearchSchedule.step(PLAN, false, false, BUILD, cutoff - 1));
        assertEquals(SEAL, ResearchSchedule.step(PLAN, false, false, "other", cutoff));
        assertEquals(REVIEW, ResearchSchedule.step(PLAN, true, false, BUILD, cutoff));
        assertEquals(REGISTER, ResearchSchedule.step(PLAN, true, true, BUILD, cutoff));
    }

    @Test public void expensiveActionsCannotBeginDuringPublication() {
        long slot = PLAN.start + 3 * PLAN.step;
        for (long at : new long[]{PLAN.start, slot, slot + 5_000, slot + 30_000})
            assertTrue(ResearchSchedule.publicationWindow(PLAN.start, PLAN.end, PLAN.step, at));
        for (long at : new long[]{PLAN.start - 1, slot - 1, slot + 30_001, PLAN.end})
            assertFalse(ResearchSchedule.publicationWindow(PLAN.start, PLAN.end, PLAN.step, at));
    }
}
