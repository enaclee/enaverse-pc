package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.AutoScalp;
import com.enaclee.enaverse.core.LiveMarketState;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.MinuteRidge;
import com.enaclee.enaverse.core.QuoteFixtures;
import org.junit.Test;

import static org.junit.Assert.*;

/** Drive the real decision and delayed-outcome path, without a clock or network dependency. */
public class LiveLearningDisplayTest {
    private static final long START = 1_800_000_000_000L;

    private static AutoScalp.Sample sample(long at, double mid) {
        return new AutoScalp.Sample(at, mid * .9999, mid * 1.0001, .8, .8, LiveMarketState.Direction.UP,
                .8, .8, .5, 1, 3, 5, 0, 0, .6);
    }

    private static QuickReadings.Reading card(AutoScalp.Frame frame, AutoScalp.Sample sample, long now) {
        return QuickReadings.scalp(AutoScalpDisplay.select(frame, sample, now, "Нет данных"), frame, now);
    }

    private static AutoScalp.Sample withMove(long at, int flatMinutes) {
        double minutes = Math.max(0, at - START - flatMinutes * Market.MIN) / (double) Market.MIN;
        return sample(at, 100 * Math.exp(minutes * .003));
    }

    private static AutoScalp.Frame stream(AutoScalp model, int duration, int flatMinutes) {
        AutoScalp.Frame frame = null;
        for (long at = START; at <= START + duration * Market.MIN; at += 5000)
            frame = QuoteFixtures.tick(model, at, withMove(at, flatMinutes), false);
        return frame;
    }

    @Test public void actualMinuteUpdatesAreDistinctFromShortScoresAndPairChecks() {
        AutoScalp model = new AutoScalp();
        for (int i = 0; i <= 24; i++) {
            long at = START + i * 5000L;
            AutoScalp.Sample s = sample(at, 100);
            AutoScalp.Frame frame = QuoteFixtures.tick(model, at, s, false);
            QuickReadings.Reading r = card(frame, s, at);
            String details = AutoScalpDisplay.select(frame, s, at, "").learningDetail(frame, at);
            assertTrue(details.contains("15 с · " + i / 3 + "\n30 с · " + i / 6 + "\n60 с · " + i / 12));
            assertTrue(r.description("Скальпинг").contains("Обучение · " + i / 12 + " "));
            assertFalse(details.contains("Средняя ошибка"));
            if (i < 12) {
                assertTrue(r.learning.contains("Ждём первый исход"));
                assertTrue(Double.isNaN(r.comparisonProgress));
                assertFalse(details.contains("Последнее обновление"));
            } else {
                int pairs = i / 12 - 1;
                assertTrue(r.learning.contains("Сравнение моделей · " + pairs + " из " + frame.adaptation.required));
                assertEquals(pairs / (double) frame.adaptation.required, r.comparisonProgress, 0);
                assertTrue(details.contains("Последнее обновление"));
            }
        }
    }

    @Test public void untimedPricesCannotAdvanceLearning() {
        AutoScalp model = new AutoScalp();
        for (int i = 0; i <= 14; i++) {
            long at = START + i * 5000L;
            AutoScalp.Sample s = sample(at, 100);
            AutoScalp.Frame frame = model.step(at, s, false);
            assertTrue(card(frame, s, at).learning.contains("0 обновлений"));
        }
    }

    @Test public void pauseHidesLiveCountersAndTrackEvenIfOnlyTheInputExpired() {
        AutoScalp.Frame frame = stream(new AutoScalp(), 2, 2);
        long now = frame.at, later = now + AutoScalp.MAX_GAP + 1;
        AutoScalp.Sample s = sample(now, 100);
        AutoScalp.Frame replay = QuoteFixtures.tick(new AutoScalp(), now, s, true);
        assertTrue(card(frame, s, now + 2000).learning.contains("2 обновления"));
        for (QuickReadings.Reading r : new QuickReadings.Reading[]{
                card(null, s, now), card(frame, null, now), card(frame, s, now + 2001),
                card(frame, sample(later, 100), later), card(replay, s, now)}) {
            assertEquals(AutoScalpDisplay.LEARNING_PAUSED, r.learning);
            assertTrue(Double.isNaN(r.comparisonProgress));
        }
        assertEquals(AutoScalpDisplay.LEARNING_PAUSED, AutoScalpDisplay.learningDetail(null, now, 0));
    }

    @Test public void feedRestartSeparatesNewTrainingFromPastCalibrationAndSessionScores() {
        AutoScalp model = new AutoScalp();
        AutoScalp.Frame before = stream(model, 12, 12);
        long at = before.at + AutoScalp.MAX_GAP + 1;
        AutoScalp.Sample s = sample(at, 100);
        AutoScalp.Frame frame = QuoteFixtures.tick(model, at, s, false);
        QuickReadings.Reading r = card(frame, s, at);
        assertTrue(r.summary.contains("12/" + AutoScalp.MIN_CAL));
        assertTrue(r.learning.contains("0 обновлений"));
        assertTrue(Double.isNaN(r.comparisonProgress));
        String details = AutoScalpDisplay.select(frame, s, at, "").learningDetail(frame, at);
        assertTrue(details.contains("60 с · 12"));
        assertFalse(details.contains("Последнее обновление"));
    }

    @Test public void backgroundBlendStaysSeparateDuringCalibrationAndCategoryDisplay() {
        for (int duration : new int[]{25, 42}) {
            AutoScalp.Frame frame = stream(new AutoScalp(), duration, 0);
            AutoScalp.Sample s = withMove(frame.at, 0);
            AutoScalpDisplay display = AutoScalpDisplay.select(frame, s, frame.at, "");
            if (duration < AutoScalp.MIN_CAL) assertNull(display.forecast);
            else {
                assertNotNull(display.forecast);
                assertNotEquals(MinuteRidge.VERSION, display.forecast.model);
            }
            assertEquals("BLENDED", frame.adaptation.state);
            QuickReadings.Reading r = card(frame, s, frame.at);
            assertTrue(r.learning.contains("В фоне"));
            assertFalse(r.learning.contains("В оценке"));
            assertTrue(Double.isNaN(r.comparisonProgress));
            String details = display.learningDetail(frame, frame.at);
            assertTrue(details.contains(QuickReadings.cost(frame.adaptation.blendMae)));
            assertFalse(details.contains("Доля быстрой модели"));
        }
    }

    @Test public void actualBlendIsNamedOnlyOnAnEligibleDisplayedRidge() {
        for (int flatMinutes : new int[]{65, 105}) {
            AutoScalp.Frame frame = stream(new AutoScalp(), 105, flatMinutes);
            AutoScalp.Sample s = withMove(frame.at, flatMinutes);
            AutoScalpDisplay display = AutoScalpDisplay.select(frame, s, frame.at, "");
            assertNotNull(display.forecast);
            assertEquals(MinuteRidge.VERSION, display.forecast.model);
            boolean used = flatMinutes == 65;
            assertEquals(used, display.forecast.fastUsed);
            String expected = used ? "В оценке · основная и быстрая" : "В оценке · только основная";
            assertTrue(card(frame, s, frame.at).learning.contains(expected));
            assertEquals(used, display.learningDetail(frame, frame.at)
                    .contains("Доля быстрой модели в исходной оценке · 25%"));
        }
    }
}
