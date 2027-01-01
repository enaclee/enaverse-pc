package com.enaclee.enaverse.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import okio.ByteString;

/** Exact USDT public trades only. A subscription belongs to exactly one market and instrument. */
final class VenueProtocol {
    enum Source {
        BINANCE("Binance"), OKX("OKX"), BITGET("Bitget"), GATE("Gate"),
        KUCOIN("KuCoin"), HTX("HTX"), COINEX("CoinEx"), KRAKEN("Kraken");

        final String name;
        Source(String name) { this.name = name; }
        boolean supports(boolean linear) { return !linear || this != KRAKEN; }
    }

    // Only the base is variable. A date, slash, injected stream or a different quote is invalid.
    private static final Pattern USDT = Pattern.compile("[A-Z0-9]{1,41}USDT");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?");
    static final int MAX_FRAME = 256 * 1024;
    final Source source;
    final String url;
    private final String base, instrument, category, topic;
    private final boolean linear;

    static boolean supports(String symbol) {
        return symbol != null && USDT.matcher(symbol).matches() && !symbol.equals("USDTUSDT");
    }

    VenueProtocol(Source source, String symbol, boolean linear) {
        if (!supports(symbol) || !source.supports(linear)) throw new IllegalArgumentException("USDT market");
        this.source = source;
        this.linear = linear;
        base = symbol.substring(0, symbol.length() - 4);
        String lower = symbol.toLowerCase(Locale.ROOT);
        url = switch (source) {
            case BINANCE -> (linear ? "wss://fstream.binance.com/market/ws/" : "wss://stream.binance.com/ws/")
                    + lower + "@aggTrade";
            case OKX -> "wss://ws.okx.com/ws/v5/public";
            case BITGET -> "wss://ws.bitget.com/v2/ws/public";
            case GATE -> linear ? "wss://fx-ws.gateio.ws/v4/ws/usdt" : "wss://api.gateio.ws/ws/v4/";
            case KUCOIN -> linear ? "wss://x-push-futures.kucoin.com" : "wss://x-push-spot.kucoin.com";
            case HTX -> linear ? "wss://api.hbdm.com/linear-swap-ws" : "wss://api.huobi.pro/ws";
            case COINEX -> linear ? "wss://socket.coinex.com/v2/futures" : "wss://socket.coinex.com/v2/spot";
            case KRAKEN -> "wss://ws.kraken.com/v2";
        };
        instrument = switch (source) {
            case OKX -> base + (linear ? "-USDT-SWAP" : "-USDT");
            case GATE -> base + "_USDT";
            case KUCOIN -> linear ? (base.equals("BTC") ? "XBT" : base) + "USDTM" : base + "-USDT";
            case HTX -> linear ? base + "-USDT" : lower;
            case KRAKEN -> base + "/USDT";
            default -> symbol;
        };
        category = !linear ? "SPOT" : source == Source.BITGET ? "USDT-FUTURES" : "FUTURES";
        topic = switch (source) {
            case OKX -> "trades";
            case GATE -> linear ? "futures.trades" : "spot.trades";
            case HTX -> "market." + instrument + ".trade.detail";
            case KUCOIN -> "trade." + category;
            default -> "trade";
        };
    }

    /** All interpolated identifiers are derived from the validated base above. Binance subscribes by URL. */
    String subscription(long utc) {
        return switch (source) {
            case BINANCE -> null;
            case OKX, BITGET -> "{\"op\":\"subscribe\",\"args\":[{\"channel\":\"" + topic
                    + "\",\"instId\":\"" + instrument + "\""
                    + (source == Source.BITGET ? ",\"instType\":\"" + category + "\"" : "") + "}]}";
            case GATE -> "{\"time\":" + utc / 1000 + ",\"channel\":\"" + topic
                    + "\",\"event\":\"subscribe\",\"payload\":[\"" + instrument + "\"]}";
            case KUCOIN -> "{\"id\":\"1\",\"action\":\"SUBSCRIBE\",\"channel\":\"trade\",\"tradeType\":\""
                    + category + "\",\"symbol\":\"" + instrument + "\"}";
            case HTX -> "{\"id\":\"1\",\"sub\":\"" + topic + "\"}";
            case COINEX -> "{\"id\":1,\"method\":\"deals.subscribe\",\"params\":{\"market_list\":[\""
                    + instrument + "\"]}}";
            case KRAKEN -> "{\"method\":\"subscribe\",\"params\":{\"channel\":\"trade\",\"snapshot\":false,"
                    + "\"symbol\":[\"" + instrument + "\"]}}";
        };
    }

    /** Application-level heartbeats in addition to OkHttp's WebSocket control frames. */
    String ping() {
        return switch (source) {
            case OKX, BITGET -> "ping";
            case KUCOIN -> "{\"id\":\"2\",\"type\":\"ping\"}";
            case COINEX -> "{\"id\":2,\"method\":\"server.ping\",\"params\":{}}";
            default -> null;
        };
    }

    /** Accept plain or gzip binary JSON for HTX, CoinEx and KuCoin. Limit expanded bytes as well. */
    String text(ByteString raw) throws IOException {
        if (raw.size() > MAX_FRAME || (source != Source.HTX && source != Source.COINEX && source != Source.KUCOIN)) return null;
        if (raw.size() < 2 || raw.getByte(0) != (byte)0x1f || raw.getByte(1) != (byte)0x8b) return raw.utf8();
        try (GZIPInputStream input = new GZIPInputStream(new ByteArrayInputStream(raw.toByteArray()))) {
            ByteArrayOutputStream decoded = new ByteArrayOutputStream();
            byte[] chunk = new byte[2048];
            for (int n; (n = input.read(chunk)) != -1;) {
                if (decoded.size() + n > MAX_FRAME) throw new IOException("Oversized venue frame");
                decoded.write(chunk, 0, n);
            }
            return new String(decoded.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static final class Frame {
        static final Frame REJECT = new Frame(0, 0, 0, null);
        static final Frame PONG = new Frame(0, 0, 0, null);
        static final Frame WELCOME = new Frame(0, 0, 0, null);
        static final Frame RETRY = new Frame(0, 0, 0, null);
        final double price;
        final long exchangeMs, id;
        final String reply;
        Frame(double price, long exchangeMs, long id, String reply) {
            this.price = price;
            this.exchangeMs = exchangeMs;
            this.id = id;
            this.reply = reply;
        }

        boolean newerThan(Frame other) {
            if (other == null || exchangeMs > other.exchangeMs) return true;
            return exchangeMs == other.exchangeMs && id > other.id;
        }
    }

    /** Acknowledgements and unrelated frames never advance the last trade's timestamp. */
    Frame parse(String raw) throws JSONException {
        if (raw == null || raw.length() > MAX_FRAME) return null;
        if ("pong".equals(raw) && (source == Source.OKX || source == Source.BITGET)) return Frame.PONG;
        JSONTokener reader = new JSONTokener(raw);
        Object value = reader.nextValue();
        if (!(value instanceof JSONObject event) || reader.nextClean() != 0) return null;
        if (!event.isNull("error") || "error".equals(event.optString("event"))
                || "error".equals(event.optString("status")) || Boolean.FALSE.equals(event.opt("success"))
                || "false".equals(event.optString("result")) || event.has("code") && !"0".equals(event.optString("code"))) {
            String code = event.optString("code");
            return "429".equals(code) || "50011".equals(code) || "50013".equals(code)
                    || "60023".equals(code) ? Frame.RETRY : Frame.REJECT;
        }
        switch (source) {
            case BINANCE:
                if ("serverShutdown".equals(event.optString("e"))) return Frame.RETRY;
                if (!"aggTrade".equals(event.optString("e")) || !instrument.equals(event.optString("s"))) return null;
                return trade(event, "p", "T", "a");
            case OKX:
            case BITGET:
                JSONObject arg = event.optJSONObject("arg");
                if (arg == null || !topic.equals(arg.optString("channel"))
                        || !instrument.equals(arg.optString("instId")) || event.has("event")) return null;
                if (source == Source.BITGET && (!category.equals(arg.optString("instType"))
                        || !"update".equals(event.optString("action")))) return null;
                return latest(event.optJSONArray("data"));
            case GATE:
                if (!topic.equals(event.optString("channel")) || !"update".equals(event.optString("event"))) return null;
                if (linear) return latest(event.optJSONArray("result"));
                JSONObject row = event.optJSONObject("result");
                // Gate unified books can carry a different actual base or quote.
                if (row == null || !instrument.equals(row.optString("currency_pair"))
                        || row.has("stock") && !base.equals(row.optString("stock"))
                        || row.has("money") && !"USDT".equals(row.optString("money"))
                        || row.has("trade_mode") && !"0".equals(row.optString("trade_mode"))) return null;
                return trade(row, "price", "create_time_ms", "id");
            case KUCOIN:
                if ("welcome".equals(event.optString("message")) || "welcome".equals(event.optString("type"))) return Frame.WELCOME;
                if ("pong".equals(event.optString("type"))) return Frame.PONG;
                JSONObject d = event.optJSONObject("d");
                if (!topic.equals(event.optString("T")) || d == null || !instrument.equals(d.optString("s"))) return null;
                return trade(d, "p", "M", "ti");
            case HTX:
                if (event.has("ping")) {
                    long ping = number(event.optString("ping"));
                    return ping > 0 ? new Frame(0, 0, 0, "{\"pong\":" + ping + "}") : null;
                }
                JSONObject tick = event.optJSONObject("tick");
                if (!topic.equals(event.optString("ch")) || tick == null) return null;
                return latest(tick.optJSONArray("data"));
            case COINEX:
                JSONObject data = event.optJSONObject("data");
                if (data == null) return null;
                if ("pong".equals(data.optString("result"))) return Frame.PONG;
                if (!"deals.update".equals(event.optString("method")) || !instrument.equals(data.optString("market"))) return null;
                return latest(data.optJSONArray("deal_list"));
            case KRAKEN:
                if (!topic.equals(event.optString("channel")) || !"update".equals(event.optString("type"))) return null;
                return latest(event.optJSONArray("data"));
            default:
                return null;
        }
    }

    // Some venues send newest first. Other venues send oldest first. Break millisecond ties by trade ID.
    private Frame latest(JSONArray rows) {
        if (rows == null) return null;
        Frame newest = null;
        for (int i = 0; i < rows.length(); ++i) {
            JSONObject item = rows.optJSONObject(i);
            if (item == null) continue;
            Frame next = switch (source) {
                case OKX -> instrument.equals(item.optString("instId")) ? trade(item, "px", "ts", "tradeId") : null;
                case BITGET -> trade(item, "price", "ts", "tradeId");
                case GATE -> instrument.equals(item.optString("contract"))
                        && (!item.has("is_internal") || "false".equals(item.optString("is_internal")))
                        ? trade(item, "price", "create_time_ms", "id") : null;
                case HTX -> trade(item, "price", "ts", linear ? "id" : "tradeId");
                case COINEX -> trade(item, "price", "created_at", "deal_id");
                case KRAKEN -> instrument.equals(item.optString("symbol"))
                        ? trade(item, "price", "timestamp", "trade_id") : null;
                default -> null;
            };
            if (next != null && next.newerThan(newest)) newest = next;
        }
        return newest;
    }

    private Frame trade(JSONObject item, String priceKey, String timeKey, String idKey) {
        String when = item.optString(timeKey);
        long ms;
        if (source == Source.KRAKEN) {
            try { ms = Instant.parse(when).toEpochMilli(); }
            catch (DateTimeParseException | ArithmeticException e) { return null; }
        } else {
            // Gate spot returns a decimal string with fractional milliseconds. KuCoin M is nanoseconds.
            if (source == Source.GATE && !linear && when.indexOf('.') >= 0) {
                int dot = when.indexOf('.');
                if (dot == 0 || !digits(when, dot + 1)) return null;
                when = when.substring(0, dot);
            }
            ms = number(when);
            if (source == Source.KUCOIN) ms /= 1_000_000L;
        }
        if (ms < 1_000_000_000_000L || ms >= 10_000_000_000_000L) return null;
        String p = item.optString(priceKey);
        if (p.length() > 64 || !DECIMAL.matcher(p).matches()) return null;
        double price = Double.parseDouble(p);
        if (!(price > 0) || !Double.isFinite(price)) return null;
        long id = number(item.optString(idKey));
        return id < 0 ? null : new Frame(price, ms, id, null);
    }

    private static boolean digits(String value, int start) {
        if (start >= value.length()) return false;
        for (int i = start; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static long number(String value) {
        if (value.length() > 19 || !digits(value, 0)) return -1;
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { return -1; }
    }
}
