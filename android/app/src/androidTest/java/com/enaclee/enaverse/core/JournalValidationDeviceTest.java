package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.Store;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class JournalValidationDeviceTest {
    @Test public void auditJoinsBothFamiliesAndKeepsUnknownOutcomesSeparate(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="journal-audit-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),o=(now/(5*MIN)-3)*5*MIN,target=o+5*MIN;
        try(Store store=new Store(c,name)){
            List<Market.Bar> bars=Arrays.asList(new Market.Bar(o-2*MIN,99,99,99,99,1),new Market.Bar(o-MIN,100,100,100,100,1),new Market.Bar(target-MIN,101,101,101,101,1));
            store.write(id,bars);
            android.database.sqlite.SQLiteDatabase d=store.getWritableDatabase();
            for(Market.Bar b:bars)d.execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?,?,NULL,?)",new Object[]{id,b.t,"WS_CONFIRMED",b.t+MIN,b.t+MIN+1});
            d.execSQL("INSERT INTO forecasts(m,origin,created,path) VALUES(?,?,?,?)",new Object[]{id,o,o+5000,"[]"});
            d.execSQL("INSERT INTO forecast_points VALUES(?,?,?,?,?,?,?,?)",new Object[]{id,o,5,100,101,99,102,101});
            d.execSQL("INSERT INTO forecast_outcomes VALUES(?,?,?,?,?,?,?)",new Object[]{id,o,5,target,target,target+1,target+2});
            d.execSQL("INSERT INTO scalp_points VALUES(?,?,?,?,?,?,?,?,?,?)",new Object[]{id,o,5,"cscalp-knn-v1-own",o+5000,100,101,99,102,101});
            String report=store.journalValidation(id,now);
            assertTrue(report.contains("SCORED=1"));assertTrue(report.contains("UNKNOWN_OUTCOME_TIME=1"));assertTrue(report.contains("MAE модель / неизменная цена: 0.000 / 99.503"));
            d.execSQL("UPDATE forecast_points SET actual=103 WHERE m=?",new Object[]{id});
            assertTrue(store.journalValidation(id,now).contains("TARGET_UNVERIFIED=1"));
        }finally{c.deleteDatabase(name);}
    }
}
