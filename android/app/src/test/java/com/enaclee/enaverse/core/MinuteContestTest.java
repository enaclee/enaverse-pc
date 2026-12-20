package com.enaclee.enaverse.core;

import com.enaclee.enaverse.ui.MarketPresentation;
import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.MinuteContest.*;

public class MinuteContestTest {
    private static final long T=1800000000000L;
    private static final String MARKET="linear:BTCUSDT";
    private static AutoScalp.Sample sample(long time,double mid){
        return new AutoScalp.Sample(time,mid-.005,mid+.005,.75,.3,LiveMarketState.Direction.UP,
            .6,.7,.1,.2,.4,.6,.1,.2,.3);
    }
    private static AutoScalp.Frame tick(AutoScalp m,int i,boolean replay){
        long at=T+i*5000L;
        return QuoteFixtures.tick(m,at,sample(at,100+Math.cos(i*.1)*.025),replay);
    }
    private static AutoScalp.Forecast ticket(AutoScalp.Frame f){
        for(AutoScalp.Forecast d:f.decisions)if(d.adaptive!=null)return d;
        throw new AssertionError("Expected a non-overlapping decision");
    }
    @Test public void disjointPriceWindowsAndContestedCloses(){
        assertEquals(Regime.UNKNOWN,regime(Double.NaN,1,2,1));
        assertEquals(Regime.RANGE,regime(.5,.4,.1,1));
        assertEquals(Regime.REVERSAL,regime(1,3,-2,1));
        assertEquals(Regime.DRIFT,regime(-1,-3,-5,1));
        assertEquals(Regime.IMPULSE,regime(-4,-4,-4,1));
        NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        for(int i=1;i<=5;i++){
            long time=T-i*Market.MIN;
            bars.put(time,new Market.Bar(time,100,110,99,100+i,1));
        }
        NavigableSet<Long> conflict=new TreeSet<>();
        conflict.add(T-5*Market.MIN);
        assertTrue(Double.isFinite(LiveCrossContext.return3(bars,conflict,T)));
        conflict.add(T-2*Market.MIN);
        assertTrue(Double.isNaN(LiveCrossContext.return3(bars,conflict,T)));
    }

    @Test public void freshContestDoesNotCountReplayRollingOrPendingLabels()throws Exception{
        AutoScalp m=new AutoScalp();
        for(int i=0;i<600;i++)tick(m,i,true);
        m.boundary();
        AutoScalp.Frame first=tick(m,600,false);
        AutoScalp.Forecast f=ticket(first);
        assertTrue(f.ready());assertEquals(0,f.adaptive.prior);
        assertEquals(1,first.decisions.stream().filter(d->d.adaptive!=null).count());
        for(int i=601;i<612;i++)for(AutoScalp.Forecast d:tick(m,i,false).decisions)assertNull(d.adaptive);
        AutoScalp.Forecast next=ticket(tick(m,612,false));
        assertEquals(1,next.adaptive.prior);assertEquals(0,f.adaptive.prior);
        m.breakContinuity();
        AutoScalp.Forecast reset=ticket(tick(m,613,false));assertEquals(1,reset.adaptive.prior);
        assertEquals(Choice.CURRENT,reset.adaptive.selected);
    }

    @Test public void oldLabelPolicyIsRejectedAndNewDataExpires()throws Exception{
        AutoScalp m=new AutoScalp();for(int i=0;i<=600;i++)tick(m,i,false);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        long t=T+600*5000L;m.writeMemory(new DataOutputStream(bytes),t);
        byte[] currentBytes=bytes.toByteArray();
        AutoScalp restored=AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(currentBytes)),t+5000);
        AutoScalp.Forecast live=ticket(tick(restored,601,false));assertEquals(10,live.adaptive.prior);
        int start=new String(currentBytes,"ISO-8859-1").indexOf(MinuteContest.VERSION)-2;assertTrue(start>0);
        for(byte format:new byte[]{1,2}){
            byte[] legacy=Arrays.copyOf(currentBytes,start);legacy[3]=format;
            try{AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(legacy)),t+5000);fail("Old target policy");}
            catch(IOException expected){assertTrue(expected.getMessage().contains("version"));}
        }
        long late=t+AGE+1;
        AutoScalp expired=AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(currentBytes)),late);
        assertEquals(0,ticket(expired.step(late,sample(late,100),false)).adaptive.prior);
        currentBytes[start+2]=0;
        try{AutoScalp.readMemory(new DataInputStream(new ByteArrayInputStream(currentBytes)),t+5000);fail();}
        catch(IOException expected){assertTrue(expected.getMessage().contains("policy"));}
    }

    // Synthetic loss histories isolate chronological ordering, fallback and time filtering.
    private static Ticket path(int count,int deterioration,boolean future)throws Exception{
        AutoScalp m=new AutoScalp();for(int i=0;i<600;i++)tick(m,i,true);m.boundary();
        AutoScalp.Forecast f=ticket(tick(m,600,false));
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
        out.writeUTF(MinuteContest.VERSION);
        for(Regime r:Regime.values()){
            out.writeUTF(r.name());out.writeInt(r==Regime.RANGE?count:0);
            if(r!=Regime.RANGE)continue;
            for(int i=0;i<count;i++){
                out.writeLong(f.at-(count-1-i)*60000L+(future?1:0));out.writeBoolean(false);
                out.writeDouble(.8);out.writeDouble(1);out.writeDouble(.6);out.writeDouble(i>=deterioration?.92:.05);
            }
        }
        MinuteContest c=new MinuteContest();
        c.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),f.at+1,f.at+5000);
        return c.issue(f,Regime.RANGE);
    }
    @Test public void selectOnEarlierHalfRequireLaterConfirmationAndRollback()throws Exception{
        assertEquals(State.COLLECTING,path(39,40,false).state);
        assertEquals(State.COLLECTING,path(40,40,true).state);
        Ticket winner=path(40,40,false);assertEquals(Choice.CORRECTION,winner.selected);
        assertEquals(winner.correctionBps,winner.estimateBps,0);
        assertEquals(State.NOT_REPEATED,path(40,20,false).state);
        Ticket recent=path(40,32,false);assertEquals(State.RECENT_LOSS,recent.state);assertEquals(Choice.CURRENT,recent.selected);
    }

    @Test public void auditMatchesScreenAndKeepsMissingInputsSeparate()throws Exception{
        AutoScalpAudit log=new AutoScalpAudit("id",T);AutoScalp m=new AutoScalp();AutoScalp.Frame f=null;
        for(int i=0;i<=600;i++){
            f=tick(m,i,false);log.attempt(MARKET,f.at);log.saved(MARKET,0,f,1,false);
        }
        AutoScalp.Score score=f.scores.get(2);
        long time=f.at+5000;
        log.attempt(MARKET,time);log.saved(MARKET,0,QuoteFixtures.tick(m,time,null,100,false),1,false,AutoScalpAudit.InputGap.TOO_FEW_TRADES);
        JSONObject row=log.progress().getJSONObject(1),whole=row.getJSONObject("nonoverlap_60s");
        assertEquals(score.rangeN,whole.getInt("adaptive_n"));
        assertEquals(score.adaptiveMae,whole.getDouble("adaptive_mae_bps"),1e-10);
        assertEquals(score.rangeN,row.getJSONObject("by_regime").getJSONObject("RANGE").getInt("adaptive_n"));
        assertEquals(0,row.getJSONObject("rolling_60s").getInt("adaptive_n"));
        assertEquals(1,row.getInt("no_input"));assertEquals(0,whole.getInt("missing"));
        String report=MarketPresentation.modelReview(log.progress(),MARKET,time);
        assertTrue(report.contains("Мало сделок за 5 с · 1"));assertTrue(report.contains("Без явного тренда"));
        assertTrue(report.contains("Не хватило данных · 1 из 602"));
        assertTrue(report.contains("Не удалось проверить прогноз в срок · 0"));
        assertTrue(report.contains("Ошибка в фоне совпадает с основной"));
        assertTrue(report.contains("Минутных примеров в памяти · 50"));
    }

    @Test public void reviewDistinguishesSelectionFromNumericTies()throws Exception{
        JSONObject scores=new JSONObject().put("adaptive_n",4).put("adaptive_matched_current_mae_bps",1.25)
            .put("adaptive_matched_flat_mae_bps",1.25).put("adaptive_mae_bps",1.25)
            .put("adaptive_selected",new JSONObject().put("CURRENT",3).put("MEDIAN",1));
        JSONArray rows=new JSONArray().put(new JSONObject().put("market",MARKET).put("samples",94)
            .put("no_input",6).put("ridge_train_n",53).put("nonoverlap_60s",scores));
        String text=MarketPresentation.modelReview(rows,MARKET,T);
        assertTrue(text.contains("Другой вариант выбран в фоне · 1 из 4"));
        assertTrue(text.contains("Разница с неизменной ценой меньше"));
        assertFalse(text.contains("совпадает с основной"));
        assertFalse(text.contains("точнее"));
        scores.put("adaptive_matched_flat_mae_bps",1.1);
        assertTrue(MarketPresentation.modelReview(rows,MARKET,T).contains("точнее вариант без изменения цены"));
        scores.put("adaptive_matched_flat_mae_bps",1.5);
        assertTrue(MarketPresentation.modelReview(rows,MARKET,T).contains("точнее основная модель"));
    }
}
