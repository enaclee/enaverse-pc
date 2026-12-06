package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.FeedTelemetry;
import org.junit.Test;
import static org.junit.Assert.*;
public class BookRecoveryTest{
    @Test public void brokenDeltaRequiresSnapshotButIgnoredOldUpdateDoesNot(){
        FeedTelemetry.Batch b=new FeedTelemetry.Batch();b.add(FeedTelemetry.Outcome.IGNORED);
        assertFalse(BybitFeed.requiresSnapshotRecovery("orderbook.50.BTCUSDT",b));
        b.add(FeedTelemetry.Outcome.REJECTED);
        assertTrue(BybitFeed.requiresSnapshotRecovery("orderbook.50.BTCUSDT",b));
        assertFalse(BybitFeed.requiresSnapshotRecovery("publicTrade.BTCUSDT",b));
        b=new FeedTelemetry.Batch();b.malformed=true;
        assertTrue(BybitFeed.requiresSnapshotRecovery("orderbook.50.BTCUSDT",b));
        b=new FeedTelemetry.Batch();b.processingFailure=true;
        assertTrue(BybitFeed.requiresSnapshotRecovery("orderbook.50.BTCUSDT",b));
    }
}
