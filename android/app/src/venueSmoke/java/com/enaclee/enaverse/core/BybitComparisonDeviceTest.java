package com.enaclee.enaverse.core;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;

import com.enaclee.enaverse.data.VenueHistoryFixture;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static com.enaclee.enaverse.core.FeedTelemetry.Outcome.APPLIED;
import static com.enaclee.enaverse.core.VenueMatrix.STEP_MS;
import static org.junit.Assert.*;

/** Offline replay through the real engine, sampler and hourly comparison archive. */
public class BybitComparisonDeviceTest {
    private static final String BTC="linear:BTCUSDT";
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Rule public final TemporaryFolder sandbox=new TemporaryFolder(app.getCacheDir());

    @Test public void onlyMatchedPublicExecutionReachesHistory() throws Exception {
        File root=sandbox.getRoot();
        String db=new File(root,"market.db").getAbsolutePath();
        long received=1_770_000_000_000L,event=received-37;
        try(Engine engine=new Engine(app,db,db+".evidence")){
            engine.quiesceForFinalSnapshot();
            long elapsed=SystemClock.elapsedRealtime();
            assertEquals(APPLIED,engine.trades(BTC,event-500,97,1,true,"unknown",false,received-500));
            assertNull(engine.latestBybitTrade(BTC,received-500,elapsed));
            specify(engine,"USDC",received-400,elapsed);
            assertTrue(engine.instrument(BTC).confirmed(received-400,elapsed));
            assertNull(engine.latestBybitTrade(BTC,received-400,elapsed));

            engine.connection("linear","fixture reset");
            specify(engine,"USDT",received-300,elapsed);
            assertEquals(APPLIED,engine.topBook(BTC,1,1,received-200,0,received-200,elapsed,
                    new double[][]{{101,1}},new double[][]{{103,1}}));
            assertEquals(APPLIED,engine.trades(BTC,event-100,103,10,true,"block",true,received-100));
            assertEquals(APPLIED,engine.trades("spot:BTCUSDT",event-90,104,1,true,"spot",false,received-90));
            assertNull(engine.latestBybitTrade(BTC,received-90,SystemClock.elapsedRealtime()));

            assertEquals(APPLIED,engine.trades(BTC,event,100,2,false,"public",false,received));
            assertEquals(APPLIED,engine.trades(BTC,event+10,105,20,true,"block-2",true,received+10));
            assertEquals(APPLIED,engine.trades("linear:ETHUSDT",event+20,106,1,true,"eth",false,received+20));
            VenueMatrix.Print ref=engine.latestBybitTrade(BTC,received+20,SystemClock.elapsedRealtime());
            assertNotNull(ref);
            assertEquals(100,ref.price,0);
            assertEquals(event,ref.at);
            assertEquals(received,ref.received);

            // Advance both clocks together to a sampling window without sleeping on the device.
            long mono=ref.elapsed+50;
            if(mono%STEP_MS>=1000)mono+=STEP_MS-mono%STEP_MS;
            long now=received+(mono-ref.elapsed);
            VenueMatrix matrix=new VenueMatrix(BTC,new String[]{"Binance","OKX"});
            matrix.trade("Binance",100.25,event+5,received+12,ref.elapsed+12);
            matrix.trade("OKX",98,event-2500,received,ref.elapsed);
            VenueMatrix.Frame paired=matrix.sample(ref,now,mono);
            assertTrue(paired.sample);
            assertEquals(1,paired.count);
            assertEquals(25,paired.rows.get(0).gapBps,1e-9);
            assertTrue(Double.isNaN(paired.rows.get(1).gapBps));
            VenueMatrix.Frame repeat=matrix.sample(ref,now+1,mono+1);
            assertFalse(repeat.sample);
            assertEquals(1,repeat.count);

            engine.markIngressGap("linear");
            assertNull(engine.latestBybitTrade(BTC,now+2,mono+2));
            engine.connection("linear","fixture reconnect");
            assertNull(engine.latestBybitTrade(BTC,now+3,mono+3));
            now+=STEP_MS;mono+=STEP_MS;
            matrix.trade("Binance",101,now,now,mono);
            VenueMatrix.Frame missing=matrix.sample(engine.latestBybitTrade(BTC,now,mono),now,mono);
            assertTrue(missing.sample);
            assertEquals(0,missing.count);
            assertTrue(Double.isNaN(missing.rows.get(0).gapBps));

            VenueHistoryFixture.append(root,"offline",paired,repeat,missing);
            File segment=new File(root,"venue-samples-v1/sample-"+paired.at/3600000+".jsonl");
            List<String> lines=Files.readAllLines(segment.toPath(),StandardCharsets.UTF_8);
            assertEquals(1,lines.size());
            JSONObject row=new JSONObject(lines.get(0));
            assertEquals(BTC,row.getString("market"));
            assertEquals("offline",row.getString("session"));
            assertEquals(paired.at,row.getLong("utc_ms"));
            JSONObject prices=row.getJSONObject("last_price_event_received");
            assertEquals(2,prices.length());
            assertPrint(prices.getJSONArray("Bybit"),100,event,received);
            assertPrint(prices.getJSONArray("Binance"),100.25,event+5,received+12);
        }
    }

    private static void assertPrint(JSONArray print,double price,long at,long received) throws Exception {
        assertEquals(price,print.getDouble(0),0);
        assertEquals(at,print.getLong(1));
        assertEquals(received,print.getLong(2));
    }

    private static void specify(Engine engine,String settle,long utc,long elapsed) throws Exception {
        JSONObject spec=new JSONObject().put("symbol","BTCUSDT").put("baseCoin","BTC").put("quoteCoin","USDT")
                .put("settleCoin",settle).put("contractType","LinearPerpetual").put("status","Trading")
                .put("priceFilter",new JSONObject().put("tickSize","0.1"))
                .put("lotSizeFilter",new JSONObject().put("qtyStep","0.001"));
        JSONObject data=new JSONObject().put("category","linear").put("list",new JSONArray().put(spec));
        engine.instrumentResult(BTC,InstrumentRegistry.parseExact("linear","BTCUSDT",data,utc,elapsed),
                InstrumentRegistry.Fetch.FOUND,utc);
    }
}
