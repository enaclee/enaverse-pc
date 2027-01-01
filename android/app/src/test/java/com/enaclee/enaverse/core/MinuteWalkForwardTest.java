package com.enaclee.enaverse.core;

import java.util.Collections;
import java.util.Random;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static com.enaclee.enaverse.core.Market.*;
import static org.junit.Assert.*;

/** Offline inputs for causality checks. These are not measurements of market skill. */
public class MinuteWalkForwardTest {
    private static final long T=1800000000000L;
    private static Bar point(int i,double close){
        return new Bar(T+i*MIN,close,close,close,close,1);
    }
    private static Bar[] wave(int n){
        Bar[] bars=new Bar[n];
        for(int i=0;i<n;i++)bars[i]=point(i,100+Math.cos(i*.32)*.3);
        return bars;
    }
    private static MinuteLab.Result fit(Bar[] bars){
        return MinuteLab.train(bars,Collections.emptySet(),T+bars.length*MIN+1000);
    }

    @Test public void oneClosedPageIsEnoughButNotOneFewerThanTheMinimum()throws Exception{
        assertNull(fit(wave(MinuteLab.MIN_BARS-1)));
        MinuteLab.Result r=fit(wave(MinuteLab.MIN_BARS));
        assertEquals(MinuteLab.TRAIN_MIN,r.training);
        assertEquals(120,r.calibrationN);assertEquals(3,r.folds);
        assertEquals(40,r.recentN);assertTrue(r.recentHits<=r.hits);
        assertFalse(r.outside(r.low()));assertFalse(r.outside(r.high()));
        assertTrue(r.outside(Math.nextUp(r.high())));
        assertTrue(r.current(r.created));assertFalse(r.current(r.target));
        assertTrue(MinuteLab.MIN_BARS<=HistoryPlan.PAGE_MINUTES);
        MinuteLab.Ledger ledger=new MinuteLab.Ledger();
        ledger.accept(r,r.created,new TreeMap<>(),Collections.emptySet());
        JSONObject report=ledger.json(r);
        assertEquals(0,report.getInt("prospective_n"));
        assertTrue(report.isNull("prospective_mae_bps"));
    }

    @Test public void eachFitEndsBeforeItsValidationTargetsAndCannotSeeLaterBlocks()throws Exception{
        Bar[] bars=wave(1000);
        JSONObject first=fit(bars).json();
        JSONArray folds=first.getJSONArray("walk_forward");
        long through=first.getLong("selection_last_target");
        for(int i=0;i<folds.length();i++){
            JSONObject fold=folds.getJSONObject(i);
            assertEquals(through,fold.getLong("fit_target_through"));
            assertEquals(through,fold.getLong("first_origin"));
            assertEquals(40,fold.getInt("n"));
            through+=40*MIN;
            assertEquals(through,fold.getLong("last_target"));
        }
        assertEquals(through,first.getLong("test_first_origin"));
        assertEquals(T+1000*MIN,first.getLong("test_last_target"));
        bars[840]=point(840,106);
        JSONObject changed=fit(bars).json();
        assertEquals(first.getString("shadow"),changed.getString("shadow"));
        JSONArray later=changed.getJSONArray("walk_forward");
        for(int i=0;i<2;i++)assertEquals(folds.get(i).toString(),later.get(i).toString());
        assertNotEquals(folds.getJSONObject(2).getDouble("mae_bps"),
            later.getJSONObject(2).getDouble("mae_bps"),0);
    }

    @Test public void holdoutShockCannotReselectOrRetune()throws Exception{
        Bar[] bars=wave(1000);
        MinuteLab.Result unchanged=fit(bars);
        // Change only a holdout label outside the next origin's lookback.
        bars[905]=point(905,107);
        MinuteLab.Result changed=fit(bars);
        assertEquals(unchanged.strategy,changed.strategy);
        assertEquals(unchanged.selectionMae,changed.selectionMae,0);
        assertEquals(unchanged.calibrationMae,changed.calibrationMae,0);
        assertEquals(unchanged.estimate,changed.estimate,0);
        assertEquals(unchanged.radius,changed.radius,0);
        assertEquals(unchanged.shadowRadius,changed.shadowRadius,0);
        assertNotEquals(unchanged.testMae,changed.testMae,0);
    }

    @Test public void missingOrUnscalableTargetsCannotMoveEvaluationBoundaries(){
        Bar[] bars=wave(1000);
        assertNotNull(fit(bars));
        long now=T+bars.length*MIN+1000;
        // A bad row in the earlier training history can be skipped. The three
        // evaluation windows must stay on the same UTC minutes, even after a gap.
        assertNotNull(MinuteLab.train(bars,Collections.singleton(bars[618].t),now));
        for(int i:new int[]{640,760,880,915}){
            assertNull(MinuteLab.train(bars,Collections.singleton(bars[i].t),now));
            Bar[] missing=new Bar[bars.length-1];
            System.arraycopy(bars,0,missing,0,i);
            System.arraycopy(bars,i+1,missing,i,bars.length-i-1);
            assertNull(MinuteLab.train(missing,Collections.emptySet(),now));
        }
        for(int i=901;i<930;i++)bars[i]=point(i,100);
        assertNull(fit(bars));
    }

    @Test public void historyAlreadyContainingTheTargetCannotEnterProspectiveScores()throws Exception{
        MinuteLab.Result old=fit(wave(1000)),next=fit(wave(1001));
        TreeMap<Long,Bar> observed=new TreeMap<>();
        observed.put(old.origin,point(1000,101));
        MinuteLab.Ledger ledger=new MinuteLab.Ledger();
        ledger.accept(old,old.created,observed,Collections.emptySet());
        assertFalse(ledger.json(old).getBoolean("unresolved"));
        ledger.accept(next,next.created,observed,Collections.emptySet());
        JSONObject report=ledger.json(next);
        assertEquals(1,report.getInt("already_observed_targets"));
        assertEquals(0,report.getInt("prospective_n"));
        assertEquals(0,report.getJSONArray("last_20").length());
        assertTrue(report.getBoolean("unresolved"));
    }

    @Test public void shortRecoveryCannotMaskFullWindowUndercoverage()throws Exception{
        Bar[] bars=new Bar[1000];
        double log=0;
        for(int i=0;i<bars.length;i++){
            log+=.0005*(i>=880&&i<940?Math.pow(1.02,i-879):1);
            bars[i]=point(i,100*Math.exp(log));
        }
        MinuteLab.Result r=fit(bars);
        assertTrue(r.testMae<r.flatMae);
        assertTrue(r.recentMae<r.recentFlatMae);
        assertTrue(r.recentHits>=.60*r.recentN);
        assertTrue(r.recentShadowHits>=.60*r.recentN);
        assertTrue(r.hits<.60*MinuteLab.TEST);
        assertTrue(r.degraded);assertFalse(r.supported);
        assertEquals(r.recentShadowHits,r.json().getInt("recent_shadow_hits"));
    }

    @Test public void recentReversalTriggersVetoWithoutErasingErrors(){
        Bar[] bars=new Bar[1000];
        for(int i=0;i<bars.length;i++)bars[i]=point(i,100*Math.exp(.0005*i));
        MinuteLab.Result before=fit(bars);
        assertTrue(before.supported);assertFalse(before.degraded);
        for(int i=960;i<1000;i++)bars[i]=point(i,100*Math.exp(.0005*(960+i%2)));
        MinuteLab.Result after=fit(bars);
        assertTrue(after.recentMae>after.recentFlatMae);assertTrue(after.degraded);
        assertFalse(after.supported);assertEquals(before.strategy,after.strategy);
        assertEquals(before.calibrationMae,after.calibrationMae,0);
    }

    @Test public void comparableOpposingModelsAbstain(){
        Random sample=new Random(19);
        Bar[] bars=new Bar[1000];
        double close=100;
        for(int i=0;i<bars.length;i++){
            close+=sample.nextGaussian()*.04;
            bars[i]=point(i,close);
        }
        MinuteLab.Result r=fit(bars);
        assertTrue(r.disagreement);assertFalse(r.supported);
        assertTrue(r.disagreements>0&&r.disagreements<=MinuteLab.TEST);
    }

    @Test public void conflictsMissingMinutesAndMalformedOrderDoNotBridge(){
        Bar[] bars=wave(1000);
        int initial=fit(bars).training;
        bars[500]=new Bar(bars[500].t,101,101,101,101,0);
        assertEquals(initial-22,fit(bars).training);
        bars[501]=bars[500];
        assertNull(fit(bars));
        bars=wave(1000);bars[920]=point(1001,111);
        assertNull(fit(bars));
        bars=wave(1000);bars[999]=null;
        assertNull(fit(bars));
        bars=wave(1000);bars[999]=point(999,Double.MIN_VALUE);
        assertNull(fit(bars));
    }
}
