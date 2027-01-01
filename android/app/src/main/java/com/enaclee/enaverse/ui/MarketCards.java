package com.enaclee.enaverse.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.enaclee.enaverse.core.AutoScalp;
import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.core.LivePressure;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.MinuteLab;
import com.enaclee.enaverse.ui.QuickReadings.Reading;
import com.enaclee.enaverse.ui.QuickReadings.Row;
import com.enaclee.enaverse.ui.QuickReadings.Scale;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Lightweight native market summaries. Text wraps independently of the decorative tracks. */
public final class MarketCards extends LinearLayout {
    public enum Section {
        FLOW("Поток и контекст"), LINKS("Связи рынков · Bybit"), DEPTH("Проскальзывание"),
        SCALP("Скальпинг · 1 минута"), CANDLES("Проверка по свечам · 1 мин");
        public final String title;
        Section(String title) { this.title = title; }
    }

    private final boolean dark, stacked;
    private final Consumer<Section> onDetail;
    private final Card flow, links, depth, scalp, candles;
    private String unavailable;
    private Engine.View shown;
    private final Runnable expire = () -> {
        if (shown != null) update(shown, System.currentTimeMillis(), SystemClock.elapsedRealtime());
    };

    public MarketCards(Context context, boolean dark, boolean linksOnly, Consumer<Section> onDetail) {
        super(context);
        this.dark = dark;
        this.onDetail = onDetail;
        this.stacked = getResources().getConfiguration().screenWidthDp < 340
                || getResources().getConfiguration().fontScale > 1.15f;
        setOrientation(VERTICAL);
        flow = linksOnly ? null : new Card(Section.FLOW);
        links = new Card(Section.LINKS);
        depth = linksOnly ? null : new Card(Section.DEPTH);
        scalp = linksOnly ? null : new Card(Section.SCALP);
        candles = linksOnly ? null : new Card(Section.CANDLES);
        clear("Ждём данные рынка");
    }

    public void showMinute(boolean show) {
        if (scalp == null) return;
        scalp.setVisibility(show ? VISIBLE : GONE);
        candles.setVisibility(show ? VISIBLE : GONE);
    }

    public void clear(String reason) {
        removeCallbacks(expire);
        shown = null;
        if (reason.equals(unavailable)) return;
        unavailable = reason;
        Reading empty = new Reading(reason);
        for (int i = 0; i < getChildCount(); i++) {
            Card card = (Card) getChildAt(i);
            if (card == scalp) {
                Reading paused = new Reading(reason);
                paused.learning = AutoScalpDisplay.LEARNING_PAUSED;
                card.bind(paused);
            } else card.bind(empty);
        }
    }

    public void update(Engine.View view, long now, long elapsed) {
        if (view == null) { clear("Нет активных данных"); return; }
        removeCallbacks(expire);
        unavailable = null;
        links.bind(QuickReadings.links(view, now));
        if (flow != null) updateReadings(view, now, elapsed);
        // A slow snapshot queue must not extend a quote, a book or a just-closed minute.
        // Re-evaluate the same immutable input only at a validity boundary.
        long delay = nextChange(view, now, elapsed);
        shown = delay == Long.MAX_VALUE ? null : view;
        if (shown != null && isAttachedToWindow()) postDelayed(expire, Math.max(1, delay));
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(expire);
        shown = null;
        super.onDetachedFromWindow();
    }

    private long nextChange(Engine.View view, long now, long elapsed) {
        long delay = view.crossObserved != null && view.crossObserved.currentClose(now)
                ? Market.MIN - now % Market.MIN : Long.MAX_VALUE;
        if (QuickReadings.current(view.crossCalculatedAt, now, 2 * Market.MIN))
            delay = Math.min(delay, 2 * Market.MIN - (now - view.crossCalculatedAt) + 1);
        if (flow == null) return delay;
        if (QuickReadings.freshQuote(view.quote, now, elapsed))
            delay = Math.min(delay, QuickReadings.FLOW_MAX_AGE - view.quote.age(now, elapsed) + 1);
        LivePressure.Result p = view.livePressure;
        if (QuickReadings.validPressure(p, now)) {
            long oldest = QuickReadings.freshLevel(p, now) ? Math.max(p.quoteAgeMs, p.l1AgeMs) : p.quoteAgeMs;
            delay = Math.min(delay, QuickReadings.FLOW_MAX_AGE - (now - p.at) - oldest + 1);
        }
        if (view.autoScalp != null && QuickReadings.current(view.autoScalp.at, now, AutoScalp.MAX_GAP))
            delay = Math.min(delay, AutoScalp.MAX_GAP - (now - view.autoScalp.at) + 1);
        return Math.min(delay, QuickReadings.depthExpiry(view.impact, now, elapsed));
    }

    private void updateReadings(Engine.View view, long now, long elapsed) {
        flow.bind(QuickReadings.flow(view, now, elapsed));
        depth.bind(QuickReadings.depth(view.impact, now, elapsed));
        if (scalp.getVisibility() == VISIBLE) {
            scalp.bind(QuickReadings.scalp(view, now, elapsed));
            MinuteLab.Result ref = AutoScalpDisplay.reference(view, now, elapsed);
            candles.bind(QuickReadings.candles(ref, ref == null ? Double.NaN : view.quote.mid()));
        }
    }

    private int dp(float n) { return DesignSystem.dp(getContext(), n); }

    private TextView label(int size, boolean medium, boolean muted) {
        TextView v = new TextView(getContext());
        DesignSystem.typography(v, size, muted, dark);
        v.setLineSpacing(dp(2), 1f);
        v.setIncludeFontPadding(false);
        v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (medium) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    private static void set(TextView v, String text) {
        if (!text.contentEquals(v.getText())) v.setText(text);
        v.setVisibility(text.isEmpty() ? GONE : VISIBLE);
    }

    private static LayoutParams weight(float w) { return new LayoutParams(0, WRAP_CONTENT, w); }

    private final class Card extends LinearLayout {
        final Section section;
        final TextView summary, note, learning;
        final Track comparisons;
        final LinearLayout rows, key;
        final List<MeterRow> pool = new ArrayList<>();

        Card(Section section) {
            super(MarketCards.this.getContext());
            this.section = section;
            setTag("market-card-" + section.name());
            setOrientation(VERTICAL);
            setMinimumHeight(dp(DesignSystem.TOUCH));
            setFocusable(true);
            setOnClickListener(v -> onDetail.accept(section));
            if (Build.VERSION.SDK_INT >= 28) setAccessibilityHeading(true);
            setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x28ffffff : 0x18000000),
                    DesignSystem.shape(getContext(), DesignSystem.surface(dark),
                            DesignSystem.border(dark), DesignSystem.CARD_RADIUS), null));
            setPadding(dp(13), dp(12), dp(13), dp(12));
            LayoutParams params = new LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.bottomMargin = dp(10);
            MarketCards.this.addView(this, params);
            LinearLayout top = new LinearLayout(getContext());
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = label(DesignSystem.TITLE, true, false);
            title.setText(section.title);
            top.addView(title, weight(1));
            TextView open = label(22, true, true);
            open.setPadding(dp(8), 0, 0, 0);
            open.setText("›");
            top.addView(open);
            addView(top, MATCH_PARENT, WRAP_CONTENT);
            summary = label(14, false, false);
            summary.setPadding(0, dp(4), 0, 0);
            addView(summary, MATCH_PARENT, WRAP_CONTENT);
            key = new LinearLayout(getContext());
            if (section == Section.FLOW) {
                TextView buy = label(12, true, false), sell = label(12, true, false);
                buy.setText("Покупки");
                buy.setTextColor(DesignSystem.buy(dark));
                sell.setGravity(Gravity.END);
                sell.setText("Продажи");
                sell.setTextColor(DesignSystem.sell(dark));
                key.setPadding(0, dp(8), 0, 0);
                key.addView(buy, weight(1));
                key.addView(sell, weight(1));
                addView(key, MATCH_PARENT, WRAP_CONTENT);
            }
            note = label(12, false, true);
            note.setPadding(0, dp(6), 0, 0);
            rows = new LinearLayout(getContext());
            rows.setOrientation(VERTICAL);
            rows.setPadding(0, dp(3), 0, 0);
            if (section == Section.LINKS) addView(note, MATCH_PARENT, WRAP_CONTENT);
            addView(rows, MATCH_PARENT, WRAP_CONTENT);
            if (section != Section.LINKS) addView(note, MATCH_PARENT, WRAP_CONTENT);
            if (section == Section.SCALP) {
                learning = label(DesignSystem.CONTROL, true, false);
                learning.setPadding(0, dp(8), 0, 0);
                addView(learning, MATCH_PARENT, WRAP_CONTENT);
                comparisons = new Track(true);
                LayoutParams progress = new LayoutParams(MATCH_PARENT, dp(5));
                progress.topMargin = dp(4);
                addView(comparisons, progress);
            } else {
                learning = null;
                comparisons = null;
            }
        }

        @Override public CharSequence getAccessibilityClassName() { return Button.class.getName(); }

        void bind(Reading data) {
            set(summary, data.summary);
            set(note, data.note);
            if (learning != null) {
                set(learning, data.learning);
                comparisons.bind(Scale.MODEL, data.comparisonProgress);
            }
            int size = data.rows.size();
            rows.setVisibility(size == 0 ? GONE : VISIBLE);
            key.setVisibility(size == 0 ? GONE : VISIBLE);
            for (int i = 0; i < size; i++) {
                Row row = data.rows.get(i);
                if (i == pool.size()) {
                    MeterRow meter = new MeterRow(section);
                    pool.add(meter);
                    rows.addView(meter, MATCH_PARENT, WRAP_CONTENT);
                }
                pool.get(i).bind(row);
            }
            for (int i = size; i < pool.size(); i++) pool.get(i).setVisibility(GONE);
            String description = data.description(section.title);
            if (!description.equals(getContentDescription())) setContentDescription(description);
        }
    }

    /** At larger text scales or on narrow phones a full-width track sits below both labels. */
    private final class MeterRow extends LinearLayout {
        final TextView left, right;
        final Track track;

        MeterRow(Section section) {
            super(MarketCards.this.getContext());
            setOrientation(VERTICAL);
            setPadding(0, dp(4), 0, dp(4));
            LinearLayout line = new LinearLayout(getContext());
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setBaselineAligned(false);
            left = label(13, false, false);
            right = label(13, true, false);
            if (stacked) right.setPaddingRelative(dp(8), 0, 0, 0);
            right.setGravity(Gravity.END);
            track = new Track(stacked);
            boolean correlation = section == Section.LINKS;
            boolean split = section == Section.FLOW;
            line.addView(left, weight(stacked ? 1.5f : correlation ? 43 : 34));
            if (!stacked) {
                LayoutParams params = new LayoutParams(0, dp(10), correlation ? 35 : split ? 48 : 36);
                params.setMargins(dp(4), 0, dp(4), 0);
                line.addView(track, params);
            }
            line.addView(right, weight(stacked ? 1f : correlation ? 22 : split ? 18 : 30));
            addView(line, MATCH_PARENT, WRAP_CONTENT);
            if (stacked) {
                LayoutParams params = new LayoutParams(MATCH_PARENT, dp(8));
                params.topMargin = dp(4);
                addView(track, params);
            }
        }

        void bind(Row row) {
            setVisibility(VISIBLE);
            set(left, row.left());
            set(right, row.value);
            left.setTextColor(row.scale == Scale.BUY ? DesignSystem.buy(dark)
                    : row.scale == Scale.SELL ? DesignSystem.sell(dark) : DesignSystem.ink(dark));
            track.bind(row.scale, row.fraction);
        }
    }

    /** All information is also in the adjacent native text, including sign and missing values. */
    private final class Track extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean fullWidth;
        private Scale scale;
        private double fraction = Double.NaN;

        Track(boolean fullWidth) {
            super(MarketCards.this.getContext());
            this.fullWidth = fullWidth;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        void bind(Scale scale, double fraction) {
            if (this.scale == scale && Double.compare(fraction, this.fraction) == 0) return;
            this.scale = scale;
            this.fraction = fraction;
            setVisibility(Double.isFinite(fraction) ? VISIBLE : fullWidth ? GONE : INVISIBLE);
            invalidate();
        }
        private void fill(Canvas c, float from, float to, int color) {
            if (to <= from) return;
            brush.setColor(color);
            float radius = Math.min((to - from) / 2, getHeight() * .28f);
            c.drawRoundRect(from, 0, to, getHeight(), radius, radius, brush);
        }
        @Override protected void onDraw(Canvas canvas) {
            if (!Double.isFinite(fraction)) return;
            float w = getWidth(), x = (float) fraction * w;
            if (scale == Scale.SHARE) {
                fill(canvas, 0, x, DesignSystem.buy(dark));
                fill(canvas, x, w, DesignSystem.sell(dark));
                // Mark the boundary without obscuring a very small observed share.
                float half = Math.min(dp(1), Math.min(x, w - x) / 3);
                if (half > 0) {
                    brush.setColor(DesignSystem.surface(dark));
                    canvas.drawRect(x - half, 0, x + half, getHeight(), brush);
                }
                return;
            }
            fill(canvas, 0, w, DesignSystem.grid(dark));
            if (scale == Scale.CORRELATION) {
                float middle = w / 2, end = middle + x / 2;
                fill(canvas, Math.min(middle, end), Math.max(middle, end), DesignSystem.ink(dark));
                brush.setColor(DesignSystem.muted(dark));
                canvas.drawRect(middle - dp(.5f), 0, middle + dp(.5f), getHeight(), brush);
            } else {
                int ink = scale == Scale.BUY ? DesignSystem.buy(dark) : scale == Scale.SELL ? DesignSystem.sell(dark)
                        : scale == Scale.BASE ? DesignSystem.muted(dark) : DesignSystem.ink(dark);
                fill(canvas, 0, x, ink);
            }
        }
    }
}
