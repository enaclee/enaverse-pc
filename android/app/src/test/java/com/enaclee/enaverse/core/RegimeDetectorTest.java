package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class RegimeDetectorTest {
    private static final long M=Market.MIN,T=1800000000000L;
    private interface Price {double at(long t);}
    private static ReplayWindow frame(long end,int minutes,Price p,long gap,long futureConflict){
        ReplayWindow.Builder b=new ReplayWindow.Builder("linear:BTCUSDT",end+5000,minutes);
        for(long t=b.start();t<b.end();t+=M){
            if(t==gap)continue;
            double c=p.at(t),o=p.at(t-M);
            b.add(new ReplayWindow.Observation(new Market.Bar(t,o,Math.max(o,c)*1.00001,Math.min(o,c)*.99999,c,1),"WS_CONFIRMED",t+M,t+M+1000),t==end-M?futureConflict:0);
        }return b.finish();
    }
    private static RegimeDetector.Observation obs(long end,Price p){
        return RegimeDetector.observe(frame(end,2880,p,-1,0),Double.NaN,false);
    }
    private static RegimeDetector.Reading raw(RegimeDetector.Observation o,int h){for(RegimeDetector.Reading r:o.readings)if(r.minutes==h)return r;throw new AssertionError();}
    @Test public void trendRangeShockGapAndMultipleScales(){
        Price up=t->100*Math.exp((t-T)/M*.0001),down=t->100*Math.exp(-(t-T)/M*.0001);
        assertEquals(RegimeDetector.State.TREND_UP,raw(obs(T,up),1).raw);
        assertEquals(RegimeDetector.State.TREND_DOWN,raw(obs(T,down),60).raw);
        Price range=t->100*Math.exp(((t/M)%2)*.0001);
        assertEquals(RegimeDetector.State.RANGE,raw(obs(T,range),1).raw);
        Price shock=t->t==T-M?110:100;
        assertEquals(RegimeDetector.State.VOLATILITY_SHOCK,raw(obs(T,shock),1).raw);
        Price mixed=t->t<T-21*M?up.at(t):up.at(T-21*M)*Math.exp(((t/M)%2)*.0001);
        assertEquals(RegimeDetector.State.RANGE,raw(obs(T,mixed),1).raw);
        assertEquals(RegimeDetector.State.TREND_UP,raw(obs(T,mixed),60).raw);
        RegimeDetector.Observation missing=RegimeDetector.observe(frame(T,2880,up,T-M,0),1,true);
        assertEquals(RegimeDetector.State.ILLQ_OR_DATA_GAP,raw(missing,1).raw);
        assertEquals(RegimeDetector.State.ILLQ_OR_DATA_GAP,raw(RegimeDetector.observe(frame(T,2880,up,-1,0),25,true),1).raw);
        assertEquals(RegimeDetector.State.UNKNOWN,raw(RegimeDetector.observe(frame(T,10,up,-1,0),Double.NaN,false),1).raw);
    }
    @Test public void confirmationNeverCountsSameHigherCloseAndFutureConflictCannotRewrite(){
        Price up=t->100*Math.exp((t-T)/M*.0001);
        RegimeDetector.Snapshot p=null;
        for(int i=0;i<=15;i++){
            RegimeDetector.Observation o=obs(T+i*M,up);
            p=RegimeDetector.advance(p,o,o.decision,"REPLAY_SIMULATED");
            if(i==0){assertEquals(RegimeDetector.State.TRANSITION,p.at(1).state);assertEquals(1,p.at(15).pendingCount);}
            if(i==1){assertEquals(RegimeDetector.State.TREND_UP,p.at(1).state);assertEquals(T+5000,p.at(1).knownAt);assertEquals(T+M+5000,p.at(1).confirmedAt);}
            if(i<15)assertEquals(1,p.at(15).pendingCount);
        }
        assertEquals(RegimeDetector.State.TREND_UP,p.at(15).state);
        assertEquals(1,p.at(60).pendingCount);
        RegimeDetector.Observation skipped=obs(T+17*M,up);
        RegimeDetector.Snapshot restarted=RegimeDetector.advance(p,skipped,skipped.decision,"REPLAY_SIMULATED");
        assertEquals(RegimeDetector.State.TRANSITION,restarted.at(1).state);
        ReplayWindow a=frame(T,2880,up,-1,0),b=frame(T,2880,up,-1,T+6000);
        assertEquals(a.inputSha256,b.inputSha256);
        RegimeDetector.Observation x=RegimeDetector.observe(a,Double.NaN,false),y=RegimeDetector.observe(b,Double.NaN,false);
        for(int h:new int[]{1,15,60}){assertEquals(raw(x,h).raw,raw(y,h).raw);assertEquals(raw(x,h).slope,raw(y,h).slope,0);}
        assertEquals(RegimeDetector.State.ILLQ_OR_DATA_GAP,raw(RegimeDetector.observe(frame(T,2880,up,-1,T+4000),Double.NaN,false),1).raw);
    }
    @Test public void challengersAreCausalAndZeroVarianceAbstains(){
        double[] x=new double[40];for(int i=0;i<20;i++)x[i]=i%2==0?1:-1;for(int i=20;i<40;i++)x[i]=10;
        RegimeCandidates.Result r=RegimeCandidates.evaluate(x,20);assertTrue(r.cusumAvailable);assertTrue(r.cusumAlert);assertTrue(r.ewmaAlert);assertTrue(r.kalmanSlope>0);
        assertFalse(RegimeCandidates.evaluate(new double[40],20).cusumAvailable);
        double[] prefix=Arrays.copyOf(x,30);RegimeCandidates.Result p=RegimeCandidates.evaluate(prefix,20);x[39]=-100;
        assertEquals(p.kalmanSlope,RegimeCandidates.evaluate(prefix,20).kalmanSlope,0);
    }
    @Test public void controlledReversalAndNoRepeatedStableAlerts(){
        // Known synthetic reversal at T; not empirical false-alert or market accuracy evidence.
        Price p=t->100*Math.exp(-Math.abs((t-T)/M)*.0001);
        RegimeDetector.Snapshot previous=null;int changesBefore=0;long downAt=0;
        for(int i=-25;i<=40;i++){
            RegimeDetector.Observation o=obs(T+i*M,p);
            previous=RegimeDetector.advance(previous,o,o.decision,"REPLAY_SIMULATED");
            RegimeDetector.Track one=previous.at(1);
            if(i<0&&one.changed&&one.confirmed==RegimeDetector.State.TREND_UP)changesBefore++;
            if(i>0&&one.changed&&one.confirmed==RegimeDetector.State.TREND_DOWN&&downAt==0)downAt=one.confirmedAt;
        }
        assertEquals(1,changesBefore);assertTrue(downAt>T);assertTrue(downAt<=T+25*M);
    }
}
