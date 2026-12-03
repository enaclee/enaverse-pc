package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class CrossFeaturesTest {
    private static InstrumentRegistry.View instrument(Market market,String base,String contract,long now,long delivery)throws Exception{
        JSONObject spec=new JSONObject().put("symbol",market.symbol).put("baseCoin",base).put("quoteCoin","USDT").put("status","Trading")
            .put("priceFilter",new JSONObject().put("tickSize","0.01")).put("lotSizeFilter",new JSONObject().put("basePrecision","0.001").put("qtyStep","0.001"))
            .put("settleCoin","USDT").put("contractType",contract).put("deliveryTime",Long.toString(delivery));
        InstrumentRegistry reg=new InstrumentRegistry();reg.update(InstrumentRegistry.parseExact(market.category,market.symbol,new JSONObject().put("category",market.category).put("list",new JSONArray().put(spec)),now,10),InstrumentRegistry.Fetch.FOUND,now);return reg.view();
    }
    @Test public void basisRequiresComparableFreshObservedIdentity()throws Exception{
        long now=1800000000000L;Market spot=new Market("GOLD","spot","XAUTUSDT",false),perp=new Market("GOLD","linear","XAUTUSDT",false),dated=new Market("GOLD","linear","XAUTUSDT-TEST",false,now+86400000L);
        Map<String,ReplayWindow> frames=new TreeMap<>();Map<String,CrossFeatures.Live> live=new TreeMap<>();
        for(Market m:Arrays.asList(spot,perp,dated))frames.put(m.id,new ReplayWindow.Builder(m.id,now,241).finish());
        live.put(spot.id,new CrossFeatures.Live(spot,new Market.Quote(now,now,100,100,0),instrument(spot,"XAUT","Spot",now,0)));
        live.put(perp.id,new CrossFeatures.Live(perp,new Market.Quote(now,now,101,101,0),instrument(perp,"XAUT","LinearPerpetual",now,0)));
        live.put(dated.id,new CrossFeatures.Live(dated,new Market.Quote(now,now,102,102,0),instrument(dated,"XAUT","LinearFutures",now,now+86400000L)));
        FeatureFrame.Builder a=new FeatureFrame.Builder(perp.id,"FIXTURE",now,CrossFeatures.inputHash(frames));CrossFeatures.add(a,perp,frames,live,now,10);
        FeatureFrame result=a.finish();assertEquals(100,result.get("cross.spot_perp_basis").number,1e-8);assertEquals((102d/101-1)*10000,result.get("cross.gold_term_basis").number,1e-8);assertEquals(1,result.get("cross.gold_term_days").number,0);
        live.put(spot.id,new CrossFeatures.Live(spot,new Market.Quote(now,now,100,100,0),instrument(spot,"PAXG","Spot",now,0)));
        FeatureFrame.Builder b=new FeatureFrame.Builder(perp.id,"FIXTURE",now,CrossFeatures.inputHash(frames));CrossFeatures.add(b,perp,frames,live,now,10);
        assertEquals(FeatureFrame.Quality.MISSING,b.finish().get("cross.spot_perp_basis").quality);
    }
    @Test public void breadthUsesEconomicGroupsAndLagInputsStayCausal(){
        long t=1800000000000L,m=Market.MIN,now=t+5000;
        Map<String,ReplayWindow> inputs=new TreeMap<>();Map<String,CrossFeatures.Live> live=new TreeMap<>();
        for(Market market:Market.defaults()){
            ReplayWindow.Builder b=new ReplayWindow.Builder(market.id,now,241);double price=100;
            for(int i=241;i>=1;i--){long at=t-i*m;price*=Math.exp((1+Math.sin(i*.27))*.0001);b.add(new ReplayWindow.Observation(new Market.Bar(at,price,price,price,price,1),"REST_HISTORY",at+m,at+m),0);}
            inputs.put(market.id,b.finish());live.put(market.id,new CrossFeatures.Live(market,null,null));
        }
        Market selected=live.get("linear:BTCUSDT").market;
        FeatureFrame.Builder b=new FeatureFrame.Builder(selected.id,"FIXTURE",now,CrossFeatures.inputHash(inputs));
        CrossFeatures.add(b,selected,inputs,live,now,1);FeatureFrame f=b.finish();
        assertEquals(6,f.get("cross.breadth3").n);assertEquals(1,f.get("cross.breadth3").number,1e-10);
        assertEquals(2,f.get("cross.gold_proxy3").n);assertEquals(1,f.get("cross.spearman.zero").number,1e-10);
        assertEquals(0,f.get("cross.spearman.lag").number,0);assertTrue(Double.isNaN(f.get("cross.spot_perp_basis").number));
        assertEquals(CrossFeatures.inputHash(inputs),CrossFeatures.inputHash(new LinkedHashMap<>(inputs)));
    }
}
