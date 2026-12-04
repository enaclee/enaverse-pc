package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.TestStrings;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.core.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class HypothesisJournalDeviceTest{
    private ResearchDataset fixture(long start){
        Random rng=new Random(4242);List<ResearchDataset.Row> rows=new ArrayList<>();double price=100,prev=0;
        for(int i=0;i<7200;i++){long t=start+i*MIN;double open=price,vol=rng.nextBoolean()?10:100;double r=i==0?1:prev;price*=Math.exp(r/10000);prev=Math.signum(r)*(vol==100?8:-8);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,open,Math.max(open,price),Math.min(open,price),price,vol),"WS_CONFIRMED",t+MIN,t+MIN,0));}
        return new ResearchDataset("linear:BTCUSDT",start,start+7200*MIN,start+7202*MIN,start+4320*MIN,start+5760*MIN,31,1,1,30000,rows);
    }
    @Test public void durableDuplicateAndRetestExecution()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="hypothesis-"+UUID.randomUUID()+".db";long t=1800000000000L;String hash=TestStrings.repeat('a',64);
        try{
            try(HypothesisJournal j=new HypothesisJournal(c,name)){
                HypothesisEngine.Input a=HypothesisEngine.Input.single(fixture(t),hash);String report=j.run(a,false);assertTrue(report.contains("Job "));
                assertNotNull(j.pending(a.own.market));
                try{j.run(a,false);fail();}catch(java.io.IOException e){assertTrue(e.getMessage().contains("DUPLICATE"));}
                assertTrue(j.latest(a.own.market).contains("Проверенный архив"));
            }
            try(HypothesisJournal j=new HypothesisJournal(c,name)){
                HypothesisJournal.Pending p=j.pending("linear:BTCUSDT");assertNotNull(p);HypothesisEngine.Input b=HypothesisEngine.Input.single(fixture(t+5760*MIN),TestStrings.repeat('b',64));
                try{j.runAt(b,true,p.created);fail();}catch(java.io.IOException e){assertTrue(e.getMessage().contains("COOLDOWN"));}
                String r=j.runAt(b,true,p.created+HypothesisJournal.COOLDOWN+1);assertTrue(r.contains("Job "));assertTrue(j.history(b.own.market).contains("COMPLETED"));assertTrue(r.contains("Повторная проверка:"));assertNull(j.pending(b.own.market));
            }
        }finally{c.deleteDatabase(name);}
    }
}
