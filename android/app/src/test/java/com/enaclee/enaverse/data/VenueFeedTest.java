package com.enaclee.enaverse.data;

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

import static org.junit.Assert.*;

/** No network or sleeping. Tests drive the pulse, retry tasks and WebSocket callbacks in explicit order. */
public final class VenueFeedTest {
    private static final class Socket implements WebSocket {
        final Request request;
        final WebSocketListener listener;
        final List<String> sent = new ArrayList<>();
        boolean cancelled;
        Socket(Request request, WebSocketListener listener) {
            this.request = request;
            this.listener = listener;
        }
        @Override public Request request() { return request; }
        @Override public long queueSize() { return 0; }
        @Override public boolean send(String text) { return !cancelled && sent.add(text); }
        @Override public boolean send(ByteString bytes) { throw new AssertionError("Unexpected binary request"); }
        @Override public boolean close(int code, String reason) { return true; }
        @Override public void cancel() { cancelled = true; }
        void open() { listener.onOpen(this, response(101)); }
        void message(String body) { listener.onMessage(this, body); }
        void fail(int code) { listener.onFailure(this, new IOException("test"), response(code)); }
        Response response(int code) {
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .message("test").code(code).build();
        }
    }

    private static final class ManualTimer extends ScheduledThreadPoolExecutor {
        final List<Runnable> tasks = new ArrayList<>();
        final List<Long> delays = new ArrayList<>();
        ManualTimer() { super(1); }
        @Override public ScheduledFuture<?> scheduleWithFixedDelay(Runnable command, long start,
                                                                   long period, TimeUnit unit) {
            return super.scheduleWithFixedDelay(command,1,1,TimeUnit.DAYS);
        }
        @Override public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
            tasks.add(command);
            delays.add(unit.toMillis(delay));
            return super.schedule(command,1,TimeUnit.DAYS);
        }
    }

    private final Map<String,String> statuses = new HashMap<>();
    private final List<Socket> sockets = new ArrayList<>();
    private final List<Double> prices = new ArrayList<>();
    private final ManualTimer timer = new ManualTimer();
    private long clock;
    private final VenueFeed feed = new VenueFeed(new VenueFeed.Listener() {
        @Override public void trade(String venue, double price, long exchangeMs, long receivedMs) {
            prices.add(price);
        }
        @Override public void status(String venue, String message) { statuses.put(venue,message); }
    }, (request,callbacks) -> {
        Socket socket = new Socket(request, callbacks);
        sockets.add(socket);
        return socket;
    }, timer, () -> clock);

    @After public void close() { feed.stop(); }

    private void start() {
        feed.start("BTCUSDT",false);
        feed.pulse();
        assertEquals(8,sockets.size());
        for (Socket s : sockets) s.open();
    }

    private Socket socket(String host) {
        for (Socket s : sockets) if (s.request.url().host().equals(host)) return s;
        throw new AssertionError("Missing connection to " + host);
    }

    private static String trade(long time,int id,double price) {
        return "{\"e\":\"aggTrade\",\"s\":\"BTCUSDT\",\"T\":" + time + ",\"a\":" + id + ",\"p\":" + price + "}";
    }

    @Test public void freshnessDeduplicationAndMalformedFrames() {
        start();
        Socket s = socket("stream.binance.com");
        long now = System.currentTimeMillis();
        s.message(trade(now - 6000, 1, 1));
        s.message(trade(now + 60000, 2, 2));
        assertEquals("Время вне допуска",statuses.get("Binance"));
        s.message("{");
        assertEquals("Некорректный ответ",statuses.get("Binance"));
        s.message(trade(now, 10, 3));
        s.message(trade(now, 10, 4));
        s.message(trade(now - 1, 12, 5));
        s.message(trade(now, 11, 6));
        assertEquals(List.of(3.0,6.0),prices);
    }

    @Test public void kucoinWaitsForWelcomeAndRequiresPong() {
        start();
        Socket s = socket("x-push-spot.kucoin.com");
        assertTrue(s.sent.isEmpty());
        s.message("{\"message\":\"welcome\",\"pingInterval\":30000}");
        s.message("{\"message\":\"welcome\"}");
        assertEquals(1,s.sent.size());
        assertTrue(s.sent.get(0).contains("\"channel\":\"trade\""));
        clock = 15000;
        feed.pulse();
        assertTrue(s.sent.get(1).contains("\"type\":\"ping\""));
        s.message("{\"type\":\"pong\",\"id\":\"2\"}");
        clock += 15000;
        feed.pulse();
        assertFalse(s.cancelled);
        clock += 15000;
        feed.pulse();
        assertTrue(s.cancelled);
        assertTrue(statuses.get("KuCoin").startsWith("Нет ответа"));
    }

    @Test public void accessDenialsAreFinalAndThrottlingWaitsFifteenMinutes() {
        feed.start("BTCUSDT",false);
        feed.pulse();
        socket("x-push-spot.kucoin.com").fail(403);
        socket("socket.coinex.com").fail(451);
        socket("ws.okx.com").fail(404);
        assertTrue(timer.tasks.isEmpty());
        assertTrue(statuses.get("KuCoin").contains("403"));
        assertTrue(statuses.get("CoinEx").contains("451"));
        socket("stream.binance.com").fail(429);
        socket("ws.bitget.com").fail(418);
        assertEquals(List.of(900000L,900000L),timer.delays);
        feed.pulse();
        assertEquals(8,sockets.size());
    }

    @Test public void replacedAndStoppedSocketsCannotPublishOrReconnect() {
        start();
        Socket first = socket("stream.binance.com");
        first.listener.onClosing(first,1001,"end");
        first.listener.onClosed(first,1001,"end");
        first.fail(500);
        assertEquals(1,timer.tasks.size());
        assertTrue(timer.delays.get(0) >= 1250 && timer.delays.get(0) <= 2000);
        timer.tasks.get(0).run();
        Socket replacement = sockets.get(8);
        replacement.open();
        long now = System.currentTimeMillis();
        first.message(trade(now,2,2));
        replacement.message(trade(now,1,1));
        assertEquals(List.of(1.0),prices);
        socket("ws.bitget.com").fail(500);
        feed.stop();
        feed.stop();
        timer.tasks.get(1).run();
        feed.pulse();
        replacement.message(trade(now,3,3));
        assertEquals(List.of(1.0),prices);
        assertEquals(9,sockets.size());
        for (Socket s : sockets) assertTrue(s.cancelled);
        assertTrue(timer.isShutdown());
        assertThrows(IllegalStateException.class, () -> feed.start("BTCUSDT",false));
    }

    @Test public void firstTradeTimeoutAndApplicationHeartbeatAreIndependent() {
        start();
        Socket htx = socket("api.huobi.pro");
        htx.listener.onMessage(htx,ByteString.encodeUtf8("{\"ping\":1798665356529}"));
        assertEquals("{\"pong\":1798665356529}",htx.sent.get(1));
        clock = 30000;
        feed.pulse();
        assertEquals("Нет свежих сделок",statuses.get("HTX"));
        clock = 120000;
        feed.pulse();
        assertTrue(htx.cancelled);
        assertEquals("Нет сделок за 2 мин",statuses.get("HTX"));
    }

    @Test public void invalidMarketNeverOpensNetwork() {
        feed.start("BTCUSDC",true);
        feed.pulse();
        assertTrue(sockets.isEmpty());
        assertEquals(7,statuses.size());
        assertTrue(timer.isShutdown());
    }
}
