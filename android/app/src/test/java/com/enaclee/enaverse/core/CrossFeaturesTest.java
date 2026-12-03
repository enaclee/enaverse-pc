package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class CrossFeaturesTest {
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
