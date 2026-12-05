package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class WindowProfileMomentumTest{
    static final long T=1800000000000L;
    @Test public void actualExecutedBinsAndValueArea(){
        OrderFlow f=new OrderFlow();NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        assertTrue(f.add(T,100,1,true,"a",false,T));assertTrue(f.add(T+1,101,2,false,"b",false,T+1));assertTrue(f.add(T+2,102,1,true,"c",false,T+2));
        bars.put(T,new Market.Bar(T,100,102,100,102,4));
        ChartViewport.Time tv=new ChartViewport.Time(Long.MAX_VALUE,T,T,MIN,8,0,400);
        WindowProfile.Result r=WindowProfile.capture(f.snapshot(T+3*MIN,bars),null,tv);
        assertNotNull(r);assertEquals(3,r.prices.length);assertEquals(404,r.total,1e-8);assertEquals(202,r.max,1e-8);
        assertEquals(r.prices[1],r.poc,0);assertTrue(r.val<r.poc&&r.vah>r.prices[2]);
        assertEquals(1,r.observed);assertEquals(8,r.expected);assertEquals(0,r.partial);
    }
    @Test public void causalMomentumAndGap(){
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        for(int i=0;i<30;i++){double c=100*Math.exp(i*.001);bars.put(T+i*MIN,new Market.Bar(T+i*MIN,c,c,c,c,1));}
        long now=T+30*MIN;
        List<MomentumSeries.Point> p=MomentumSeries.capture(ChartSeries.minutes(bars,null,60,now),MIN,now,T,now);
        assertEquals(10,p.size());assertEquals(T+21*MIN,p.get(0).at);assertEquals(50,p.get(0).momentum,1e-8);assertEquals(10,p.get(0).volatility,1e-8);assertEquals(10,p.get(0).shortRms,1e-8);assertEquals(0,p.get(0).acceleration,1e-8);assertEquals(1,p.get(0).volatilityRatio,1e-8);
        bars.remove(T+12*MIN);assertTrue(MomentumSeries.capture(ChartSeries.minutes(bars,null,60,now),MIN,now,T,now).isEmpty());
    }
}
