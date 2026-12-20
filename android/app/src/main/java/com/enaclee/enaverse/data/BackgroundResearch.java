package com.enaclee.enaverse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.ActualCohortPlan;
import com.enaclee.enaverse.core.DeviceBudget;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.ProspectiveEvaluation;
import java.io.File;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opt-in scheduler on Engine's single research lane. No alarm, service start, or model selection.
 * Registrations, seals and L06 requests are authoritative in their own stores. After a crash we
 * reread them by immutable identity before advancing. A review receipt is written only once all
 * horizon requests have been checked, so a partial review can safely be replayed.
 */
public final class BackgroundResearch extends SQLiteOpenHelper {
    public static final String NAME = "background-research.db";
    public static final String OFF = "Фоновые исследования выключены";
    // A settings change from another helper in this process immediately revokes the old grant.
    // The durable grant itself is always read from SQLite on a worker.
    private static final Map<String,Object> generations = new ConcurrentHashMap<>();
    private final String location;
    private volatile Object grant;
    private volatile String status = "Ожидаем запуска исследований";
    private final File datasets;
    private String previous;
    private boolean recovered;

    public BackgroundResearch(Context context) {
        this(context, NAME, new File(context.getFilesDir(), "research-datasets"));
    }
    BackgroundResearch(Context context, String name, File datasets) {
        super(context.getApplicationContext(), name, null, 1);
        location = context.getDatabasePath(name).getAbsolutePath();
        generations.putIfAbsent(location, new Object());
        this.datasets = datasets;
        setWriteAheadLoggingEnabled(true);
    }
    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE settings(id INTEGER PRIMARY KEY CHECK(id=1),enabled INTEGER NOT NULL CHECK(enabled IN (0,1)),changed INTEGER NOT NULL)");
        d.execSQL("INSERT INTO settings VALUES(1,0,0)");
        d.execSQL("CREATE TABLE progress(market TEXT PRIMARY KEY,plan_id INTEGER NOT NULL,phase TEXT NOT NULL,observed INTEGER NOT NULL,scheduled INTEGER NOT NULL,detail TEXT NOT NULL,updated INTEGER NOT NULL)");
        d.execSQL("CREATE TABLE reviews(plan_id INTEGER PRIMARY KEY,market TEXT NOT NULL,registered INTEGER NOT NULL,source_sha TEXT NOT NULL,scored INTEGER NOT NULL,contradictions INTEGER NOT NULL,requests INTEGER NOT NULL,reviewed INTEGER NOT NULL)");
    }
    @Override public void onUpgrade(SQLiteDatabase d, int old, int next) {
        throw new IllegalStateException("Unsupported background research migration");
    }
    public boolean readEnabled() {
        Object token = generations.get(location);
        try (Cursor c = getReadableDatabase().rawQuery("SELECT enabled FROM settings WHERE id=1", null)) {
            if (!c.moveToFirst()) throw new IllegalStateException("Missing research consent");
            grant = c.getInt(0) == 1 ? token : null;
            return enabled();
        } catch (RuntimeException error) {
            grant = null;
            throw error;
        }
    }
    public void setEnabled(boolean allow) {
        ContentValues update = new ContentValues();
        update.put("enabled", allow ? 1 : 0);
        update.put("changed", System.currentTimeMillis());
        if (getWritableDatabase().update("settings", update, "id=1", null) != 1)
            throw new IllegalStateException("Missing research consent");
        Object token = new Object();
        generations.put(location, token);
        grant = allow ? token : null;
    }
    public boolean enabled() { return grant == generations.get(location); }
    public boolean allows(ActualCohortPlan p) { return p != null && (!p.automatic || enabled()); }
    public String status() { return status; }
    public String lastProgress() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT market,plan_id,observed,scheduled,updated FROM progress ORDER BY updated DESC LIMIT 1", null)) {
            if (!c.moveToFirst()) return "";
            return "На " + time(c.getLong(4)) + " · " + c.getString(0) + " №" + c.getLong(1)
                    + " · окон с наблюдениями " + c.getInt(2) + "/" + c.getInt(3);
        }
    }

    private void checkGrant() {
        if (!enabled() || Thread.currentThread().isInterrupted()) throw new CancellationException();
    }
    private static String time(long millis) {
        return DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault())
                .format(Instant.ofEpochMilli(millis));
    }
    private boolean reviewed(ActualCohortPlan plan) {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT market,registered FROM reviews WHERE plan_id=?",
                new String[]{Long.toString(plan.id)})) {
            if (!c.moveToFirst()) return false;
            if (!plan.market.equals(c.getString(0)) || plan.registered != c.getLong(1))
                throw new IllegalStateException("Cohort identity mismatch");
            return true;
        }
    }
    private String review(ActualModelCohort cohorts, ModelLifecycle life, ActualCohortPlan p) throws Exception {
        ContradictionMemory.Index x = cohorts.contradictionMemory(p.id, p.market, System.currentTimeMillis());
        if (!x.available || !p.market.equals(x.market) || x.registeredAt != p.registered ||
                x.windowStart != p.start || x.windowEnd != p.end || !p.build.equals(x.build) ||
                !p.protocol.equals(x.protocol)) throw new IllegalStateException("Unavailable or changed seal");
        int count = 0;
        for (int h = 1; h <= 5; h++) {
            checkGrant();
            if (life.queueAutomaticStudy(x, p.id, h) != null) count++;
        }
        getWritableDatabase().execSQL("INSERT INTO reviews VALUES(?,?,?,?,?,?,?,?)", new Object[]{
                p.id, p.market, p.registered, x.sourceSha, x.scored, x.episodes.size(), count, System.currentTimeMillis()});
        if (x.scored == 0) return "нет проверенных исходов, обучение пропущено";
        return count == 0 ? "нет подтверждённых противоречий" : "новых исследований L06 по горизонтам — " + count;
    }
    private void progress(ActualCohortPlan p, String phase, int observed, String detail) {
        SQLiteDatabase d = getWritableDatabase();
        // Keep polling read-only between transitions. Authoritative evidence is never replaced.
        try (Cursor c = d.rawQuery("SELECT plan_id,phase,observed,detail FROM progress WHERE market=?", new String[]{p.market})) {
            if (c.moveToFirst() && p.id == c.getLong(0) && phase.equals(c.getString(1))
                    && observed == c.getInt(2) && detail.equals(c.getString(3))) return;
        }
        d.execSQL("INSERT OR REPLACE INTO progress VALUES(?,?,?,?,?,?,?)", new Object[]{
                p.market, p.id, phase, observed, p.slots, detail, System.currentTimeMillis()});
    }
    private static boolean publishing(ModelLifecycle life, Map<String,ActualCohortPlan> active, long now) {
        ModelLifecycle.Plan shadow = life.plan();
        if (shadow != null && ResearchSchedule.publicationWindow(shadow.start, shadow.end, ModelLifecycle.STEP, now)) return true;
        for (ActualCohortPlan plan : active.values())
            if (ResearchSchedule.publicationWindow(plan.start, plan.end, plan.step, now)) return true;
        return false;
    }

    /** At most one heavy action per tick, rotating through all eligible markets. */
    public synchronized Map<String,ActualCohortPlan> tick(Store store, ActualModelCohort cohorts,
            ModelLifecycle life, List<Market> markets, int resourceMode) {
        Map<String,ActualCohortPlan> active = new LinkedHashMap<>();
        String market = null;
        try {
            if (!readEnabled()) { status = OFF; return cohorts.manualPlans(); }
            checkGrant();
            long now = System.currentTimeMillis();
            List<String> targets = ResearchSchedule.targets(markets, now);
            if (targets.isEmpty()) { status = "Ожидаем рынки с фоновым прогнозом"; return cohorts.manualPlans(); }
            if (!BuildConfig.SOURCE_SHA.matches("[0-9a-f]{40}")) {
                status = "Пауза · неизвестна версия сборки";
                return Collections.emptyMap();
            }
            active.putAll(cohorts.activePlans());
            active.entrySet().removeIf(e -> e.getValue().automatic && !targets.contains(e.getKey()));
            if (resourceMode != 0 || !DeviceBudget.hasSpace(datasets.getParentFile(), DeviceBudget.ARCHIVE_MIN, 0)) {
                status = resourceMode == 0 ? "Пауза · нужно 256 МиБ свободного места" :
                        resourceMode == 1 ? "Пауза · режим экономии ресурсов" : "Пауза · устройство перегружено";
                return cohorts.manualPlans();
            }
            if (publishing(life, active, now)) {
                status = "Идёт запись прогнозов. Исследования продолжатся после окна публикации.";
                return Collections.unmodifiableMap(active);
            }
            if (!recovered) {
                life.recoverInterrupted();
                recovered = true;
            }
            market = ResearchSchedule.next(targets, previous);
            previous = market;
            ActualCohortPlan p = cohorts.plan(market);
            boolean sealed = p != null && cohorts.isSealed(p.id);
            ResearchSchedule.Step step = ResearchSchedule.step(p, sealed, sealed && reviewed(p), BuildConfig.SOURCE_SHA, now);
            checkGrant();
            String detail;
            switch (step) {
                case REGISTER:
                    p = cohorts.registerAutomatic(market);
                    active.put(market, p);
                    detail = "старт " + time(p.start);
                    break;
                case SEAL:
                    status = market + " · проверяем исходы серии №" + p.id;
                    cohorts.seal(store, p.id);
                    active.remove(market);
                    detail = "итог сохранён, далее проверка противоречий";
                    break;
                case REVIEW:
                    detail = review(cohorts, life, p);
                    break;
                case BUILD_CHANGED:
                    detail = "смена сборки, запись остановлена до закрытия " + time(p.end + ProspectiveEvaluation.GRACE);
                    break;
                case WAIT_OUTCOMES:
                    detail = "ждём исходы до " + time(p.end + ProspectiveEvaluation.GRACE);
                    break;
                case WAIT_START:
                    detail = "старт " + time(p.start);
                    break;
                case OBSERVE:
                    detail = "сбор до " + time(p.end);
                    break;
                default: throw new IllegalStateException("Unknown research phase");
            }
            String phase = step.name();
            if (step != ResearchSchedule.Step.REVIEW && step != ResearchSchedule.Step.SEAL) {
                checkGrant();
                String followup = AutomaticQualification.advance(life, store, market, this::enabled);
                if (followup != null) {
                    detail += "\n" + followup;
                    phase = "QUALIFICATION";
                } else {
                    checkGrant();
                    ModelLifecycle.Retrain r = life.nextAutomaticStudy(market);
                    if (r != null) {
                        detail += "\nL06 +" + r.horizon + " мин · ";
                        if (r.ready(System.currentTimeMillis())) {
                            checkGrant();
                            status = market + " · L06, проверяем новые данные";
                            String result = life.executeAutomaticStudy(store, datasets, market, r.id);
                            phase = "L06_" + result;
                            detail += "COMPLETED".equals(result) ? "кандидат сохранён" :
                                    "WAITING_FOR_DATA".equals(result) ? "ждём новые данные" : "кандидат не создан · " + result;
                        } else detail += "новые данные до " + time(r.readyAt());
                    }
                }
            }
            int observed = cohorts.observedSlots(p.id);
            progress(p, phase, observed, detail);
            int open = 0;
            for (String id : targets) if (active.containsKey(id)) open++;
            status = "Открыто серий " + open + "/" + targets.size() + " · " + market + " №" + p.id
                    + "\nОкон с наблюдениями " + observed + "/" + p.slots + " · " + detail;
        } catch (CancellationException cancelled) {
            status = enabled() ? "Сеанс прерван" : OFF;
            return Collections.emptyMap();
        } catch (Exception failure) {
            String message = failure.getMessage();
            if (message == null || message.length() > 100) message = failure.getClass().getSimpleName();
            status = (market == null ? "" : market + " · ") + "Исследование отложено · " + message;
            if (market == null) return Collections.emptyMap();
        }
        return enabled() ? Collections.unmodifiableMap(active) : Collections.emptyMap();
    }
}
