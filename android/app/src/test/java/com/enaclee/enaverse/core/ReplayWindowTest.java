package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
import static com.enaclee.enaverse.core.ReplayWindow.Quality.*;
public class ReplayWindowTest {
    private static final long T=1800000000000L;
    private static ReplayWindow.Observation bar(long t,long available){return new ReplayWindow.Observation(new Market.Bar(t,100,101,99,100,1),"REST_HISTORY",t+MIN,available);}
    @Test public void stableInputDespiteFutureEvidence()throws Exception{
        ReplayWindow.Builder a=new ReplayWindow.Builder("linear:BTCUSDT",T+1000,5),b=new ReplayWindow.Builder("linear:BTCUSDT",T+1000,5);
        a.add(bar(T-MIN,T+100),0);
        b.add(bar(T-MIN,T+100),T+2000);b.add(bar(T-2*MIN,T+2000),0);
        ReplayWindow x=a.finish(),y=b.finish();
        assertEquals(x.inputSha256,y.inputSha256);assertEquals(1,y.count(ELIGIBLE));assertEquals(1,y.count(LATE));assertEquals(3,y.count(MISSING));assertEquals(1,y.contiguousTail());
        assertEquals(1,y.json(true).getJSONArray("eligible_rows").length());
        try{y.eligible().clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void allQualityClassesAndBounds(){
        ReplayWindow.Builder a=new ReplayWindow.Builder("spot:XAUTUSDT",T+1000,6);
        a.add(bar(T-MIN,T+100),T+1000);
        a.add(bar(T-2*MIN,T+100),0);
        a.add(new ReplayWindow.Observation(bar(T-3*MIN,T).bar,null,0,0),0);
        a.add(bar(T-4*MIN,T-5*MIN),0);
        a.add(bar(T-5*MIN,T+2000),0);
        ReplayWindow x=a.finish();for(ReplayWindow.Quality q:ReplayWindow.Quality.values())assertEquals(q.name(),1,x.count(q));
        assertEquals(0,x.contiguousTail());
        try{a.add(bar(T-MIN,T+100),0);fail();}catch(IllegalArgumentException expected){}
        try{a.add(bar(T,T+MIN),0);fail();}catch(IllegalArgumentException expected){}
        try{new ReplayWindow.Builder("linear:BTCUSDT",T,20161);fail();}catch(IllegalArgumentException expected){}
    }
}
