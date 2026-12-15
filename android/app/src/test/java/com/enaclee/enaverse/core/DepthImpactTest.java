package com.enaclee.enaverse.core;

import static org.junit.Assert.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class DepthImpactTest {
    private static final long T=1_800_000_000_000L,E=10000;
    private static Market.Quote book(Book book){
        return book.apply(true,1,1,T,T-5,T,E,
            new double[][]{{98,200},{99,10}},new double[][]{{102,100},{100,12.5}});
    }

    @Test public void walkUsesOnlyRemainderAtLastLevelAndComparesWithSameSide()throws Exception{
        Book b=new Book();
        Market.Quote q=book(b);
        DepthImpact.Result r=b.impact(T,E,q,true);
        assertEquals(DepthImpact.State.OK,r.state);
        assertTrue(r.current(T,E));
        assertEquals(10_000,r.notional,0);
        double ask=10000/(12.5+8750d/102),bid=10000/(10+9010d/98);
        assertEquals(ask,r.buy.vwap,1e-10);
        assertEquals(bid,r.sell.vwap,1e-10);
        assertEquals((ask-100)/100*10000,r.buy.bps,1e-10);
        assertEquals((99-bid)/99*10000,r.sell.bps,1e-10);
        assertEquals(2,r.buy.levels);assertEquals(2,r.sell.levels);
        assertEquals(102,r.buy.edge,0);assertEquals(98,r.sell.edge,0);
        assertEquals(10000,r.buy.covered,0);assertTrue(r.sell.complete);
        JSONObject saved=new JSONObject(r.json().toString());
        assertEquals(ask,saved.getJSONObject("buy").getDouble("vwap"),1e-10);
        assertEquals(1,saved.getLong("update_id"));
    }

    @Test public void exactSingleLevelAndDeltaNeverMutateCachedResult(){
        Book b=new Book();
        Market.Quote q=book(b);
        DepthImpact.Result before=b.impact(T,E,q,true);
        q=b.apply(false,2,2,T+1,0,T+1,E+1,new double[][]{{99,125}},new double[][]{{100,100}});
        DepthImpact.Result now=b.impact(T+1,E+1,q,true);
        assertEquals(0,now.buy.bps,0);assertEquals(0,now.sell.bps,0);
        assertEquals(1,now.buy.levels);assertEquals(1,now.sell.levels);
        assertTrue(before.buy.bps>0);assertTrue(before.sell.bps>0);
        q=b.apply(false,3,3,T+2,0,T+2,E+2,new double[0][],new double[][]{{100,0}});
        assertEquals(102,b.impact(T+2,E+2,q,true).buy.best,0);
        assertEquals(100,now.buy.best,0);
        b.reset();
        assertEquals(DepthImpact.State.MISSING,b.impact(T+2,E+2,q,true).state);
    }

    @Test public void partialSideHasNoExtrapolatedPriceOrZeroSubstitute()throws Exception{
        Book b=new Book();
        Market.Quote q=b.apply(true,1,T,T,new double[][]{{99,50}},new double[][]{{100,200}});
        DepthImpact.Result r=b.impact(T,E,q,true);
        assertEquals(DepthImpact.State.PARTIAL,r.state);
        assertTrue(r.current(T,E));assertTrue(r.buy.complete);assertFalse(r.sell.complete);
        assertEquals(4950,r.sell.covered,0);assertEquals(1,r.sell.levels);
        assertTrue(Double.isNaN(r.sell.vwap));assertTrue(Double.isNaN(r.sell.bps));
        JSONObject out=r.json().getJSONObject("sell");
        assertTrue(out.isNull("vwap"));assertTrue(out.isNull("bps_from_best"));
        assertEquals(4950,out.getDouble("covered_usdt"),0);
    }

    @Test public void unconfirmedConflictingAndStaleSnapshotsAreExplicit()throws Exception{
        Book b=new Book();Market.Quote q=book(b);
        assertEquals(DepthImpact.State.BLOCKED,b.impact(T,E,q,false).state);
        assertEquals(DepthImpact.State.MISSING,b.impact(T,E,null,true).state);
        Market.Quote changed=new Market.Quote(T+1,T+1,99,101,0,1);
        assertEquals(DepthImpact.State.CONFLICT,b.impact(T+1,E+1,changed,true).state);
        Market.Quote same=new Market.Quote(T+1,T+1,99,100,0,1);
        DepthImpact.Result r=b.impact(T+1,E+1,same,true);
        assertTrue(r.current(T+1,E+1));assertFalse(r.current(T,E));
        assertTrue(r.current(T+1995,E+1995));assertFalse(r.current(T+1996,E+1996));
        assertFalse(r.current(T+1,E+2001));assertFalse(r.current(T+1,E-1));
        assertEquals(DepthImpact.State.STALE,b.impact(T+1,E+2001,q,true).state);
        DepthImpact.Result expired=b.impact(T+10_000,E+10_000,null,true);
        assertEquals(DepthImpact.State.STALE,expired.state);
        assertFalse(expired.current(T,E));
        assertTrue(expired.json().getJSONObject("buy").isNull("covered_usdt"));
        q=b.apply(true,2,T+2000,T,new double[][]{{99,300}},new double[][]{{100,200}});
        assertEquals(DepthImpact.State.STALE,b.impact(T,E,q,true).state);
    }

    @Test public void neverUsesHiddenLevelAndRejectsInvalidArithmetic(){
        Book b=new Book();
        double[][] asks=new double[51][2];
        for(int i=0;i<51;i++)asks[i]=new double[]{100+i,i==50?1000:1};
        Market.Quote q=b.apply(true,1,T,T,new double[][]{{99,200}},asks);
        DepthImpact.Result limit=b.impact(T,E,q,true);
        assertEquals(DepthImpact.State.PARTIAL,limit.state);
        assertEquals(50,limit.buy.levels);assertEquals(149,limit.buy.edge,0);
        assertEquals(6225,limit.buy.covered,0);
        q=b.apply(true,2,T,T,new double[][]{{100,200}},new double[][]{{100,200}});
        assertEquals(DepthImpact.State.INVALID,b.impact(T,E,q,true).state);
        q=b.apply(true,3,T,T,new double[][]{{99,200}},new double[][]{{Double.MAX_VALUE,2}});
        assertEquals(DepthImpact.State.INVALID,b.impact(T,E,q,true).state);
    }

    @Test public void onlyConfirmedUsdtInstrumentsAreSupported()throws Exception{
        for(String category:new String[]{"spot","linear"}){
            for(String quote:new String[]{"USDT","USDC"}){
                JSONObject x=new JSONObject().put("symbol","BTC"+quote).put("baseCoin","BTC").put("quoteCoin",quote)
                    .put("status","Trading").put("settleCoin",quote).put("contractType","LinearPerpetual")
                    .put("priceFilter",new JSONObject().put("tickSize","0.1"))
                    .put("lotSizeFilter",new JSONObject().put("basePrecision","0.001").put("qtyStep","0.001"));
                JSONObject data=new JSONObject().put("category",category).put("list",new JSONArray().put(x));
                InstrumentRegistry meta=new InstrumentRegistry();
                assertFalse(DepthImpact.supported(meta.view(),T,E));
                meta.update(InstrumentRegistry.parseExact(category,"BTC"+quote,data,T,E),InstrumentRegistry.Fetch.FOUND,T);
                assertEquals(quote.equals("USDT"),DepthImpact.supported(meta.view(),T,E));
                assertFalse(DepthImpact.supported(meta.view(),T,E+InstrumentRegistry.TTL_MS+1));
            }
        }
    }
}
