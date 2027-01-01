package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.AutoScalp;
import com.enaclee.enaverse.core.CrossMarket;
import com.enaclee.enaverse.core.DepthImpact;
import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.core.LiveCrossContext;
import com.enaclee.enaverse.core.LiveMarketState;
import com.enaclee.enaverse.core.LivePressure;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.MarketContext;
import com.enaclee.enaverse.core.MinuteLab;
import com.enaclee.enaverse.core.MinuteRidge;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** UI projection. Never infers a missing side, substitutes candles for trades or issues a forecast. */
final class QuickReadings {
    private QuickReadings() {}
    static final long FLOW_MAX_AGE = 2_000;
    private static final List<Market> PAIRS = Market.activeDefaults();
    enum Scale { SHARE, CORRELATION, BUY, SELL, MODEL, BASE }
    static final class Row {
        final String label, value, buyShare;
        final double fraction;
        final Scale scale;
        Row(String label, double fraction, String value, Scale scale) {
            this(label, fraction, value, scale, "");
        }
        Row(String label, double fraction, String value, Scale scale, String buyShare) {
            this.label = label;
            this.fraction = fraction;
            this.value = value;
            this.scale = scale;
            this.buyShare = buyShare;
        }
        String left() { return scale == Scale.SHARE ? label + "   " + buyShare : label; }
        String spoken() {
            if (scale == Scale.SHARE)
                return label + ", покупки " + buyShare + ", продажи " + value;
            if (scale == Scale.CORRELATION)
                return label + ", корреляция " + ("—".equals(value) ? "недоступна" : value);
            return label + " " + value;
        }
    }

    static final class Reading {
        final String summary;
        String note = "";
        String learning = "";
        double comparisonProgress = Double.NaN;
        final List<Row> rows = new ArrayList<>();
        Reading(String summary) { this.summary = summary; }
        Reading caption(String note) { this.note = note; return this; }
        void share(String label, double delta) {
            double ratio = shareOfBuyers(delta);
            if (!Double.isFinite(ratio)) return;
            int buys = (int) Math.round(100 * ratio);
            boolean both = ratio > 0 && ratio < 1;
            rows.add(new Row(label, ratio, shareLabel(100 - buys, both), Scale.SHARE, shareLabel(buys, both)));
        }
        void errors(double model, double baseline) {
            if (!(model >= 0 && baseline >= 0 && Double.isFinite(model) && Double.isFinite(baseline))) return;
            double max = Math.max(model, baseline);
            rows.add(new Row("Модель", normalized(model, max), cost(model), Scale.MODEL));
            rows.add(new Row("Без сдвига", normalized(baseline, max), cost(baseline), Scale.BASE));
        }
        void progress(String title, int n, int target) {
            if (n < 0 || target <= 0) return;
            rows.add(new Row(title, Math.min(1, n / (double) target),
                    n >= target ? n + " ✓" : n + " / " + target, Scale.MODEL));
        }
        String description(String title) {
            StringBuilder out = new StringBuilder(title).append(". ").append(summary);
            if (!note.isEmpty()) out.append(". ").append(note);
            for (Row row : rows) out.append(". ").append(row.spoken());
            if (!learning.isEmpty()) out.append(". ").append(learning.replace("\n", ". "));
            return out.append(". Подробности").toString().replace("↑ ", "рост на ").replace("↓ ", "снижение на ")
                    .replace("—", "нет данных").replace("✓", "достаточно").replace("≈", "около ")
                    .replace("<", "меньше ").replace(">", "больше ").replace("б.п.", "базисных пунктов");
        }
    }

    private static String shareLabel(int rounded, boolean both) {
        return both && rounded == 0 ? "<1%" : both && rounded == 100 ? ">99%" : rounded + "%";
    }

    /** Delta = (buys - sells) / total. A zero delta really means 50/50. */
    static double shareOfBuyers(double delta) {
        return delta >= -1 && delta <= 1 ? (delta + 1) / 2 : Double.NaN;
    }
    static double normalized(double amount, double max) {
        if (!(amount >= 0 && amount <= max && Double.isFinite(max))) return Double.NaN;
        return max == 0 ? 0 : amount / max;
    }
    static boolean current(long at, long now, long limit) {
        return at > 0 && now >= at && now - at <= limit;
    }
    static boolean validPressure(LivePressure.Result p, long now) {
        return p != null && p.state != LivePressure.State.NO_DATA && current(p.at, now, FLOW_MAX_AGE)
                && p.quoteAgeMs >= 0 && p.quoteAgeMs <= FLOW_MAX_AGE - (now - p.at);
    }
    static boolean freshQuote(Market.Quote q, long now, long elapsed) {
        return q != null && q.publishedAt <= now && q.age(now, elapsed) <= FLOW_MAX_AGE;
    }
    static boolean freshLevel(LivePressure.Result p, long now) {
        return validPressure(p, now) && p.l1AgeMs >= 0 && p.l1AgeMs <= FLOW_MAX_AGE - (now - p.at)
                && Math.abs(p.queue) <= 1;
    }

    static Reading flow(Engine.View view, long now, long elapsed) {
        if (!view.analysisPause.isEmpty()) return new Reading(view.analysisPause);
        Reading r = flow(view.livePressure, view.observed, view.quote, now, elapsed);
        String closed = closedMoves(view.closedFrames, view.disputedBars, now);
        return r.caption(r.note.isEmpty() ? closed : r.note + "\n" + closed);
    }

    static boolean usableFrame(MarketContext.ClosedFrame f, Set<Long> disputed, long now) {
        if (f.direction == MarketContext.Direction.UNAVAILABLE || now < f.end
                || now - f.end >= f.minutes * Market.MIN) return false;
        if (!disputed.isEmpty())
            for (long t = f.start; t < f.end; t += Market.MIN) if (disputed.contains(t)) return false;
        return true;
    }
    static String closedMoves(List<MarketContext.ClosedFrame> frames, Set<Long> disputed, long now) {
        StringBuilder text = new StringBuilder("Закрытые свечи");
        for (MarketContext.ClosedFrame f : frames) {
            text.append(" · ").append(f.minutes == 60 ? "H1" : "M" + f.minutes).append(" ")
                    .append(usableFrame(f, disputed, now) ? movement(f.changeBps) : "—");
        }
        return text.toString();
    }

    static Reading flow(LivePressure.Result p, LiveMarketState.Snapshot observed, Market.Quote quote,
                        long now, long elapsed) {
        if (!validPressure(p, now) || !freshQuote(quote, now, elapsed) || observed == null || observed.at != p.at)
            return new Reading("Нет свежего снимка потока");
        boolean l1 = freshLevel(p, now);
        String state;
        if (!l1) state = "Нет свежего первого уровня стакана";
        else switch (p.state) {
            case BUY_PRESSURE: state = "Преобладают покупки, цена растёт"; break;
            case SELL_PRESSURE: state = "Преобладают продажи, цена падает"; break;
            case BUY_BUILDING: state = "Больше покупок, цена в спреде"; break;
            case SELL_BUILDING: state = "Больше продаж, цена в спреде"; break;
            case DIVERGENCE:
                state = p.delta5 * p.queue < 0 ? "Сделки и стакан расходятся" : "Цена идёт против потока";
                break;
            case MIXED: state = "Нет общего направления"; break;
            default: state = "Собираем сделки и изменения цены";
        }
        Reading r = new Reading(state);
        r.share("5 с", p.delta5);
        r.share("15 с", p.delta15);
        r.share("30 с", p.delta30);
        if (l1) r.share("Стакан", p.queue);
        LiveMarketState.Window move = observed.window(5);
        String price = move.direction == LiveMarketState.Direction.UNAVAILABLE
                ? "мало котировок для сравнения" : move.direction == LiveMarketState.Direction.WITHIN_SPREAD
                ? "цена в спреде" : "цена " + movement(move.changeBps);
        String trades = move.tradeObserved ? "Сделок за 5 с · " + p.trades5 : "Нет наблюдений сделок за 5 с";
        return r.caption(trades + " · " + price);
    }

    /** First invalid millisecond under both clocks. The L50 matching time and
     * the two receipt times belong to DepthImpact and are not exposed to the UI. */
    static long depthExpiry(DepthImpact.Result impact, long now, long elapsed) {
        if (impact == null || !impact.current(now, elapsed)) return Long.MAX_VALUE;
        long lo = 1, hi = DepthImpact.MAX_AGE_MS + 1;
        while (lo < hi) {
            long mid = (lo + hi) / 2;
            if (impact.current(now + mid, elapsed + mid)) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    static Reading depth(DepthImpact.Result impact, long now, long elapsed) {
        if (impact == null || !impact.current(now, elapsed))
            return new Reading(impact == null ? "Нет свежего стакана" : MarketPresentation.impactStatus(impact));
        DepthImpact.Side a = impact.buy, b = impact.sell;
        boolean complete = a.complete && b.complete;
        if (!complete) {
            Reading r = new Reading("Видимый объём из 10 000 USDT");
            r.rows.add(new Row("Покупка", normalized(a.covered, impact.notional), volume(a), Scale.BUY));
            r.rows.add(new Row("Продажа", normalized(b.covered, impact.notional), volume(b), Scale.SELL));
            return r.caption(a.complete ? "Покупка · " + cost(a.bps) + ". Для продажи мало заявок."
                    : b.complete ? "Продажа · " + cost(b.bps) + ". Для покупки мало заявок."
                    : "С обеих сторон мало заявок для расчёта проскальзывания.");
        }
        Reading r = new Reading("От лучшей цены до средней · 10 000 USDT");
        double max = Math.max(a.bps, b.bps);
        r.rows.add(new Row("Покупка", normalized(a.bps, max), cost(a.bps), Scale.BUY));
        r.rows.add(new Row("Продажа", normalized(b.bps, max), cost(b.bps), Scale.SELL));
        return r.caption("Меньше значит ближе к лучшей цене. Без комиссий и задержки.");
    }
    private static String volume(DepthImpact.Side side) {
        if (side.complete) return "10 000 USDT";
        return side.covered < 1 ? "<1 USDT" : (long) Math.floor(side.covered) + " USDT";
    }

    static Reading scalp(Engine.View view, long now, long elapsed) {
        return scalp(AutoScalpDisplay.from(view, now, elapsed), view.autoScalp, now);
    }
    static Reading scalp(AutoScalpDisplay display, AutoScalp.Frame frame, long now) {
        String summary = display.detail;
        AutoScalp.Forecast f = display.forecast;
        if (f != null) summary += " · " + MarketPresentation.forecastNote(f)
                + "\n" + MarketPresentation.price(f.low()) + " – " + MarketPresentation.price(f.high())
                + " · осталось " + Math.max(1, (f.target - now + 999) / 1000) + " с";
        Reading r = new Reading(summary);
        MinuteRidge.Adaptation a = display.liveLearning(frame, now);
        r.learning = display.learningSummary(a);
        if (a != null && a.updates > 0 && a.checked < a.required)
            r.comparisonProgress = normalized(a.checked, a.required);
        if (frame == null || frame.replay || !current(frame.at, now, AutoScalp.MAX_GAP) || frame.scores.isEmpty())
            return r;
        AutoScalp.Score score = frame.scores.get(frame.scores.size() - 1);
        if (score.rangeN == 0) {
            // These are the same counters as the chart's current rolling estimate.
            // The separate Ridge learner may still have zero residuals at this point.
            if ("CALIBRATING".equals(display.state)) {
                for (AutoScalp.Forecast candidate : frame.active) {
                    if (!candidate.rolling || candidate.horizon != AutoScalp.PRIMARY) continue;
                    r.progress("Калибровка", candidate.calibrationN, AutoScalp.MIN_CAL);
                    if (!MinuteRidge.VERSION.equals(candidate.model))
                        r.progress("Этот режим", candidate.categoryN, AutoScalp.MIN_CATEGORY);
                    break;
                }
            }
            return r.caption("Стакан и сделки · проверено за сеанс " + score.n + ", пропущено " + score.missing
                    + ". Готовые оценки пока не проверены.");
        }
        r.errors(score.eligibleMae, score.eligibleFlatMae);
        return r.caption("Средняя ошибка за сеанс · готовых оценок " + score.rangeN
                + (score.rangeN < 30 ? " · мало данных" : "") + " · пропусков " + score.missing);
    }

    static String historyStatus(boolean outside, boolean degraded, boolean disagreement, boolean supported) {
        String guard = degraded ? "Ошибка или покрытие вне допуска" : disagreement ? "Модели расходятся"
                : supported ? "Историческая проверка пройдена" : "Преимущество не подтверждено";
        if (degraded && disagreement) guard += " · модели расходятся";
        return outside ? "Цена уже вне диапазона · " + guard : guard;
    }
    static Reading candles(MinuteLab.Result ref, double mid) {
        if (ref == null) return new Reading("Нет актуального расчёта по закрытым свечам");
        Reading r = new Reading(historyStatus(ref.outside(mid), ref.degraded, ref.disagreement, ref.supported)
                + "\nРазброс к закрытию · " + MarketPresentation.price(ref.low()) + " – " + MarketPresentation.price(ref.high()));
        r.errors(ref.testMae, ref.flatMae);
        return r.caption("Средняя ошибка за " + MinuteLab.TEST + " мин · в диапазоне " + ref.hits + " из " + MinuteLab.TEST
                + "\nКалибровка по свечам · наблюдений " + ref.calibrationN);
    }

    static Reading links(Engine.View view, long now) {
        return links(view.market, view.crossObserved, view.cross, view.crossCalculatedAt, now);
    }
    static Reading links(Market selected, LiveCrossContext.Snapshot x, Map<String, CrossMarket.Edge> edges,
                         long calculatedAt, long now) {
        if (x == null || !x.currentClose(now)
                || !(selected.id.equals(x.pair.spot) || selected.id.equals(x.pair.perpetual)))
            return new Reading("Ждём синхронные закрытия минут");
        LiveCrossContext.Pair pair = x.pair;
        boolean different = Double.isFinite(pair.spotReturn3) && Double.isFinite(pair.perpetualReturn3)
                && pair.spotReturn3 * pair.perpetualReturn3 < 0;
        String kind = selected.category.equals("spot") ? "спот" : "фьючерсы";
        Reading r = new Reading(selected.asset + " за 3 мин · спот " + movement(pair.spotReturn3)
                + "   фьючерс " + movement(pair.perpetualReturn3) + (different ? "\nРазные направления" : ""));
        boolean recent = current(calculatedAt, now, 2 * Market.MIN);
        double own = x.returns3ByMarket.getOrDefault(selected.id, Double.NaN);
        int matched = 0, observed = 0;
        for (Market peer : PAIRS) {
            if (!peer.category.equals(selected.category) || peer.id.equals(selected.id)) continue;
            double move = x.returns3ByMarket.getOrDefault(peer.id, Double.NaN);
            if (Double.isFinite(move)) observed++;
            CrossMarket.Edge edge = edges.get(peer.id);
            double correlation = recent && Double.isFinite(own) && Double.isFinite(move) && edge != null
                    && Math.abs(edge.zero) <= 1 ? edge.zero : Double.NaN;
            if (Double.isFinite(correlation)) matched++;
            r.rows.add(new Row(peer.asset + "   " + movement(move), correlation, coefficient(correlation), Scale.CORRELATION));
        }
        if (observed == 0) {
            r.rows.clear();
            return r.caption("Ждём закрытия минут по другим активам");
        }
        return r.caption(kind + " · изменение за 3 мин и корреляция с " + selected.asset
                + (matched == 0 ? (!Double.isFinite(own) ? "\nНет трёхминутного изменения " + selected.asset
                        : recent ? "\nНет сопоставимых данных для корреляции" : "\nНет свежего расчёта корреляции")
                : "\n−1 противоположно   ·   0   ·   +1 вместе"));
    }

    static String movement(double bps) {
        if (!Double.isFinite(bps)) return "—";
        if (bps == 0) return "0%";
        // Market.bps stores log returns. The card reports ordinary relative price change.
        double pct = 100 * Math.expm1(bps / 10_000);
        return Double.isFinite(pct) ? (bps > 0 ? "↑ " : "↓ ") + magnitude(Math.abs(pct)) + "%" : "—";
    }
    static String coefficient(double r) {
        if (!Double.isFinite(r) || Math.abs(r) > 1) return "—";
        if (r != 0 && Math.abs(r) < .01) return "≈0";
        return (r > 0 ? "+" : r < 0 ? "−" : "") + magnitude(Math.abs(r));
    }
    static String cost(double bps) {
        return bps >= 0 && Double.isFinite(bps) ? magnitude(bps) + " б.п." : "—";
    }
    private static String magnitude(double value) {
        if (value > 0 && value < .01) return "<0,01";
        return String.format(Locale.US, "%.2f", value).replace('.', ',');
    }
}
