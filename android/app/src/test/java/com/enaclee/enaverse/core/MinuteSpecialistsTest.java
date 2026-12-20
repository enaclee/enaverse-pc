package com.enaclee.enaverse.core;

import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.MinuteSpecialists.Model.*;

public class MinuteSpecialistsTest {
    private static final long T=1800000000000L;
    private static final int TICKS=12;
    private static long time(int i){return T+i*5000L;}
    private static LiveCrossContext.Snapshot cross(long at){
        LiveCrossContext.Pair pair=new LiveCrossContext.Pair("spot:BTCUSDT","linear:BTCUSDT",
                LiveCrossContext.PairStatus.AVAILABLE,3,1,3,120);
        return new LiveCrossContext.Snapshot(at,at-at%Market.MIN,pair,5,4,3,1,0,
                Arrays.asList("ETH","SOL","XRP","HYPE"));
    }

    /** Controlled log move of +2 bps per minute. All timestamps are synthetic. */
    private static AutoScalp.Sample sample(int i,boolean includeCross){return sample(i,includeCross,time(i));}
    private static AutoScalp.Sample sample(int i,boolean includeCross,long at){
        double mid=100*Math.exp(2d*i/(TICKS*10000)),bid=mid-.005,ask=mid+.005;
        LiveMarketState.Direction up=LiveMarketState.Direction.UP;
        if(!includeCross)return new AutoScalp.Sample(at,bid,ask,.7,.4,up,.5,.4,.2,.3,.4,.5,3,2,.3);
        List<LiveMarketState.Window> windows=new ArrayList<>();
        for(int s:new int[]{5,15,30})windows.add(new LiveMarketState.Window(s,up,
                at-1000L*s,at,s==5?.3:s==15?.4:.5,10,7,3,true));
        LivePressure.Result p=new LivePressure.Result(at,LivePressure.State.BUY_PRESSURE,
                .7,.5,.4,.4,mid,1,.2,false,10,0,0);
        return AutoScalp.Sample.from(p,new Market.Quote(at,at,bid,ask,.3),
                new LiveMarketState.Snapshot(at,true,windows),cross(at));
    }
    private static AutoScalp.Frame tick(AutoScalp m,int i,boolean replay){
        return QuoteFixtures.tick(m,time(i),sample(i,true),replay);
    }
    private static AutoScalp.Forecast primary(AutoScalp.Frame frame){
        for(AutoScalp.Forecast f:frame.decisions)if(f.horizon==60&&!f.rolling)return f;
        throw new AssertionError("Expected independent minute forecast");
    }

    @Test public void onlyOneIndependentLiveTicketTrainsAndReplayDoesNotCount(){
        AutoScalp a=new AutoScalp();
        for(int i=0;i<600;i++)for(AutoScalp.Forecast f:tick(a,i,true).decisions)assertNull(f.specialists);
        a.boundary();
        AutoScalp.Frame first=tick(a,600,false);
        assertEquals(1,first.decisions.stream().filter(f->f.specialists!=null).count());
        MinuteSpecialists.Ticket t=primary(first).specialists;
        assertEquals(0,t.get(PRICE).trained);assertNull(t.probabilities());
        for(int i=601;i<612;i++)for(AutoScalp.Forecast f:tick(a,i,false).decisions)assertNull(f.specialists);
        MinuteSpecialists.Ticket next=primary(tick(a,612,false)).specialists;
        assertEquals(1,next.get(PRICE).trained);assertEquals(0,t.get(PRICE).trained);
        assertEquals(1,next.get(ERROR).trained);assertEquals(0,next.get(META).trained);
        a.breakContinuity();
        assertEquals(1,primary(tick(a,613,false)).specialists.get(PRICE).trained);
        assertEquals(0,primary(tick(new AutoScalp(),613,false)).specialists.get(PRICE).trained);
    }

    @Test public void missingInputsStaleContextWrongOwnerAndRepeatedFeedbackAreExcluded(){
        AutoScalp a=new AutoScalp();
        AutoScalp.Forecast f=primary(tick(a,0,false));
        MinuteSpecialists one=new MinuteSpecialists(),other=new MinuteSpecialists();
        MinuteSpecialists.Ticket t=one.issue(f,sample(0,true),cross(T+1));
        assertEquals("NO_INPUT",t.get(CROSS_MARKET).state());
        assertEquals("NO_INPUT",t.get(SPOT_PERPETUAL).state());
        assertEquals("COLLECTING",t.get(PRICE).state());
        assertNull(one.issue(f,sample(0,true),cross(T)));
        other.observe(t,t.target,5);
        one.observe(t,t.target-1,5);one.observe(t,t.target,Double.NaN);
        one.observe(t,t.target+AutoScalp.MAX_LATE+1,5);
        one.observe(t,t.target,2);one.observe(t,t.target,2);
        for(int i=1;i<TICKS;i++)tick(a,i,false);
        AutoScalp.Forecast next=primary(tick(a,TICKS,false));
        MinuteSpecialists.Ticket u=one.issue(next,sample(TICKS,true),cross(next.at));
        assertEquals(1,u.get(ORDER_FLOW).trained);assertEquals(0,u.get(CROSS_MARKET).trained);
        assertEquals(0,other.issue(next,sample(TICKS,true),cross(next.at)).get(PRICE).trained);
        AutoScalp.Sample sparse=new AutoScalp.Sample(T,99,100,.5,.1,LiveMarketState.Direction.UP);
        MinuteSpecialists.Ticket missing=primary(QuoteFixtures.tick(new AutoScalp(),T,sparse,false)).specialists;
        assertEquals("NO_INPUT",missing.get(PRICE).state());
        assertEquals("NO_INPUT",missing.get(REGIME).state());assertTrue(Double.isNaN(missing.get(PRICE).mae));
    }

    @Test public void allSpecialistsLearnOnFrozenFeaturesWithoutChangingTheWorkingEstimate()throws Exception{
        AutoScalp full=new AutoScalp(),withoutBreadth=new AutoScalp();
        MinuteSpecialists.Ticket first=null,last=null;
        for(int i=0;i<=TICKS*190;i++){
            AutoScalp.Frame a=tick(full,i,false);
            AutoScalp.Frame b=QuoteFixtures.tick(withoutBreadth,time(i),sample(i,false),false);
            if(i%TICKS!=0)continue;
            AutoScalp.Forecast f=primary(a),g=primary(b);
            assertArrayEquals(f.features(),g.features(),0);
            assertEquals(f.estimateBps,g.estimateBps,0);assertEquals(f.radiusBps,g.radiusBps,0);
            assertEquals(0,g.specialists.get(CROSS_MARKET).trained);
            last=f.specialists;
            if(i==TICKS*40){first=last;assertEquals(0,first.get(PRICE).matched);}
            if(i==TICKS*41){
                MinuteSpecialists.Projection score=last.get(PRICE);
                assertEquals(1,score.matched);assertEquals(2,score.flatMae,1e-8);
                assertEquals(Math.abs(2-first.get(PRICE).estimateBps),score.mae,1e-8);
                assertEquals(Math.abs(2-first.currentBps),score.currentMae,1e-8);
            }
        }
        assertEquals(0,first.get(PRICE).matched);
        for(MinuteSpecialists.Model m:MinuteSpecialists.Model.values()){
            MinuteSpecialists.Projection p=last.get(m);
            assertTrue(m.name(),p.trained>=MinuteSpecialists.MIN_TRAIN);
            assertTrue(m.name(),p.matched>0&&p.matched<=MinuteSpecialists.WINDOW);
            assertTrue(m.name(),Double.isFinite(p.estimateBps));assertEquals(2,p.flatMae,1e-8);
        }
        assertTrue(last.get(ERROR).expectedExcessBps<0);
        assertTrue(last.get(META).trained<last.get(PRICE).trained);
        assertTrue(last.json().getJSONObject("calibration").getInt("scored_n")>0);
        double[] p=last.probabilities();assertNotNull(p);assertTrue(p[2]>p[0]);
        assertEquals(1,p[0]+p[1]+p[2],1e-12);p[2]=0;assertTrue(last.probabilities()[2]>0);

        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        long through=last.at;
        full.writeMemory(new DataOutputStream(bytes),through);
        assertTrue(bytes.size()<384*1024);
        AutoScalp restored=AutoScalp.readMemory(input(bytes.toByteArray()),through+5000);
        // Repeat the origin features at the next clock tick to check numerical identity.
        AutoScalp.Frame resumed=QuoteFixtures.tick(restored,through+5000,sample(TICKS*190,true,through+5000),false);
        assertTrue(resumed.outcomes.isEmpty());
        MinuteSpecialists.Ticket fresh=primary(resumed).specialists;
        for(MinuteSpecialists.Model m:MinuteSpecialists.Model.values()){
            assertEquals(last.get(m).trained,fresh.get(m).trained);
            assertEquals(last.get(m).mae,fresh.get(m).mae,0);
            assertEquals(last.get(m).estimateBps,fresh.get(m).estimateBps,1e-9);
        }
        assertArrayEquals(last.probabilities(),fresh.probabilities(),0);
        AutoScalp expired=AutoScalp.readMemory(input(bytes.toByteArray()),through+MinuteSpecialists.AGE+5000);
        MinuteSpecialists.Ticket cold=primary(tick(expired,TICKS*(190+1440)+1,false)).specialists;
        assertEquals(0,cold.get(PRICE).trained);assertNull(cold.probabilities());
    }

    @Test public void deterioratingExpertsLeaveTheStackWithoutMovingTheWorkingPrice(){
        AutoScalp model=new AutoScalp();
        AutoScalp.Frame frame=null;
        // A persistent move stops abruptly after the initial training set.
        for(int i=0;i<=TICKS*80;i++){
            AutoScalp.Sample s=sample(Math.min(i,TICKS*40),true,time(i));
            frame=QuoteFixtures.tick(model,time(i),s,false);
        }
        AutoScalp.Forecast f=primary(frame);
        MinuteSpecialists.Ticket t=f.specialists;
        assertEquals("DEGRADED",t.get(PRICE).state());
        assertEquals("NO_INPUT",t.get(META).state());
        assertTrue(t.get(ERROR).expectedExcessBps>.05);
        assertEquals(0,t.get(ERROR).estimateBps,0);
        assertTrue(f.estimateBps>0);
        assertEquals(f.estimateBps,t.currentBps,0);
        for(int i=TICKS*80+1;i<=TICKS*85;i++)
            frame=QuoteFixtures.tick(model,time(i),sample(TICKS*40,true,time(i)),false);
        AutoScalp.Forecast paused=primary(frame);
        assertEquals("DEGRADED_PAUSE",paused.qualityState);
        assertTrue(Double.isNaN(paused.specialists.currentBps));
        assertEquals("NO_INPUT",paused.specialists.get(ERROR).state());
        assertNull(paused.specialists.probabilities());
    }

    @Test public void calibrationUsesPriorBinOnlyAndScoresTheFrozenProbabilities(){
        MinuteCalibration c=new MinuteCalibration();
        for(int i=0;i<40;i++){
            long at=T+i*Market.MIN;
            MinuteCalibration.Fit f=c.issue(at,i%2==0?2:-2,1);
            assertNull(f.probabilities());c.observe(f,at+Market.MIN,i%2==0?3:-3);
        }
        long at=T+40*Market.MIN;
        assertNull(c.issue(at,0,1).probabilities());
        MinuteCalibration.Fit f=c.issue(at,2,1);
        assertEquals(20,f.binN);assertEquals(0,f.scored);assertTrue(Double.isNaN(f.brier));
        double[] p=f.probabilities();
        assertTrue(p[2]>.5);
        c.observe(f,at+Market.MIN-1,-3);
        c.observe(f,at+Market.MIN,Double.NaN);
        c.observe(f,at+Market.MIN,1); // Exactly at the origin spread is the middle class.
        c.observe(f,at+Market.MIN,3);
        MinuteCalibration.Fit next=c.issue(at+Market.MIN,2,1);
        assertEquals(41,next.n);assertEquals(1,next.scored);
        assertEquals(p[0]*p[0]+(p[1]-1)*(p[1]-1)+p[2]*p[2],next.brier,1e-12);
        assertEquals(2*Math.pow(21d/43,2)+Math.pow(1d/43-1,2),next.referenceBrier,1e-12);
        assertArrayEquals(p,f.probabilities(),0);
    }

    private static DataInputStream input(byte[] bytes){return new DataInputStream(new ByteArrayInputStream(bytes));}
    @Test public void invalidCheckpointPolicyClockAndNonfiniteWeightsAreRejected()throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        new MinuteSpecialists().write(new DataOutputStream(bytes));
        byte[] raw=bytes.toByteArray();
        DataInputStream stream=input(raw);
        stream.readUTF();int clock=raw.length-stream.available();
        stream.readLong();stream.readUTF();stream.readLong();stream.readInt();
        int weight=raw.length-stream.available();
        for(int index:new int[]{2,clock,weight}){
            byte[] corrupted=raw.clone();
            if(index==weight)java.nio.ByteBuffer.wrap(corrupted).putDouble(index,Double.NaN);
            else corrupted[index]=1;
            try{new MinuteSpecialists().read(input(corrupted),T,T+1);fail();}
            catch(IOException expected){assertFalse(expected.getMessage().isEmpty());}
        }
    }
}
