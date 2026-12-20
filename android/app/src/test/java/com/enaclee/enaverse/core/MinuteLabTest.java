package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import org.json.*;
import com.enaclee.enaverse.ui.MarketPresentation;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;

public class MinuteLabTest {
    private static final long T=1800000000000L;
    private static Bar[] rows(int n){
        Bar[] b=new Bar[n];
        for(int i=0;i<n;i++){double c=100+.3*Math.sin(i*.27);b[i]=new Bar(T+i*MIN,c,c+.1,c-.1,c,1);}
        return b;
    }
    private static MinuteLab.Result fit(Bar[] rows,int at){
        return MinuteLab.train(rows,Collections.emptySet(),T+at*MIN+1500);
    }
    @Test public void changingFutureDoesNotAlterForecastOrWinner()throws Exception{
        Bar[] b=rows(1100);MinuteLab.Result old=fit(b,1000);
        assertNotNull(old);assertEquals(619,old.training);
        b[1000]=new Bar(T+1000*MIN,200,201,199,200,4);
        MinuteLab.Result fresh=fit(b,1000);
        assertEquals(old.estimate,fresh.estimate,0);assertEquals(old.radius,fresh.radius,0);
        assertEquals(old.testMae,fresh.testMae,0);assertEquals(old.strategy,fresh.strategy);
        b[971]=new Bar(T+971*MIN,112,113,111,112,2);
        MinuteLab.Result change=fit(b,1000);
        assertEquals(old.selectionMae,change.selectionMae,0);assertEquals(old.strategy,change.strategy);
        assertNotEquals(old.testMae,change.testMae,0);
        assertFalse(old.current(old.target));assertFalse(old.current(old.created-1));
    }
    @Test public void conflictOrGapInvalidatesAffectedWindowsOnly(){
        Bar[] b=rows(1100);long now=T+1100*MIN;
        assertNull(MinuteLab.train(b,Collections.singleton(b[1090].t),now));
        MinuteLab.Result valid=MinuteLab.train(b,Collections.singleton(b[200].t),now);
        assertNotNull(valid);assertEquals(fit(b,1100).training-22,valid.training);
        b[1098]=new Bar(b[1098].t,101,101,100,100,0);
        assertNull(fit(b,1100));assertNull(fit(b,350));assertNull(fit(b,1101));
    }
    @Test public void prospectiveLedgerGradesOnceAndExcludesLateOrMissing()throws Exception{
        Bar[] b=rows(1100);MinuteLab.Ledger ledger=new MinuteLab.Ledger();
        NavigableMap<Long,Bar> map=new TreeMap<>();
        MinuteLab.Result first=fit(b,1000),next=fit(b,1001),later=fit(b,1002);
        ledger.accept(first,first.created,map,Collections.emptySet());
        assertEquals(0,ledger.json(first).getInt("prospective_n"));
        map.put(b[1000].t,b[1000]);
        for(int i=0;i<2;i++)ledger.accept(next,next.created,map,Collections.emptySet());
        assertEquals(1,ledger.json(next).getInt("prospective_n"));
        ledger.accept(later,later.created+20000,map,Collections.emptySet());
        JSONObject j=ledger.json(later);
        assertEquals(1,j.getInt("missed"));assertEquals(1,j.getInt("late_starts"));assertFalse(j.getBoolean("unresolved"));
        assertTrue(j.getJSONArray("last_20").getJSONObject(1).isNull("actual_bps"));
    }
    @Test public void matchedWindowsReduceThenRestoreWeight(){
        ArrayDeque<Double> errors=new ArrayDeque<>(),labels=new ArrayDeque<>();
        for(int i=0;i<40;i++){errors.add(i>=20?3d:0d);labels.add(-2d);}
        FlowGuard weak=FlowGuard.assess(errors,labels);
        assertFalse(weak.supported);assertEquals(.25,weak.weight,0);
        for(int i=0;i<96;i++){errors.add(.5);labels.add(i%2==0?1d:-1d);}
        FlowGuard better=FlowGuard.assess(errors,labels);
        assertTrue(better.supported);assertEquals(1,better.weight,0);assertEquals(96,better.count);
        errors.clear();assertFalse(FlowGuard.assess(errors,labels).supported);
    }
    @Test public void endpointUniqueAndEligibleCountsMatchUi()throws Exception{
        AutoScalp model=new AutoScalp();AutoScalpAudit log=new AutoScalpAudit("s",T);
        AutoScalp.Frame f=null;String market="linear:BTCUSDT";
        for(int i=0;i<=600;i++){
            long t=T+i*5000;f=QuoteFixtures.tick(model,t,new AutoScalp.Sample(t,99.99,100.01,.8,.8,LiveMarketState.Direction.UP),false);
            log.attempt(market,t);log.saved(market,1,f,1,false);
            if(i==480){log.endpoint(market,t);log.endpoint(market,t);log.endpoint("spot:BTCUSDT",t);}
        }
        JSONArray progress=log.progress();assertEquals(12,progress.length());
        JSONObject item=progress.getJSONObject(1);
        assertEquals(1,item.getJSONObject("drawn_60s").getInt("unique_draws"));
        assertEquals(1,item.getJSONObject("drawn_60s").getInt("matured"));
        assertEquals(0,progress.getJSONObject(0).getJSONObject("drawn_60s").getInt("unique_draws"));
        assertEquals(200,item.getJSONObject("nonoverlap_15s").getInt("matured"));
        assertEquals(100,item.getJSONObject("nonoverlap_30s").getInt("matured"));
        AutoScalp.Score score=f.scores.get(2);
        assertEquals(10,score.rangeN);assertEquals(50,score.n);
        assertTrue(MarketPresentation.readyScore(score).contains("готовых 10"));
        assertTrue(MarketPresentation.progressTable(progress,T+3000000).contains("10 / 50"));
    }
}
