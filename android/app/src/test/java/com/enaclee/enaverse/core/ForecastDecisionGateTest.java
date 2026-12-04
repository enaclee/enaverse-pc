package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class ForecastDecisionGateTest{
    private ForecastDecisionGate.Input ok(){
        ForecastDecisionGate.Input x=new ForecastDecisionGate.Input();x.origin=1800000000000L;x.decision=x.origin+5000;x.completed=x.decision+1000;x.latestAvailability=x.origin;x.horizon=1;x.train=200;x.calibration=200;
        x.dataQuality=true;x.requiredFeatures=true;x.regimeSupported=true;x.calibrationHealthy=true;x.quantiles=new double[]{-5,0,5};x.probabilities=new double[]{.2,.3,.5};return x;
    }
    private void has(ForecastDecisionGate.Input x,ForecastDecisionGate.Reason r){assertTrue(ForecastDecisionGate.reasons(x).contains(r));assertFalse(ForecastDecisionGate.issued(ForecastDecisionGate.reasons(x)));}
    @Test public void researchAndLiveAreSeparated(){
        ForecastDecisionGate.Input x=ok();assertTrue(ForecastDecisionGate.issued(ForecastDecisionGate.reasons(x)));assertEquals(ForecastDecisionGate.Reason.RESEARCH_ISSUED,ForecastDecisionGate.reasons(x).get(0));
        x.mode=ForecastDecisionGate.Mode.LIVE;has(x,ForecastDecisionGate.Reason.MODEL_NOT_VALIDATED);has(x,ForecastDecisionGate.Reason.MARKET_CONTEXT_UNKNOWN);has(x,ForecastDecisionGate.Reason.STALE_QUOTE);
        x.validated=true;x.contextKnown=true;x.anchor=100;x.currentMid=100;x.spreadBps=1;x.maxSpreadBps=2;x.maxDriftBps=3;x.quoteAt=x.completed;
        assertEquals(ForecastDecisionGate.Reason.LIVE_ELIGIBLE,ForecastDecisionGate.reasons(x).get(0));
        x.currentMid=101;has(x,ForecastDecisionGate.Reason.ANCHOR_DRIFT);x.spreadBps=3;has(x,ForecastDecisionGate.Reason.SPREAD_TOO_WIDE);
        x.quoteAt=x.completed-6000;has(x,ForecastDecisionGate.Reason.STALE_QUOTE);
    }
    @Test public void negativeCasesAndNumerics(){
        ForecastDecisionGate.Input x=ok();x.completed=x.origin+31000;has(x,ForecastDecisionGate.Reason.LATE_RESULT);
        x=ok();x.targetKnownAt=x.decision;has(x,ForecastDecisionGate.Reason.TARGET_ALREADY_KNOWN);
        x=ok();x.latestAvailability=x.decision+1;has(x,ForecastDecisionGate.Reason.INPUT_NOT_AVAILABLE);
        x=ok();x.requiredFeatures=false;has(x,ForecastDecisionGate.Reason.MISSING_REQUIRED_FEATURE);
        x=ok();x.dataQuality=false;has(x,ForecastDecisionGate.Reason.DATA_QUALITY);
        x=ok();x.ood=true;has(x,ForecastDecisionGate.Reason.OOD);
        x=ok();x.conflicting=true;has(x,ForecastDecisionGate.Reason.MODEL_CONFLICT);
        x=ok();x.regimeSupported=false;has(x,ForecastDecisionGate.Reason.REGIME_UNSUPPORTED);
        x=ok();x.train=0;has(x,ForecastDecisionGate.Reason.INSUFFICIENT_SAMPLE);
        x=ok();x.calibrationHealthy=false;has(x,ForecastDecisionGate.Reason.CALIBRATION_UNAVAILABLE);
        x=ok();x.quantiles=new double[]{3,2,1};has(x,ForecastDecisionGate.Reason.INVALID_QUANTILES);
        x=ok();x.probabilities=new double[]{.5,.5,.5};has(x,ForecastDecisionGate.Reason.INVALID_PROBABILITIES);
        assertFalse(ForecastDecisionGate.quantiles(new double[]{0,Double.NaN,3}));assertFalse(ForecastDecisionGate.probabilities(new double[]{0,0,0}));
        assertArrayEquals(new double[]{1d/3,1d/3,1d/3},ProbabilityCalibration.softmax(new double[]{1000,1000,1000},1),1e-12);
    }
}
