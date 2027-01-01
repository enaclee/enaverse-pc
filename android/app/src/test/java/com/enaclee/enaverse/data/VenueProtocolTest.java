package com.enaclee.enaverse.data;

import com.enaclee.enaverse.data.VenueProtocol.Frame;
import com.enaclee.enaverse.data.VenueProtocol.Source;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.zip.GZIPOutputStream;

import okio.ByteString;

import static com.enaclee.enaverse.data.VenueProtocol.Source.*;
import static org.junit.Assert.*;

/** Offline wire fixtures and deliberately malformed variants, never a market data source. */
public final class VenueProtocolTest {
    private static VenueProtocol spot(Source source) {
        return new VenueProtocol(source, "BTCUSDT", false);
    }

    private static VenueProtocol linear(Source source) {
        return new VenueProtocol(source, "BTCUSDT", true);
    }

    private static void trade(Frame frame, double price, long time, long id) {
        assertNotNull(frame);
        assertEquals(price, frame.price, 0);
        assertEquals(time, frame.exchangeMs);
        assertEquals(id, frame.id);
        assertNull(frame.reply);
    }

    @Test public void onlyDirectUsdtPairsAndSupportedMarkets() {
        for (String invalid : new String[]{null, "", "ETHUSD", "BTCUSDC", "usdt", "btcusdt",
                "USDTUSDT", "BTC-USDT", "BTC/USDT", "BTCUSDT-260626", "X@ethUSDT", "A".repeat(42)+"USDT"}) {
            assertFalse(VenueProtocol.supports(invalid));
            assertThrows(IllegalArgumentException.class, () -> new VenueProtocol(OKX, invalid, false));
        }
        assertTrue(VenueProtocol.supports("1000PEPEUSDT"));
        assertThrows(IllegalArgumentException.class, () -> linear(KRAKEN));
        assertEquals(8, VenueFeed.names(false).length);
        assertEquals(7, VenueFeed.names(true).length);
    }

    @Test public void binanceUsesMarketPathAndExecutionTime() throws Exception {
        assertEquals("wss://stream.binance.com/ws/btcusdt@aggTrade", spot(BINANCE).url);
        assertEquals("wss://fstream.binance.com/market/ws/btcusdt@aggTrade", linear(BINANCE).url);
        assertNull(spot(BINANCE).subscription(0));
        String raw = """
                {"e":"aggTrade","E":1798665378362,"s":"BTCUSDT","a":4187202689,
                 "p":"48410.79000000","T":1798665378361}
                """;
        trade(spot(BINANCE).parse(raw), 48410.79, 1798665378361L, 4187202689L);
        trade(linear(BINANCE).parse("""
                {"e":"aggTrade","E":1798665379409,"a":3661260216,"s":"BTCUSDT","p":"48389.80",
                 "T":1798665379259,"st":1}
                """), 48389.80, 1798665379259L, 3661260216L);
        assertNull(spot(BINANCE).parse(raw.replace("BTCUSDT","ETHUSDT")));
        assertNull(spot(BINANCE).parse(raw.replace("aggTrade","bookTicker")));
        assertSame(Frame.RETRY, spot(BINANCE).parse("{\"e\":\"serverShutdown\"}"));
    }

    @Test public void okxChecksBothInstrumentIdsAndPicksNewestValidRow() throws Exception {
        String raw = """
                {"arg":{"channel":"trades","instId":"BTC-USDT-SWAP"},"data":[
                 {"instId":"ETH-USDT-SWAP","tradeId":"9","px":"999","ts":"1798665379226"},
                 {"instId":"BTC-USDT-SWAP","tradeId":"3371854538","px":"48387.4","ts":"1798665379225"},
                 {"instId":"BTC-USDT-SWAP","tradeId":"3371854537","px":"48387.3","ts":"1798665379225"},
                 null,{"instId":"BTC-USDT-SWAP","tradeId":"9","px":"0","ts":"1798665379226"}]}
                """;
        trade(linear(OKX).parse(raw),48387.4,1798665379225L,3371854538L);
        assertNull(spot(OKX).parse(raw));
        assertNull(linear(OKX).parse(raw.replace("trades","tickers")));
        trade(spot(OKX).parse(raw.replace("-SWAP","")),48387.4,1798665379225L,3371854538L);
        assertSame(Frame.PONG, spot(OKX).parse("pong"));
        assertEquals("ping", spot(OKX).ping());
        assertSame(Frame.RETRY, linear(OKX).parse("{\"event\":\"error\",\"code\":\"50011\"}"));
    }

    @Test public void bitgetOnlyIncrementalUpdatesWithMatchingProduct() throws Exception {
        String raw = """
                {"action":"update","arg":{"instType":"USDT-FUTURES","channel":"trade","instId":"BTCUSDT"},
                 "data":[{"ts":"1798665378656","price":"48386.2","tradeId":"1522278420362051584"}],
                 "ts":1798665378657}
                """;
        trade(linear(BITGET).parse(raw),48386.2,1798665378656L,1522278420362051584L);
        assertNull(spot(BITGET).parse(raw));
        assertNull(linear(BITGET).parse(raw.replace("update","snapshot")));
        trade(spot(BITGET).parse(raw.replace("USDT-FUTURES","SPOT")),48386.2,1798665378656L,1522278420362051584L);
        assertSame(Frame.PONG, linear(BITGET).parse("pong"));
        assertNull(spot(BITGET).parse("{\"event\":\"subscribe\",\"arg\":{}}"));
    }

    @Test public void gateRejectsUnifiedCrossCurrencyAndInternalTrades() throws Exception {
        String cash = """
                {"channel":"spot.trades","event":"update","result":{"id":246105166,
                 "create_time_ms":"1798665379888.202000","currency_pair":"BTC_USDT",
                 "price":"48412.7","stock":"BTC","money":"USDT","trade_mode":0}}
                """;
        trade(spot(GATE).parse(cash),48412.7,1798665379888L,246105166);
        assertNull(spot(GATE).parse(cash.replace("\"BTC\"","\"ETH\"")));
        assertNull(spot(GATE).parse(cash.replace("\"USDT\"","\"USDC\"")));
        assertNull(spot(GATE).parse(cash.replace("mode\":0","mode\":1")));
        assertNull(spot(GATE).parse(cash.replace(".202000",".202x")));
        assertNull(linear(GATE).parse(cash));
        String future = """
                {"channel":"futures.trades","event":"update","result":[
                 {"id":963238067,"create_time_ms":1798665379852,"price":"48388","contract":"BTC_USDT"},
                 {"id":963238068,"create_time_ms":1798665379853,"price":"1","contract":"BTC_USDT","is_internal":true}]}
                """;
        trade(linear(GATE).parse(future),48388,1798665379852L,963238067);
        assertNull(linear(GATE).parse(future.replace("BTC_USDT","BTC_USDC")));
        assertEquals(1798665379, new JSONObject(linear(GATE).subscription(1798665379852L)).getLong("time"));
    }

    @Test public void kucoinUsesPushHandshakeMatchingTimeAndXbtOnlyForFutures() throws Exception {
        assertEquals("BTC-USDT",new JSONObject(spot(KUCOIN).subscription(0)).getString("symbol"));
        assertEquals("XBTUSDTM",new JSONObject(linear(KUCOIN).subscription(0)).getString("symbol"));
        assertEquals("ETHUSDTM",new JSONObject(new VenueProtocol(KUCOIN,"ETHUSDT",true)
                .subscription(0)).getString("symbol"));
        assertSame(Frame.WELCOME,spot(KUCOIN).parse("{\"message\":\"welcome\",\"pingInterval\":30000}"));
        assertEquals("ping",new JSONObject(spot(KUCOIN).ping()).getString("type"));
        assertSame(Frame.PONG,spot(KUCOIN).parse("{\"id\":\"2\",\"type\":\"pong\"}"));
        String cash = """
                {"T":"trade.SPOT","P":1768802538491160904,"d":{"M":1768802538480000000,
                 "p":"92525.6","s":"BTC-USDT","ti":"20631804219899904"}}
                """;
        trade(spot(KUCOIN).parse(cash),92525.6,1768802538480L,20631804219899904L);
        assertNull(linear(KUCOIN).parse(cash));
        assertNull(spot(KUCOIN).parse(cash.replace("1768802538480000000","1768802538480")));
        trade(linear(KUCOIN).parse("""
                {"T":"trade.FUTURES","d":{"p":"90551.8","s":"XBTUSDTM","ti":"1905973690439",
                 "M":1768218157097999999}}
                """),90551.8,1768218157097L,1905973690439L);
    }

    @Test public void kucoinBinaryWelcomeAndTradesAreValidatedLikeText() throws Exception {
        VenueProtocol cash=spot(KUCOIN);
        String welcome="{\"message\":\"welcome\",\"pingInterval\":30000}";
        assertSame(Frame.WELCOME,cash.parse(cash.text(ByteString.encodeUtf8(welcome))));
        assertSame(Frame.WELCOME,cash.parse(cash.text(gzip(welcome))));
        String payload="""
            {"T":"trade.SPOT","d":{"s":"BTC-USDT","M":1768802538480000000,"p":"92525.6","ti":"20631804219899904"}}
            """;
        trade(cash.parse(cash.text(gzip(payload))),92525.6,1768802538480L,20631804219899904L);
        assertNull(linear(KUCOIN).parse(linear(KUCOIN).text(gzip(payload))));
        assertThrows(IOException.class,()->cash.text(gzip("0".repeat(VenueProtocol.MAX_FRAME+1))));
    }

    @Test public void htxGzipSpotTradeIdAndPerpetualId() throws Exception {
        String cash = """
                {"ch":"market.btcusdt.trade.detail","ts":1798665351585,"tick":{"data":[
                 {"id":1970520931401766128421476275,"ts":1798665351583,"tradeId":103671835092,"price":48418.81}]}}
                """;
        trade(spot(HTX).parse(spot(HTX).text(gzip(cash))),48418.81,1798665351583L,103671835092L);
        assertNull(linear(HTX).parse(cash));
        trade(linear(HTX).parse("""
                {"ch":"market.BTC-USDT.trade.detail","tick":{"data":[
                 {"ts":1798665351580,"id":1001391886397570000,"price":48402.0}]}}
                """),48402,1798665351580L,1001391886397570000L);
        assertEquals("{\"pong\":1798665356529}",linear(HTX).parse("{\"ping\":1798665356529}").reply);
        assertNull(spot(HTX).parse("{\"ping\":\"-1\"}"));
        assertSame(Frame.REJECT,spot(HTX).parse("{\"status\":\"error\"}"));
    }

    @Test public void coinexMarketAndMethodMustMatch() throws Exception {
        String raw = """
                {"method":"deals.update","data":{"market":"BTCUSDT","deal_list":[
                 {"deal_id":1,"price":"0.001","created_at":1750000000000},
                 {"deal_id":2,"price":"1.2e-6","created_at":1750000000001}]}}
                """;
        for (VenueProtocol p : new VenueProtocol[]{spot(COINEX),linear(COINEX)}) {
            trade(p.parse(p.text(gzip(raw))),1.2e-6,1750000000001L,2);
            assertNull(p.parse(raw.replace("BTCUSDT","BTCUSDC")));
            assertNull(p.parse(raw.replace("deals.update","state.update")));
            assertSame(Frame.PONG,p.parse("{\"code\":0,\"data\":{\"result\":\"pong\"}}"));
            assertEquals("server.ping",new JSONObject(p.ping()).getString("method"));
        }
        assertTrue(spot(COINEX).url.endsWith("/spot"));
        assertTrue(linear(COINEX).url.endsWith("/futures"));
    }

    @Test public void krakenSpotRfc3339OnlyAndNoSnapshot() throws Exception {
        String raw = """
                {"channel":"trade","type":"update","data":[
                 {"symbol":"BTC/USDT","trade_id":12692880,"price":48385.3,"timestamp":"2026-12-30T21:18:10.433513Z"},
                 {"symbol":"BTC/USDT","trade_id":12692881,"price":48385.3,"timestamp":"2026-12-30T21:18:10.433513Z"}]}
                """;
        trade(spot(KRAKEN).parse(raw),48385.3,Instant.parse("2026-12-30T21:18:10.433Z").toEpochMilli(),12692881);
        assertNull(spot(KRAKEN).parse(raw.replace("BTC/USDT","BTC/USD")));
        assertNull(spot(KRAKEN).parse(raw.replace("update","snapshot")));
        assertNull(spot(KRAKEN).parse(raw.replace("433513Z","433513")));
        assertSame(Frame.REJECT,spot(KRAKEN).parse("{\"success\":false}"));
        assertFalse(new JSONObject(spot(KRAKEN).subscription(0)).getJSONObject("params").getBoolean("snapshot"));
    }

    @Test public void invalidPriceTimeAndIdentityAreNeverCoercedToAValidTrade() throws Exception {
        VenueProtocol p = spot(BINANCE);
        String raw = "{\"e\":\"aggTrade\",\"s\":\"BTCUSDT\",\"p\":\"7.5\",\"T\":\"1750000000000\",\"a\":\"11\"}";
        for (String bad : new String[]{"", "0", "NaN", "-1", "Infinity", "0x1p2", "1.5d", "1e700", "1e-700", "1".repeat(65)})
            assertNull(bad,p.parse(raw.replace("7.5",bad)));
        for (String bad : new String[]{"", "1750000000", "1750000000000000", "1750000000000x","1e12"})
            assertNull(bad,p.parse(raw.replace("1750000000000",bad)));
        for (String bad : new String[]{"", "x", "1.5", "-1", "9223372036854775808"})
            assertNull(bad,p.parse(raw.replace("11",bad)));
        assertNull(p.parse(raw + raw));
        assertNull(p.parse("[]"));
        assertNull(p.parse(null));
    }

    @Test public void frameLimitsApplyBothBeforeAndAfterInflation() throws Exception {
        String large = "x".repeat(VenueProtocol.MAX_FRAME + 1);
        assertNull(spot(HTX).parse(large));
        assertNull(spot(HTX).text(ByteString.encodeUtf8(large)));
        assertNull(spot(BINANCE).text(gzip("{}")));
        assertThrows(IOException.class, () -> spot(COINEX).text(gzip(large)));
        assertThrows(IOException.class, () -> spot(HTX).text(ByteString.of((byte)31,(byte)139)));
    }

    private static ByteString gzip(String value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(value.getBytes(StandardCharsets.UTF_8));
        }
        return ByteString.of(out.toByteArray());
    }
}
