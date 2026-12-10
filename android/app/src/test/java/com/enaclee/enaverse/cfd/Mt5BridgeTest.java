package com.enaclee.enaverse.cfd;

import org.junit.Test;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.Assert.*;

public class Mt5BridgeTest {
    private static final String TOKEN=new String(new char[64]).replace('\0','a');
    private static String hello(String token){return "ENA1\t"+token+"\tBroker-Demo\tXAUUSD.s\tDEMO\tLIVE_TERMINAL\t2";}
    private static void rejected(String value) throws Exception {
        try{Mt5Protocol.hello(value,TOKEN,"Broker-Demo",true);fail("Should reject identity");}catch(IOException expected){}
    }
    @Test public void exactIdentityAndSourceModeRequired() throws Exception {
        assertEquals(2,Mt5Protocol.hello(hello(TOKEN),TOKEN,"Broker-Demo",true));
        rejected(hello(TOKEN).replace("XAUUSD.s","XAUUSDT"));rejected(hello(TOKEN).replace("XAUUSD.s","xauusd.s"));
        rejected(hello(TOKEN).replace("DEMO","REAL"));rejected(hello(TOKEN).replace("LIVE_TERMINAL","TESTER"));
        rejected(hello(TOKEN).replace("Broker-Demo","Other-Demo"));rejected(hello(TOKEN.substring(1)+"b"));
        rejected(hello(TOKEN)+"\textra");rejected(hello(TOKEN).replace("\t2","\t99"));
    }
    @Test public void noCodeOrDelimiterInServer() {
        assertTrue(Mt5Protocol.validServer("Bybit-Live 1"));
        for(String s:new String[]{"", "server\nQ", "server\tX", "a\"b", " a", "a/../b"})assertFalse(s,Mt5Protocol.validServer(s));
    }
    @Test public void quoteRejectsNonFiniteCrossedNegativeAndWrongSequence() throws Exception {
        for(String row:new String[]{"Q\t1\t1000\tNaN\t2\t0","Q\t1\t1000\t1\tInfinity\t0",
                "Q\t1\t1000\t2\t1\t0","Q\t1\t1000\t0\t1\t0","Q\t2\t1000\t1\t2\t0",
                "Q\t1\t1000\t1\t2\t-1","Q\t1\t-1\t1\t2\t0","Q\t01\t1000\t1\t2\t0"}) {
            try{Mt5Protocol.quote(row,1,100,150);fail(row);}catch(IOException expected){}
        }
    }
    @Test public void transportDelayIsAddedAndLateReplyRejected() throws Exception {
        CfdQuote q=Mt5Protocol.quote("Q\t1\t1000\t10\t11\t300",1,100,600);
        assertEquals(800,q.age(600));assertTrue(q.fresh(1800));assertFalse(q.fresh(1801));assertFalse(q.fresh(599));
        try{Mt5Protocol.quote("Q\t1\t1000\t10\t11\t0",1,0,1501);fail();}catch(IOException expected){}
    }
    @Test public void repeatedOldQuoteNeverBecomesFresh() throws Exception {
        AtomicLong time=new AtomicLong(100);Mt5Bridge b=new Mt5Bridge("Broker-Demo",true,time::get);
        b.accept(new CfdQuote(1000,10,11,100,0),0);
        time.set(2201);b.accept(new CfdQuote(1000,10,11,2201,0),0);
        assertFalse(b.snapshot().quote.fresh(2201));assertEquals(1,b.snapshot().points.size());assertEquals(1,b.snapshot().duplicates);
        time.set(2300);b.accept(new CfdQuote(1001,10,11,2300,0),0);
        assertTrue(b.snapshot().quote.fresh(2300));assertEquals(2,b.snapshot().accepted);
    }
    @Test public void backwardBrokerTimeRejectedWithoutReplacingQuote() throws Exception {
        Mt5Bridge b=new Mt5Bridge("Broker-Demo",true,()->100);
        b.accept(new CfdQuote(2000,10,11,100,0),0);
        try{b.accept(new CfdQuote(1999,10,11,100,0),0);fail();}catch(IOException expected){}
        assertEquals(2000,b.snapshot().quote.brokerMillis);
    }
    @Test public void staleInputsDoNotPaintAndBufferBounded() throws Exception {
        AtomicLong time=new AtomicLong();Mt5Bridge b=new Mt5Bridge("Broker-Demo",true,time::get);
        b.accept(new CfdQuote(100,10,11,0,9000),0);assertTrue(b.snapshot().points.isEmpty());
        for(int i=1;i<=1000;i++){time.set(i*300L);b.accept(new CfdQuote(100+i,10,11,time.get(),0),0);}
        assertEquals(Mt5Bridge.CAPACITY,b.snapshot().points.size());
        try{b.snapshot().points.clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void malformedAndOversizedFramesAreBounded() throws Exception {
        for(String text:new String[]{"Q\r\n","Q\u0000\n","Q\u0080\n",new String(new char[513]).replace('\0','a')+"\n"}) {
            try{Mt5Protocol.readLine(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),()->0);fail();}catch(IOException expected){}
        }
        assertEquals("Q\t1",Mt5Protocol.readLine(new ByteArrayInputStream("Q\t1\n".getBytes(StandardCharsets.US_ASCII)),()->0));
    }
    @Test public void stalledMessageHasDeadline() throws Exception {
        AtomicLong time=new AtomicLong();
        try{Mt5Protocol.readLine(new ByteArrayInputStream("abcdef\n".getBytes(StandardCharsets.US_ASCII)),()->time.addAndGet(1000));fail();}catch(IOException expected){}
    }
    @Test public void realLoopbackAuthenticatesQuotesDisconnectsAndCloses() throws Exception {
        Mt5Protocol.Clock clock=()->System.nanoTime()/1_000_000;Mt5Bridge b=new Mt5Bridge("Broker-Demo",true,clock);
        try {
            b.start();await(()->b.snapshot().port>0);
            try(Socket peer=new Socket("127.0.0.1",b.snapshot().port)) {
                peer.setSoTimeout(2000);Mt5Protocol.writeLine(peer.getOutputStream(),hello(b.pairingToken()));
                String p=Mt5Protocol.readLine(peer.getInputStream(),clock);assertEquals("P\t1",p);
                Mt5Protocol.writeLine(peer.getOutputStream(),"Q\t1\t2000\t100\t101\t0");
                await(()->b.snapshot().accepted==1);assertTrue(b.snapshot().fresh);
            }
            await(()->!b.snapshot().connected);assertFalse(b.snapshot().fresh);
            try(Socket peer=new Socket("127.0.0.1",b.snapshot().port)) {
                peer.setSoTimeout(2000);Mt5Protocol.writeLine(peer.getOutputStream(),hello(TOKEN));
                assertEquals(-1,peer.getInputStream().read());
            }
            assertEquals(1,b.snapshot().accepted);
        }finally{b.close();assertTrue(b.awaitStopped(3000));}
    }
    @Test public void eachSessionHasNewPairingToken() {
        Mt5Bridge a=new Mt5Bridge("Broker-Demo",true,()->0),b=new Mt5Bridge("Broker-Demo",true,()->0);
        assertTrue(a.pairingToken().matches("[0-9a-f]{64}"));assertNotEquals(a.pairingToken(),b.pairingToken());
    }
    private static void await(java.util.function.BooleanSupplier condition) throws Exception {
        long end=System.nanoTime()+3_000_000_000L;while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(10);assertTrue(condition.getAsBoolean());
    }
}
