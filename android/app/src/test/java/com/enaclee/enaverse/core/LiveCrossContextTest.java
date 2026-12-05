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
}
