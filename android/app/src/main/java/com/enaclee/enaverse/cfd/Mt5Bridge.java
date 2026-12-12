package com.enaclee.enaverse.cfd;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;

/** Phone-local, read-only quote receiver. It does NOT run or emulate a terminal. */
public final class Mt5Bridge implements AutoCloseable {
    public static final int CAPACITY = 480;
    private final String token;
    public final String server;
    public final boolean demo;
    private final Mt5Protocol.Clock clock;
    private final ArrayDeque<CfdQuote> points = new ArrayDeque<>();
    private volatile ServerSocket listener;
    private volatile Socket client;
    private volatile boolean running, connected;
    private volatile String status = "Остановлено";
    private volatile int port, digits = 2;
    private Thread worker;
    private CfdQuote last;
    private final CfdStudy study=new CfdStudy();
    private long accepted, duplicates, lastReply = -1, rtt = -1;

    public Mt5Bridge(String server, boolean demo, Mt5Protocol.Clock clock) {
        if (!Mt5Protocol.validServer(server)) throw new IllegalArgumentException("Укажи точное имя сервера MT5");
        this.server = server; this.demo = demo; this.clock = clock;
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        StringBuilder b = new StringBuilder(); for (byte v : bytes) b.append(String.format(Locale.US, "%02x", v & 255));
        token = b.toString();
    }
    /** Only the verified phone module or a user-requested sender export may receive this session token. */
    public String pairingToken() { return token; }
    public synchronized void start() {
        if (worker != null) throw new IllegalStateException("Use a new session to restart");
        running = true; status = "Открытие локального соединения…";
        worker = new Thread(this::run, "enaverse-mt5-receiver"); worker.setDaemon(true); worker.start();
    }
    private void run() {
        try (ServerSocket socket = new ServerSocket()) {
            listener = socket; socket.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 2);
            socket.setSoTimeout(1000); port = socket.getLocalPort(); status = "Ожидание отправителя MT5";
            while (running) {
                try (Socket peer = socket.accept()) {
                    client = peer;
                    if (!running) break;
                    peer.setSoTimeout(2000); peer.setTcpNoDelay(true);
                    InputStream in = new BufferedInputStream(peer.getInputStream()); OutputStream out = peer.getOutputStream();
                    int precision = Mt5Protocol.hello(Mt5Protocol.readLine(in, clock), token, server, demo);
                    synchronized (this) {
                        if (last != null && precision != digits) throw new IOException("Точность инструмента изменилась; начни новую сессию");
                        if (!running) break;
                        lastReply = -1; digits = precision; connected = true; status = "MT5 подключён · ожидание котировки";
                    }
                    long seq = 0;
                    while (running) {
                        long sent = clock.elapsed(); Mt5Protocol.writeLine(out, "P\t" + (++seq));
                        String line = Mt5Protocol.readLine(in, clock);
                        long received = clock.elapsed();
                        synchronized (this) {
                            if (!running) break;
                            accept(Mt5Protocol.quote(line, seq, sent, received), received - sent);
                        }
                        Thread.sleep(250);
                    }
                } catch (SocketTimeoutException e) {
                    if (running && client != null) status = "MT5 не ответил; ожидание переподключения";
                } catch (IOException e) {
                    // Protocol exceptions contain fixed diagnostics, never the received frame/token.
                    if (running) status = "MT5: " + (e.getMessage()==null ? "соединение прервано" : e.getMessage());
                } finally {
                    synchronized(this) {
                        if(connected)study.interrupt();
                        connected=false;client=null;
                    }
                }
            }
        } catch (IOException e) { if (running) status = "Не удалось открыть локальное соединение"; }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        finally { running = false; connected = false; port = 0; listener = null; }
    }
    synchronized void accept(CfdQuote quote, long roundTrip) throws IOException {
        if (last != null && quote.brokerMillis < last.brokerMillis) throw new IOException("Время котировки движется назад");
        rtt = roundTrip; lastReply = clock.elapsed();
        if (quote.sameTick(last)) {
            // A heartbeat or reconnect must never rejuvenate an unchanged broker quote.
            long conservativeAge = Math.max(last.age(quote.receivedElapsed), quote.initialAgeMs);
            last = new CfdQuote(quote.brokerMillis, quote.bid, quote.ask, quote.receivedElapsed,
                    Math.min(31_536_000_000L, conservativeAge)); duplicates++;
            if(!last.fresh(quote.receivedElapsed))study.interrupt();
        } else {
            last = quote; accepted++;
            study.observe(quote);
            if (quote.fresh(quote.receivedElapsed)) {
                points.addLast(quote); while (points.size() > CAPACITY) points.removeFirst();
            }
        }
        status = "Котировки MT5 получены";
    }
    public synchronized Snapshot snapshot() {
        long now = clock.elapsed();
        boolean fresh=running && lastReply >= 0 && last != null && connected &&
                now >= lastReply && now - lastReply <= CfdQuote.FRESH_MS && last.fresh(now);
        return new Snapshot(running, running && connected, running ? port : 0, digits, running ? status : "Остановлено", last,
                fresh, study.view(fresh,now),
                accepted, duplicates, rtt, now, new ArrayList<>(points));
    }
    public static final class Snapshot {
        public final boolean running, connected, fresh;
        public final int port, digits;
        public final String status;
        public final CfdQuote quote;
        public final CfdStudy.View study;
        public final long accepted, duplicates, rtt, now;
        public final List<CfdQuote> points;
        Snapshot(boolean running, boolean connected, int port, int digits, String status, CfdQuote quote,
                 boolean fresh, CfdStudy.View study, long accepted, long duplicates, long rtt, long now, List<CfdQuote> points) {
            this.running=running; this.connected=connected; this.port=port; this.digits=digits; this.status=status;
            this.quote=quote; this.fresh=fresh; this.study=study; this.accepted=accepted; this.duplicates=duplicates; this.rtt=rtt;
            this.now=now; this.points=Collections.unmodifiableList(points);
        }
    }
    @Override public synchronized void close() {
        running = false; connected = false; status = "Остановлено"; study.interrupt();
        try { Socket s = client; if (s != null) s.close(); } catch (IOException ignored) { }
        try { ServerSocket s = listener; if (s != null) s.close(); } catch (IOException ignored) { }
        Thread t = worker; if (t != null) t.interrupt();
    }
    public boolean awaitStopped(long millis) throws InterruptedException {
        Thread t = worker; if (t != null) t.join(millis); return t == null || !t.isAlive();
    }
}
