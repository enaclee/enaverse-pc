package com.enaclee.enaverse;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.util.Log;
import android.view.Display;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.VenueMatrix;
import com.enaclee.enaverse.data.ResearchBackup;
import com.enaclee.enaverse.data.ResearchZip;
import com.enaclee.enaverse.data.VenueFeed;
import com.enaclee.enaverse.ui.ChartKind;
import com.enaclee.enaverse.ui.DesignSystem;
import com.enaclee.enaverse.ui.MarketCards;
import com.enaclee.enaverse.ui.VenueCard;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;

/** Disposable Test Lab installation. No test starts collection, toggles radios or publishes files. */
public class VenueDeviceChecksTest {
    private static final String BTC = "linear:BTCUSDT";
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Handler main = new Handler(Looper.getMainLooper());
    private ActivityScenario<MainActivity> scenario;
    private Dialog fixture;
    private SharedPreferences preferences;
    private Map<String, ?> before;

    // Deliver failures back to JUnit. Do not leave an instrumentation thread waiting for UI idle.
    private void ui(Runnable action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action, null);
        assertTrue(main.post(task));
        try { task.get(40, TimeUnit.SECONDS); }
        finally { task.cancel(false); }
    }

    private void await(String reason, BooleanSupplier ready) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 45000;
        boolean[] done = {false};
        do {
            ui(() -> done[0] = ready.getAsBoolean());
            if (done[0]) return;
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail(reason);
    }

    private void launch() throws Exception {
        // Activity.getLocalClassName() uses the full class name on preview application IDs.
        String cls = MainActivity.class.getName(), prefix = app.getPackageName() + ".";
        preferences = app.getSharedPreferences(cls.startsWith(prefix) ? cls.substring(prefix.length()) : cls,
                Context.MODE_PRIVATE);
        before = preferences.getAll();
        assertTrue(preferences.edit().putString("market", BTC).putString("workspace", "MARKET")
                .putString("primaryGraph", "PRICE").putInt("interval", 60).commit());
        scenario = ActivityScenario.launch(MainActivity.class);
        ready();
    }

    private void ready() throws Exception {
        await("Stopped service did not bind", () -> {
            View button = find(root(), "Запустить анализ");
            return button != null && button.isEnabled() && button.getGlobalVisibleRect(new Rect())
                    && find(root(), "Анализ остановлен") != null;
        });
    }

    @After public void close() throws Exception {
        try {
            try { if (fixture != null) ui(fixture::dismiss); }
            finally { if (scenario != null) scenario.close(); }
        }
        finally {
            if (before != null) {
                SharedPreferences.Editor restore = preferences.edit();
                for (String key : new String[]{"market","workspace","interval","cscalp","dark","primaryGraph","chartBars"}) {
                    Object value = before.get(key);
                    if (value == null) restore.remove(key);
                    else if (value instanceof Boolean) restore.putBoolean(key, (Boolean)value);
                    else if (value instanceof Integer) restore.putInt(key, (Integer)value);
                    else restore.putString(key, (String)value);
                }
                assertTrue("Restore UI preferences", restore.commit());
            }
        }
    }

    // Called on the main thread. A configuration change can replace the activity between polls.
    private MainActivity resumed() {
        for (Activity current : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)) {
            if (current instanceof MainActivity && !current.isFinishing() && !current.isDestroyed())
                return (MainActivity)current;
        }
        return null;
    }

    private View root() {
        MainActivity current = resumed();
        return current == null ? null : current.findViewById(android.R.id.content);
    }

    private static View find(View view, String name) {
        if (view == null || view.getVisibility() != View.VISIBLE) return null;
        if (name.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription()) ||
                view instanceof TextView && name.contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View result = find(group.getChildAt(i), name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static View control(View parent, String name) {
        View target = find(parent, name);
        assertNotNull(name, target);
        assertTrue(name, target.isEnabled());
        return target;
    }

    private static boolean reveal(View target) {
        if (target == null || !target.isShown() || target.getWidth() == 0 || target.getHeight() == 0) return false;
        Rect bounds = new Rect(0, 0, target.getWidth(), target.getHeight());
        target.requestRectangleOnScreen(bounds, true);
        Rect visible = new Rect();
        return target.getGlobalVisibleRect(visible) && visible.width() * 2 >= target.getWidth()
                && visible.height() * 2 >= target.getHeight();
    }

    private void tap(String name) throws Exception {
        await("Control not reachable: " + name, () -> {
            View target = find(root(), name);
            if (!reveal(target) || !target.isEnabled() || !target.isClickable()) return false;
            assertTrue(name, target.performClick());
            return true;
        });
    }

    private void verifyMarket(String symbol, boolean spot) throws Exception {
        await("Market controls: " + symbol, () -> {
            View cash = find(root(), symbol + " · спот");
            View future = find(root(), symbol + " · фьючерс");
            if (!reveal(find(root(), symbol + " ▾")) || !reveal(cash) || !reveal(future)) return false;
            assertEquals(spot, cash.isSelected());
            assertEquals(!spot, future.isSelected());
            assertEquals((spot ? "spot:" : "linear:") + symbol, preferences.getString("market", ""));
            assertNull(find(root(), "Скрыть активы"));
            return true;
        });
    }

    @Test public void pairAndMarketSelection() throws Exception {
        launch();
        tap("Выбрать актив");
        tap("ETH");
        verifyMarket("ETHUSDT", false);
        tap("ETHUSDT · спот");
        verifyMarket("ETHUSDT", true);
        tap("Выбрать актив");
        tap("SOL");
        verifyMarket("SOLUSDT", true);
        ui(() -> assertNull(find(root(), "ETHUSDT · спот")));
        tap("SOLUSDT · фьючерс");
        verifyMarket("SOLUSDT", false);
    }

    private void cards(boolean minute) throws Exception {
        await("Market cards after interval switch, minute=" + minute, () -> {
            for (MarketCards.Section s : MarketCards.Section.values()) {
                View card = root().findViewWithTag("market-card-" + s.name());
                assertNotNull(s.title, card);
                boolean visible = minute || s != MarketCards.Section.SCALP && s != MarketCards.Section.CANDLES;
                assertEquals(s.title, visible, card.isShown());
                if (visible) {
                    if (!reveal(find(card, s.title)) || !reveal(find(card, "Анализ не запущен"))) return false;
                    assertTrue(s.title, card.isClickable() && card.isFocusable());
                    assertEquals(s.title + ". Анализ не запущен. Подробности", card.getContentDescription().toString());
                }
            }
            return true;
        });
    }

    @Test public void minuteCardsAndIntervals() throws Exception {
        launch();
        cards(true);
        tap("Интервал 5м");
        ui(() -> assertTrue(control(root(), "Интервал 5м").isSelected()));
        cards(false);
        tap("Интервал 1м");
        ui(() -> assertTrue(control(root(), "Интервал 1м").isSelected()));
        cards(true);
    }

    @Test public void chartGalleryAndTheme() throws Exception {
        launch();
        tap("Следующий график");
        await("Footprint chart", () -> reveal(root().findViewWithTag("market-footprint-chart")));
        tap("Графики");
        boolean dark = preferences.getBoolean("dark", true);
        tap(dark ? "Светлая тема" : "Тёмная тема");
        await("Gallery did not relayout", () -> root().findViewWithTag("plot-FORECAST").getHeight() > 0);
        ui(() -> {
            assertTrue(control(root(), "Графики").isSelected());
            assertEquals(DesignSystem.ink(!dark), ((TextView)control(root(), "enaverse")).getCurrentTextColor());
            assertFalse(root().findViewWithTag("venue-card").isShown());
            for (ChartKind kind : ChartKind.values()) {
                View plot = root().findViewWithTag("plot-" + kind.name());
                assertNotNull(kind.title, plot);
                assertTrue(kind.title, plot.isShown() && plot.getHeight() > 0);
                assertTrue(kind.title, reveal(find(plot, kind.title)));
            }
        });
        tap("Рынок");
        ui(() -> {
            assertTrue(root().findViewWithTag("plot-FOOTPRINT").isShown());
            assertFalse(root().findViewWithTag("plot-PRICE").isShown());
            assertTrue(root().findViewWithTag("venue-card").isShown());
        });
        tap("Предыдущий график");
        await("Candle chart", () -> reveal(root().findViewWithTag("market-chart")));
    }

    private static final String EXIT = "Выйти из полноэкранного режима";
    private static final String PICK = "Выбрать актив";
    private static final String ROTATION_LOG = "EnaverseRotation";
    private String lastRotation;

    private boolean rotationMatches(boolean landscape) {
        MainActivity current = resumed();
        if (current == null) {
            lastRotation = "no resumed activity";
            return false;
        }
        View content = current.findViewById(android.R.id.content);
        Display display = content.getDisplay();
        Configuration config = content.getResources().getConfiguration();
        View chart = content.findViewWithTag("market-chart");
        View control = find(content, landscape ? EXIT : PICK);
        int width = content.getWidth(), height = content.getHeight();
        lastRotation = "activity=" + System.identityHashCode(current) + " sw=" + config.smallestScreenWidthDp
                + " rotation=" + (display == null ? "detached" : display.getRotation())
                + " requested=" + current.getRequestedOrientation() + " orientation=" + config.orientation
                + " layout=" + config.screenLayout + " dp=" + config.screenWidthDp + "x" + config.screenHeightDp
                + " window=" + width + "x" + height + " chart="
                + (chart == null ? "missing" : chart.getWidth() + "x" + chart.getHeight())
                + " picker=" + (find(content, PICK) != null) + " exit=" + (find(content, EXIT) != null);
        return display != null && config.orientation == (landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT)
                && (landscape ? width > height : height > width)
                && control != null && control.isShown() && control.getWidth() > 0
                && find(content, landscape ? PICK : EXIT) == null
                && chart != null && chart.isShown() && chart.getWidth() > 0 && chart.getHeight() > 0;
    }

    private void rotate(boolean landscape) throws Exception {
        String target = landscape ? "landscape" : "portrait";
        ui(() -> {
            rotationMatches(!landscape);
            Log.i(ROTATION_LOG, "before " + target + " " + lastRotation);
        });
        tap(landscape ? "Открыть выбранный график на весь экран" : EXIT);
        try {
            await("Expected " + target + " and matching controls", () -> rotationMatches(landscape));
        } finally {
            Log.i(ROTATION_LOG, "after " + target + " " + lastRotation);
        }
    }

    @Test public void fullscreenRotationAndResume() throws Exception {
        launch();
        tap("BTCUSDT · спот");
        tap("Интервал 5м");
        rotate(true);
        ui(() -> {
            assertTrue(control(root(), "Интервал 5м").isSelected());
            assertTrue("Expanded chart not visible", reveal(root().findViewWithTag("market-chart")));
        });
        rotate(false);
        scenario.moveToState(Lifecycle.State.CREATED);
        assertEquals(Lifecycle.State.CREATED, scenario.getState());
        scenario.moveToState(Lifecycle.State.RESUMED);
        ready();
        verifyMarket("BTCUSDT", true);
        ui(() -> assertTrue(control(root(), "Интервал 5м").isSelected()));
        cards(false);
    }

    // Keep component test inputs in a dedicated window. Never pass them to the live service,
    // a repository, the market chart or an archive.
    private VenueCard sampleCard;
    private final AtomicReference<Boolean> comparison = new AtomicReference<>();

    private void showSampleCard(boolean compact) throws Exception {
        launch();
        ui(() -> {
            MainActivity activity = resumed();
            assertNotNull(activity);
            Context context = activity;
            if (compact) {
                Configuration override = new Configuration(activity.getResources().getConfiguration());
                override.screenWidthDp = 320;
                override.fontScale = 1.30f;
                context = new ContextThemeWrapper(activity.createConfigurationContext(override),
                        android.R.style.Theme_Material_NoActionBar);
            }
            fixture = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
            ScrollView scroll = new ScrollView(context);
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            TextView label = new TextView(context);
            label.setText("Тестовый пример · без сети");
            body.addView(label);
            sampleCard = new VenueCard(context, true, true, comparison::set);
            int width = compact ? DesignSystem.dp(context, 320 - 2 * DesignSystem.pageInset(320))
                    : ViewGroup.LayoutParams.MATCH_PARENT;
            body.addView(sampleCard, width, ViewGroup.LayoutParams.WRAP_CONTENT);
            scroll.addView(body);
            fixture.setContentView(scroll);
            fixture.show();
        });
        await("Test card not shown", () -> reveal(find(sampleCard, "Биржи  /  USDT")));
    }

    private static VenueMatrix.Frame sample(VenueMatrix matrix, String venue, double price) {
        long wall = System.currentTimeMillis(), mono = SystemClock.elapsedRealtime();
        if (Double.isFinite(price)) matrix.trade(venue, price, wall, wall, mono);
        matrix.trade("OKX", 99.75, wall, wall, mono);
        matrix.trade("Bitget", 100.10, wall, wall, mono);
        return matrix.sample(new VenueMatrix.Print(100, wall, wall, mono), wall, mono);
    }

    private static void fits(TextView text) {
        String name = text.getText().toString();
        assertTrue(name, reveal(text));
        Layout layout = text.getLayout();
        assertNotNull(name, layout);
        int lines = layout.getLineCount();
        assertTrue(name, lines > 0 && (text.getMaxLines() < 0 || lines <= text.getMaxLines()));
        assertEquals(name, name.length(), layout.getLineEnd(lines - 1));
        assertTrue(name, layout.getHeight() <= text.getHeight() - text.getCompoundPaddingTop()
                - text.getCompoundPaddingBottom());
        for (int i = 0; i < lines; i++) {
            assertEquals(name, 0, layout.getEllipsisCount(i));
            assertTrue(name, layout.getLineMax(i) <= layout.getWidth() + 1);
        }
    }

    @Test public void compactLargeFont() throws Exception {
        showSampleCard(true);
        ui(() -> {
            assertEquals(1.30f, sampleCard.getResources().getConfiguration().fontScale, .001f);
            assertEquals(DesignSystem.dp(sampleCard.getContext(), 296), sampleCard.getWidth());
            VenueMatrix matrix = new VenueMatrix(BTC, VenueFeed.names(true));
            matrix.status("HTX", "Нет соединения · повтор через 30 с");
            sampleCard.bind(BTC, true, sample(matrix, "Binance", 100.25), "");
        });
        await("Large-font table not measured", () -> reveal(find(sampleCard, "Нет соединения · повтор через 30 с")));
        ui(() -> {
            for (String name : new String[]{"Биржи  /  USDT", "Разница", "Связь", "Проверка", "Binance",
                    "+25,00", "Нет соединения · повтор через 30 с"}) fits((TextView)control(sampleCard, name));
            Switch toggle = sampleCard.findViewWithTag("venue-switch");
            assertTrue(reveal(toggle));
            int touch = DesignSystem.dp(sampleCard.getContext(), DesignSystem.TOUCH);
            assertTrue(toggle.getWidth() >= touch && toggle.getHeight() >= touch);
            assertTrue(toggle.isChecked() && toggle.isClickable());
            toggle.performClick();
            assertFalse(toggle.isChecked());
            assertEquals(Boolean.FALSE, comparison.get());
            assertNotNull(find(sampleCard, "Сравнение отключено"));
            assertNull(find(sampleCard, "Binance"));
        });
    }

    @Test public void venueLossAndRecovery() throws Exception {
        showSampleCard(false);
        VenueMatrix matrix = new VenueMatrix(BTC, new String[]{"Binance", "OKX", "Bitget"});
        ui(() -> sampleCard.bind(BTC, true, sample(matrix, "Binance", 100.25), ""));
        await("Initial comparable trade", () -> reveal(find(sampleCard, "+25,00")));
        ui(() -> {
            assertNotNull(find(sampleCard, "Сопоставимо 3 из 3  ·  медиана +10,00 б.п."));
            matrix.status("Binance", "Нет соединения");
            VenueMatrix.Frame loss = sample(matrix, "Binance", Double.NaN);
            assertNull(loss.rows.get(0).print);
            assertTrue(Double.isNaN(loss.rows.get(0).gapBps));
            assertTrue(Double.isNaN(loss.medianBps));
            sampleCard.bind(BTC, true, loss, "");
            assertNull(find(sampleCard, "+25,00"));
            assertNotNull(find(sampleCard, "Сопоставимо 2 из 3"));
            assertNotNull(find(sampleCard, "-25,00"));
        });
        await("Unavailable exchange status", () -> reveal(find(sampleCard, "Нет соединения")));
        ui(() -> {
            sampleCard.bind(BTC, true, sample(matrix, "Binance", 99.50), "");
            assertNull(find(sampleCard, "Нет соединения"));
            assertNotNull(find(sampleCard, "Сопоставимо 3 из 3  ·  медиана -25,00 б.п."));
        });
        await("Recovered trade", () -> reveal(find(sampleCard, "-50,00")));
    }

    @Test public void staleFrameAndMarketIsolation() throws Exception {
        showSampleCard(false);
        String spot = "spot:ETHUSDT";
        VenueMatrix linear = new VenueMatrix(BTC, VenueFeed.names(true));
        VenueMatrix other = new VenueMatrix(spot, VenueFeed.names(false));
        ui(() -> {
            VenueMatrix.Frame first = sample(linear, "Binance", 100.25);
            sampleCard.bind(BTC, true, first, "");
            assertNotNull(find(sampleCard, "Binance"));
            assertNull(find(sampleCard, "Kraken"));
            sampleCard.bind(spot, true, first, "");
            assertNotNull(find(sampleCard, "ETHUSDT · спот · ждём свежие данные"));
            assertNull(find(sampleCard, "Binance"));
            assertNull(find(sampleCard, "+25,00"));
            sampleCard.bind(spot, true, sample(other, "Kraken", 100.75), "");
        });
        await("Spot trade", () -> reveal(find(sampleCard, "Kraken")) && reveal(find(sampleCard, "+75,00")));
        // No subsequent bind: the production card's own scheduled expiry must clear the display.
        await("Frozen frame still visible", () -> reveal(find(sampleCard, "ETHUSDT · спот · ждём свежие данные"))
                && find(sampleCard, "Kraken") == null && find(sampleCard, "+75,00") == null
                && find(sampleCard, "Разница") == null);
        ui(() -> {
            sampleCard.bind(BTC, true, sample(linear, "Binance", 100.25), "");
            assertNotNull(find(sampleCard, "+25,00"));
            sampleCard.bind(BTC, false, sample(linear, "Binance", 100.25), "");
            assertNull(find(sampleCard, "Binance"));
            assertNotNull(find(sampleCard, "Сравнение начнётся вместе с анализом"));
        });
    }

    private static JSONObject json(ZipFile zip, String path) throws Exception {
        ZipEntry entry = zip.getEntry(path);
        assertNotNull(path, entry);
        try (InputStream input = zip.getInputStream(entry); ByteArrayOutputStream data = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            for (int n; (n = input.read(chunk)) != -1; ) data.write(chunk, 0, n);
            return new JSONObject(new String(data.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    private static void verifyArchive(File archive) throws Exception {
        try (ZipFile zip = new ZipFile(archive)) {
            JSONObject manifest = json(zip, "manifest.json");
            assertEquals("enaverse-research-export-v1", manifest.getString("schema"));
            assertEquals(BTC, manifest.getString("market"));
            assertEquals("ALL_LOCAL_MARKETS_STOPPED_ANALYSIS", manifest.getString("scope"));
            assertFalse(manifest.getBoolean("personal_notes_included"));
            JSONObject build = json(zip, "01_snapshot/build.json");
            assertEquals(BuildConfig.VERSION_CODE, build.getInt("version_code"));
            assertEquals(BuildConfig.APPLICATION_ID, build.getString("application_id"));
            assertEquals(BuildConfig.SOURCE_SHA, build.getString("source_sha"));
            JSONObject review = json(zip, "01_snapshot/session-review.json");
            assertEquals(manifest.getString("session_scope"), review.getString("scope"));
            assertEquals(Market.activeDefaults().size(), review.getJSONArray("markets").length());
            JSONArray entries = manifest.getJSONArray("entries");
            assertEquals(entries.length() + 1, zip.size());
            Set<String> seen = new HashSet<>();
            byte[] buffer = new byte[65536];
            long payload = 0;
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject expected = entries.getJSONObject(i);
                String path = expected.getString("path");
                assertTrue(path, seen.add(path) && !path.equals("manifest.json")
                        && !path.startsWith("/") && !path.contains("..") && !path.contains("\\"));
                ZipEntry entry = zip.getEntry(path);
                assertNotNull(path, entry);
                long bytes = 0;
                try (InputStream input = zip.getInputStream(entry)) {
                    for (int n; (n = input.read(buffer)) != -1; ) {
                        sha.update(buffer, 0, n);
                        bytes += n;
                    }
                }
                assertEquals(path, expected.getLong("bytes"), bytes);
                assertEquals(path, expected.getString("sha256"), ResearchBackup.hex(sha.digest()));
                payload += bytes;
            }
            assertEquals(manifest.getLong("payload_bytes"), payload);
            assertTrue(seen.contains("01_snapshot/market.txt"));
            assertTrue(seen.contains("01_snapshot/evidence-contract.json"));
        }
    }

    @Test public void exportAndVerifyPrivateZip() throws Exception {
        CountDownLatch connected = new CountDownLatch(1), done = new CountDownLatch(1);
        AtomicReference<AnalysisService> service = new AtomicReference<>();
        AtomicReference<String> error = new AtomicReference<>();
        ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                service.set(((AnalysisService.LocalBinder)binder).service());
                connected.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) { service.set(null); }
        };
        assertTrue(app.bindService(new Intent(app, AnalysisService.class), connection, Context.BIND_AUTO_CREATE));
        try {
            assertTrue("AnalysisService binding", connected.await(15, TimeUnit.SECONDS));
            File archive = File.createTempFile("venue-check-", ".zip", app.getCacheDir());
            try {
                ui(() -> {
                    assertNotNull(service.get());
                    assertFalse(service.get().active());
                    assertTrue("Maintenance refused", AnalysisService.maintain(service.get(),
                            () -> ResearchZip.export(app, Uri.fromFile(archive), BTC, null),
                            result -> { error.set(result); done.countDown(); }));
                    assertTrue(AnalysisService.maintenance());
                });
                assertTrue("ZIP export timeout", done.await(60, TimeUnit.SECONDS));
                assertNull(error.get());
                assertFalse(AnalysisService.maintenance());
                assertFalse(service.get().active());
                verifyArchive(archive);
            } finally {
                Files.deleteIfExists(archive.toPath());
            }
        } finally {
            app.unbindService(connection);
        }
    }
}
