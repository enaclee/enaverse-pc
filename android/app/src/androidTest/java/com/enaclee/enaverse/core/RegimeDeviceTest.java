package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.RegimeJournal;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class RegimeDeviceTest {
    private RegimeDetector.Observation observed(long origin){
        ReplayWindow.Builder b=new ReplayWindow.Builder("linear:BTCUSDT",origin+5000,60);
        for(long t=b.start();t<b.end();t+=Market.MIN){double p=100*Math.exp((t-1800000000000L)/Market.MIN*.0001);b.add(new ReplayWindow.Observation(new Market.Bar(t,p,p*1.00001,p*.99999,p,1),"WS_CONFIRMED",t+Market.MIN,t+Market.MIN+1000),0);}
        return RegimeDetector.observe(b.finish(),1,true);
    }
    @Test public void immutableJournalPreservesActualConfirmationTimeAndRejectsReplay()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="regime-fixture-"+UUID.randomUUID()+".db";long origin=1800000000000L;String id="linear:BTCUSDT";
        RegimeDetector.Observation a=observed(origin),b=observed(origin+Market.MIN);
        RegimeDetector.Snapshot first=RegimeDetector.advance(null,a,a.decision+100,"LIVE_OBSERVED"),second=RegimeDetector.advance(first,b,b.decision+200,"LIVE_OBSERVED");
        try{
            try(RegimeJournal j=new RegimeJournal(c,name)){
                assertTrue(j.append(first));assertTrue(j.append(second));assertFalse(j.append(first));assertFalse(j.append(second));
                RegimeDetector.Snapshot replay=RegimeDetector.advance(null,b,b.decision,"REPLAY_SIMULATED");
                try{j.append(replay);fail();}catch(IllegalArgumentException expected){}
                JSONArray rows=j.recent(id,10).getJSONArray("rows");assertEquals(2,rows.length());assertEquals(second.publishedAt,rows.getJSONObject(0).getLong("published_at_ms"));
                assertEquals(0,j.recent("spot:BTCUSDT",10).getJSONArray("rows").length());
            }
            try(RegimeJournal j=new RegimeJournal(c,name)){
                boolean found=false;for(RegimeJournal.Marker mark:j.markers(id))if(mark.minutes==1&&mark.state==RegimeDetector.State.TREND_UP){assertEquals(first.publishedAt,mark.knownAt);assertEquals(second.publishedAt,mark.confirmedAt);found=true;}
                assertTrue(found);assertEquals(2,j.recent(id,10).getJSONArray("rows").length());
            }
        }finally{c.deleteDatabase(name);}
    }
    @Test public void appendBeyondFormerLifetimeQuotaRetainsHistory()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="regime-growth-"+UUID.randomUUID()+".db";
        long origin=1800000000000L;RegimeDetector.Observation a=observed(origin);
        RegimeDetector.Snapshot first=RegimeDetector.advance(null,a,a.decision+100,"LIVE_OBSERVED");
        try(RegimeJournal j=new RegimeJournal(c,name)){
            // Synthetic other-market rows test admission at the old storage boundary, not market skill.
            android.database.sqlite.SQLiteDatabase d=j.getWritableDatabase();
            d.execSQL("WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<20000) INSERT INTO observations SELECT 'spot:BTCUSDT','fixture',i,i,'{}' FROM n");
            assertTrue(j.append(first));assertFalse(j.append(first));
            assertEquals(20001,android.database.DatabaseUtils.longForQuery(d,"SELECT count(*) FROM observations",null));
            assertEquals(1,j.recent("linear:BTCUSDT",1).getJSONArray("rows").length());
        }finally{c.deleteDatabase(name);}
    }
}
