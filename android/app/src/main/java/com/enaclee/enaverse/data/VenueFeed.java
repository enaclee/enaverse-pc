package com.enaclee.enaverse.data;

import com.enaclee.enaverse.data.VenueProtocol.Frame;
import com.enaclee.enaverse.data.VenueProtocol.Source;

import org.json.JSONException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * One-shot, read-only public WebSockets for a single selected Bybit USDT market.
 * Callbacks are serialized, may arrive on a worker thread and must remain inexpensive.
 * Calling stop invalidates all sockets and pending retries before returning.
 */
public final class VenueFeed {
    public interface Listener {
        void trade(String venue, double price, long exchangeMs, long receivedMs);
        void status(String venue, String message);
    }

    private static final long FIRST_TRADE_TIMEOUT = 120_000L;
    private static final long HEARTBEAT = 15_000L;
    private static final long THROTTLED = 15 * 60_000L;

    // Share OkHttp's pool across screen changes. Only this feed's sockets are ever cancelled.
    private static final class Client {
        static final OkHttpClient INSTANCE = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).build();
    }

    private final Listener listener;
    private final WebSocket.Factory sockets;
    private final ScheduledExecutorService timer;
    private final LongSupplier monotonic;
    private final List<Channel> channels = new ArrayList<>();
    private boolean started, stopped;

    public VenueFeed(Listener listener) {
        this(listener, (request, callbacks) -> Client.INSTANCE.newWebSocket(request, callbacks),
                Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "ena-venues")),
                () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
    }

    VenueFeed(Listener listener, WebSocket.Factory sockets, ScheduledExecutorService timer, LongSupplier clock) {
        this.listener = Objects.requireNonNull(listener);
        this.sockets = sockets;
        this.timer = timer;
        monotonic = clock;
    }

    public static String[] names(boolean linear) {
        List<String> names = new ArrayList<>();
        for (Source source : Source.values()) if (source.supports(linear)) names.add(source.name);
        return names.toArray(new String[0]);
    }

    public synchronized void start(String symbol, boolean linear) {
        if (started || stopped) throw new IllegalStateException("VenueFeed lifecycle");
        started = true;
        if (!VenueProtocol.supports(symbol)) {
            timer.shutdown();
            for (String name : names(linear)) listener.status(name, "Нужна прямая пара USDT");
            return;
        }
        for (Source source : Source.values()) {
            if (source.supports(linear)) channels.add(new Channel(new VenueProtocol(source, symbol, linear)));
        }
        timer.scheduleWithFixedDelay(this::pulse, 0, 5, TimeUnit.SECONDS);
    }

    public synchronized void stop() {
        if (stopped) return;
        stopped = true;
        timer.shutdownNow();
        for (Channel channel : channels) channel.disconnect();
    }

    synchronized void pulse() {
        if (stopped) return;
        long now = monotonic.getAsLong();
        boolean any = false;
        for (Channel c : channels) {
            if (stopped) return;
            if (!c.retired) c.check(now);
            if (!c.retired) any = true;
        }
        if (!any) timer.shutdown();
    }

    static long backoff(int failure) {
        return Math.min(60_000, (1_000L << Math.min(failure, 6)) + ThreadLocalRandom.current().nextLong(250, 1_001));
    }

    /** Socket identity is the generation token. A retired or replaced connection cannot publish. */
    private final class Channel extends WebSocketListener {
        final VenueProtocol protocol;
        private volatile WebSocket socket;
        private long connectingAt, openedAt, pingAt, firstOpen = -1;
        private int failures;
        private boolean open, retired, awaitingPong, awaitingWelcome, pending;
        private Frame last;
        private String notice;

        Channel(VenueProtocol protocol) { this.protocol = protocol; }

        void status(String message) {
            if (stopped || message.equals(notice)) return;
            notice = message;
            listener.status(protocol.source.name, message);
        }

        void disconnect() {
            WebSocket old = socket;
            socket = null;
            open = awaitingPong = awaitingWelcome = false;
            if (old != null) old.cancel();
        }

        void retire(String why) {
            retired = true;
            disconnect();
            status(why);
        }

        void connect() {
            synchronized (VenueFeed.this) {
                if (stopped || retired || socket != null) return;
                pending = false;
                connectingAt = monotonic.getAsLong();
                try {
                    socket = sockets.newWebSocket(new Request.Builder().url(protocol.url).build(), this);
                } catch (RuntimeException e) {
                    retry("Ошибка подключения", 0);
                }
            }
        }

        void retry(String why, long minimum) {
            if (stopped || retired || pending) return;
            disconnect();
            pending = true;
            long delay = Math.max(minimum, backoff(failures));
            failures = Math.min(failures + 1, 6);
            timer.schedule(this::connect, delay, TimeUnit.MILLISECONDS);
            status(why + " · повтор через " + ((delay + 999) / 1000) + " с");
        }

        void check(long now) {
            if (socket == null) {
                if (!pending) connect();
                return;
            }
            if (!open) {
                if (now - connectingAt >= 25_000) retry("Таймаут подключения", 0);
                return;
            }
            if (awaitingWelcome) {
                if (now - openedAt >= HEARTBEAT) retry("Нет ответа", 0);
                return;
            }
            // Some venues silently accept unknown symbols. Never poll or resubscribe to silence forever.
            if (last == null && now - firstOpen >= FIRST_TRADE_TIMEOUT) {
                retire("Нет сделок за 2 мин");
                return;
            }
            if (last == null && now - openedAt >= 30_000 && "Ожидание сделок".equals(notice))
                status("Нет свежих сделок");
            if (now - pingAt >= HEARTBEAT) {
                String ping = protocol.ping();
                if (ping == null) return;
                if (awaitingPong || !socket.send(ping)) {
                    retry("Нет ответа", 0);
                    return;
                }
                awaitingPong = true;
                pingAt = now;
            }
        }

        @Override public void onOpen(WebSocket ws, Response response) {
            synchronized (VenueFeed.this) {
                if (socket != ws) { ws.cancel(); return; }
                open = true;
                openedAt = pingAt = monotonic.getAsLong();
                if (firstOpen < 0) firstOpen = openedAt;
                // KuCoin public push becomes available only after the server's welcome frame.
                awaitingWelcome = protocol.source == Source.KUCOIN;
                if (!awaitingWelcome) subscribe(ws);
            }
        }

        private void subscribe(WebSocket ws) {
            String request = protocol.subscription(System.currentTimeMillis());
            if (request != null && !ws.send(request)) retry("Ошибка подписки", 0);
            else status("Ожидание сделок");
        }

        @Override public void onMessage(WebSocket ws, String raw) {
            long received = System.currentTimeMillis();
            if (socket != ws) return;
            process(ws, raw, received);
        }

        @Override public void onMessage(WebSocket ws, ByteString bytes) {
            long received = System.currentTimeMillis();
            if (socket != ws) return;
            try { process(ws, protocol.text(bytes), received); }
            catch (IOException e) { invalid(ws); }
        }

        private void invalid(WebSocket ws) {
            synchronized (VenueFeed.this) {
                if (socket == ws) status("Некорректный ответ");
            }
        }

        private void process(WebSocket ws, String raw, long received) {
            if (raw == null || raw.length() > VenueProtocol.MAX_FRAME) { invalid(ws); return; }
            Frame frame;
            try { frame = protocol.parse(raw); }
            catch (JSONException | IllegalArgumentException e) { invalid(ws); return; }
            if (frame == null) return;
            synchronized (VenueFeed.this) {
                if (socket != ws || !open) return;
                if (frame == Frame.WELCOME) {
                    if (awaitingWelcome) {
                        awaitingWelcome = false;
                        pingAt = monotonic.getAsLong();
                        subscribe(ws);
                    }
                }
                else if (frame == Frame.PONG) awaitingPong = false;
                else if (frame == Frame.REJECT) retire("Подписка отклонена");
                else if (frame == Frame.RETRY) retry("Пауза биржи", 60_000L);
                else if (awaitingWelcome) return;
                else if (frame.reply != null) {
                    if (!ws.send(frame.reply)) retry("Нет ответа", 0);
                } else if (frame.newerThan(last)) {
                    if (received - frame.exchangeMs > 5000 || frame.exchangeMs - received > 1000) {
                        status("Время вне допуска");
                        return;
                    }
                    failures = 0;
                    last = frame;
                    notice = null;
                    listener.trade(protocol.source.name, frame.price, frame.exchangeMs, received);
                }
            }
        }

        @Override public void onClosing(WebSocket ws, int code, String reason) {
            synchronized (VenueFeed.this) {
                if (socket == ws) retry("Соединение закрыто", 0);
            }
        }

        @Override public void onClosed(WebSocket ws, int code, String reason) {
            onClosing(ws, code, reason);
        }

        @Override public void onFailure(WebSocket ws, Throwable failure, Response response) {
            synchronized (VenueFeed.this) {
                if (socket != ws) return;
                int code = response == null ? 0 : response.code();
                if (code == 403 || code == 404 || code == 451) retire("Недоступно · HTTP " + code);
                else retry(code == 0 ? "Нет соединения" : "HTTP " + code, code == 418 || code == 429 ? THROTTLED : 0);
            }
        }
    }
}
