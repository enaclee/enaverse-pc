package com.enaclee.enaverse.data;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
public class EventCaptureReaderTest {
    private static EventCaptureReader.Summary verify(byte[] bytes)throws IOException{return EventCaptureReader.verify(new ByteArrayInputStream(bytes));}
    private static void rejected(byte[] bytes)throws Exception{try{verify(bytes);fail("Invalid archive accepted");}catch(IOException expected){}}
    @Test public void verifiesCompleteCaptureAndRejectsDamage()throws Exception{
        File dir=Files.createTempDirectory("capture-reader").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            r.offer(1,1,1,"OPEN","");r.offer(2,2,1,"FRAME","x".repeat(65537));
            r.offer(3,3,1,"FRAME","{\"topic\":\"publicTrade.BTCUSDT\",\"data\":[]}");r.close();
            File f=dir.listFiles()[0];byte[] bytes=Files.readAllBytes(f.toPath());EventCaptureReader.Summary s=verify(bytes);
            assertEquals(3,s.offered);assertEquals(2,s.written);assertEquals(1,s.dropped);assertEquals(1,s.frames);assertEquals(bytes.length,s.bytes);assertEquals(Long.valueOf(1),s.topics.get(com.enaclee.enaverse.core.FeedTelemetry.Topic.TRADES));assertEquals(Long.valueOf(0),s.topics.get(com.enaclee.enaverse.core.FeedTelemetry.Topic.L50));
            assertEquals(s.sha256,EventCaptureReader.verifyFile(dir,f.getName()).sha256);
            rejected(Arrays.copyOf(bytes,bytes.length-1));rejected(Arrays.copyOf(bytes,bytes.length+1));byte[] bad=bytes.clone();bad[bad.length-1]^=1;rejected(bad);
            try{EventCaptureReader.resolve(dir,"../escape.enc");fail();}catch(IOException expected){}
            // Change the terminal count, then recompute SHA: invariant must still fail.
            bad=bytes.clone();int reasonBytes=7;int footer=bad.length-32-2-reasonBytes-24-1;bad[footer+8]^=1;
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(bad,bad.length-32));System.arraycopy(hash,0,bad,bad.length-32,32);rejected(bad);
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void validChecksumDoesNotAuthorizeAnotherMarket()throws Exception{
        File dir=Files.createTempDirectory("capture-scope").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"spot:XAUTUSDT",65536,false);
            r.offer(1,1,1,"FRAME","{\"topic\":\"publicTrade.BTCUSDT\",\"data\":[]}");r.close();
            rejected(Files.readAllBytes(dir.listFiles()[0].toPath()));
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
}
