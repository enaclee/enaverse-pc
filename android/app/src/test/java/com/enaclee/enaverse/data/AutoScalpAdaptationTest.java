package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.*;
import java.io.*;
import java.util.Arrays;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** Drives the app's actual forecasting lanes with explicitly timed test quotes. */
public class AutoScalpAdaptationTest {
    private static final long T=1_800_000_000_000L;
    private static AutoScalp.Sample sample(long time,double p){
        return new AutoScalp.Sample(time,p*.99995,p*1.00005,.8,.8,LiveMarketState.Direction.UP);
    }
    private static AutoScalp.Frame tick(AutoScalp m,int i,double p,boolean replay){
        long time=T+i*5000L;
        return QuoteFixtures.tick(m,time,sample(time,p),replay);
    }
    private static AutoScalp.Forecast primary(AutoScalp.Frame frame,boolean rolling){
        return frame.decisions.stream().filter(f->f.horizon==60&&f.rolling==rolling).findFirst().get();
    }
    @Test public void onlyFirstReceivedEligiblePrimaryTrainsAndContinuousPollsDoNotMultiplyLabels()throws Exception{
        AutoScalp m=new AutoScalp();
        for(int i=0;i<12;i++){
            AutoScalp.Frame f=tick(m,i,100,false);
            assertEquals(0,f.adaptation.updates);
        }
        AutoScalp.Frame pending=m.step(T+60000,null,false);
        assertEquals(0,pending.adaptation.updates);
        Market.Quote captured=new Market.Quote(T+60002,T+60300,100,100.02,0);
        AutoScalp.Frame first=m.step(T+65000,null,Double.NaN,false,null,f->captured);
        assertEquals(1,first.adaptation.updates);
        assertEquals(0,first.adaptation.checked);
        assertEquals(captured.received,first.adaptation.lastUpdate);
        assertEquals(1,first.scores.get(2).ridgeTrainN);
        assertTrue(first.rollingMatured>0);
        JSONObject snap=LivePressureArchive.auto(first).getJSONObject("live_adaptation");
        assertEquals(captured.received,snap.getLong("last_label_received_ms"));
        assertTrue(snap.isNull("slow_mae_bps"));
        for(int i=14;i<26;i++)assertEquals(1,tick(m,i,101,false).adaptation.updates);
        AutoScalp.Frame second=tick(m,26,102,false);
        assertEquals(2,second.adaptation.updates);
        assertEquals(1,second.adaptation.checked);
        assertEquals(1,first.adaptation.updates);
    }
    @Test public void replayBoundaryAndRestoreKeepSlowRowsOnly()throws Exception{
        AutoScalp m=new AutoScalp();
        for(int i=0;i<36;i++)assertEquals(0,tick(m,i,100,true).adaptation.updates);
        // An open historical ticket must not resolve using a live tick at its target.
        AutoScalp.Frame live=tick(m,36,101,false);
        assertTrue(live.outcomes.isEmpty());
        assertEquals(2,live.scores.get(2).ridgeTrainN);
        assertEquals(0,live.adaptation.updates);
        for(int i=37;i<=60;i++)live=tick(m,i,101,false);
        assertEquals(2,live.adaptation.updates);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        m.writeMemory(new DataOutputStream(bytes),live.at);
        AutoScalp restored=AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),live.at+1);
        AutoScalp.Frame after=tick(restored,61,101,false);
        assertEquals(4,after.scores.get(2).ridgeTrainN);
        assertEquals(0,after.adaptation.updates);
        assertEquals(0,after.adaptation.checked);
        assertFalse(primary(after,true).fastUsed);
        ByteArrayOutputStream wrong=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(wrong);
        out.writeInt(AutoScalp.MEMORY_VERSION);out.writeUTF(AutoScalp.VERSION);out.writeUTF("matched-live-v5");
        out.writeUTF(TargetQuotes.POLICY);out.writeLong(live.at);
        try{
            AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(wrong.toByteArray())),live.at+1);
            fail("Accepted the old policy");
        }catch(IOException expected){assertEquals("Checkpoint version",expected.getMessage());}
    }
    @Test public void unresolvedOrInterruptedLabelsCannotCarryTheFastModelAcrossAGap(){
        for(int reason=0;reason<3;reason++){
            AutoScalp m=new AutoScalp();
            AutoScalp.Frame f=null;
            for(int i=0;i<=24;i++)f=tick(m,i,100,false);
            assertEquals(2,f.adaptation.updates);
            if(reason==0){
                m.breakContinuity();
                f=tick(m,25,100,false);
            }else if(reason==1){
                f=tick(m,26,100,false);
            }else{
                for(int i=25;i<=38;i++)f=m.step(T+5000L*i,null,false);
            }
            assertEquals(0,f.adaptation.updates);
            assertEquals(0,f.adaptation.fastWeight,0);
            assertEquals(2,f.scores.get(2).ridgeTrainN);
            assertEquals(1,f.scores.get(2).missing);
        }
    }
    @Test public void noNewFeaturesForTooLongExpiresTheShortFit(){
        AutoScalp m=new AutoScalp();
        for(int i=0;i<12;i++)tick(m,i,100,false);
        AutoScalp.Frame first=QuoteFixtures.tick(m,T+60000,null,101,false);
        assertEquals(1,first.adaptation.updates);
        for(int i=13;i<=26;i++)m.step(T+i*5000L,null,false);
        AutoScalp.Frame restarted=tick(m,27,101,false);
        assertEquals(0,restarted.adaptation.updates);
        assertEquals(1,restarted.scores.get(2).ridgeTrainN);
    }
    @Test public void actualForecastUsesTheValidatedFitThenRollsBackWithoutRewritingPastDecisions()throws Exception{
        AutoScalp m=new AutoScalp();
        for(int i=0;i<=1200;i++)tick(m,i,100,true);
        m.boundary();
        AutoScalpAudit audit=new AutoScalpAudit("fixture",T);
        String id=Market.activeDefaults().get(0).id;
        AutoScalp.Frame f=null;
        int start=1201;
        for(int i=0;i<=25*12;i++){
            f=tick(m,start+i,100*Math.exp(.001*i/12),false);
            if(i<25*12)assertFalse(primary(f,true).fastUsed);
        }
        assertEquals(24,f.adaptation.checked);
        assertEquals("BLENDED",f.adaptation.state);
        AutoScalp.Forecast issued=primary(f,false);
        assertTrue(issued.ready());
        assertTrue(issued.fastUsed);
        assertEquals(.25,issued.fastWeight,0);
        assertEquals(issued.estimateBps,Arrays.stream(issued.contributions()).sum(),1e-10);
        assertTrue(issued.estimateBps>issued.slowGuardedBps);
        assertEquals(issued.estimateBps,primary(f,true).estimateBps,0);
        assertTrue(primary(f,true).fastUsed);
        double frozen=issued.estimateBps;
        audit.saved(id,1,f,1,false);
        for(int i=1;i<=12;i++){
            f=tick(m,start+25*12+i,100*Math.exp(.025-.001*i/12),false);
            audit.saved(id,1,f,1,false);
        }
        JSONObject score=audit.progress().getJSONObject(0).getJSONObject("nonoverlap_60s");
        assertEquals(1,score.getInt("blended_n"));
        assertEquals(Math.abs(frozen+10),score.getDouble("blended_mae_bps"),1e-8);
        assertEquals(Math.abs(issued.slowGuardedBps+10),score.getDouble("matched_slow_same_guard_mae_bps"),1e-8);
        JSONArray outcomes=LivePressureArchive.auto(f).getJSONArray("outcomes");
        int found=0;
        for(int n=0;n<outcomes.length();n++){
            JSONObject row=outcomes.getJSONObject(n).getJSONObject("forecast");
            if(row.getInt("horizon_s")!=60)continue;
            assertTrue(row.getBoolean("fast_used"));
            assertEquals(.25,row.getDouble("fast_weight"),0);
            assertEquals(issued.slowGuardedBps,row.getDouble("slow_same_guard_bps"),1e-10);
            found++;
        }
        assertEquals(2,found);
        for(int i=13;i<=72;i++)f=tick(m,start+25*12+i,100*Math.exp(.025-.001*i/12),false);
        assertEquals(0,f.adaptation.fastWeight,0);
        assertFalse(primary(f,true).fastUsed);
        assertEquals(frozen,issued.estimateBps,0);
        assertTrue(issued.fastUsed);
    }
}
