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
        AutoScalp.Frame first=a.step(t,buy(t,100),false);
        assertEquals(2,first.decisions.size());assertEquals(0,first.scores.get(0).n);
        AutoScalp.Frame flip=a.step(t+5000,sample(t+5000,99,-.8,-.8,LiveMarketState.Direction.DOWN),false);
        assertTrue(flip.active.isEmpty());assertTrue(flip.outcomes.isEmpty());
        a.step(t+10000,buy(t+10000,98),false);
        AutoScalp.Frame done=a.step(t+15000,buy(t+15000,97),false);
        assertEquals(1,done.outcomes.size());assertEquals(1,done.scores.get(0).n);assertEquals(0,done.scores.get(1).n);
        assertEquals(first.decisions.get(0).at,done.outcomes.get(0).forecast.at);
        assertEquals(0,done.outcomes.get(0).forecast.estimateBps,0);assertTrue(done.decisions.get(0).estimateBps<0);
        AutoScalp.Frame next=a.step(t+20000,buy(t+20000,97),false);assertEquals(1,next.scores.get(0).n);
    }
    @Test public void gapNeverInventsOutcomeAndReplayIsNotLiveEvidence(){
        AutoScalp a=new AutoScalp();long t=100000;
        a.step(t,buy(t,100),false);
        AutoScalp.Frame gap=a.step(t+15000,buy(t+15000,105),false);
        assertEquals(0,gap.scores.get(0).n);assertEquals(1,gap.scores.get(0).missing);assertEquals("GAP_OR_INVALID",gap.outcomes.get(0).status);
        a=new AutoScalp();for(int i=0;i<200;i++)a.step(t+i*5000,buy(t+i*5000,100+i*.01),true);
        a.boundary();AutoScalp.Frame live=a.step(t+1000000,buy(t+1000000,102),false);
        assertEquals(0,live.scores.get(0).n);assertTrue(live.decisions.get(0).ready());
        assertTrue(live.decisions.get(0).estimateBps>0);
    }
}
