package com.enaclee.enaverse;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.BackgroundResearch;
import com.enaclee.enaverse.data.ResearchFixture;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;

/** Real Activity, native Switch and asynchronous SQLite readback, with a unique test database. */
public class BackgroundResearchSwitchDeviceTest {
    private final Instrumentation inst = InstrumentationRegistry.getInstrumentation();
    private final Context app = inst.getTargetContext();
    private final String file = "series-test-" + UUID.randomUUID() + ".db";

    private static View exportButton(View view) {
        if ("Экспорт".contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()))
            return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View found = exportButton(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
    private void awaitSetting(View root, boolean expected) {
        AtomicBoolean ready = new AtomicBoolean();
        long deadline = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < deadline) {
            inst.runOnMainSync(() -> {
                Switch toggle = root.findViewWithTag("background-research-switch");
                TextView status = root.findViewWithTag("background-research-status");
                ready.set(toggle.isShown() && toggle.isEnabled() && toggle.isChecked() == expected
                        && status.isShown() && status.getText().toString().startsWith(expected ? "Включено" : "Выключено"));
            });
            if (ready.get()) return;
            SystemClock.sleep(30);
        }
        fail("Timed out waiting for research switch state " + expected);
    }
    private void visit(SharedPreferences preferences, boolean enabled) {
        // Start on Market so no production research preferences are opened before injection.
        assertTrue(preferences.edit().putString("workspace","MARKET").commit());
        MainActivity activity = (MainActivity)inst.startActivitySync(new Intent(app, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        try {
            View root = activity.findViewById(android.R.id.content);
            inst.runOnMainSync(() -> {
                activity.researchStore = context -> ResearchFixture.open(context, file);
                View button = exportButton(root);
                assertNotNull(button);assertTrue(button.performClick());
            });
            awaitSetting(root, enabled);
            inst.runOnMainSync(() -> root.findViewWithTag("background-research-switch").performClick());
            awaitSetting(root, !enabled);
            try (BackgroundResearch db = ResearchFixture.open(app, file)) {
                assertEquals(!enabled, db.readEnabled());
                assertEquals("", db.lastProgress());
            }
        } finally {
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
        }
    }

    @Test public void consentIsOffInitiallyAndSurvivesActivityRestart() {
        String cls = MainActivity.class.getName(), prefix = app.getPackageName()+".";
        SharedPreferences preferences = app.getSharedPreferences(
                cls.startsWith(prefix) ? cls.substring(prefix.length()) : cls, Context.MODE_PRIVATE);
        String previous = preferences.getString("workspace", null);
        try {
            visit(preferences, false);
            visit(preferences, true);
        } finally {
            preferences.edit().putString("workspace", previous).commit();
            app.deleteDatabase(file);
        }
    }
}
