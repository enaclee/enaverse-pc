package com.enaclee.enaverse.core;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.Store;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
@RunWith(AndroidJUnit4.class)
public class StoreDeviceTest{
    static final long T=1800000000000L;
    static Bar bar(long t,double c){return new Bar(t,c,c*1.001,c*.999,c,1);}
    @Test public void reobservedBarRecoversInterruptedAvailabilityWithoutBackdating(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="lineage-retry-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=System.currentTimeMillis()/MIN*MIN-5*MIN;
        Bar pending=bar(t,100),legacy=bar(t+MIN,101),conflicted=bar(t+2*MIN,102),newerReceipt=bar(t+3*MIN,103);
        try(Store store=new Store(c,name)){
            store.write(id,Arrays.asList(pending,legacy,conflicted,newerReceipt));
            SQLiteDatabase db=store.getWritableDatabase();
            for(Bar b:Arrays.asList(pending,conflicted,newerReceipt))db.execSQL(
                "INSERT INTO bar_lineage(m,t,source,received_at,published_at) VALUES(?,?,?,?,?)",
                new Object[]{id,b.t,"WS_CONFIRMED",b.t+MIN+2,b.t+MIN+1});
            assertEquals(ReplayWindow.Quality.UNKNOWN_LINEAGE,store.prospectiveRow(id,t).quality(Long.MAX_VALUE));
            long retry=System.currentTimeMillis();
            Store.WriteResult result=store.writeObserved(id,Arrays.asList(pending,legacy,conflicted,bar(conflicted.t,200)),Store.BarSource.REST_HISTORY,retry,0);
            assertEquals(0,result.inserted);
            assertEquals(1,result.conflicts);
            ResearchDataset.Row recovered=store.prospectiveRow(id,t);
            assertEquals("WS_CONFIRMED",recovered.source);
            assertEquals(t+MIN+2,recovered.received);
            assertTrue(recovered.available>=retry);
            assertEquals(ReplayWindow.Quality.LATE,recovered.quality(retry-1));
            assertEquals(ReplayWindow.Quality.ELIGIBLE,recovered.quality(recovered.available));
            assertEquals(0,store.prospectiveRow(id,legacy.t).available);
            assertEquals(0,store.prospectiveRow(id,conflicted.t).available);
            assertEquals(102,store.prospectiveRow(id,conflicted.t).bar.c,0);
            store.writeObserved(id,Collections.singletonList(newerReceipt),Store.BarSource.REST_HISTORY,newerReceipt.t+MIN+1,0);
            assertEquals(0,store.prospectiveRow(id,newerReceipt.t).available);
            store.writeObserved(id,Collections.singletonList(pending),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals(recovered.available,store.prospectiveRow(id,t).available);
        }finally{c.deleteDatabase(name);}
    }
    @Test public void blockedBarCommitDoesNotHoldMarketMonitor()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String prefix="engine-commit-fixture-"+UUID.randomUUID(),market="linear:BTCUSDT";
        Engine engine=new Engine(c,prefix+".db",prefix+".evidence");
        java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
        Thread writer=null;
        try{
            engine.quiesceForFinalSnapshot();
            java.lang.reflect.Field field=Engine.class.getDeclaredField("store");field.setAccessible(true);
            Store store=(Store)field.get(engine);
            long now=System.currentTimeMillis(),t=now/MIN*MIN-2*MIN;
            Bar first=bar(t,100),conflicting=bar(t,200);
            java.util.concurrent.FutureTask<Void> task=new java.util.concurrent.FutureTask<>(()->{engine.backfill(market,Collections.singletonList(first),now,0);return null;});
            synchronized(store){
                writer=new Thread(task,"bar-lock-fixture");writer.start();
                long end=android.os.SystemClock.elapsedRealtime()+3000;
                boolean waiting=false;
                while(android.os.SystemClock.elapsedRealtime()<end&&!waiting){
                    if(writer.getState()==Thread.State.BLOCKED)for(StackTraceElement x:writer.getStackTrace())if(x.getMethodName().equals("commitBars"))waiting=true;
                    if(!waiting)Thread.sleep(10);
                }
                assertTrue("writer waiting in commitBars",waiting);
                assertTrue(reader.submit(()->engine.markets().stream().anyMatch(m->m.id.equals(market))).get(2,java.util.concurrent.TimeUnit.SECONDS));
                assertFalse("not published before DB commit",task.isDone());
            }
            task.get(5,java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(100,engine.observeQuotes(market,null).get(0).lastClose,0);
            assertFalse(engine.view(market,now).chartCandles.get(0).conflict);
            assertEquals(FeedTelemetry.Outcome.REJECTED,engine.candle(market,conflicting,true,now,0));
            assertTrue(engine.view(market,now).chartCandles.get(0).conflict);
            assertTrue(store.conflictTimes(market,t,t).contains(t));
            assertEquals(100,engine.observeQuotes(market,null).get(0).lastClose,0);
            assertEquals(100,store.load(market).get(t).c,0);
        }finally{
            if(writer!=null)writer.join(5000);reader.shutdownNow();engine.close();
            for(String name:c.databaseList())if(name.startsWith(prefix))c.deleteDatabase(name);
        }
    }
    @Test public void publicationWaitDoesNotHoldMarketMonitor()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String prefix="engine-admission-fixture-"+UUID.randomUUID();
        Engine engine=new Engine(c,prefix+".db",prefix+".evidence");
        java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
        Thread writer=null;
        try{
            engine.quiesceForFinalSnapshot();
            java.lang.reflect.Field field=Engine.class.getDeclaredField("store");field.setAccessible(true);
            Store store=(Store)field.get(engine);
            java.util.concurrent.atomic.AtomicBoolean revised=new java.util.concurrent.atomic.AtomicBoolean();
            java.util.concurrent.FutureTask<Boolean> task=new java.util.concurrent.FutureTask<>(()->engine.publicationAdmission(true,()->{
                assertTrue(Thread.holdsLock(store));assertTrue(Thread.holdsLock(engine));return revised.get();
            }));
            synchronized(store){
                writer=new Thread(task,"publication-lock-fixture");writer.start();
                long end=android.os.SystemClock.elapsedRealtime()+3000;boolean waiting=false;
                while(android.os.SystemClock.elapsedRealtime()<end&&!waiting){
                    if(writer.getState()==Thread.State.BLOCKED)for(StackTraceElement x:writer.getStackTrace())if(x.getMethodName().equals("publicationAdmission"))waiting=true;
                    if(!waiting)Thread.sleep(10);
                }
                assertTrue("publication waiting for Store",waiting);
                assertTrue(reader.submit(()->engine.markets().stream().anyMatch(m->m.id.equals("linear:BTCUSDT"))).get(2,java.util.concurrent.TimeUnit.SECONDS));
                assertTrue(reader.submit(()->engine.publicationAdmission(false,()->{
                    assertTrue(Thread.holdsLock(engine));assertFalse(Thread.holdsLock(store));revised.set(true);return true;
                })).get(2,java.util.concurrent.TimeUnit.SECONDS));
                assertFalse(task.isDone());
            }
            assertTrue(task.get(5,java.util.concurrent.TimeUnit.SECONDS));
            synchronized(engine){try{engine.publicationAdmission(true,()->true);fail("inverted lock order accepted");}catch(IllegalStateException expected){assertEquals("Publication lock order",expected.getMessage());}}
        }finally{
            if(writer!=null)writer.join(5000);reader.shutdownNow();engine.close();
            for(String name:c.databaseList())if(name.startsWith(prefix))c.deleteDatabase(name);
        }
    }
    @Test public void migrationRetainsHistoryAndJournal(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="enacore-test-"+UUID.randomUUID()+".db";
        SQLiteDatabase old=c.openOrCreateDatabase(name,Context.MODE_PRIVATE,null);
        old.execSQL("CREATE TABLE bars(m TEXT NOT NULL,t INTEGER NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,PRIMARY KEY(m,t)) WITHOUT ROWID");
        old.execSQL("CREATE TABLE forecasts(m TEXT NOT NULL,origin INTEGER NOT NULL,created INTEGER NOT NULL,path TEXT NOT NULL,lo TEXT,hi TEXT,expected REAL,actual REAL,actual_at INTEGER,PRIMARY KEY(m,origin)) WITHOUT ROWID");
        old.execSQL("CREATE TABLE paper(id INTEGER PRIMARY KEY)");
        old.execSQL("INSERT INTO bars VALUES ('linear:BTCUSDT',"+T+",100,101,99,100,1)");
        old.execSQL("INSERT INTO paper VALUES (9)");old.setVersion(1);old.close();
        try(Store s=new Store(c,name)){
            assertEquals(1,s.load("linear:BTCUSDT").size());
            try(Cursor x=s.getReadableDatabase().rawQuery("SELECT id FROM paper",null)){assertTrue(x.moveToFirst());assertEquals(9,x.getInt(0));}
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            long origin=T+MIN;
            Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
            assertFalse(s.forecast("linear:BTCUSDT",f,origin-1,100));
            assertTrue(s.forecast("linear:BTCUSDT",f,origin+100,100));
            assertFalse(s.forecast("linear:BTCUSDT",f,origin+200,100));
            for(int i=0;i<5;i++)s.write("linear:BTCUSDT",Collections.singletonList(bar(origin+i*MIN,mid[i])));
            assertEquals(6,s.load("linear:BTCUSDT").size());
            String score=s.score("linear:BTCUSDT");assertTrue(score.contains("+1м: n=1"));assertTrue(score.contains("+5м: n=1"));assertTrue(score.contains("100.0%"));
            s.write("linear:BTCUSDT",Collections.singletonList(bar(origin,999)));assertEquals(101,s.load("linear:BTCUSDT").get(origin).c,0);
        }finally{c.deleteDatabase(name);}
    }
    @Test public void flowArchiveIsImmutableAndMigrationPreservesRows(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="flow-test-"+UUID.randomUUID()+".db";String market="linear:BTCUSDT";
        try(Store s=new Store(c,name)){
            OrderFlow f=new OrderFlow();f.add(T,100,2,true,"a",false,T);
            NavigableMap<Long,Bar> bars=new TreeMap<>();bars.put(T,new Bar(T,100,100,100,100,2));
            Map<String,List<OrderFlow.Sample>> data=new HashMap<>();data.put(market,f.settled(T+2*MIN,bars));
            assertEquals(1,s.writeFlow(data,T+2*MIN));assertEquals(0,s.writeFlow(data,T+3*MIN));
            try(Cursor r=s.getReadableDatabase().rawQuery("SELECT available_at,buy FROM flow_minutes",null)){assertTrue(r.moveToFirst());assertEquals(T+2*MIN,r.getLong(0));assertEquals(200,r.getDouble(1),0);assertFalse(r.moveToNext());}
        }finally{c.deleteDatabase(name);}
    }
    @Test public void migration2And4RetainExistingTablesAndRows(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String id="linear:BTCUSDT";
        for(int version:new int[]{2,4}){
            String name="migration-"+version+"-"+UUID.randomUUID()+".db";
            try{
                try(Store original=new Store(c,name)){
                    original.write(id,Collections.singletonList(bar(T,100)));
                    SQLiteDatabase d=original.getWritableDatabase();
                    d.execSQL("INSERT INTO forecasts(m,origin,created,path) VALUES(?,?,?,?)",new Object[]{id,T+MIN,T+MIN+1,"101,102,103,104,105"});
                    d.execSQL("INSERT INTO forecast_points(m,origin,h,anchor,median,lo,hi) VALUES(?,?,?,?,?,?,?)",new Object[]{id,T+MIN,1,100,101,99,102});
                    if(version==4){
                        d.execSQL("INSERT INTO flow_minutes VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{id,T,T+2*MIN,100d,0d,0d,1d,1,1});
                        d.execSQL("INSERT INTO scalp_points(m,origin,h,model,created,anchor,median,lo,hi) VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{id,T+MIN,1,"cscalp-knn-v1-own",T+MIN+1,100,101,99,102});
                    }
                    for(String table:new String[]{"prediction_provenance","prediction_membership","forecast_outcomes","scalp_outcomes","bar_conflicts","bar_lineage"})d.execSQL("DROP TABLE "+table);
                    if(version==2){d.execSQL("DROP TABLE flow_minutes");d.execSQL("DROP TABLE scalp_points");d.execSQL("DROP INDEX IF EXISTS forecast_points_pending");d.execSQL("DROP INDEX IF EXISTS forecasts_pending");}
                    d.setVersion(version);
                }
                try(Store migrated=new Store(c,name)){
                    SQLiteDatabase d=migrated.getReadableDatabase();assertEquals(7,d.getVersion());assertEquals(100,migrated.load(id).get(T).c,0);
                    for(String table:new String[]{"forecasts","forecast_points","flow_minutes","scalp_points","bar_lineage","bar_conflicts","forecast_outcomes","scalp_outcomes","prediction_provenance","prediction_membership"}){
                        long expected=Arrays.asList("forecasts","forecast_points").contains(table)||version==4&&Arrays.asList("flow_minutes","scalp_points").contains(table)?1:0;
                        assertEquals(table,expected,android.database.DatabaseUtils.longForQuery(d,"SELECT count(*) FROM "+table,null));
                    }
                    try(Cursor check=d.rawQuery("PRAGMA quick_check",null)){assertTrue(check.moveToFirst());assertEquals("ok",check.getString(0));}
                }
            }finally{c.deleteDatabase(name);}
        }
    }
    @Test public void chartViewportStateControls(){
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
            com.enaclee.enaverse.ui.MarketChart chart=new com.enaclee.enaverse.ui.MarketChart(InstrumentationRegistry.getInstrumentation().getTargetContext());
            chart.restoreViewport(T,100,T-MIN);assertEquals(100,chart.visibleBars());assertFalse(chart.isLive());
            chart.zoom(2);assertEquals(50,chart.visibleBars());assertEquals(T,chart.anchor());
            chart.restoreManualPrice(100,4);chart.releaseSnapshot();
            assertEquals(50,chart.visibleBars());assertEquals(T,chart.anchor());assertEquals(T-MIN,chart.selectedMinute());
            assertEquals(100d,chart.priceCenter(),0);assertEquals(4d,chart.priceExtent(),0);
            chart.interval(5);assertEquals(5,chart.interval());assertTrue(chart.isLive());assertEquals(-1,chart.selectedMinute());
            chart.restoreViewport(T,20,T);chart.live();assertTrue(chart.isLive());assertEquals(-1,chart.selectedMinute());
        });
    }
    @Test public void portableBackupRestoresAllTablesAndRejectsDamage()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String original="backup-source-"+UUID.randomUUID()+".db",destination="backup-dest-"+UUID.randomUUID()+".db",bad="backup-bad-"+UUID.randomUUID()+".db",market="linear:BTCUSDT";
        long t=(System.currentTimeMillis()/MIN-30)*MIN,origin=t+MIN;
        byte[] snapshot;
        try(Store source=new Store(c,original);Store target=new Store(c,destination);Store broken=new Store(c,bad)){
            source.write(market,Collections.singletonList(bar(t,100)));
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            Forecast.Result prediction=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
            assertTrue(source.forecast(market,prediction,origin+100,100));
            for(int i=0;i<5;i++)source.write(market,Collections.singletonList(bar(origin+i*MIN,mid[i])));
            OrderFlow f=new OrderFlow();f.add(t,100,1,true,"a",false,t);
            NavigableMap<Long,Bar> bars=new TreeMap<>();bars.put(t,bar(t,100));
            Map<String,List<OrderFlow.Sample>> data=new HashMap<>();data.put(market,f.settled(t+2*MIN,bars));assertEquals(1,source.writeFlow(data,t+2*MIN));
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            assertEquals(13,com.enaclee.enaverse.data.ResearchBackup.exportTo(source.getWritableDatabase(),out));snapshot=out.toByteArray();
            assertEquals(13,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(snapshot)));
            assertEquals(source.score(market),target.score(market));assertEquals(6,target.load(market).size());
            try(Cursor rows=target.getReadableDatabase().rawQuery("SELECT count(*) FROM flow_minutes",null)){assertTrue(rows.moveToFirst());assertEquals(1,rows.getInt(0));}
            try{com.enaclee.enaverse.data.ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(snapshot));fail("Nonempty restore accepted");}catch(java.io.IOException expected){}
            byte[] truncated=Arrays.copyOf(snapshot,snapshot.length-10);
            try{com.enaclee.enaverse.data.ResearchBackup.restoreFrom(broken.getWritableDatabase(),new java.io.ByteArrayInputStream(truncated));fail("Truncated backup accepted");}catch(Exception expected){}
            assertTrue(broken.load(market).isEmpty());
        }finally{c.deleteDatabase(original);c.deleteDatabase(destination);c.deleteDatabase(bad);}
    }
    @Test public void scalpJournalIsSeparateImmutableAndBackupCompatible()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="scalp-source-"+UUID.randomUUID()+".db",b="scalp-restore-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=(System.currentTimeMillis()/MIN-30)*MIN,origin=t+MIN;
        try(Store source=new Store(c,a);Store target=new Store(c,b)){
            source.write(id,Collections.singletonList(bar(t,100)));
            double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
            ScalpStudy.Result r=new ScalpStudy.Result("HISTORICAL_SCREEN_PASSED",origin,100,300,100,32,true,true,1,2,2,.8,.7,.3,new double[][]{mid.clone()},lo,mid,hi,ScalpStructure.compute(new TreeMap<>()));
            assertTrue(source.scalpForecast(id,r,origin+100));assertFalse(source.scalpForecast(id,r,origin+200));
            assertEquals("0 оценённых прогнозов",source.score(id));
            for(int j=0;j<5;j++)source.write(id,Collections.singletonList(bar(origin+j*MIN,mid[j])));
            assertTrue(source.scalpScore(id).contains("n=1"));assertTrue(source.scalpScore(id).contains("100.0%"));
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            assertEquals(11,com.enaclee.enaverse.data.ResearchBackup.exportTo(source.getWritableDatabase(),out));
            assertEquals(11,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(out.toByteArray())));
            assertEquals(source.scalpScore(id),target.scalpScore(id));assertEquals(6,target.load(id).size());
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }
    @Test public void migration3AndLegacyBackupRetainArchive()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="legacy3-"+UUID.randomUUID()+".db",b="legacy3-restore-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=(System.currentTimeMillis()/MIN-30)*MIN;
        try{
            try(Store source=new Store(c,a)){
                source.write(id,Collections.singletonList(bar(t,100)));
                SQLiteDatabase db=source.getWritableDatabase();db.execSQL("DROP TABLE scalp_points");db.setVersion(3);
            }
            try(Store source=new Store(c,a);Store target=new Store(c,b)){
                assertEquals(7,source.getReadableDatabase().getVersion());assertEquals(1,source.load(id).size());
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
                assertEquals(1,com.enaclee.enaverse.data.ResearchBackup.exportTo(source.getWritableDatabase(),out));
                String[] lines=out.toString("UTF-8").split("\n");
                String body=lines[0].replace("\"schema\":7","\"schema\":3")+"\n"+lines[1]+"\n";
                byte[] bytes=body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
                StringBuilder hex=new StringBuilder();for(byte v:hash)hex.append(String.format(Locale.US,"%02x",v&255));
                String legacy=body+new org.json.JSONObject().put("rows",1).put("sha256",hex.toString()).toString()+"\n";
                assertEquals(1,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(legacy.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
                assertEquals(100,target.load(id).get(t).c,0);
            }
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }
    @Test public void observedLineageAndConflictsSurviveBackup()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="lineage-"+UUID.randomUUID()+".db",b="lineage-copy-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),t=(now/MIN-10)*MIN;
        try(Store s=new Store(c,a);Store restored=new Store(c,b)){
            s.write(id,Collections.singletonList(bar(t-MIN,90)));
            assertEquals(1,s.writeObserved(id,Collections.singletonList(bar(t,100)),Store.BarSource.WS_CONFIRMED,now,now-1).inserted);
            long available;try(Cursor r=s.getReadableDatabase().rawQuery("SELECT received_at,published_at,available_at FROM bar_lineage",null)){assertTrue(r.moveToFirst());assertEquals(now,r.getLong(0));assertEquals(now-1,r.getLong(1));assertFalse(r.isNull(2));available=r.getLong(2);assertTrue(available>=now);}
            assertTrue(s.loadAsOf(id,now-1,10).isEmpty());assertEquals(1,s.loadAsOf(id,available,10).size());
            long beforeConflict=s.conflictRevision();
            Store.WriteResult conflict=s.writeObserved(id,Collections.singletonList(bar(t,999)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals(beforeConflict+1,s.conflictRevision());
            assertEquals(1,conflict.conflicts);assertEquals(100,conflict.canonical.get(t).c,0);assertTrue(s.loadAsOf(id,System.currentTimeMillis(),10).isEmpty());
            assertEquals(0,s.writeObserved(id,Collections.singletonList(bar(t,100)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0).conflicts);
            assertEquals(beforeConflict+1,s.conflictRevision());
            org.json.JSONArray row=s.archiveRows(id,"bar_conflicts",0,0,10).getJSONArray("rows").getJSONArray(0);assertEquals(1,row.getInt(1));assertEquals(row.getLong(2),row.getLong(3));
            assertEquals(1,s.writeObserved(id,Collections.singletonList(bar(t,998)),Store.BarSource.REST_HISTORY,row.getLong(2)-1,0).conflicts);
            row=s.archiveRows(id,"bar_conflicts",0,0,10).getJSONArray("rows").getJSONArray(0);assertEquals(2,row.getInt(1));assertEquals(999,row.getDouble(8),0);assertEquals(row.getLong(2),row.getLong(3));
            try{s.writeObserved(id,Collections.singletonList(bar((now/MIN+1)*MIN,100)),Store.BarSource.WS_CONFIRMED,now,0);fail("Future candle accepted");}catch(IllegalArgumentException expected){}
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();assertEquals(4,com.enaclee.enaverse.data.ResearchBackup.exportTo(s.getWritableDatabase(),out));
            assertEquals(4,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(restored.getWritableDatabase(),new java.io.ByteArrayInputStream(out.toByteArray())));
            assertEquals(100,restored.load(id).get(t).c,0);assertEquals(1,restored.archiveRows(id,"bar_lineage",0,0,10).getJSONArray("rows").length());assertTrue(restored.loadAsOf(id,System.currentTimeMillis(),10).isEmpty());
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }
    @Test public void publicationGateAppliesToBothModels(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="gate-"+UUID.randomUUID()+".db";
        long now=System.currentTimeMillis(),origin=(now/MIN-10)*MIN;
        double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
        Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
        ScalpStudy.Result r=new ScalpStudy.Result("HISTORICAL_SCREEN_PASSED",origin,100,300,100,32,true,true,1,2,2,.8,.7,.3,new double[][]{mid.clone()},lo,mid,hi,ScalpStructure.compute(new TreeMap<>()));
        try(Store s=new Store(c,name)){
            String id="linear:BTCUSDT";
            assertFalse(s.forecast(id,f,origin+100,100));assertFalse(s.scalpForecast(id,r,origin+100));
            s.write(id,Collections.singletonList(bar(origin-MIN,100)));
            assertFalse(s.forecast(id,f,origin+100,99));
            s.write(id,Collections.singletonList(bar(origin,101)));
            assertFalse(s.forecast(id,f,origin+100,100));assertFalse(s.scalpForecast(id,r,origin+100));
            String late="linear:ETHUSDT";
            s.writeObserved(late,Collections.singletonList(bar(origin-MIN,100)),Store.BarSource.REST_HISTORY,now,0);
            assertFalse(s.forecast(late,f,origin+100,100));assertFalse(s.scalpForecast(late,r,origin+100));
            String conflict="linear:SOLUSDT";
            s.write(conflict,Collections.singletonList(bar(origin-MIN,100)));
            s.writeObserved(conflict,Collections.singletonList(bar(origin-MIN,102)),Store.BarSource.REST_HISTORY,now,0);
            assertFalse(s.forecast(conflict,f,origin+100,100));assertFalse(s.scalpForecast(conflict,r,origin+100));
            String valid="linear:XRPUSDT";
            s.write(valid,Collections.singletonList(bar(origin-MIN,100)));
            assertTrue(s.forecast(valid,f,origin+100,100));assertTrue(s.scalpForecast(valid,r,origin+100));
            assertFalse(s.forecast(valid,f,origin+200,100));assertFalse(s.scalpForecast(valid,r,origin+200));
        }finally{c.deleteDatabase(name);}
    }
    @Test public void observedOutcomesAreAtomicAndRetainRealTimes()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="outcomes-"+UUID.randomUUID()+".db",b="outcome-copy-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),origin=(now/(30*MIN)-1)*30*MIN;
        double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
        Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
        ScalpStudy.Result r=new ScalpStudy.Result("HISTORICAL_SCREEN_PASSED",origin,100,300,100,32,true,true,1,2,2,.8,.7,.3,new double[][]{mid.clone()},lo,mid,hi,ScalpStructure.compute(new TreeMap<>()));
        try(Store s=new Store(c,a);Store restored=new Store(c,b)){
            s.write(id,Collections.singletonList(bar(origin-MIN,100)));
            assertTrue(s.forecast(id,f,origin+100,100));assertTrue(s.scalpForecast(id,r,origin+100));
            assertEquals(0,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
            // Inject a failure in the second journal: neither actual nor its evidence may survive.
            s.getWritableDatabase().execSQL("CREATE TRIGGER fixture_abort_outcome BEFORE UPDATE OF actual ON scalp_points WHEN NEW.actual IS NOT NULL BEGIN SELECT RAISE(ABORT,'fixture failure'); END");
            try{s.writeObserved(id,Collections.singletonList(bar(origin,101)),Store.BarSource.REST_HISTORY,now,0);fail("Expected atomic rollback");}catch(android.database.sqlite.SQLiteException expected){}
            assertEquals(0,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
            assertEquals(0,s.archiveRows(id,"scalp_outcomes",0,0,10).getJSONArray("rows").length());
            assertTrue(s.archiveRows(id,"forecast_points",0,0,10).getJSONArray("rows").getJSONArray(0).isNull(6));
            assertTrue(s.archiveRows(id,"scalp_points",0,0,10).getJSONArray("rows").getJSONArray(0).isNull(8));
            assertEquals(101,s.load(id).get(origin).c,0);
            s.getWritableDatabase().execSQL("DROP TRIGGER fixture_abort_outcome");
            assertEquals(0,s.writeObserved(id,Collections.singletonList(bar(origin,101)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0).inserted);
            org.json.JSONArray row=s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").getJSONArray(0);
            assertEquals(origin,row.getLong(0));assertEquals(1,row.getInt(1));assertEquals(origin+MIN,row.getLong(2));assertEquals(now,row.getLong(3));assertTrue(row.getLong(4)>=now);assertTrue(row.getLong(5)>=row.getLong(4));
            assertEquals(row.toString(),s.archiveRows(id,"scalp_outcomes",0,0,10).getJSONArray("rows").getJSONArray(0).toString());
            s.writeObserved(id,Arrays.asList(bar(origin+MIN,102),bar(origin+MIN,999)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals(1,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
            assertTrue(s.archiveRows(id,"forecast_points",0,0,10).getJSONArray("rows").getJSONArray(1).isNull(6));
            assertTrue(s.archiveRows(id,"scalp_points",0,0,10).getJSONArray("rows").getJSONArray(1).isNull(8));
            // A later discrepancy never rewrites an already observed result.
            s.writeObserved(id,Collections.singletonList(bar(origin,888)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals(row.toString(),s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").getJSONArray(0).toString());
            assertEquals(101,s.archiveRows(id,"forecast_points",0,0,10).getJSONArray("rows").getJSONArray(0).getDouble(6),0);
            assertEquals("0 оценённых прогнозов",s.score(id));assertTrue(s.scalpExperience(id).isEmpty());
            s.writeObserved(id,Arrays.asList(bar(origin+2*MIN,103),bar(origin+3*MIN,104),bar(origin+4*MIN,105)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
            assertEquals(4,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
            assertEquals(3,s.scalpExperience(id).size());assertFalse(s.score(id).contains("+1м:"));assertTrue(s.score(id).contains("+5м: n=1"));assertTrue(s.scalpScore(id).contains("известно 1 / неизвестно 0"));
            try(Cursor q=s.getReadableDatabase().rawQuery("SELECT actual,actual_at FROM forecasts WHERE m=?",new String[]{id})){assertTrue(q.moveToFirst());assertEquals(105,q.getDouble(0),0);assertEquals(origin+5*MIN,q.getLong(1));}
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();long count=com.enaclee.enaverse.data.ResearchBackup.exportTo(s.getWritableDatabase(),out);
            assertEquals(count,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(restored.getWritableDatabase(),new java.io.ByteArrayInputStream(out.toByteArray())));
            assertEquals(s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").toString(),restored.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").toString());
            assertEquals(s.archiveRows(id,"scalp_outcomes",0,0,10).getJSONArray("rows").toString(),restored.archiveRows(id,"scalp_outcomes",0,0,10).getJSONArray("rows").toString());
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }
    @Test public void migration5DoesNotInventLegacyOutcomeTimes()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="outcomes-v5-"+UUID.randomUUID()+".db",b="outcomes-v5-restore-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long now=System.currentTimeMillis(),origin=(now/MIN-10)*MIN;
        double[] mid={101,102,103,104,105},lo={99,100,101,102,103},hi={102,103,104,105,106};
        try{
            try(Store s=new Store(c,a)){
                s.write(id,Collections.singletonList(bar(origin-MIN,100)));
                Forecast.Result f=new Forecast.Result("SHADOW_HISTORICAL_SCREEN",100,50,45,origin,1,2,2,.8,.2,0,0,mid,lo,hi);
                assertTrue(s.forecast(id,f,origin+100,100));s.write(id,Collections.singletonList(bar(origin,101)));
                SQLiteDatabase db=s.getWritableDatabase();db.execSQL("DROP TABLE forecast_outcomes");db.execSQL("DROP TABLE scalp_outcomes");db.setVersion(5);
            }
            try(Store s=new Store(c,a);Store target=new Store(c,b)){
                assertEquals(7,s.getReadableDatabase().getVersion());assertEquals(101,s.archiveRows(id,"forecast_points",0,0,10).getJSONArray("rows").getJSONArray(0).getDouble(6),0);
                assertEquals(0,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
                assertTrue(s.score(id).contains("известно 0 / неизвестно 1"));
                s.writeObserved(id,Collections.singletonList(bar(origin,101)),Store.BarSource.REST_HISTORY,System.currentTimeMillis(),0);
                assertEquals(0,s.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
                java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();long rows=com.enaclee.enaverse.data.ResearchBackup.exportTo(s.getWritableDatabase(),out);
                String[] lines=out.toString("UTF-8").split("\n");StringBuilder body=new StringBuilder(lines[0].replace("\"schema\":7","\"schema\":5")).append("\n");for(int i=1;i<lines.length-1;i++)body.append(lines[i]).append("\n");
                byte[] hash=java.security.MessageDigest.getInstance("SHA-256").digest(body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String legacy=body.toString()+new org.json.JSONObject().put("rows",rows).put("sha256",com.enaclee.enaverse.data.ResearchBackup.hex(hash)).toString()+"\n";
                assertEquals(rows,com.enaclee.enaverse.data.ResearchBackup.restoreFrom(target.getWritableDatabase(),new java.io.ByteArrayInputStream(legacy.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
                assertEquals(101,target.archiveRows(id,"forecast_points",0,0,10).getJSONArray("rows").getJSONArray(0).getDouble(6),0);
                assertEquals(0,target.archiveRows(id,"forecast_outcomes",0,0,10).getJSONArray("rows").length());
            }
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }
    @Test public void replayUsesOnlyDecisionAvailableBars()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="replay-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long decision=(System.currentTimeMillis()/MIN-10)*MIN+1000,end=decision/MIN*MIN;
        try(Store s=new Store(c,name)){
            s.write(id,Arrays.asList(bar(end-MIN,100),bar(end-2*MIN,99),bar(end-3*MIN,98),bar(end-4*MIN,97),bar(end-5*MIN,96),bar(end,999)));
            SQLiteDatabase db=s.getWritableDatabase();
            for(int i:new int[]{1,2,4,5}){
                long t=end-i*MIN,received=t+MIN,available=i==2?decision+1:received;
                db.execSQL("INSERT INTO bar_lineage(m,t,source,received_at,published_at,available_at) VALUES(?,?,?, ?,NULL,?)",new Object[]{id,t,"WS_CONFIRMED",received,available});
            }
            db.execSQL("INSERT INTO bar_conflicts(m,t,n,first_seen,last_seen,source,o,h,l,c,v) VALUES(?,?,1,?,?,?,100,101,99,100,1)",new Object[]{id,end-4*MIN,decision,decision,"REST_HISTORY"});
            ReplayWindow r=s.replayWindow(id,decision,6);
            assertEquals(2,r.count(ReplayWindow.Quality.ELIGIBLE));assertEquals(1,r.count(ReplayWindow.Quality.LATE));assertEquals(1,r.count(ReplayWindow.Quality.UNKNOWN_LINEAGE));assertEquals(1,r.count(ReplayWindow.Quality.CONFLICT_KNOWN));assertEquals(1,r.count(ReplayWindow.Quality.MISSING));
            assertEquals(1,r.contiguousTail());assertEquals(100,r.eligible().lastEntry().getValue().c,0);assertFalse(r.eligible().containsKey(end));
            db.execSQL("INSERT INTO bar_conflicts(m,t,n,first_seen,last_seen,source,o,h,l,c,v) VALUES(?,?,1,?,?,?,101,102,100,101,1)",new Object[]{id,end-MIN,decision+1,decision+1,"REST_HISTORY"});
            ReplayWindow again=s.replayWindow(id,decision,6);assertEquals(r.inputSha256,again.inputSha256);
            assertFalse(s.replayWindow(id,decision+1,6).eligible().containsKey(end-MIN));
            assertEquals(2,again.json(true).getJSONArray("eligible_rows").length());
            assertEquals(0,s.replayWindow("spot:BTCUSDT",decision,6).eligible().size());
            String retired="linear:XAUTUSDT-OLD";
            s.write(retired,Collections.singletonList(bar(end-MIN,50)));
            assertTrue(s.hasArchivedMarket(retired));assertFalse(s.hasArchivedMarket("spot:BTCUSDT"));
            org.json.JSONObject first=s.archivedMarkets("",1);
            assertEquals(id,first.getJSONArray("markets").getString(0));assertTrue(first.getBoolean("has_more"));
            org.json.JSONObject second=s.archivedMarkets(first.getString("next_after"),1);
            assertEquals(retired,second.getJSONArray("markets").getString(0));assertFalse(second.getBoolean("has_more"));assertTrue(second.isNull("next_after"));
            assertEquals(1,s.archiveRows(retired,"bars",0,0,10).getJSONArray("rows").length());
            try{s.replayWindow(id,System.currentTimeMillis()+60000,6);fail();}catch(IllegalArgumentException expected){}
        }finally{c.deleteDatabase(name);}
    }
    @Test public void serviceNotExportedAndNoTradingPermissions()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        android.content.pm.ServiceInfo s=c.getPackageManager().getServiceInfo(new android.content.ComponentName(c,com.enaclee.enaverse.AnalysisService.class),0);
        assertFalse("AnalysisService must not be exported",s.exported);
        String expected=com.enaclee.enaverse.BuildConfig.APPLICATION_ID;
        assertTrue("Unexpected application ID: "+expected,
                "com.enaclee.enaverse".equals(expected)||"com.enaclee.enaverse.studio".equals(expected)
                ||"com.enaclee.enaverse.github".equals(expected));
        assertEquals(expected,c.getPackageName());
        assertEquals(expected,s.packageName);
        assertEquals(expected+".test",InstrumentationRegistry.getInstrumentation().getContext().getPackageName());
        if("com.enaclee.enaverse.github".equals(expected)){
            android.content.pm.ProviderInfo startup=c.getPackageManager().resolveContentProvider(expected+".androidx-startup",0);
            assertNotNull("Missing GitHub-specific AndroidX startup authority",startup);
            assertEquals(expected,startup.packageName);
            assertFalse(startup.exported);
        }
    }
}
