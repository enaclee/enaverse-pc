package com.enaclee.enaverse.data;
import org.junit.Test;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import static org.junit.Assert.*;
public class EventRecorderTest {
    @Test public void capturesFramesAndStopsAtBound()throws Exception{
        File dir=Files.createTempDirectory("capture-fixture").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",4096,false);
            assertTrue(r.matches("linear","orderbook.50.BTCUSDT"));assertFalse(r.matches("spot","orderbook.50.BTCUSDT"));assertFalse(r.matches("linear","publicTrade.ETHUSDT"));
            r.offer(1,1,1,"OPEN","");for(int i=0;i<100;i++)r.offer(2+i,2+i,1,"FRAME","x".repeat(200));
            r.close();File file=dir.listFiles()[0];assertTrue(file.length()<=4096);
            try(DataInputStream d=new DataInputStream(new FileInputStream(file))){
                assertEquals(EventRecorder.MAGIC,d.readInt());assertEquals("linear:BTCUSDT",d.readUTF());assertTrue(d.readLong()>0);assertEquals(4096,d.readLong());
                long prev=0,count=0;int tag;
                while((tag=d.readUnsignedByte())==EventRecorder.RECORD){long seq=d.readLong();assertTrue(seq>prev);prev=seq;assertTrue(d.readLong()>0);assertTrue(d.readLong()>=0);assertEquals(1,d.readInt());assertFalse(d.readUTF().isEmpty());byte[] raw=new byte[d.readInt()];d.readFully(raw);count++;}
                assertEquals(EventRecorder.FOOTER,tag);long offered=d.readLong(),written=d.readLong(),dropped=d.readLong();assertEquals(count,written);assertEquals(offered,written+dropped);assertTrue(dropped>0);assertEquals("LIMIT",d.readUTF());byte[] sha=new byte[32];d.readFully(sha);assertEquals(-1,d.read());
            }
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void oversizedFrameLeavesExplicitSequenceGap()throws Exception{
        File dir=Files.createTempDirectory("capture-gap").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"linear:BTCUSDT",65536,false);
            r.offer(1,1,1,"OPEN","");r.offer(2,2,1,"FRAME","x".repeat(65537));r.offer(3,3,1,"FRAME","valid");r.close();
            try(DataInputStream d=new DataInputStream(new FileInputStream(dir.listFiles()[0]))){
                d.readInt();d.readUTF();d.readLong();d.readLong();
                for(long expected:new long[]{1,3}){assertEquals(1,d.readUnsignedByte());assertEquals(expected,d.readLong());d.readLong();d.readLong();d.readInt();d.readUTF();byte[] raw=new byte[d.readInt()];d.readFully(raw);}
                assertEquals(2,d.readUnsignedByte());assertEquals(3,d.readLong());assertEquals(2,d.readLong());assertEquals(1,d.readLong());
            }
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
    @Test public void recordsExactUnicodeAndHash()throws Exception{
        File dir=Files.createTempDirectory("capture-hash").toFile();
        try{
            EventRecorder r=new EventRecorder(dir,"spot:XAUTUSDT",65536,false);
            r.offer(123,456,2,"FRAME","{\"x\":\"汉字\"}");r.close();
            File f=dir.listFiles()[0];byte[] bytes=Files.readAllBytes(f.toPath());
            ByteArrayInputStream in=new ByteArrayInputStream(bytes);
            try(DataInputStream d=new DataInputStream(in)){
                d.readInt();d.readUTF();d.readLong();d.readLong();assertEquals(1,d.readUnsignedByte());assertEquals(1,d.readLong());assertEquals(123,d.readLong());assertEquals(456,d.readLong());assertEquals(2,d.readInt());assertEquals("FRAME",d.readUTF());byte[] raw=new byte[d.readInt()];d.readFully(raw);assertEquals("{\"x\":\"汉字\"}",new String(raw,java.nio.charset.StandardCharsets.UTF_8));assertEquals(2,d.readUnsignedByte());assertEquals(1,d.readLong());assertEquals(1,d.readLong());assertEquals(0,d.readLong());assertEquals("STOPPED",d.readUTF());int hashEnd=bytes.length-in.available();byte[] sha=new byte[32];d.readFully(sha);
                assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(java.util.Arrays.copyOf(bytes,hashEnd)),sha);assertEquals(-1,d.read());
            }
        }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
    }
}
