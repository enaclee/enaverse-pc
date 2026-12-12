package com.enaclee.enaverse.cfd;

/** Broker quotes are not exchange trades or an order book. Broker time is NOT assumed UTC. */
public final class CfdQuote {
    public static final String SYMBOL = "XAUUSD.s";
    public static final long FRESH_MS = 2000;
    public final long brokerMillis, receivedElapsed, initialAgeMs;
    public final double bid, ask;

    public CfdQuote(long brokerMillis, double bid, double ask, long receivedElapsed, long initialAgeMs) {
        if (brokerMillis <= 0 || brokerMillis > 32_503_680_000_000L || receivedElapsed < 0
                || initialAgeMs < 0 || initialAgeMs > 31_536_000_000L
                || !Double.isFinite(bid) || !Double.isFinite(ask) || bid <= 0 || ask < bid || ask > 1e9)
            throw new IllegalArgumentException("Invalid CFD quote");
        this.brokerMillis = brokerMillis; this.bid = bid; this.ask = ask;
        this.receivedElapsed = receivedElapsed; this.initialAgeMs = initialAgeMs;
    }
    public long age(long elapsed) {
        return elapsed < receivedElapsed ? Long.MAX_VALUE : initialAgeMs + elapsed - receivedElapsed;
    }
    public boolean fresh(long elapsed) { return age(elapsed) <= FRESH_MS; }
    public boolean sameTick(CfdQuote other) {
        return other != null && brokerMillis == other.brokerMillis && bid == other.bid && ask == other.ask;
    }
}
