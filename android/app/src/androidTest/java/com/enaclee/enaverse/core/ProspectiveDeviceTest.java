package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ProspectiveJournal;
import com.enaclee.enaverse.data.Store;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
public class ProspectiveDeviceTest {
    @Test public void registrationPersistsAndCannotBeReplaced()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="prospective-"+UUID.randomUUID()+".db";
        try{
            long start;
            try(ProspectiveJournal j=new ProspectiveJournal(c,name)){
                assertNull(j.plan());ProspectivePlan p=j.register("linear:BTCUSDT");start=p.start;assertTrue(start>System.currentTimeMillis());
                assertFalse(j.commit(null));assertTrue(j.report().contains("288"));
            }
            try(ProspectiveJournal j=new ProspectiveJournal(c,name)){
                assertEquals(start,j.plan().start);assertEquals("linear:BTCUSDT",j.plan().market);
                try{j.register("linear:ETHUSDT");fail();}catch(IllegalStateException expected){}
                assertEquals(start,j.plan().start);
            }
        }finally{c.deleteDatabase(name);}
    }

    @Test public void sealedEvaluationAccountsForEverySlotAndSurvivesReopen()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String jname="seal-"+UUID.randomUUID()+".db",sname="seal-market-"+UUID.randomUUID()+".db";
        long registered=System.currentTimeMillis()-3*24*60*MIN,start=ProspectivePlan.startAfter(registered),end=start+ProspectivePlan.SLOTS*ProspectivePlan.STEP;
        String id="linear:BTCUSDT",build=TestStrings.repeat('a',40);
        try(Store store=new Store(c,sname);ProspectiveJournal journal=new ProspectiveJournal(c,jname)){
            ProspectivePlan plan=new ProspectivePlan(id,build,registered,start,end);
            journal.getWritableDatabase().execSQL("INSERT INTO plan VALUES(1,?,?,?,?,?,?)",new Object[]{id,build,ProspectivePlan.VERSION,registered,start,end});
            List<Market.Bar> bars=Arrays.asList(new Market.Bar(start-2*MIN,100,100,100,100,1),new Market.Bar(start-MIN,101,101,101,101,1),new Market.Bar(start+4*MIN,102,102,102,102,1));
            store.write(id,bars);
            for(Market.Bar b:bars)store.getWritableDatabase().execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,b.t,"WS_CONFIRMED",b.t+MIN,b.t+MIN+1});
            ProspectivePlan.Prediction pred=plan.predict(store.replayWindow(id,start+5000,2));assertNotNull(pred);
            journal.getWritableDatabase().execSQL("INSERT INTO commitments VALUES(?,?,?,?,?,?)",new Object[]{start,pred.decision,start+6000,pred.hash,pred.anchor,pred.logBps});
            journal.getWritableDatabase().execSQL("INSERT INTO confirmations VALUES(?,?)",new Object[]{start,start+7000});
            long next=start+ProspectivePlan.STEP;
            journal.getWritableDatabase().execSQL("INSERT INTO commitments VALUES(?,?,?,?,?,?)",new Object[]{next,next+5000,next+6000,pred.hash,pred.anchor,pred.logBps});
            assertTrue(journal.seal(store).contains("оценено: 1"));
            byte[] first=journal.exportEvidence();
            String[] lines=new String(first,java.nio.charset.StandardCharsets.UTF_8).split("\\n");
            JSONObject result=new JSONObject(lines[1]);assertEquals(288,result.getJSONArray("slots").length());
            JSONObject d=result.getJSONObject("dispositions");assertEquals(286,d.getInt("MISSING_COMMITMENT"));assertEquals(1,d.getInt("UNCONFIRMED"));assertEquals(1,d.getInt("SCORED"));
            store.getWritableDatabase().execSQL("DELETE FROM bars");
            assertTrue(journal.seal(store).contains("оценено: 1"));assertArrayEquals(first,journal.exportEvidence());
            try(ProspectiveJournal again=new ProspectiveJournal(c,jname)){assertArrayEquals(first,again.exportEvidence());}
        }finally{c.deleteDatabase(jname);c.deleteDatabase(sname);}
    }
    @Test public void prematureAndCorruptInputsNeverScore()throws Exception{
        long registered=1800000000000L,start=ProspectivePlan.startAfter(registered),end=start+ProspectivePlan.SLOTS*ProspectivePlan.STEP;
        ProspectivePlan p=new ProspectivePlan("linear:BTCUSDT",TestStrings.repeat('a',40),registered,start,end);
        try{ProspectiveEvaluation.evaluate(p,Collections.emptyMap(),t->null,end);fail();}catch(IllegalStateException expected){}
        Map<Long,ProspectiveEvaluation.Commitment> entries=new TreeMap<>();
        entries.put(start,new ProspectiveEvaluation.Commitment(start,start+5000,start+6000,start+7000,100,5,TestStrings.repeat('a',64)));
        JSONObject out=ProspectiveEvaluation.evaluate(p,entries,t->null,end+ProspectiveEvaluation.GRACE);
        assertEquals(1,out.getJSONObject("dispositions").getInt("INPUT_UNVERIFIED"));
        assertTrue(out.getJSONObject("metrics").isNull("candidate_mae"));
    }
}
