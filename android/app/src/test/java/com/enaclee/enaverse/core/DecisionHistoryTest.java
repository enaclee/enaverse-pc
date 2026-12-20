package com.enaclee.enaverse.core;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.*;

/** Deterministic fixtures only. No simulated row is written to a market store. */
public class DecisionHistoryTest {
    private static final long T=1_800_000_000_000L,END=T+1800*MIN,NOW=END+2000;
    private static final String OWN="linear:BTCUSDT",PEER="spot:BTCUSDT";
    private static Bar bar(long t,double price){return new Bar(t,price,price*1.001,price*.999,price,1);}
    private static ResearchDataset.Row row(Bar b,long available,long conflict){
        return new ResearchDataset.Row(b,"WS_CONFIRMED",b.t+MIN,available,conflict);
    }
    private static final class Fixture implements DecisionHistory.Source {
        final Map<String,Market> markets=new LinkedHashMap<>();
        final Map<String,NavigableMap<Long,Bar>> captured=new LinkedHashMap<>();
        final Map<String,NavigableMap<Long,ResearchDataset.Row>> lineage=new LinkedHashMap<>();
        Fixture(boolean reverseFirst){
            for(Market m:Market.activeDefaults()){
                markets.put(m.id,m);
                NavigableMap<Long,Bar> bars=new TreeMap<>();
                NavigableMap<Long,ResearchDataset.Row> rows=new TreeMap<>();
                double price=100;
                for(int i=0;i<1800;i++){
                    long t=T+i*MIN;
                    double movement=i/60%2==0?.001:-.001;
                    price*=Math.exp(movement);
                    // Holdout +1 only. The prices at +2..5 and all 3m feature endpoints stay identical.
                    boolean reverse=reverseFirst&&i>=1260&&i%5==1;
                    Bar b=bar(t,reverse?price*Math.exp(-2*movement):price);
                    bars.put(t,b);rows.put(t,row(b,t+MIN+100,0));
                }
                captured.put(m.id,bars);lineage.put(m.id,rows);
            }
        }
        public Map<Long,ResearchDataset.Row> read(String id,long start,long end){
            return lineage.get(id).subMap(start,true,end,false);
        }
        void change(String market,long t,long available,long conflict){
            lineage.get(market).put(t,row(captured.get(market).get(t),available,conflict));
        }
        DecisionHistory snapshot(){return DecisionHistory.forecast(NOW,captured,this);}
        DecisionHistory scalp(){return DecisionHistory.scalp(NOW,OWN,PEER,this);}
        Forecast.Result predict(){
            DecisionHistory h=snapshot();
            return Forecast.compute(markets,h.bars,markets.get(OWN),NOW,null,new FeatureCache(markets,h.bars),h.forecastGate(OWN));
        }
        ScalpStudy.Result analogs(){
            DecisionHistory h=scalp();
            return ScalpStudy.compute(h.bars.get(OWN),h.bars.get(PEER),NOW,h.scalpGate(OWN,PEER));
        }
    }

    @Test public void delayedCommitsStillPermitBothPathsAndProspectiveMembership(){
        Fixture f=new Fixture(false);
        for(Map.Entry<String,NavigableMap<Long,ResearchDataset.Row>> source:f.lineage.entrySet()){
            int i=0;
            for(Map.Entry<Long,ResearchDataset.Row> item:source.getValue().entrySet()){
                long close=item.getKey()+MIN;
                item.setValue(new ResearchDataset.Row(item.getValue().bar,"WS_CONFIRMED",close+230,close+300+i++%700,0));
            }
        }
        Forecast.Result r=f.predict();
        assertTrue(r.state,r.available()&&r.historicalPathPassed());
        assertTrue(TrainingMembership.parse(r.membership().payload).chronological(END,5));
        assertTrue(PredictionGate.valid(r.origin,NOW+800,f.captured.get(OWN).lastEntry().getValue().c,r.low,r.median,r.high));

        // A separate deterministic analog fixture exercises the interval-coverage gate.
        Random random=new Random(14);
        for(int i=0;i<1800;i++){
            double price=100+Math.sin(i*.17)*1.5+Math.sin(i*.071)*.8+random.nextGaussian()*.08;
            long t=T+i*MIN;
            Bar b=new Bar(t,price,price+.2,price-.2,price,10+i%13);
            for(String id:Arrays.asList(OWN,PEER))
                f.lineage.get(id).put(t,new ResearchDataset.Row(b,"WS_CONFIRMED",t+MIN+230,t+MIN+300+i%700,0));
        }
        ScalpStudy.Result a=f.analogs();
        assertTrue(a.state,a.peer&&a.available()&&a.passed&&a.historicalPathPassed());
        assertTrue(TrainingMembership.parse(a.membership().payload).chronological(END,5));
        assertTrue(PredictionGate.valid(a.origin,NOW+800,a.anchor,a.low,a.median,a.high));
    }

    @Test public void backfilledHistoryCannotActAsTimelyObservations(){
        Fixture f=new Fixture(false);
        NavigableMap<Long,ResearchDataset.Row> own=f.lineage.get(OWN);
        for(Map.Entry<Long,ResearchDataset.Row> e:own.entrySet())
            e.setValue(new ResearchDataset.Row(e.getValue().bar,"REST_HISTORY",END+100,END+200,0));
        assertEquals(1800,f.snapshot().bars.get(OWN).size());
        assertEquals("INSUFFICIENT_HISTORY",f.predict().state);
        assertEquals("INSUFFICIENT_HISTORY",f.analogs().state);
    }

    @Test public void winningFifthMinuteCannotAuthorizeLosingFirstMinute(){
        Forecast.Result good=new Fixture(false).predict(),bad=new Fixture(true).predict();
        assertTrue(good.state,good.available());assertTrue(good.historicalPathPassed());
        assertEquals(5,bad.horizonScores().size());
        assertEquals("BASELINE_NOT_BEATEN",bad.state);assertFalse(bad.available());
        assertFalse(bad.historicalPathPassed());assertNull(bad.low);assertNull(bad.high);
        assertEquals(good.mae,bad.mae,0);assertEquals(good.membership().sha256,bad.membership().sha256);
        assertTrue(bad.horizonScores().get(0).mae>bad.horizonScores().get(0).zeroMae);
        assertFalse(bad.horizonScores().get(0).regimePassed);
        for(int i=0;i<5;i++){
            Forecast.HorizonScore h=bad.horizonScores().get(i);
            assertEquals(i+1,h.minutes);assertEquals(bad.matched,h.n);assertEquals(bad.regimeTest,h.regimeN);
            assertEquals(i>0,h.passed);
        }
        Forecast.Result withheld=good.withheld("NOT_CURRENT_OR_NOT_JOURNALED");
        assertFalse(withheld.available());assertEquals(good.horizonScores(),withheld.horizonScores());
        assertEquals(good.membership().sha256,withheld.membership().sha256);
    }

    @Test public void boundaryIncludedButLateOrConflictedAnchorDoesNotMoveOriginBackwards(){
        Fixture f=new Fixture(false);
        f.change(OWN,END-MIN,NOW,0);
        assertTrue(f.predict().available());assertTrue(f.analogs().available());
        f.change(OWN,END-MIN,NOW+1,0);
        assertFalse(f.predict().available());
        ScalpStudy.Result missing=f.analogs();
        assertFalse(missing.available());assertEquals(END,missing.origin);assertEquals("MISSING_CONTEXT",missing.state);
        f.change(OWN,END-MIN,NOW,NOW+1);
        assertFalse(f.predict().available());assertFalse(f.analogs().available());
    }

    @Test public void peerGapBlocksForecastAndCscalpUsesOnlyItsOwnModel(){
        Fixture f=new Fixture(false);
        assertTrue(f.analogs().peer);
        f.change(PEER,END-2*MIN,NOW-1,NOW);
        assertEquals("MISSING_ALIGNED_CONTEXT",f.predict().state);
        ScalpStudy.Result own=f.analogs();
        assertTrue(own.available());assertFalse(own.peer);
        assertArrayEquals(ScalpStudy.compute(f.captured.get(OWN),null,NOW).median,own.median,0);
        f.change(OWN,END-12*MIN,NOW+1,0);
        assertFalse(f.analogs().available());
    }

    @Test public void eachExampleUsesItsOwnDecisionAndTrainingCutoff(){
        Fixture f=new Fixture(false);
        long t=T+100*MIN;
        f.change(PEER,t,t+MIN+2001,0);
        f.change(OWN,t+4*MIN,t+10*MIN,0);
        DecisionHistory scalp=f.scalp();
        for(HistoricalSampleGate gate:Arrays.asList(f.snapshot().forecastGate(OWN),scalp.scalpGate(OWN,PEER))){
            assertFalse(gate.features(t));
            assertTrue(gate.features(t+MIN));
            assertTrue(gate.labels(t));assertFalse(gate.fit(t,t+9*MIN));assertTrue(gate.fit(t,t+10*MIN));
        }
        f.change(OWN,t+3*MIN,t+4*MIN,NOW);
        assertFalse(f.snapshot().forecastGate(OWN).labels(t));
        assertFalse(f.scalp().scalpGate(OWN,PEER).labels(t));
        f.change("spot:ETHUSDT",t+50*MIN,t+51*MIN+2001,0);
        assertFalse(f.snapshot().forecastGate(OWN).features(t+50*MIN));
        assertTrue(f.scalp().scalpGate(OWN,PEER).features(t+50*MIN));
    }

    @Test public void canonicalMatchRequiredNoLegacyInferenceOrPostCaptureBackfill(){
        Fixture f=new Fixture(false);
        Map<Long,ResearchDataset.Row> rows=f.lineage.get(OWN);
        rows.put(T,new ResearchDataset.Row(bar(T,99),"WS_CONFIRMED",T+MIN,T+MIN,0));
        rows.put(T+MIN,new ResearchDataset.Row(f.captured.get(OWN).get(T+MIN),null,0,0,0));
        rows.put(T+2*MIN,new ResearchDataset.Row(f.captured.get(OWN).get(T+2*MIN),"WS_CONFIRMED",T+2*MIN,T+3*MIN,0));
        f.captured.get(OWN).remove(T+3*MIN);
        DecisionHistory h=f.snapshot();
        assertEquals(T+4*MIN,h.bars.get(OWN).firstKey().longValue());
        assertEquals(1800,rows.size());assertEquals(1799,f.captured.get(OWN).size());
        ModelInputIdentity filtered=ModelInputIdentity.capture(f.markets,h.bars,NOW);
        assertEquals(1800*f.markets.size()-4,filtered.rows);
        assertNotEquals(filtered.sha256,ModelInputIdentity.capture(f.markets,f.captured,NOW).sha256);
    }
}
