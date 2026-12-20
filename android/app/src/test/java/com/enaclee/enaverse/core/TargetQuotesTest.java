package com.enaclee.enaverse.core;

import org.junit.Test;
import static org.junit.Assert.*;

/** All times and prices here are deterministic fixtures. */
public class TargetQuotesTest {
    private static final long ORIGIN=1_800_000_000_000L,TARGET=ORIGIN+60_000;
    private static Market.Quote quote(long published,long received,double mid){
        return new Market.Quote(published,received,mid-.005,mid+.005,.2,1);
    }
    private static final class Run {
        final AutoScalp model=new AutoScalp();
        final TargetQuotes queue=new TargetQuotes();
        Run(){for(long t=ORIGIN;t<TARGET;t+=5000)poll(t,100);}
        AutoScalp.Frame poll(long at,double mid){
            AutoScalp.Sample s=Market.positive(mid)?new AutoScalp.Sample(at,mid-.005,mid+.005,.8,.8,LiveMarketState.Direction.UP):null;
            return model.step(at,s,mid,false,null,queue.snapshot(at));
        }
        void offer(Market.Quote q){queue.offer(q,q.received,0);}
    }
    @Test public void preTargetPublicationCannotMatureOrTrainEitherTrack(){
        Run r=new Run();
        r.offer(quote(ORIGIN+58_500,TARGET+90,111));
        AutoScalp.Frame first=r.poll(TARGET+100,111);
        assertEquals(0,first.scores.get(2).ridgeTrainN);assertEquals(0,first.scores.get(2).n);
        assertEquals(0,first.rollingMatured);
        assertTrue(first.outcomes.stream().noneMatch(o->o.forecast.horizon==60));
        r.poll(TARGET+5000,112);
        AutoScalp.Frame lost=r.poll(TARGET+6501,113);
        assertEquals(0,lost.scores.get(2).ridgeTrainN);assertEquals(1,lost.scores.get(2).missing);
        assertEquals(1,lost.rollingMissing);
        assertEquals(2,lost.outcomes.stream().filter(o->o.forecast.horizon==60
            &&"NO_ELIGIBLE_TARGET_QUOTE".equals(o.status)&&o.targetQuote==null&&Double.isNaN(o.actualBps)).count());
    }
    @Test public void firstEligibleReceiptIsFrozenEvenWhenPollPriceChanges(){
        Run r=new Run();
        r.offer(quote(TARGET-1500,TARGET+20,102));
        r.poll(TARGET+100,102);
        Market.Quote first=quote(TARGET+120,TARGET+135,101);
        r.offer(first);r.offer(quote(TARGET+150,TARGET+160,105));
        AutoScalp.Frame resolved=r.poll(TARGET+5100,109);
        assertEquals(1,resolved.scores.get(2).ridgeTrainN);assertEquals(1,resolved.rollingMatured);
        int matched=0;
        for(AutoScalp.Outcome o:resolved.outcomes)if(o.forecast.horizon==60){
            assertSame(first,o.targetQuote);assertEquals(TARGET+5100,o.at);
            assertEquals(Market.bps(101,100),o.actualBps,1e-8);matched++;
        }
        assertEquals(2,matched);
        assertEquals(1,r.poll(TARGET+10_000,111).scores.get(2).ridgeTrainN);
    }
    @Test public void receptionWindowIsInclusiveAndSeparateFromPollTiming(){
        Run r=new Run();r.poll(TARGET+450,Double.NaN);
        r.offer(quote(TARGET+6450,TARGET+6500,102));
        AutoScalp.Frame resolved=r.poll(TARGET+7000,Double.NaN);
        assertEquals(1,resolved.scores.get(2).ridgeTrainN);
        assertTrue(TargetQuotes.eligible(quote(TARGET,TARGET,100),TARGET,TARGET));
        assertFalse(TargetQuotes.eligible(quote(TARGET+6500,TARGET+6501,100),TARGET,TARGET+7000));
        assertFalse(TargetQuotes.eligible(quote(TARGET+1,TARGET,100),TARGET,TARGET+100));
        assertFalse(TargetQuotes.eligible(quote(TARGET,TARGET+1,100),TARGET,TARGET));
        assertFalse(TargetQuotes.eligible(quote(TARGET,TARGET+2001,100),TARGET,TARGET+3500));
        assertFalse(TargetQuotes.eligible(new Market.Quote(TARGET,TARGET,100,100,0),TARGET,TARGET));
    }
    @Test public void continuityResetAndUntimedMidNeverSupplyTrainingEvidence(){
        Run r=new Run();r.offer(quote(TARGET,TARGET,102));r.model.breakContinuity();r.queue.clear();
        AutoScalp.Frame gap=r.poll(TARGET+10,100);
        assertEquals(0,gap.scores.get(2).ridgeTrainN);assertEquals(1,gap.scores.get(2).missing);
        Run noEvidence=new Run();
        AutoScalp.Frame f=noEvidence.model.step(TARGET,null,101,false);
        assertEquals(0,f.scores.get(2).ridgeTrainN);assertEquals(0,f.rollingMatured);
    }
    @Test public void invalidLabelFromUntrustedBatchCannotBypassGate(){
        for(boolean replay:new boolean[]{false,true}){
            AutoScalp m=new AutoScalp();
            AutoScalp.Frame f=null;
            for(long t=ORIGIN;t<=TARGET;t+=5000){
                AutoScalp.Sample s=new AutoScalp.Sample(t,99,101,.8,.8,LiveMarketState.Direction.UP);
                f=m.step(t,s,100,replay,null,p->quote(p.target-1,p.target,101));
            }
            assertEquals(0,f.scores.get(2).ridgeTrainN);assertEquals(0,f.rollingMatured);
            assertTrue(f.outcomes.stream().noneMatch(AutoScalp.Outcome::matured));
        }
    }
}
