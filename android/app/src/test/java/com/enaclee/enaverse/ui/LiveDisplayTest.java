package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveDisplayTest {
    private AutoScalp.Sample sample(long at){return new AutoScalp.Sample(at,99.99,100.01,.8,.8,LiveMarketState.Direction.UP);}
    @Test public void warmupFreshReadyReplayAndStaleAreDistinct(){
        AutoScalp model=new AutoScalp();long t=100000;
        AutoScalp.Frame first=QuoteFixtures.tick(model,t,sample(t),false);
        AutoScalpDisplay warm=AutoScalpDisplay.select(first,sample(t),t,"");
        assertNull(warm.forecast);assertEquals("CALIBRATING",warm.state);assertTrue(warm.detail.contains("0/40"));
        AutoScalp.Frame ready=first;for(int i=1;i<=600;i++){long at=t+i*5000;ready=QuoteFixtures.tick(model,at,sample(at),false);}
        long now=ready.at;AutoScalpDisplay shown=AutoScalpDisplay.select(ready,sample(now),now,"");
        assertEquals("ESTIMATE_DRAWN",shown.state);assertNotNull(shown.forecast);
        assertEquals("NO_FRESH_INPUT",AutoScalpDisplay.select(ready,sample(now),now+2001,"stale").state);
        assertEquals("STALE_FRAME",AutoScalpDisplay.select(ready,sample(now+8000),now+8000,"").state);
        assertEquals("NO_FRAME",AutoScalpDisplay.select(null,sample(now),now,"").state);
        AutoScalp.Frame replay=new AutoScalp().step(now,sample(now),true);
        assertEquals("REPLAY",AutoScalpDisplay.select(replay,sample(now),now,"").state);
    }
    @Test public void pressureIsBoundedAndNeverFillsGapsOrCarriesAnotherMarket(){
        PressureSeries s=new PressureSeries();for(int i=0;i<1000;i++)s.add("gold",100000+i*250,100000+i*250,1,.5,-.5);
        assertTrue(s.points().size()<=480);
        long last=s.points().get(s.points().size()-1).at;
        s.add("gold",last,last+3000,1,.5,-.5);assertEquals(last,s.points().get(s.points().size()-1).at);
        s.add("gold",last+5000,last+5000,2,.1,.2);assertEquals(5000,s.points().get(s.points().size()-1).at-last);
        s.add("btc",last+6000,last+6000,Double.NaN,Double.NaN,Double.NaN);assertTrue(s.points().isEmpty());
        s.add("btc",last+7000,last+7000,2,2,.2);assertEquals(1,s.points().size());assertTrue(Double.isNaN(s.points().get(0).delta));assertEquals(2,s.points().get(0).spread,0);
    }
}
