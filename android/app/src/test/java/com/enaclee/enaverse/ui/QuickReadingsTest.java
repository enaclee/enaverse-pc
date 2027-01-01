package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.ui.QuickReadings.Reading;
import com.enaclee.enaverse.ui.QuickReadings.Row;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.*;

import static com.enaclee.enaverse.core.Market.*;
import static org.junit.Assert.*;

/** Deterministic fixtures exercise the UI projection without Android or a live feed. */
public class QuickReadingsTest {
    private static final long T = 1_800_000_000_000L, E = 30_000L;

    @Test public void twoSidedSharesDistinguishMissingBalancedTinyAndZero() {
        Reading r = new Reading("Поток");
        for (double d : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1.01, 1.01}) r.share("5 с", d);
        assertTrue(r.rows.isEmpty());
        r.share("5 с", 0);
        r.share("15 с", 1);
        r.share("30 с", -1);
        r.share("Стакан", .9999);
        assertEquals(.5, r.rows.get(0).fraction, 0);
        assertEquals("100%", r.rows.get(1).buyShare);
        assertEquals("0%", r.rows.get(2).buyShare);
        assertEquals(">99%", r.rows.get(3).buyShare);
        assertEquals("<1%", r.rows.get(3).value);
        String spoken = r.description("Наблюдения");
        assertTrue(spoken.contains("5 с, покупки 50%, продажи 50%"));
        assertTrue(spoken.contains("Стакан, покупки больше 99%, продажи меньше 1%"));
    }

    @Test public void delayedLevelExpiresBeforeTradesAndNoDirectionSurvives() {
        LiveMarketState state = new LiveMarketState();
        for (int i = 5; i >= 1; i--) {
            long at = T - i * 1000;
            state.quote(new Quote(at, at, 99, 100, .1), at, E - i * 1000);
            state.trade(at, 100, 1, i != 1, at, E - i * 1000);
        }
        Quote q = new Quote(T, 0, T, E, 1, 1, 0, 101, 102, .1, 50);
        Quote top = new Quote(T-1300, T-1300, 101, 102, .5, 1);
        state.quote(q, T, E);
        LiveMarketState.Snapshot s = state.snapshot(q, T, E, false);
        LivePressure.Result p = LivePressure.assess(s, q, top, null, T, E);
        Reading r = QuickReadings.flow(p, s, q, T+700, E+700);
        assertTrue(r.summary.contains("цена растёт"));
        assertEquals(4, r.rows.size());
        assertEquals(.8, r.rows.get(0).fraction, 1e-12);
        assertEquals(.75, r.rows.get(3).fraction, 1e-12);
        Reading delayed = QuickReadings.flow(p, s, q, T+701, E+701);
        assertEquals(3, delayed.rows.size());
        assertTrue(delayed.summary.contains("Нет свежего"));
        assertTrue(QuickReadings.flow(p, s, q, T+1000, E+2001).rows.isEmpty());
        assertTrue(QuickReadings.flow(p, s, q, T+2001, E+2001).rows.isEmpty());
        assertTrue(QuickReadings.flow(p, s, q, T-1, E).rows.isEmpty());
        assertFalse(QuickReadings.freshQuote(new Quote(T+1, T, 100, 101, .5), T, E));
    }

    @Test public void noObservedTradesDoesNotCreateThreeNeutralRows() {
        LiveMarketState state = new LiveMarketState();
        Quote q = new Quote(T, T, 100, 101, 0, 1);
        state.quote(q, T, E);
        LiveMarketState.Snapshot s = state.snapshot(q, T, E, false);
        LivePressure.Result p = LivePressure.assess(s, q, q, null, T, E);
        Reading r = QuickReadings.flow(p, s, q, T, E);
        assertEquals(1, r.rows.size());
        assertEquals("Стакан", r.rows.get(0).label);
        assertTrue(r.note.contains("Нет наблюдений"));
        assertFalse(r.note.contains("0 сделок"));
        assertFalse(QuickReadings.validPressure(LivePressure.assess(null, q, q, null, T, E), T));
    }

    @Test public void closedFramesRecheckBoundariesAndDisputedMinutes() {
        TreeMap<Long, Bar> bars = new TreeMap<>();
        for (int i = 1; i <= 5; i++) {
            long at = T - i * MIN;
            bars.put(at, new Bar(at, 100, 110, 100, 110, 10));
        }
        List<MarketContext.ClosedFrame> frames = MarketContext.current(bars, T);
        String valid = QuickReadings.closedMoves(frames, Collections.emptySet(), T);
        assertTrue(valid.contains("M5 ↑ 10,00%"));
        assertTrue(valid.contains("M15 —"));
        String conflict = QuickReadings.closedMoves(frames, Collections.singleton(T-3*MIN), T);
        assertTrue(conflict.contains("M1 ↑ 10,00%"));
        assertTrue(conflict.contains("M5 —"));
        assertTrue(MarketPresentation.closedContext(frames,Collections.singleton(T-3*MIN),T)
                .contains("M5: интервал устарел или закрытия расходятся"));
        String rolled = QuickReadings.closedMoves(frames, Collections.emptySet(), T+MIN);
        assertTrue(rolled.contains("M1 —"));
        assertTrue(rolled.contains("M5 ↑ 10,00%"));
    }

    @Test public void partialBookUsesOnlyCoverageBarsAndKeepsCompleteSideInCaption() {
        Book b = new Book();
        Quote q = b.apply(true, 1, 1, T, T, T, E, new double[][]{{99, 50}}, new double[][]{{100, 200}});
        DepthImpact.Result impact = b.impact(T, E, q, true);
        Reading r = QuickReadings.depth(impact, T, E);
        assertEquals(1, r.rows.get(0).fraction, 0);
        assertEquals(.495, r.rows.get(1).fraction, 1e-12);
        assertEquals("4950 USDT", r.rows.get(1).value);
        assertTrue(r.note.contains("Покупка · 0,00 б.п."));
        assertTrue(QuickReadings.depth(impact, T+2001, E).rows.isEmpty());
        assertTrue(QuickReadings.depth(impact, T, E+2001).rows.isEmpty());
        Reading blocked = QuickReadings.depth(b.impact(T, E, q, false), T, E);
        assertTrue(blocked.rows.isEmpty());
        Reading conflict = QuickReadings.depth(b.impact(T,E,new Quote(T,T,98,100,0,1),true), T, E);
        assertTrue(conflict.summary.contains("расходятся"));
        assertTrue(conflict.rows.isEmpty());
    }

    @Test public void completeBookControlsUseOneScaleIncludingTwoRealZeroes() {
        Book b = new Book();
        Quote q = b.apply(true, 1, T, T, new double[][]{{99, 200}}, new double[][]{{100, 200}});
        Reading r = QuickReadings.depth(b.impact(T,E,q,true), T, E);
        for (Row row : r.rows) {
            assertEquals(0, row.fraction, 0);
            assertEquals("0,00 б.п.", row.value);
        }
        q = b.apply(true, 2, T, T, new double[][]{{99, 200}}, new double[][]{{100, 50},{101, 200}});
        Reading uneven = QuickReadings.depth(b.impact(T,E,q,true), T, E);
        assertEquals(1, uneven.rows.get(0).fraction, 0);
        assertEquals(0, uneven.rows.get(1).fraction, 0);
        assertEquals("<0,01 б.п.", QuickReadings.cost(.00001));
        assertEquals("—", QuickReadings.cost(-1));
    }

    @Test public void queuedCardExpiresAtEarliestBookMatchingOrReceiptDeadline() {
        Book b = new Book();
        Quote q = b.apply(true, 1, 1, T, T-900, T, E, new double[][]{{99, 150}}, new double[][]{{100, 200}});
        DepthImpact.Result impact = b.impact(T, E, q, true);
        assertEquals(1101, QuickReadings.depthExpiry(impact,T,E));
        assertEquals(1, QuickReadings.depthExpiry(impact,T+1100,E+1100));
        assertEquals(11, QuickReadings.depthExpiry(impact,T,E+1990));
        assertEquals(Long.MAX_VALUE, QuickReadings.depthExpiry(impact,T+1101,E+1101));
    }

    private static Market add(Map<String, LiveCrossContext.Input> input, String asset, String kind, double change) throws Exception {
        Market m = new Market(asset, kind, asset + "USDT", kind.equals("linear"));
        JSONObject spec = new JSONObject().put("symbol",m.symbol).put("baseCoin",asset)
                .put("quoteCoin","USDT").put("status","Trading").put("settleCoin","USDT")
                .put("contractType","LinearPerpetual").put("priceFilter",new JSONObject().put("tickSize","0.1"))
                .put("lotSizeFilter",new JSONObject().put("basePrecision","0.001").put("qtyStep","0.001"));
        InstrumentRegistry reg = new InstrumentRegistry();
        JSONObject response = new JSONObject().put("category",kind).put("list",new JSONArray().put(spec));
        reg.update(InstrumentRegistry.parseExact(kind,m.symbol,response,T,E), InstrumentRegistry.Fetch.FOUND, T);
        input.put(m.id,new LiveCrossContext.Input(m,null,reg.view(),change,false));
        return m;
    }
    private static CrossMarket.Edge opposite() {
        TreeMap<Long,Bar> a = new TreeMap<>(), b = new TreeMap<>();
        for (int i = 1; i <= 121; i++) {
            double x = 100 + (i % 7), y = 10000 / x;
            long t = T - i*MIN;
            a.put(t,new Bar(t,x,x,x,x,1));
            b.put(t,new Bar(t,y,y,y,y,1));
        }
        return CrossMarket.edge(a,b,T-MIN);
    }

    @Test public void peerCategorySignAndAgeAreIndependentOfThreeMinuteMove() throws Exception {
        Map<String, LiveCrossContext.Input> input = new HashMap<>();
        Market own = add(input, "BTC", "spot", bps(110, 100));
        add(input, "BTC", "linear", bps(90, 100));
        Market peer = add(input, "ETH", "spot", bps(105, 100));
        add(input, "ETH", "linear", bps(94, 100));
        LiveCrossContext.Snapshot x = LiveCrossContext.capture(own, input, T, E);
        Map<String,CrossMarket.Edge> edges = Collections.singletonMap(peer.id, opposite());
        Reading r = QuickReadings.links(own, x, edges, T, T);
        assertTrue(r.summary.contains("↑ 10,00%"));
        assertTrue(r.summary.contains("↓ 10,00%"));
        assertTrue(r.summary.contains("Разные направления"));
        assertEquals(5, r.rows.size());
        assertEquals("ETH   ↑ 5,00%", r.rows.get(0).label);
        assertEquals(-1, r.rows.get(0).fraction, 1e-9);
        assertEquals("−1,00",r.rows.get(0).value);
        assertTrue(r.description("Связи").contains("корреляция недоступна"));
        for (long stale : new long[]{0, T+1, T-2*MIN-1}) {
            Reading stillObserved = QuickReadings.links(own, x, edges, stale, T);
            assertEquals(r.rows.get(0).label, stillObserved.rows.get(0).label);
            assertTrue(Double.isNaN(stillObserved.rows.get(0).fraction));
            assertEquals("—",stillObserved.rows.get(0).value);
        }
        assertTrue(QuickReadings.links(own, x, edges, T, T+MIN).rows.isEmpty());
        assertTrue(QuickReadings.links(peer, x, edges, T, T).rows.isEmpty());
        input.remove(own.id);
        Reading missing = QuickReadings.links(own, LiveCrossContext.capture(own,input,T,E), edges, T, T);
        assertTrue(Double.isNaN(missing.rows.get(0).fraction));
        assertTrue(missing.summary.contains("спот —"));
        assertFalse(missing.summary.contains("Разные направления"));
    }

    @Test public void calibrationPrecedesRealMatchedErrorsAndDisappearsOnReplayOrExpiry() {
        AutoScalp model = new AutoScalp();
        AutoScalp.Frame frame = null;
        AutoScalp.Sample sample = null;
        for (int i = 0; i <= 600; i++) {
            long at = T + i * 5000L;
            sample = new AutoScalp.Sample(at, 99.99, 100.01, .8, .8, LiveMarketState.Direction.UP);
            frame = QuoteFixtures.tick(model, at, sample, false);
            if (i == 0 || i == 12) {
                Reading first = QuickReadings.scalp(AutoScalpDisplay.select(frame, sample, at, ""), frame, at);
                int completed = i / 12;
                assertTrue(first.summary.contains(completed + "/" + AutoScalp.MIN_CAL));
                assertEquals(completed + " / " + AutoScalp.MIN_CAL, first.rows.get(0).value);
                assertEquals(completed + " / " + AutoScalp.MIN_CATEGORY, first.rows.get(1).value);
                assertFalse(first.note.contains("ошибка"));
            }
        }
        long now = frame.at;
        Reading ready = QuickReadings.scalp(AutoScalpDisplay.select(frame,sample,now,""), frame, now);
        assertEquals("Модель", ready.rows.get(0).label);
        assertEquals("Без сдвига", ready.rows.get(1).label);
        assertTrue(ready.summary.contains("осталось"));
        assertTrue(ready.note.contains("мало данных"));
        long later = now + AutoScalp.MAX_GAP + 1;
        assertTrue(QuickReadings.scalp(AutoScalpDisplay.select(frame,sample,later,""),frame,later).rows.isEmpty());
        AutoScalp.Frame replay = new AutoScalp().step(now,sample,true);
        assertTrue(QuickReadings.scalp(AutoScalpDisplay.select(replay,sample,now,""),replay,now).rows.isEmpty());
    }

    @Test public void candleRangeIsSeparateFromLiveScoresAndPreservesVetoes() {
        Bar[] bars = new Bar[MinuteLab.MIN_BARS];
        for(int i=0;i<bars.length;i++){
            double close = 100 + Math.sin(i*.32)*.3;
            bars[i] = new Bar(T-(bars.length-i)*MIN,close,close,close,close,1);
        }
        MinuteLab.Result ref = MinuteLab.train(bars, Collections.emptySet(), T+100);
        assertNotNull(ref);
        Reading history = QuickReadings.candles(ref, Math.nextUp(ref.high()));
        assertTrue(history.summary.contains("вне диапазона"));
        assertTrue(history.note.contains("Калибровка по свечам"));
        assertEquals(QuickReadings.cost(ref.testMae), history.rows.get(0).value);
        assertEquals(QuickReadings.cost(ref.flatMae), history.rows.get(1).value);
        assertFalse(QuickReadings.historyStatus(false,true,true,true).contains("пройдена"));
        assertFalse(QuickReadings.historyStatus(false,false,true,true).contains("пройдена"));
        assertTrue(QuickReadings.candles(null,Double.NaN).rows.isEmpty());
    }
}
