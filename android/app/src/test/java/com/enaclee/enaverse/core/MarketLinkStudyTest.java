package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;

public class MarketLinkStudyTest {
    private static final long START=1800000000000L;
    private static TreeMap<Long,Market.Bar> bars(double[] returns){
        TreeMap<Long,Market.Bar> rows=new TreeMap<>();double price=100;
        for(int i=0;i<returns.length;i++){double open=price;price*=Math.exp(returns[i]/10000);long t=START+i*MIN;rows.put(t,new Market.Bar(t,open,Math.max(open,price),Math.min(open,price),price,1));}
        return rows;
    }
    private static double[] leader(){Random r=new Random(7);double[] x=new double[300];for(int i=0;i<x.length;i++)x[i]=(r.nextDouble()-.5)*40;return x;}
    @Test public void delayedBtcInfluenceIsCheckedAgainstBothBaselines(){
        double[] x=leader(),y=new double[x.length];for(int i=1;i<y.length;i++)y[i]=.8*x[i-1];
        MarketLinkStudy.Result s=MarketLinkStudy.compute(new Market("ETH","linear","ETHUSDT",true),bars(y),bars(x),START+x.length*MIN);
        assertTrue(s.supported());assertEquals(120,s.n);assertEquals(.8,s.beta,.02);assertTrue(s.modelMae<s.zeroMae*.1);assertTrue(s.modelMae<s.momentumMae*.1);
    }
    @Test public void futureBarsCannotAlterEarlierStudyAndGapsStayMissing(){
        double[] x=leader(),y=new double[x.length];for(int i=1;i<y.length;i++)y[i]=-.6*x[i-1];
        TreeMap<Long,Market.Bar> a=bars(y),b=bars(x);long now=START+250*MIN;Market m=new Market("GOLD","spot","XAUTUSDT",false);
        MarketLinkStudy.Result before=MarketLinkStudy.compute(m,a,b,now);assertTrue(before.supported());
        a.tailMap(now,true).clear();b.tailMap(now,true).clear();
        MarketLinkStudy.Result after=MarketLinkStudy.compute(m,a,b,now);assertEquals(before.beta,after.beta,0);assertEquals(before.modelMae,after.modelMae,0);assertEquals(before.n,after.n);
        b.remove(now-MIN);assertEquals("MISSING_ALIGNED_DATA",MarketLinkStudy.compute(m,a,b,now).state);
    }
    @Test public void unrelatedGoldIsNeverForcedToFollowBtc(){
        double[] x=leader(),flat=new double[x.length];Market gold=new Market("GOLD","linear","XAUUSDT",true);
        MarketLinkStudy.Result s=MarketLinkStudy.compute(gold,bars(flat),bars(x),START+x.length*MIN);
        assertFalse(s.supported());assertFalse(s.conflict());assertEquals("NOT_BETTER_THAN_BASELINES",s.state);
        assertEquals("SELF_REFERENCE",MarketLinkStudy.compute(new Market("BTC","linear","BTCUSDT",true),bars(x),bars(x),START+x.length*MIN).state);
    }
}
