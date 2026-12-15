package com.enaclee.enaverse.core;

import java.util.Collections;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
import static com.enaclee.enaverse.core.FlowContext.Absorption.*;

public class FlowContextTest {
    private static final long T=1800000000000L;
    private static final long LEG=3*MIN,BLOCK=6*MIN;

    // Run actual quote and trade windows, including the excluded in-progress second.
    private static FlowContext.Snapshot sample(double slope,boolean earlyBuy,boolean lateBuy,int firstCount,
                                               int lastCount,boolean freshBook,long at){
        LiveMarketState live=new LiveMarketState();
        Market.Quote quote=null;
        for(int i=0;i<=15;i++){
            long time=T+i*1000;
            double mid=100+i*slope;
            quote=new Market.Quote(time,time,mid-.005,mid+.005,.4,1);
            live.quote(quote,time,i*1000);
            boolean late=i>=10;
            if((late&&i<10+lastCount)||(!late&&i<firstCount))
                live.trade(time,100,1,late?lateBuy:earlyBuy,time,i*1000);
        }
        live.trade(T+15000,100,500,!lateBuy,T+15000,15000);
        LiveMarketState.Snapshot s=live.snapshot(quote,T+15000,15000,false);
        LivePressure.Result p=LivePressure.assess(s,quote,freshBook?quote:null,null,T+15000,15000);
        return new FlowContext().observe(at,1,p,s,null,null,true);
    }

    @Test public void opposingPriceNeedsPersistentTwoPartFlowAndFreshWindows(){
        long at=T+15000;
        assertEquals(POSSIBLE_BUYS,sample(-.05,true,true,10,5,true,at).absorption);
        assertEquals(POSSIBLE_SELLS,sample(.05,false,false,10,5,true,at).absorption);
        assertEquals(NO_DIVERGENCE,sample(.05,true,true,10,5,true,at).absorption);
        assertEquals(NO_DIVERGENCE,sample(-.05,false,true,10,5,true,at).absorption);
        assertEquals(INSIDE_SPREAD,sample(0,true,true,10,5,true,at).absorption);
        assertEquals(SPARSE,sample(-.05,true,true,0,5,true,at).absorption);
        assertEquals(SPARSE,sample(-.05,true,true,10,4,true,at).absorption);
        assertEquals(UNAVAILABLE,sample(-.05,true,true,10,5,false,at).absorption);
        assertEquals(UNAVAILABLE,sample(-.05,true,true,10,5,true,at+1).absorption);
        FlowContext.Snapshot snap=sample(-.05,true,true,10,5,true,at);
        assertTrue(snap.fresh(at));assertFalse(snap.fresh(at-1));
        assertFalse(snap.fresh(at+AutoScalp.MAX_GAP+1));
        assertTrue(snap.brief().contains("возможно"));
    }

    private static LivePressure.Liquidity book(long at,double bidPrice,double bidQty,double askQty){
        return new LivePressure.Liquidity(at,new ChartTape.Level(bidPrice,bidQty,true),
                new ChartTape.Level(101,askQty,false));
    }
    private static FlowContext.Snapshot depth(FlowContext c,long at,long generation,LivePressure.Liquidity book){
        return c.observe(at,generation,null,null,null,book,true);
    }

    @Test public void quantityChangeRequiresUnchangedMaximumPriceAndAdvancingPublication()throws Exception{
        FlowContext c=new FlowContext();
        FlowContext.Snapshot a=depth(c,T,0,book(T,99,4,8));
        assertEquals("FIRST",a.json().getJSONObject("bid_max").getString("state"));
        FlowContext.Snapshot b=depth(c,T+5000,0,book(T+5000,99,5,4));
        assertEquals(25,b.json().getJSONObject("bid_max").getDouble("qty_change_pct"),1e-10);
        assertEquals(-50,b.json().getJSONObject("ask_max").getDouble("qty_change_pct"),1e-10);
        assertTrue(b.brief().contains("+25.0%"));
        assertEquals(T,b.previousDepthAt);
        FlowContext.Snapshot d=depth(c,T+10000,0,book(T+10000,98,1,8));
        JSONObject moved=d.json().getJSONObject("bid_max");
        assertEquals("PRICE_CHANGED",moved.getString("state"));assertFalse(moved.has("qty_change_pct"));
        assertEquals(100,d.json().getJSONObject("ask_max").getDouble("qty_change_pct"),1e-10);
        assertFalse(depth(c,T+10000,0,book(T+10000,98,9,10)).valid);
        assertEquals(-1,depth(c,T+10100,0,book(T+10000,98,9,10)).depthAt);
        assertEquals(-1,depth(c,T+15000,0,book(T+15000,98,9,10)).previousDepthAt);
        // Earlier snapshots remain immutable when later samples arrive.
        assertEquals("FIRST",a.json().getJSONObject("bid_max").getString("state"));
    }

    @Test public void staleFutureBlockedCrossedAndGenerationChangesCannotBridgeLevels()throws Exception{
        FlowContext c=new FlowContext();
        depth(c,T,0,book(T,99,1,2));
        assertEquals(-1,depth(c,T+5000,1,book(T+5000,99,2,2)).previousDepthAt);
        assertEquals(-1,depth(c,T+10000,1,book(T+7999,99,1,1)).depthAt);
        assertEquals(-1,depth(c,T+15000,1,book(T+15001,99,1,1)).depthAt);
        assertEquals(-1,depth(c,T+20000,1,book(T+20000,102,1,1)).depthAt);
        assertEquals(-1,depth(c,T+25000,1,book(T+25000,99,1,1)).previousDepthAt);
        assertEquals(-1,depth(c,T+35000,1,book(T+35000,99,1,1)).previousDepthAt);
        FlowContext.Snapshot paused=c.observe(T+40000,1,null,null,null,book(T+40000,99,2,2),false);
        assertFalse(paused.fresh(T+40000));assertFalse(paused.valid);assertEquals(-1,paused.depthAt);
        assertEquals(-1,depth(c,T+45000,1,book(T+45000,99,2,2)).previousDepthAt);
        FlowContext.Snapshot malformed=depth(c,T+50000,1,book(T+50000,99,Double.NaN,3));
        assertEquals("MISSING",malformed.json().getJSONObject("bid_max").getString("state"));
        assertEquals(50,malformed.json().getJSONObject("ask_max").getDouble("qty_change_pct"),0);
    }

    private static LiveCrossContext.Snapshot pair(long t,String symbol,double s,double p,long skew){
        LiveCrossContext.Pair pair=new LiveCrossContext.Pair("spot:"+symbol,"linear:"+symbol,
                LiveCrossContext.PairStatus.AVAILABLE,0,s,p,skew);
        return new LiveCrossContext.Snapshot(t,t-t%MIN,pair,0,0,0,0,0,Collections.emptyList());
    }
    private static JSONObject add(FlowContext c,long t,String symbol,double s,double p,long skew,long generation)throws Exception{
        return c.observe(t,generation,null,null,pair(t,symbol,s,p,skew),null,true).json().getJSONObject("lag_3m");
    }
    private static JSONObject lag(FlowContext c,long t,double s,double p)throws Exception{
        return add(c,t,"BTCUSDT",s,p,10,1);
    }

    @Test public void pairedLagDoesNotReuseClosesAndHasAMatchedDenominator()throws Exception{
        FlowContext c=new FlowContext();
        assertEquals(0,T%BLOCK);
        for(int i=0;i<FlowContext.MAX_BLOCKS+2;i++){
            long base=T+BLOCK*i;
            assertEquals(Math.min(i,FlowContext.MAX_BLOCKS),lag(c,base+LEG,i,i+1).getInt("blocks"));
            // Five second resampling and overlapping three-minute returns add no new evidence.
            lag(c,base+LEG+5000,i,i+1);
            lag(c,base+LEG+MIN,-700,700);
            JSONObject r=lag(c,base+BLOCK,-i,i*2);
            assertEquals(Math.min(i+1,FlowContext.MAX_BLOCKS),r.getInt("blocks"));
            assertEquals(r.getInt("blocks"),lag(c,base+BLOCK+5000,-i,i*2).getInt("blocks"));
            if(i+1<FlowContext.MIN_BLOCKS){
                assertTrue(r.isNull("difference_r"));assertEquals("COLLECTING",r.getString("state"));
            }else{
                assertEquals("OBSERVED",r.getString("state"));
                assertEquals(1,r.getDouble("spot_then_perp_r"),1e-9);
                assertEquals(-1,r.getDouble("perp_then_spot_r"),1e-9);
                assertEquals(2,r.getDouble("difference_r"),1e-9);
            }
        }
        long end=T+(FlowContext.MAX_BLOCKS+2)*BLOCK;
        assertEquals("STALE",lag(c,end+BLOCK+MIN,1,1).getString("state"));
        assertEquals(0,lag(c,end+FlowContext.MAX_BLOCKS*BLOCK,1,1).getInt("blocks"));
    }

    @Test public void revisionsMissingLegsAndBadPairCannotManufactureLagPairs()throws Exception{
        FlowContext c=new FlowContext();
        lag(c,T+LEG,1,2);lag(c,T+LEG+5000,2,3);
        assertEquals(0,lag(c,T+BLOCK,1,2).getInt("blocks"));
        lag(c,T+BLOCK+LEG,1,2);
        assertEquals(1,lag(c,T+2*BLOCK,1,2).getInt("blocks"));
        assertEquals(0,lag(c,T+2*BLOCK+5000,1,3).getInt("blocks"));
        assertEquals(0,lag(c,T+2*BLOCK+10000,1,2).getInt("blocks"));
        lag(c,T+2*BLOCK+LEG,2,2);
        assertEquals(0,lag(c,T+4*BLOCK,1,1).getInt("blocks"));
        assertEquals("UNAVAILABLE",lag(c,T+4*BLOCK+LEG,Double.NaN,2).getString("state"));
        assertEquals(0,lag(c,T+5*BLOCK,1,2).getInt("blocks"));
        assertEquals("UNAVAILABLE",add(c,T+5*BLOCK+LEG,"BTCUSDT",1,2,2001,1).getString("state"));
        assertEquals(0,lag(c,T+6*BLOCK,1,2).getInt("blocks"));
        lag(c,T+6*BLOCK+LEG,1,2);
        assertEquals(0,add(c,T+7*BLOCK,"ETHUSDT",1,2,1,1).getInt("blocks"));
        lag(c,T+7*BLOCK+LEG,1,2);
        assertEquals(0,add(c,T+8*BLOCK,"BTCUSDT",1,2,1,2).getInt("blocks"));
    }

    @Test public void zeroVarianceIsUnknownRatherThanIndependence()throws Exception{
        FlowContext c=new FlowContext();JSONObject r=null;
        for(int i=0;i<FlowContext.MIN_BLOCKS;i++){
            lag(c,T+BLOCK*i+LEG,i,2);
            r=lag(c,T+BLOCK*(i+1),i,i);
        }
        assertEquals("NO_VARIATION",r.getString("state"));
        assertTrue(r.isNull("spot_then_perp_r"));assertTrue(r.isNull("perp_then_spot_r"));
        assertTrue(r.isNull("difference_r"));
    }
}
