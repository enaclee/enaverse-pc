package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveMarketStateTest{
    static final long T=1800000000000L;
    static Market.Quote q(long at,double mid){return new Market.Quote(at,at,mid-.05,mid+.05,0);}
    @Test public void risingThenFallingChangesObservedDirection(){
        LiveMarketState s=new LiveMarketState();Market.Quote current=null;
        for(int i=0;i<=15;i++){current=q(T+i*1000,100+i*.2);s.quote(current,T+i*1000,i*1000);}
        assertEquals(LiveMarketState.Direction.UP,s.snapshot(current,T+15000,15000,false).window(5).direction);
        for(int i=16;i<=21;i++){current=q(T+i*1000,103-(i-15)*.3);s.quote(current,T+i*1000,i*1000);}
        assertEquals(LiveMarketState.Direction.DOWN,s.snapshot(current,T+21000,21000,false).window(5).direction);
        assertEquals(LiveMarketState.Direction.UNAVAILABLE,s.snapshot(current,T+25000,25000,false).window(5).direction);
    }
    @Test public void gapsRepeatedQuoteAndReconnect(){
        LiveMarketState s=new LiveMarketState();Market.Quote a=q(T,100),b=q(T+5000,105);
        s.quote(a,T,0);s.quote(a,T+1000,1000);s.quote(b,T+5000,5000);
        assertEquals(LiveMarketState.Direction.UNAVAILABLE,s.snapshot(b,T+5000,5000,false).window(5).direction);
        assertFalse(s.snapshot(b,T+5000,5000,true).freshQuote);s.reset();assertFalse(s.snapshot(b,T+5000,5000,false).freshQuote);
    }
    @Test public void tradeObservationsNotSyntheticZeros(){
        LiveMarketState s=new LiveMarketState();s.trade(T+1000,100,2,true,T+1000,1000);s.trade(T+2000,100,1,false,T+2000,2000);s.trade(T+4000,100,99,true,T+3000,3000);
        LiveMarketState.Window w=s.snapshot(null,T+3000,3000,false).window(5);
        assertTrue(w.tradeObserved);assertEquals(2,w.tradeCount);assertEquals(200,w.buyNotional,0);assertEquals(100,w.sellNotional,0);
        assertFalse(s.snapshot(null,T+3000,3000,true).window(5).tradeObserved);
        s.reset();assertFalse(s.snapshot(null,T+3000,3000,false).window(5).tradeObserved);
    }
    @Test public void spreadOverlapAndWallClockJump(){
        LiveMarketState s=new LiveMarketState();Market.Quote current=null;
        for(int i=0;i<=5;i++){current=q(T+i*1000,100+.005*i);s.quote(current,T+i*1000,i*1000);}
        assertEquals(LiveMarketState.Direction.WITHIN_SPREAD,s.snapshot(current,T+5000,5000,false).window(5).direction);
        current=q(T+60000,110);s.quote(current,T+60000,6000);
        assertEquals(LiveMarketState.Direction.UNAVAILABLE,s.snapshot(current,T+60000,6000,false).window(5).direction);
    }
}
