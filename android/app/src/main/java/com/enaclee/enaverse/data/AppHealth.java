package com.enaclee.enaverse.data;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;
import androidx.annotation.RequiresApi;
import org.json.JSONException;
import org.json.JSONObject;

/** Lightweight in-process display counters. No storage, identifiers, stack traces or network. */
public final class AppHealth {
    private static final Counters FRAMES = new Counters();
    private HandlerThread lane;
    private Window.OnFrameMetricsAvailableListener listener;

    public void start(Window window) {
        if (lane != null || !window.getDecorView().isHardwareAccelerated()) return;
        HandlerThread thread = new HandlerThread("ENAVERSE-frames", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        try {
            Window.OnFrameMetricsAvailableListener sink = (w, m, missed) ->
                FRAMES.add(m.getMetric(FrameMetrics.TOTAL_DURATION), missed);
            window.addOnFrameMetricsAvailableListener(sink, new Handler(thread.getLooper()));
            lane = thread;
            listener = sink;
        } catch (RuntimeException unavailable) {
            thread.quitSafely();
        }
    }

    public void stop(Window window) {
        if (lane == null) return;
        try { window.removeOnFrameMetricsAvailableListener(listener); }
        catch (IllegalArgumentException alreadyRemoved) { /* detached by the system */ }
        finally { lane.quitSafely(); lane = null; listener = null; }
    }

    static final class Counters {
        private long n, slow, frozen, skipped, maxNs;
        synchronized void add(long ns, int missed) {
            skipped += Math.max(0, missed);
            if (ns < 0) return;
            n++;
            if (ns > 32_000_000L) slow++;
            if (ns > 700_000_000L) frozen++;
            maxNs = Math.max(maxNs, ns);
        }
        synchronized JSONObject copy() throws JSONException {
            return new JSONObject().put("samples", n).put("over_32_ms", slow)
                .put("over_700_ms", frozen).put("missed_reports", skipped)
                .put("max_ms", n == 0 ? JSONObject.NULL : maxNs / 1e6);
        }
    }

    /** Read Android's limited history only on the export worker. Never fetch traces or process names. */
    @RequiresApi(30)
    private static JSONObject exits(Context app) throws JSONException {
        try {
            ActivityManager am = app.getSystemService(ActivityManager.class);
            if (am == null) return null;
            int crashes = 0, anrs = 0, memory = 0, n = 0;
            for (ApplicationExitInfo item : am.getHistoricalProcessExitReasons(null, 0, 12)) {
                if (!app.getPackageName().equals(item.getProcessName())) continue;
                n++;
                switch (item.getReason()) {
                    case ApplicationExitInfo.REASON_CRASH:
                    case ApplicationExitInfo.REASON_CRASH_NATIVE: crashes++; break;
                    case ApplicationExitInfo.REASON_ANR: anrs++; break;
                    case ApplicationExitInfo.REASON_LOW_MEMORY: memory++; break;
                    default: break;
                }
            }
            return new JSONObject().put("available_records", n).put("crashes", crashes)
                .put("anr", anrs).put("low_memory", memory);
        } catch (RuntimeException unavailable) { return null; }
    }

    public static JSONObject report(Context app) throws JSONException {
        JSONObject history = Build.VERSION.SDK_INT >= 30 ? exits(app) : null;
        return new JSONObject().put("main_window_this_process", FRAMES.copy())
            .put("uptime_ms", SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime())
            .put("last_android_exits_up_to_12_across_versions", history == null ? JSONObject.NULL : history);
    }

    public static String summary(Context app) {
        try {
            JSONObject report = report(app), f = report.getJSONObject("main_window_this_process");
            JSONObject h = report.optJSONObject("last_android_exits_up_to_12_across_versions");
            long count = f.getLong("samples");
            String frames = count == 0 ? "Кадры ещё не измерены" :
                "Кадры дольше 32 мс за запуск · " + f.getLong("over_32_ms") + " из " + count +
                "\nДольше 700 мс · " + f.getLong("over_700_ms");
            return frames + (h == null || h.getInt("available_records") == 0
                ? "\nИстория завершений Android недоступна"
                : "\nПоследние завершения по данным Android · " + h.getInt("available_records")
                  + "\nСбои · " + h.getInt("crashes") + "   Зависания · " + h.getInt("anr")
                  + "   Нехватка памяти · " + h.getInt("low_memory"));
        } catch (JSONException unavailable) { return "Диагностика недоступна"; }
    }
}
