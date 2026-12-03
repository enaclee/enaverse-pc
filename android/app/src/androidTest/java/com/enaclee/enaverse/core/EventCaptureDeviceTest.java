package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.EventRecorder;
import com.enaclee.enaverse.data.EventCaptureReader;
import com.enaclee.enaverse.data.EventReplay;
import java.io.*;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
public class EventCaptureDeviceTest {
    @Test public void actualPrivateCaptureVerifiesOnlyAfterWriterCloses()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File dir=new File(c.getCacheDir(),"fixture-capture-"+UUID.randomUUID());
        EventRecorder r=null;
        try{
            r=EventRecorder.open(dir,"linear:BTCUSDT");
            assertTrue(r.matches("linear","orderbook.50.BTCUSDT"));assertFalse(r.matches("spot","orderbook.50.BTCUSDT"));
            r.offer(1000,1,1,"OPEN","");
            r.offer(1001,2,1,"FRAME","{\"topic\":\"orderbook.50.BTCUSDT\",\"type\":\"snapshot\",\"ts\":1000,\"data\":{\"s\":\"BTCUSDT\",\"u\":1,\"b\":[[\"100\",\"1\"]],\"a\":[[\"101\",\"1\"]]}}");
            r.offer(1002,3,1,"FRAME","{\"topic\":\"publicTrade.BTCUSDT\",\"data\":[]}");
            File f=dir.listFiles()[0];
            try{EventCaptureReader.verifyFile(dir,f.getName());fail("Active file accepted");}catch(IOException expected){}
            r.close();EventCaptureReader.Summary s=EventCaptureReader.verifyFile(dir,f.getName());
            assertEquals(3,s.written);assertEquals(2,s.frames);assertEquals(0,s.dropped);
            assertEquals(Long.valueOf(1),s.topics.get(FeedTelemetry.Topic.L50));assertEquals(Long.valueOf(1),s.topics.get(FeedTelemetry.Topic.TRADES));
            assertEquals(f.length(),s.bytes);assertEquals("STOPPED",s.reason);
            EventReplay.Result prefix=EventReplay.replayFile(dir,f.getName(),2);
            assertNotNull(prefix.l50);assertEquals(100,prefix.l50.bid,0);assertEquals(1,prefix.frames);assertEquals(0,prefix.tradeRows);assertEquals(s.sha256,prefix.archiveSha256);assertEquals(64,prefix.inputSha256.length());
            try{EventCaptureReader.resolve(dir,"../"+f.getName());fail();}catch(IOException expected){}
        }finally{if(r!=null)r.close();File[] entries=dir.listFiles();if(entries!=null)for(File f:entries)f.delete();dir.delete();}
    }
}
