package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class FeatureStoreTest {
    private static final long T=1800000000000L,M=Market.MIN;
    private ReplayWindow frame(boolean gap,boolean zero,long conflict){
        ReplayWindow.Builder b=new ReplayWindow.Builder("linear:BTCUSDT",T+5000,241);
        for(int i=241;i>=1;i--){
            if(gap&&i==2)continue;
            long t=T-i*M;double c=100*Math.exp((241-i)*.0001);
            b.add(new ReplayWindow.Observation(new Market.Bar(t,c,c*1.001,c*.999,c,zero?0:2),"WS_CONFIRMED",t+M,t+M+1000),i==1?conflict:0);
        }return b.finish();
    }
    @Test public void emptyAndExtremeInputsFailClosedWithoutInventedValues(){
        ReplayWindow empty=new ReplayWindow.Builder("linear:BTCUSDT",T,241).finish();
        FeatureFrame missing=FeatureStore.compute(empty);assertEquals(FeatureFrame.Quality.MISSING,missing.get("return.1").quality);
        ReplayWindow.Builder b=new ReplayWindow.Builder("linear:BTCUSDT",T,31);
        for(int i=31;i>=1;i--){long t=T-i*M;double p=i%2==0?1e-300:1e300;b.add(new ReplayWindow.Observation(new Market.Bar(t,p,p,p,p,Double.MAX_VALUE),"REST_HISTORY",t+M,t+M),0);}
        FeatureFrame f=FeatureStore.compute(b.finish());assertTrue(Double.isFinite(f.get("return.1").number));assertFalse(Double.isInfinite(f.get("atr.30").number));
        FeatureFrame.Builder guarded=new FeatureFrame.Builder("spot:BTCUSDT","FIXTURE",T,"x");
        guarded.add("future","bps","fixture","fixture","1",FeatureFrame.Role.CANDIDATE,FeatureFrame.Quality.AVAILABLE,1,1,1,T,T+1);
        assertEquals(FeatureFrame.Quality.INVALID,guarded.finish().get("future").quality);
    }
    @Test public void cacheBoundAndZeroDenominators(){
        FeatureStore cache=new FeatureStore();
        for(int i=0;i<32;i++)cache.bars(new ReplayWindow.Builder("spot:XAUTUSDT",T+i*1000,241).finish());
        assertEquals(16,cache.size());
        ReplayWindow.Builder b=new ReplayWindow.Builder("linear:BTCUSDT",T,31);
        for(int i=31;i>=1;i--){long t=T-i*M;b.add(new ReplayWindow.Observation(new Market.Bar(t,100,100,100,100,0),"WS_CONFIRMED",t+M,t+M),0);}
        FeatureFrame frame=FeatureStore.compute(b.finish());
        assertEquals(0,frame.get("vol.realized30").number,0);
        assertEquals(FeatureFrame.Quality.INVALID,frame.get("volume.relative30").quality);
        assertEquals(FeatureFrame.Quality.INVALID,frame.get("range.position30").quality);
        assertEquals(FeatureFrame.Quality.INVALID,frame.get("displacement.5atr").quality);
        assertEquals(FeatureFrame.Quality.MISSING,frame.get("structure.support").quality);
    }
    @Test public void manualReturnsAndAvailabilityAndCache(){
        FeatureStore cache=new FeatureStore();ReplayWindow r=frame(false,false,0);
        FeatureFrame f=cache.bars(r);
        assertEquals(1,f.get("return.1").number,1e-8);assertEquals(240,f.get("return.240").number,1e-8);
        assertEquals(Math.sqrt(30),f.get("vol.realized30").number,1e-8);
        assertEquals(1,f.get("slope.robust30").number,1e-8);assertEquals(1,f.get("volume.relative30").number,0);
        assertEquals(T+1000,f.get("return.1").availableAt);assertEquals(T,f.get("return.1").eventAt);
        assertEquals(f.sha256,cache.bars(frame(false,false,T+6000)).sha256);
        assertSame(f,cache.bars(r));assertEquals(1,cache.size());
        assertTrue(Double.isNaN(cache.bars(frame(true,false,0)).get("return.1").number));
        assertTrue(Double.isNaN(cache.bars(frame(false,true,0)).get("volume.relative30").number));
        assertEquals(FeatureFrame.Quality.MISSING,cache.bars(frame(false,false,T+4000)).get("return.1").quality);
    }
}
