package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class AutoScalpTest {
    private static AutoScalp.Sample sample(long at,double mid,double d,double q,LiveMarketState.Direction p){return new AutoScalp.Sample(at,mid-.005,mid+.005,d,q,p);}
    private static AutoScalp.Sample buy(long at,double mid){return sample(at,mid,.8,.8,LiveMarketState.Direction.UP);}
    @Test public void conflictsAreSeparate(){
        long t=1000;
        assertEquals(AutoScalp.Kind.BOOK_TRADE_CONFLICT,sample(t,100,.8,-.8,LiveMarketState.Direction.UP).kind);
        assertEquals(AutoScalp.Kind.PRICE_CONFLICT,sample(t,100,.8,.8,LiveMarketState.Direction.DOWN).kind);
        assertEquals(AutoScalp.Kind.ALIGNED,buy(t,100).kind);
    }
    @Test public void cancellationDoesNotEraseErrorAndLabelsMatureOnlyOnce(){
        AutoScalp a=new AutoScalp();long t=100000;
        AutoScalp.Frame first=QuoteFixtures.tick(a,t,buy(t,100),false);
        assertEquals(4,first.decisions.size());assertEquals(0,first.scores.get(0).n);
        AutoScalp.Frame flip=QuoteFixtures.tick(a,t+5000,sample(t+5000,99,-.8,-.8,LiveMarketState.Direction.DOWN),false);
        assertTrue(flip.active.stream().noneMatch(f->f.horizon!=60));assertTrue(flip.active.stream().anyMatch(f->f.rolling));assertTrue(flip.outcomes.isEmpty());
        QuoteFixtures.tick(a,t+10000,buy(t+10000,98),false);
        AutoScalp.Frame done=QuoteFixtures.tick(a,t+15000,buy(t+15000,97),false);
        assertEquals(1,done.outcomes.size());assertEquals(1,done.scores.get(0).n);assertEquals(0,done.scores.get(1).n);
        assertEquals(first.decisions.get(0).at,done.outcomes.get(0).forecast.at);
        assertEquals(0,done.outcomes.get(0).forecast.estimateBps,0);assertTrue(done.decisions.get(0).estimateBps<0);
        AutoScalp.Frame next=QuoteFixtures.tick(a,t+20000,buy(t+20000,97),false);assertEquals(1,next.scores.get(0).n);
    }
    @Test public void gapNeverInventsOutcomeAndReplayIsNotLiveEvidence(){
        AutoScalp a=new AutoScalp();long t=100000;
        QuoteFixtures.tick(a,t,buy(t,100),false);
        AutoScalp.Frame gap=QuoteFixtures.tick(a,t+15000,buy(t+15000,105),false);
        assertEquals(0,gap.scores.get(0).n);assertEquals(1,gap.scores.get(0).missing);assertEquals("GAP_OR_INVALID",gap.outcomes.get(0).status);
        a=new AutoScalp();for(int i=0;i<200;i++)QuoteFixtures.tick(a,t+i*5000,buy(t+i*5000,100+i*.01),true);
        a.boundary();AutoScalp.Frame live=QuoteFixtures.tick(a,t+1000000,buy(t+1000000,102),false);
        assertEquals(0,live.scores.get(0).n);assertTrue(live.decisions.get(0).ready());
        assertTrue(live.decisions.get(0).estimateBps>0);
    }
    @Test public void rollingMinuteRefreshDoesNotMultiplyTrainingLabels(){
        AutoScalp a=new AutoScalp();long t=100000;
        AutoScalp.Frame start=QuoteFixtures.tick(a,t,buy(t,100),false);
        AutoScalp.Forecast first=start.decisions.get(3);assertTrue(first.rolling);assertEquals(t+60000,first.target);
        for(int i=1;i<12;i++){
            long at=t+i*5000;AutoScalp.Frame frame=QuoteFixtures.tick(a,at,buy(at,100+i*.01),false);
            assertEquals(0,frame.scores.get(2).n);assertEquals(0,frame.rollingMatured);
            assertTrue(frame.decisions.stream().anyMatch(f->f.rolling&&f.at==at&&f.target==at+60000));
        }
        AutoScalp.Frame matured=QuoteFixtures.tick(a,t+60000,null,101,false);
        assertEquals(1,matured.scores.get(2).n);assertEquals(1,matured.scores.get(2).ridgeTrainN);assertEquals(1,matured.rollingMatured);
        assertTrue(matured.outcomes.stream().anyMatch(o->o.forecast==first&&"MATURED".equals(o.status)));
        AutoScalp.Frame next=QuoteFixtures.tick(a,t+65000,buy(t+65000,101),false);
        assertEquals(1,next.scores.get(2).ridgeTrainN);assertEquals(2,next.rollingMatured);
        assertEquals(0,first.estimateBps,0); // frozen even after feedback
    }
    @Test public void invalidFeaturesDoNotEraseAvailableOutcome(){
        AutoScalp a=new AutoScalp();long t=100000;
        QuoteFixtures.tick(a,t,buy(t,100),false);
        for(int i=1;i<=12;i++)QuoteFixtures.tick(a,t+i*5000,null,100+i*.01,false);
        AutoScalp.Frame f=QuoteFixtures.tick(a,t+65000,buy(t+65000,101),false);
        assertEquals(1,f.scores.get(2).n);assertEquals(0,f.scores.get(2).missing);assertEquals(1,f.rollingMatured);
    }
    @Test public void memoryRetainsLearningWithoutRestoringPendingOrSessionCounts()throws Exception{
        AutoScalp a=new AutoScalp();long t=100000;
        for(int i=0;i<=1300;i++)QuoteFixtures.tick(a,t+i*5000,buy(t+i*5000,100+i*.001),true);
        long end=t+1300*5000;
        AutoScalp.Frame old=QuoteFixtures.tick(a,end+5000,buy(end+5000,102),false);
        java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();
        a.writeMemory(new java.io.DataOutputStream(b),end+5000);
        AutoScalp restored=AutoScalp.readMemory(new java.io.DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray())),end+10000);
        assertEquals(end+5000,restored.restoredThrough());assertEquals("RESTORED",restored.memoryStatus());
        try{QuoteFixtures.tick(restored,end+5000,buy(end+5000,102),true);fail("Replay repeated checkpoint");}catch(IllegalArgumentException expected){}
        AutoScalp.Frame fresh=QuoteFixtures.tick(restored,end+10000,buy(end+10000,102),false);
        assertEquals(old.scores.get(2).ridgeTrainN,fresh.scores.get(2).ridgeTrainN);
        assertEquals(old.scores.get(2).ridgeCalN,fresh.scores.get(2).ridgeCalN);
        assertEquals(0,fresh.scores.get(2).n);assertEquals(0,fresh.recentN);assertTrue(fresh.outcomes.isEmpty());
        AutoScalp.Forecast f=fresh.decisions.stream().filter(x->x.rolling).findFirst().get();
        AutoScalp.Forecast g=old.decisions.stream().filter(x->x.rolling).findFirst().get();
        assertTrue(f.ready());assertEquals(g.estimateBps,f.estimateBps,1e-8);
        try{AutoScalp.readMemory(new java.io.DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray())),end+5000);fail("Future checkpoint");}catch(java.io.IOException expected){}
    }
    @Test public void oldMemoryRetainsTrainingButRequiresNewCalibration()throws Exception{
        AutoScalp a=new AutoScalp();long t=100000;
        for(int i=0;i<=1300;i++)QuoteFixtures.tick(a,t+i*5000,buy(t+i*5000,100+i*.001),true);
        long end=t+1300*5000;java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();
        a.writeMemory(new java.io.DataOutputStream(b),end);
        long now=end+30L*24*60*60*1000;
        AutoScalp restored=AutoScalp.readMemory(new java.io.DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray())),now);
        assertEquals("RESTORED_RECALIBRATION_REQUIRED",restored.memoryStatus());
        AutoScalp.Frame f=QuoteFixtures.tick(restored,now,buy(now,100),false);
        assertTrue(f.scores.get(2).ridgeTrainN>=60);assertEquals(0,f.scores.get(2).ridgeCalN);assertNull(f.visible(60,now));
    }
    @Test public void learnerCacheAdaptsToActualResources(){
        long m=1024L*1024;
        assertEquals(32,DeviceBudget.learnerCapacity(2048*m,256*m,false));
        assertEquals(16,DeviceBudget.learnerCapacity(512*m,64*m,false));
        assertEquals(2,DeviceBudget.learnerCapacity(4096*m,16*m,false));
        assertEquals(2,DeviceBudget.learnerCapacity(4096*m,256*m,true));
    }
    @Test public void simulatedTwoDaySoakRetainsBoundedStateAcrossRestarts()throws Exception{
        AutoScalp a=new AutoScalp();long t=1800000000000L;int samples=2*24*60*12;
        long[] lastOrigin=new long[4];int matured=0,gaps=0,restarts=0;
        for(int i=0;i<samples;i++){
            t+=5000;if(i>0&&i%997==0){t+=20000;gaps++;}
            boolean buy=Math.cos(i*.025)>=0;double price=100+.5*Math.sin(i*.025);
            AutoScalp.Sample in=sample(t,price,buy?.8:-.8,i%11==0?(buy?-.8:.8):(buy?.8:-.8),buy?LiveMarketState.Direction.UP:LiveMarketState.Direction.DOWN);
            AutoScalp.Frame f=QuoteFixtures.tick(a,t,in,false);
            assertTrue(f.decisions.size()<=4);assertTrue(f.events.size()<=ScalpTimeline.CAP);
            assertTrue(f.scores.get(2).ridgeTrainN<=AutoScalp.CAP);assertTrue(f.scores.get(2).ridgeCalN<=AutoScalp.CAP);
            for(AutoScalp.Outcome o:f.outcomes){
                int lane=o.forecast.rolling?3:o.forecast.horizon==15?0:o.forecast.horizon==30?1:2;
                assertTrue(o.forecast.at>lastOrigin[lane]);lastOrigin[lane]=o.forecast.at;
                if("MATURED".equals(o.status)){assertTrue(o.at>=o.forecast.target);assertTrue(Double.isFinite(o.actualBps));matured++;}
                else assertFalse(Double.isFinite(o.actualBps));
            }
            if(i>0&&i%4320==0){
                java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();a.writeMemory(new java.io.DataOutputStream(bytes),t);
                assertTrue(bytes.size()<384*1024);
                a=AutoScalp.readMemory(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())),t+5000);
                assertEquals(t,a.restoredThrough());restarts++;
            }
        }
        assertTrue(matured>samples/2);assertTrue(gaps>0);assertTrue(restarts>=7);
    }
}
