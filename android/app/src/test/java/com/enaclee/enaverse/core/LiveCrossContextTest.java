package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;
public class LiveCrossContextTest{
    static final long T=1800000000000L,E=10000;
    private static LiveCrossContext.Input input(String asset,String category,String symbol,String base,String contract,double mid,long quoteAt,double ret,boolean blocked)throws Exception{
        boolean linear=category.equals("linear");Market m=new Market(asset,category,symbol,linear);
        JSONObject row=new JSONObject().put("symbol",symbol).put("baseCoin",base).put("quoteCoin","USDT").put("status","Trading")
            .put("priceFilter",new JSONObject().put("tickSize","0.01")).put("lotSizeFilter",linear?new JSONObject().put("qtyStep","0.001"):new JSONObject().put("basePrecision","0.001").put("quotePrecision","0.01"));
        if(linear)row.put("settleCoin","USDT").put("contractType",contract).put("launchTime",Long.toString(T-MIN)).put("deliveryTime","0");
        JSONObject response=new JSONObject().put("category",category).put("list",new JSONArray().put(row));
        InstrumentRegistry reg=new InstrumentRegistry();reg.update(InstrumentRegistry.parseExact(category,symbol,response,T,E),InstrumentRegistry.Fetch.FOUND,T);
        return new LiveCrossContext.Input(m,new Quote(quoteAt,quoteAt,mid-.01,mid+.01,0),reg.view(),ret,blocked);
    }
    @Test public void exactAlignedBasisAndExcludedOwnAsset()throws Exception{
        Map<String,LiveCrossContext.Input> inputs=new LinkedHashMap<>();
        for(String a:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE"))for(String category:Arrays.asList("spot","linear")){
            LiveCrossContext.Input i=input(a,category,a+"USDT",a,"LinearPerpetual",category.equals("spot")?100:101,T,a.equals("ETH")?-2:2,false);inputs.put(i.market.id,i);
        }
        LiveCrossContext.Snapshot x=LiveCrossContext.capture(inputs.get("spot:BTCUSDT").market,inputs,T,E);
        assertEquals(LiveCrossContext.PairStatus.AVAILABLE,x.pair.status);assertEquals(100,x.pair.basisBps,1e-8);
        assertEquals(5,x.breadthExpected);assertEquals(5,x.breadthObserved);assertEquals(4,x.up);assertEquals(1,x.down);assertEquals(.6,x.breadth,1e-8);
    }
    @Test public void noBasisOnUnalignedBlockedOrDifferentInstrument()throws Exception{
        Map<String,LiveCrossContext.Input> a=new HashMap<>();
        LiveCrossContext.Input s=input("GOLD","spot","XAUTUSDT","XAUT","",100,T,2,false);a.put(s.market.id,s);
        LiveCrossContext.Input p=input("GOLD","linear","XAUTUSDT","XAUT","LinearPerpetual",101,T-2500,2,false);a.put(p.market.id,p);
        assertEquals(LiveCrossContext.PairStatus.QUOTE_NOT_ALIGNED,LiveCrossContext.capture(s.market,a,T,E).pair.status);
        p=input("GOLD","linear","XAUTUSDT","XAU","LinearPerpetual",101,T,2,false);a.put(p.market.id,p);
        assertEquals(LiveCrossContext.PairStatus.INCOMPATIBLE_SPEC,LiveCrossContext.capture(s.market,a,T,E).pair.status);
        p=input("GOLD","linear","XAUTUSDT","XAUT","LinearFutures",101,T,2,false);a.put(p.market.id,p);
        assertEquals(LiveCrossContext.PairStatus.INCOMPATIBLE_SPEC,LiveCrossContext.capture(s.market,a,T,E).pair.status);
        p=input("GOLD","linear","XAUTUSDT","XAUT","LinearPerpetual",101,T,2,true);a.put(p.market.id,p);
        assertEquals(LiveCrossContext.PairStatus.METADATA_UNCONFIRMED,LiveCrossContext.capture(s.market,a,T,E).pair.status);
        a.remove(p.market.id);assertEquals(LiveCrossContext.PairStatus.MISSING_PAIR,LiveCrossContext.capture(s.market,a,T,E).pair.status);
    }
    @Test public void latestClosedReturnNeverFallsBackOrFillsGap(){
        NavigableMap<Long,Bar> bars=new TreeMap<>();
        for(int i=4;i>=1;i--)bars.put(T-i*MIN,new Bar(T-i*MIN,100,105,99,100+i,1));
        assertEquals(bps(101,104),LiveCrossContext.return3(bars,T),1e-8);
        assertTrue(Double.isNaN(LiveCrossContext.return3(bars,T+MIN)));
        bars.remove(T-2*MIN);assertTrue(Double.isNaN(LiveCrossContext.return3(bars,T)));
    }
    @Test public void activePairsKeepConfirmedLegWhenCounterpartMissingOrBlocked()throws Exception{
        for(Market m:Market.activeDefaults()){
            boolean spot=m.category.equals("spot");
            String other=spot?"linear":"spot";
            LiveCrossContext.Input own=input(m.asset,m.category,m.symbol,m.asset,"LinearPerpetual",100,T,2,false);
            Map<String,LiveCrossContext.Input> group=new HashMap<>();group.put(m.id,own);
            LiveCrossContext.Pair p=LiveCrossContext.capture(m,group,T,E).pair;
            assertEquals(LiveCrossContext.PairStatus.MISSING_PAIR,p.status);
            assertEquals(2,spot?p.spotReturn3:p.perpetualReturn3,0);
            assertTrue(Double.isNaN(spot?p.perpetualReturn3:p.spotReturn3));
            LiveCrossContext.Input blocked=input(m.asset,other,m.symbol,m.asset,"LinearPerpetual",101,T,3,true);
            group.put(blocked.market.id,blocked);
            p=LiveCrossContext.capture(m,group,T,E).pair;
            assertEquals(LiveCrossContext.PairStatus.METADATA_UNCONFIRMED,p.status);
            assertTrue(Double.isNaN(p.basisBps));
            assertEquals(2,spot?p.spotReturn3:p.perpetualReturn3,0);
            assertTrue(Double.isNaN(spot?p.perpetualReturn3:p.spotReturn3));
        }
    }
    @Test public void quoteAndClosedMinuteExpireIndependentlyAtDisplayTime()throws Exception{
        LiveCrossContext.Input spot=input("BTC","spot","BTCUSDT","BTC","",100,T-2000,2,false);
        LiveCrossContext.Input perp=input("BTC","linear","BTCUSDT","BTC","LinearPerpetual",101,T,Double.NaN,false);
        Map<String,LiveCrossContext.Input> group=new HashMap<>();group.put(spot.market.id,spot);group.put(perp.market.id,perp);
        LiveCrossContext.Snapshot x=LiveCrossContext.capture(perp.market,group,T,E);
        assertEquals(LiveCrossContext.PairStatus.AVAILABLE,x.pair.status);
        String fresh=com.enaclee.enaverse.ui.MarketPresentation.crossContext(x,T+3000);
        assertTrue(fresh.contains("Базис mid: +100.00"));
        assertTrue(fresh.contains("spot +2.00 б.п. / perpetual —"));
        String expired=com.enaclee.enaverse.ui.MarketPresentation.crossContext(x,T+3001);
        assertTrue(expired.contains("снимок устарел"));
        assertFalse(expired.contains("100.00"));
        String rolled=com.enaclee.enaverse.ui.MarketPresentation.crossContext(x,T+MIN);
        assertFalse(rolled.contains("2.00"));
        assertFalse(rolled.contains("рост"));
        assertFalse(x.basisFresh(T-1));assertTrue(x.basisFresh(T+3000));assertFalse(x.basisFresh(T+3001));
        assertTrue(x.currentClose(T+MIN-1));assertFalse(x.currentClose(T+MIN));assertFalse(x.currentClose(T-1));
        assertEquals(2,x.pair.spotReturn3,0);assertTrue(Double.isNaN(x.pair.perpetualReturn3));
        Quote old=new Quote(T,0,T,E-4900,0,0,0,99,101,0,1);
        group.put(spot.market.id,new LiveCrossContext.Input(spot.market,old,spot.instrument,2,false));
        x=LiveCrossContext.capture(spot.market,group,T,E);
        assertTrue(x.basisFresh(T+100));assertFalse(x.basisFresh(T+101));
    }
    @Test public void mismatchedKeysCannotRelabelAnEntirePair()throws Exception{
        Map<String,LiveCrossContext.Input> wrong=new HashMap<>();
        for(String category:Arrays.asList("spot","linear"))wrong.put(category+":BTCUSDT",input("ETH",category,"ETHUSDT","ETH","LinearPerpetual",100,T,2,false));
        LiveCrossContext.Pair p=LiveCrossContext.capture(new Market("BTC","spot","BTCUSDT",false),wrong,T,E).pair;
        assertEquals(LiveCrossContext.PairStatus.INCOMPATIBLE_SPEC,p.status);
        assertTrue(Double.isNaN(p.basisBps));assertTrue(Double.isNaN(p.spotReturn3));assertTrue(Double.isNaN(p.perpetualReturn3));
    }
    @Test public void disputedOrMissingCloseRemovesOnlyAffectedVotes()throws Exception{
        NavigableMap<Long,Bar> bars=new TreeMap<>();
        for(int i=4;i>=1;i--)bars.put(T-i*MIN,new Bar(T-i*MIN,100,105,99,100+i,1));
        for(int i=1;i<=4;i++)assertTrue(Double.isNaN(LiveCrossContext.return3(bars,new TreeSet<>(Collections.singleton(T-i*MIN)),T)));
        assertEquals(bps(101,104),LiveCrossContext.return3(bars,new TreeSet<>(Arrays.asList(T-5*MIN,T)),T),0);
        Map<String,LiveCrossContext.Input> group=new HashMap<>();
        for(Market m:Market.activeDefaults())group.put(m.id,input(m.asset,m.category,m.symbol,m.asset,"LinearPerpetual",100,T-6000,m.id.equals("spot:SOLUSDT")?Double.NaN:1,false));
        Market selected=group.get("spot:BTCUSDT").market;
        LiveCrossContext.Snapshot x=LiveCrossContext.capture(selected,group,T,E);
        assertEquals(LiveCrossContext.PairStatus.QUOTE_UNAVAILABLE,x.pair.status);
        assertEquals(4,x.breadthObserved);assertEquals(1,x.breadth,0);
        group.remove("spot:ETHUSDT");
        x=LiveCrossContext.capture(selected,group,T,E);
        assertEquals(3,x.breadthObserved);assertTrue(Double.isNaN(x.breadth));
    }
}
