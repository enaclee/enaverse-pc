package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class LivePressureTest {
    private static final long T=1800000000000L;
    private static Market.Quote q(long at,double mid,double imbalance,int depth){return new Market.Quote(at,at,mid-.05,mid+.05,imbalance,depth);}
    @Test public void risingAndReversalWithinSameMinute(){
        LiveMarketState s=new LiveMarketState();Market.Quote current=null;
        for(int i=0;i<=6;i++){current=q(T+i*1000,100+i*.2,.6,1);s.quote(current,T+i*1000,i*1000);
            s.trade(T+i*1000,100,2,true,T+i*1000,i*1000);}
        LivePressure.Result buy=LivePressure.assess(s.snapshot(current,T+6000,6000,false),current,current,null,T+6000,6000);
        assertEquals(LivePressure.State.BUY_PRESSURE,buy.state);
        assertEquals(1,buy.delta5,1e-8);assertTrue(buy.microprice>current.mid());
        for(int i=7;i<=13;i++){current=q(T+i*1000,101.2-(i-6)*.3,-.6,1);s.quote(current,T+i*1000,i*1000);
            s.trade(T+i*1000,100,2,false,T+i*1000,i*1000);}
        LivePressure.Result sell=LivePressure.assess(s.snapshot(current,T+13000,13000,false),current,current,null,T+13000,13000);
        assertEquals(LivePressure.State.SELL_PRESSURE,sell.state);assertEquals(-1,sell.delta5,1e-8);
        assertEquals(LivePressure.State.NO_DATA,LivePressure.assess(s.snapshot(current,T+16000,16000,false),current,current,null,T+16000,16000).state);
    }
    @Test public void actualLiquidityExpiresAndCannotCrossMarket(){
        Book book=new Book();ChartTape tape=new ChartTape();tape.select("linear:BTCUSDT");
        book.apply(true,1,T,T,new double[][]{{100,2},{99,9}},new double[][]{{101,3},{102,8}});
        tape.book("linear:BTCUSDT",book.levels(T,0),T);
        ChartTape.Snapshot snap=tape.snapshot("linear:BTCUSDT",T);
        LivePressure.Liquidity levels=LivePressure.liquidity(snap,"linear:BTCUSDT",T);
        assertNotNull(levels);assertEquals(99,levels.bid.price,0);assertEquals(102,levels.ask.price,0);
        LivePressure.Liquidity direct=LivePressure.liquidity(book.levels(T,0),T,0);
        assertNotNull(direct);assertEquals(levels.bid.price,direct.bid.price,0);assertEquals(levels.ask.price,direct.ask.price,0);
        assertNull(LivePressure.liquidity(book.levels(T,0),T+2001,2001));
        assertNull(LivePressure.liquidity(snap,"spot:BTCUSDT",T));assertNull(LivePressure.liquidity(snap,"linear:BTCUSDT",T+2001));
    }
    @Test public void queueAndPriceDisagreementNotForecast(){
        LiveMarketState s=new LiveMarketState();Market.Quote current=null;
        for(int i=0;i<=6;i++){current=q(T+i*1000,100-i*.2,.7,1);s.quote(current,T+i*1000,i*1000);s.trade(T+i*1000,100,2,true,T+i*1000,i*1000);}
        LiveMarketState.Snapshot ss=s.snapshot(current,T+6000,6000,false);
        assertEquals(LivePressure.State.DIVERGENCE,LivePressure.assess(ss,current,current,null,T+6000,6000).state);
        Market.Quote depth=q(T+6000,current.mid(),.9,50);
        LivePressure.Result wrong=LivePressure.assess(ss,current,depth,null,T+6000,6000);
        assertEquals(LivePressure.State.WARMING,wrong.state);assertTrue(Double.isNaN(wrong.microprice));
        assertEquals(LivePressure.State.NO_DATA,LivePressure.assess(s.snapshot(current,T+6000,6000,true),current,current,null,T+6000,6000).state);
        assertEquals(LivePressure.State.WARMING,LivePressure.assess(ss,current,q(T+1000,100,.9,1),null,T+6000,6000).state);
    }
}
