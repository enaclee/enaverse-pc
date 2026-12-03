package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class MicroFeaturesTest {
    private static final long T=1800000000000L;
    @Test public void micropriceAndFieldChangesUseExplicitObservations(){
        Market m=new Market("BTC","linear","BTCUSDT",true);
        TopBook top=new TopBook();Market.Quote q=top.apply(1,1,T,0,T,1,new double[][]{{100,3}},new double[][]{{102,1}});
        DerivativeState d=new DerivativeState();assertTrue(d.accept(true,T-1000,T-999,1,100d,100d,.001,100d));
        assertTrue(d.accept(false,T,T,2,null,null,.002,105d));
        FeatureFrame.Builder b=new FeatureFrame.Builder(m.id,"LIVE_OBSERVED",T,"fixture");
        MicroFeatures.add(b,m,T,1,q,null,null,null,Collections.emptyList(),0,Double.NaN,null,d.snapshot(T),null,new TreeMap<>());
        FeatureFrame f=b.finish();
        assertEquals(101.5,f.get("book.l1.microprice").number,1e-12);
        assertEquals(5,f.get("derivative.open_interest.change").number,0);
        assertEquals(.001,f.get("derivative.funding.change").number,1e-12);
        assertEquals(0,f.get("derivative.mark_index_basis").number,0);
        assertTrue(Double.isNaN(f.get("book.l50.imbalance").number));
        d.reset();assertNull(d.snapshot(T).change(DerivativeState.Field.FUNDING));
    }
    @Test public void footprintCapacityDoesNotInventAggregateLoss(){
        OrderFlow f=new OrderFlow();long start=T-4*Market.MIN;
        double sum=0;
        for(int i=0;i<140;i++){double p=100*Math.exp(i*.001);assertTrue(f.add(start+i,p,1,true,"id"+i,false,start+i));sum+=p;}
        TreeMap<Long,Market.Bar> bars=new TreeMap<>();bars.put(start,new Market.Bar(start,100,120,99,110,140));
        OrderFlow.Candle c=f.snapshot(T,bars).get(0);
        assertFalse(c.aggregatePartial);assertTrue(c.footprintPartial);assertTrue(c.partial);assertEquals(sum,c.buy,1e-8);
        assertTrue(f.settled(T,bars).isEmpty()); // unchanged legacy eligibility
    }
}
