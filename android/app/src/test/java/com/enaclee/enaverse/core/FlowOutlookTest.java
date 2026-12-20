package com.enaclee.enaverse.core;
import java.util.ArrayDeque;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class FlowOutlookTest {
    @Test public void mirrorUsesOnlyPastWindowAndIgnoresMovesOnBoundary() throws Exception {
        ArrayDeque<Double> past=new ArrayDeque<>();
        past.add(-8.0);past.add(-1.0);past.add(1.0);
        for(int i=0;i<8;i++)past.add(4.0);
        FlowOutlook warm=FlowOutlook.learn(past,1,1);
        assertTrue(warm.json().isNull("shadow_median_bps"));
        past.add(4.0);
        FlowOutlook f=FlowOutlook.learn(past,1,1),reversed=FlowOutlook.learn(past,-1,1);
        assertEquals(9,f.up);assertEquals(1,f.down);assertEquals(2,f.inside);
        assertEquals(f.up,reversed.down);assertEquals(f.down,reversed.up);
        assertEquals(1.5,f.medianBps,1e-12);assertEquals(-1.5,reversed.medianBps,1e-12);
        assertEquals(0,f.side(-1));assertEquals(0,f.side(1));assertEquals(-1,f.side(-1.01));
        for(int i=0;i<96;i++)past.add(0.0);
        assertEquals(96,FlowOutlook.learn(past,1,1).inside);
        assertEquals(108,past.size());assertEquals(12,f.n);
    }

    @Test public void actualSpreadIsNotTruncatedAndRedrawsNeverMultiplyLabels() throws Exception {
        AutoScalp model=new AutoScalp();
        long t=100000;
        AutoScalpAudit audit=new AutoScalpAudit("s",t);
        String market=Market.activeDefaults().get(0).id;
        int draws=0;
        for(int i=0;i<600;i++,t+=5000){
            AutoScalp.Sample sample=new AutoScalp.Sample(t,99.9,100.1,.8,.8,LiveMarketState.Direction.UP);
            AutoScalp.Frame frame=QuoteFixtures.tick(model,t,sample,false);
            audit.attempt(market,t);audit.saved(market,1,frame,1,false);
            AutoScalp.Forecast f=frame.visible(60,t);
            if(f!=null){
                assertEquals(20,f.outlook.spreadBps,1e-9);
                assertEquals(0,f.direction());assertEquals(0,f.outlook.medianBps,0);
                draws++;audit.endpoint(market,t);audit.endpoint(market,t);
            }
        }
        assertTrue(draws>12);
        JSONObject d=audit.progress().getJSONObject(0).getJSONObject("drawn_60s");
        assertEquals(draws,d.getInt("unique_draws"));
        assertEquals(draws,d.getJSONArray("recent_origins_ms").length());
        assertEquals(12,d.getInt("pending"));
        assertEquals(draws-12,d.getInt("no_direction"));
        assertEquals(draws-12,d.getInt("median_shadow_n"));
        assertEquals(0,d.getDouble("median_matched_current_mae_bps"),0);
    }
}
