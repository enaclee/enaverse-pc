package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import java.io.*;
import java.nio.file.Files;
import org.junit.Test;
import static org.junit.Assert.*;
public class EventReplayTest {
    private static final long T=1800000000000L;
    private static String book(String type,long u,double bid){
        return "{\"topic\":\"orderbook.50.BTCUSDT\",\"type\":\""+type+"\",\"ts\":"+T+",\"data\":{\"s\":\"BTCUSDT\",\"u\":"+u+",\"seq\":"+u+",\"b\":[[\""+bid+"\",\"1\"]],\"a\":[[\"102\",\"1\"]]}}";
    }
    private static String trade(long t){return "{\"topic\":\"publicTrade.BTCUSDT\",\"data\":[{\"s\":\"BTCUSDT\",\"T\":"+t+",\"p\":\"101\",\"v\":\"2\",\"S\":\"Buy\",\"i\":\"trade1\"}]}";}
    private static EventReplay.Result replay(File dir,long seq)throws Exception{return EventReplay.replayFile(dir,dir.listFiles()[0].getName(),seq);}
    @Test public void prefixNeverUsesFutureAndGapRequiresNewSnapshot()throws Exception{
        File dir=Files.createTempDirectory("prefix-replay").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            r.offer(T,1,1,"OPEN","");r.offer(T,2,1,"FRAME",book("snapshot",1,100));r.offer(T+1,3,1,"FRAME",trade(T));
            r.offer(T+2,4,1,"FRAME","x".repeat(65537));r.offer(T+3,5,1,"FRAME",book("delta",2,101));r.offer(T+4,6,1,"FRAME",book("snapshot",3,101));
            r.offer(T+5,7,1,"STOP_CHANNEL","");r.close();
            EventReplay.Result a=replay(dir,2);assertNotNull(a.l50);assertEquals(100,a.l50.bid,0);assertEquals(0,a.tradeRows);assertEquals(0,a.gaps);
            EventReplay.Result b=replay(dir,3);assertEquals(1,b.tradeRows);assertEquals(202,b.buyNotional,0);assertEquals(FeatureFrame.Quality.PARTIAL,b.microFeatures.get("profile.poc").quality);assertEquals(1,b.observedFlowMinutes);assertEquals(1,b.partialFlowMinutes);assertEquals(0,b.settledFlowMinutes);assertEquals(100,b.l50.bid,0);
            try{replay(dir,4);fail();}catch(IOException expected){}
            EventReplay.Result c=replay(dir,5);assertNull(c.l50);assertEquals(1,c.gaps);assertEquals(0,c.buyNotional,0);
            assertEquals(101,replay(dir,6).l50.bid,0);assertNull(replay(dir,7).l50);
            assertEquals(a.archiveSha256,replay(dir,6).archiveSha256);assertNotEquals(a.inputSha256,replay(dir,6).inputSha256);
            File other=Files.createTempDirectory("prefix-independent").toFile();
            try{
                EventRecorder alternate=new EventRecorder(other,"linear:BTCUSDT",65536,false);
                alternate.offer(T,1,1,"OPEN","");alternate.offer(T,2,1,"FRAME",book("snapshot",1,100));alternate.offer(T+1,3,1,"FRAME",book("snapshot",2,99));alternate.close();
                EventReplay.Result same=replay(other,2);assertEquals(a.inputSha256,same.inputSha256);assertEquals(a.snapshotSha256,same.snapshotSha256);assertEquals(a.microFeatures.sha256,same.microFeatures.sha256);assertEquals(a.snapshotSha256,replay(dir,2).snapshotSha256);assertNotEquals(a.archiveSha256,same.archiveSha256);assertEquals(a.l50.bid,same.l50.bid,0);
            }finally{for(File f:other.listFiles())f.delete();other.delete();}
            byte[] data=Files.readAllBytes(dir.listFiles()[0].toPath());data[data.length-1]^=1;
            try{EventReplay.replay(new ByteArrayInputStream(data),2);fail("Corrupt suffix accepted");}catch(IOException expected){}
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void tickerDeltaAndDuplicateTradesNeverUseFutureObservation()throws Exception{
        File dir=Files.createTempDirectory("prefix-ticker").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            r.offer(T,1,1,"FRAME","{\"topic\":\"tickers.BTCUSDT\",\"type\":\"delta\",\"ts\":"+T+",\"data\":{\"markPrice\":\"99\"}}");
            r.offer(T+1,2,1,"FRAME","{\"topic\":\"tickers.BTCUSDT\",\"type\":\"snapshot\",\"ts\":"+T+",\"data\":{\"symbol\":\"BTCUSDT\",\"markPrice\":\"100\",\"indexPrice\":\"101\"}}");
            r.offer(T+2,3,1,"FRAME","{\"topic\":\"tickers.BTCUSDT\",\"type\":\"delta\",\"ts\":"+(T+2)+",\"data\":{\"markPrice\":\"102\"}}");
            r.offer(T+3,4,1,"FRAME",trade(T));r.offer(T+4,5,1,"FRAME",trade(T));r.offer(T+5,6,1,"FRAME",trade(T+6));
            r.offer(T+6,7,1,"FRAME","{\"topic\":\"kline.1.BTCUSDT\",\"ts\":"+(T+6)+",\"data\":[]}");r.close();
            assertEquals(DerivativeState.Quality.NOT_OBSERVED,replay(dir,1).derivatives.get(DerivativeState.Field.MARK).quality);
            assertEquals(100,replay(dir,2).derivatives.get(DerivativeState.Field.MARK).value,0);
            EventReplay.Result result=replay(dir,7);assertEquals(102,result.derivatives.get(DerivativeState.Field.MARK).value,0);
            assertEquals(101,result.derivatives.get(DerivativeState.Field.INDEX).value,0);
            assertEquals(T+1,result.derivatives.get(DerivativeState.Field.INDEX).receivedAt);
            assertEquals(1,result.tradeRows);assertEquals(202,result.buyNotional,0);assertEquals(0,result.unsupportedFrames);assertEquals(1,result.rejected);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void liveApplicationEvidenceIsSeparateAndPrefixBounded()throws Exception{
        File dir=Files.createTempDirectory("prefix-application").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            long frame=r.offer(T,1,1,"FRAME",book("snapshot",1,100));assertEquals(1,frame);
            r.offer(T+1,2,1,"APPLY_RESULT",frame+" 1 0 0 0 0");r.close();
            assertEquals(0,replay(dir,1).applicationResults);
            EventReplay.Result b=replay(dir,2);assertEquals(1,b.applicationResults);assertEquals(1,b.recordedApplied);assertNotNull(b.l50);
            assertEquals(1,EventCaptureReader.verifyFile(dir,dir.listFiles()[0].getName()).applicationResults);
            File bad=Files.createTempDirectory("unpaired-application").toFile();
            try{
                EventRecorder x=new EventRecorder(bad,"linear:BTCUSDT",65536,false);
                x.offer(T,1,1,"APPLY_RESULT","1 1 0 0 0 0");x.close();
                try{replay(bad,1);fail("Unpaired live result accepted");}catch(IOException expected){}
            }finally{for(File f:bad.listFiles())f.delete();bad.delete();}
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void confirmedCandlesAndLiquidationsArePrefixBounded()throws Exception{
        File dir=Files.createTempDirectory("prefix-m1-liq").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            String base="{\"topic\":\"kline.1.BTCUSDT\",\"ts\":"+T+",\"data\":[{\"start\":"+(T-Market.MIN)+",\"open\":\"100\",\"high\":\"102\",\"low\":\"99\",\"close\":\"101\",\"volume\":\"2\",\"confirm\":true}]}";
            r.offer(T,1,1,"FRAME",base.replace("true","false"));
            r.offer(T,2,1,"FRAME",base);r.offer(T,3,1,"FRAME",base);
            r.offer(T+1,4,1,"FRAME",base.replace("\"close\":\"101\"","\"close\":\"102\""));
            r.offer(T+2,5,1,"FRAME","{\"topic\":\"allLiquidation.BTCUSDT\",\"data\":[{\"s\":\"BTCUSDT\",\"T\":"+T+",\"S\":\"Buy\",\"v\":\"2\",\"p\":\"100\"}]}");
            r.close();
            assertTrue(replay(dir,1).closedBars.isEmpty());
            assertEquals(101,replay(dir,2).closedBars.lastEntry().getValue().c,0);
            assertEquals(1,replay(dir,3).closedBars.size());
            assertTrue(replay(dir,4).closedBars.isEmpty());assertEquals(1,replay(dir,4).candleConflicts);
            assertNull(replay(dir,4).liquidations);assertEquals(200,replay(dir,5).liquidations.longs,0);assertTrue(replay(dir,5).liquidations.partial);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void acceptedObservedPrefixMatchesDirectBookAndFlowArithmetic()throws Exception{
        File dir=Files.createTempDirectory("prefix-direct").toFile();
        try{
            EventRecorder recorder=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            recorder.offer(T,1,1,"FRAME",book("snapshot",1,100));recorder.offer(T+1,2,1,"FRAME",trade(T));recorder.offer(T+2,3,1,"FRAME",trade(T));recorder.close();
            Book direct=new Book();Market.Quote quote=direct.apply(true,1,1,T,0,T,1,new double[][]{{100,1}},new double[][]{{102,1}});
            OrderFlow flow=new OrderFlow();assertTrue(flow.add(T,101,2,true,"trade1",false,T+1));assertFalse(flow.add(T,101,2,true,"trade1",false,T+2));
            EventReplay.Result replay=replay(dir,3);assertNotNull(quote);assertNotNull(replay.quote);
            assertEquals(quote.bid,replay.quote.bid,0);assertEquals(quote.ask,replay.quote.ask,0);
            assertEquals(flow.snapshot(T+2).get(0).buy,replay.buyNotional,0);assertEquals(1,replay.tradeRows);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void malformedBookAndClockReversalFailClosed()throws Exception{
        File dir=Files.createTempDirectory("prefix-malformed").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            r.offer(T,1,1,"FRAME",book("snapshot",1,100));r.offer(T+1,2,1,"FRAME",book("delta",2,103));
            r.offer(T+2,3,1,"FRAME",book("delta",3,101));r.offer(T+3,4,1,"FRAME",book("snapshot",4,101));
            r.offer(T+2,5,1,"FRAME",book("delta",5,100));r.close();
            assertNotNull(replay(dir,1).l50);assertNull(replay(dir,2).l50);assertNull(replay(dir,3).l50);assertNotNull(replay(dir,4).l50);assertNull(replay(dir,5).l50);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
}
