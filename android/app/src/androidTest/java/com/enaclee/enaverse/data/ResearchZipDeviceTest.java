package com.enaclee.enaverse.data;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import com.enaclee.enaverse.core.*;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static org.junit.Assert.*;
public class ResearchZipDeviceTest{
    @Test public void gapContextAndLearnedStateSurviveIndependentReads()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"review-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getFilesDir(){return root;}};
        try{
            String id="linear:BTCUSDT",session=UUID.randomUUID().toString();
            AutoScalp m=new AutoScalp();long start=System.currentTimeMillis()-3600000;
            for(int i=0;i<=600;i++){
                long t=start+5000L*i;
                m.step(t,new AutoScalp.Sample(t,99.99,100.01,.8,.6,LiveMarketState.Direction.UP,.4,.5,.1,0,0,0,0,0,.2),100,false,null,f->new Market.Quote(t,t,99.99,100.01,0));
            }
            long saved=start+3000000L;
            AutoScalpMemory.save(c,id,m,saved);
            AutoScalp restored=AutoScalpMemory.read(c,id,saved+1);
            long next=saved+5000;
            AutoScalp.Frame frame=restored.step(next,new AutoScalp.Sample(next,99.99,100.01,.8,.6,
                LiveMarketState.Direction.UP,.4,.5,.1,0,0,0,0,0,.2),false);
            assertEquals(50,frame.scores.get(2).ridgeTrainN);
            assertEquals(0,frame.scores.get(2).n);
            AutoScalp.Forecast minute=frame.decisions.get(2);
            assertNotNull(minute.adaptive);assertEquals(10,minute.adaptive.prior);
            assertEquals(0,frame.outcomes.size());
            long now=System.currentTimeMillis();
            LiveMarketState.Snapshot observed=new LiveMarketState().snapshot(null,now,1,true);
            LivePressure.Result r=LivePressure.assess(observed,null,null,null,now,1);
            FlowContext.Snapshot context=new FlowContext().observe(now,1,r,observed,null,null,false);
            AutoScalp.Frame gap=restored.step(now,null,false);
            assertTrue(LivePressureArchive.append(c,session,id,r,null,null,observed,gap,1,null,Double.NaN,null,null,
                AutoScalpAudit.InputGap.INGRESS_GAP,context));
            File[] files=new File(root,LivePressureArchive.DIR).listFiles();
            assertNotNull(files);assertEquals(1,files.length);
            JSONObject j=new JSONObject(new String(java.nio.file.Files.readAllBytes(files[0].toPath()),StandardCharsets.UTF_8));
            assertEquals("INGRESS_GAP",j.getString("input_gap"));
            assertFalse(j.getJSONObject("flow_context").getBoolean("valid"));
            assertEquals(1,j.getJSONObject("flow_context").getLong("generation"));
        }finally{removeTree(root);}
    }

    @Test public void unavailableAdvisoryCapacityDoesNotAffectRealVolumeCheck()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"disk-fixture-"+UUID.randomUUID());
        assertTrue(root.mkdirs());
        try{
            Context c=new ContextWrapper(app){
                @Override public Object getSystemService(String key){
                    if(Context.STORAGE_SERVICE.equals(key))throw new SecurityException("fixture");
                    return super.getSystemService(key);
                }
                @Override public File getDatabasePath(String name){return new File(root,name);}
            };
            assertEquals(root,DeviceBudget.databaseDirectory(c,"fixture.db"));
            assertNull(DeviceBudget.allocatableHint(c,root));
            assertTrue(DeviceBudget.hasSpace(root,1,1));
            File blocked=new File(root,"blocked");
            assertTrue(blocked.createNewFile());
            assertNull(DeviceBudget.databaseDirectory(c,"blocked/fixture.db"));
        }finally{removeTree(root);}
    }
    @Test public void legacyLearningFilesArePreservedWithoutSeedingTheNewPolicy()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"legacy-learning-"+UUID.randomUUID());
        Context c=new ContextWrapper(app){@Override public File getFilesDir(){return root;}};
        try{
            File legacy=new File(root,AutoScalpMemory.LEGACY_DIR);assertTrue(legacy.mkdirs());
            File prior=new File(legacy,"linear-BTCUSDT.json");
            byte[] evidence="legacy checkpoint fixture".getBytes(StandardCharsets.UTF_8);
            java.nio.file.Files.write(prior.toPath(),evidence);
            File v4=new File(root,AutoScalpMemory.PREVIOUS_DIR);assertTrue(v4.mkdirs());
            File previous=new File(v4,prior.getName());
            java.nio.file.Files.write(previous.toPath(),evidence);
            long now=System.currentTimeMillis();String market="linear:BTCUSDT";
            AutoScalp fresh=AutoScalpMemory.read(c,market,now);
            assertEquals(-1,fresh.restoredThrough());
            AutoScalpMemory.save(c,market,fresh,now);
            assertEquals(now,AutoScalpMemory.read(c,market,now+1).restoredThrough());
            assertArrayEquals(evidence,java.nio.file.Files.readAllBytes(prior.toPath()));
            assertArrayEquals(evidence,java.nio.file.Files.readAllBytes(previous.toPath()));
        }finally{removeTree(root);}
    }
    @Test public void corruptLearningMemoryCannotBecomeTrainingState()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"memory-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getFilesDir(){return root;}};
        try{
            long at=System.currentTimeMillis();String market="linear:BTCUSDT";
            AutoScalpMemory.save(c,market,new AutoScalp(),at);
            File file=new File(new File(root,AutoScalpMemory.DIR),"linear-BTCUSDT.json");
            JSONObject j=new JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));j.put("sha256","bad");
            java.nio.file.Files.write(file.toPath(),j.toString().getBytes(StandardCharsets.UTF_8));
            try{AutoScalpMemory.read(c,market,at+1);fail("Corruption accepted");}catch(IOException expected){}
            AutoScalp fallback=LivePressureArchive.warmStart(c,market,at+1,UUID.randomUUID().toString());
            assertEquals("REJECTED_REPLAY_FALLBACK",fallback.memoryStatus());assertEquals(-1,fallback.restoredThrough());
        }finally{File dir=new File(root,AutoScalpMemory.DIR);File[] files=dir.listFiles();if(files!=null)for(File f:files)f.delete();dir.delete();root.delete();}
    }
    @Test public void segmentRotationAndSessionAuditRetainMissingEvidence()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"audit-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getFilesDir(){return root;}};
        try{
            File first=LivePressureArchive.nextSegment(root,"pressure-fixture",5,8);try(FileOutputStream o=new FileOutputStream(first)){o.write(new byte[]{1,2,3,4,10});}
            assertEquals(first,LivePressureArchive.nextSegment(root,"pressure-fixture",3,8));
            File second=LivePressureArchive.nextSegment(root,"pressure-fixture",4,8);assertNotEquals(first,second);
            try(FileOutputStream o=new FileOutputStream(second)){o.write(new byte[]{1,2});}
            assertNotEquals(second,LivePressureArchive.nextSegment(root,"pressure-fixture",4,8));
            long t=System.currentTimeMillis();String session=UUID.randomUUID().toString();AutoScalpAudit audit=new AutoScalpAudit(session,t);
            AutoScalp model=new AutoScalp();AutoScalp.Sample sample=new AutoScalp.Sample(t,99,101,.8,.8,LiveMarketState.Direction.UP);
            audit.attempt(t);audit.saved("linear:BTCUSDT",0,model.step(t,sample,false),1000,false);
            audit.attempt(t+10000);audit.failure(t+10000,"linear:BTCUSDT",0,"ARCHIVE",new IOException("fixture"));
            JSONObject state=audit.json(t+10000);assertEquals(2,state.getLong("attempts"));assertEquals(1,state.getLong("saved"));assertEquals(1,state.getLong("failed"));assertEquals(1,state.getLong("uncaptured_intervening_5s_buckets"));assertEquals(4,state.getInt("unresolved_count"));
            MarketQualityFile.write(c,new JSONObject().put("autoscalp_audit",state));
            assertTrue(new File(new File(root,MarketQualityFile.DIR),"session-"+session+".json").isFile());
            MarketQualityFile.write(c,new JSONObject().put("autoscalp_audit",new AutoScalpAudit(UUID.randomUUID().toString(),t+10001).json(t+10001)));
            assertEquals(2,new File(root,MarketQualityFile.DIR).listFiles().length);
        }finally{removeTree(root);}
    }
    private static void removeTree(File f){File[] children=f.listFiles();if(children!=null)for(File child:children)removeTree(child);f.delete();}
    @Test public void coldStorageVerifiesBeforeDeletingAndRejectsIdentityConflict()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"cold-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getDatabasePath(String name){return new File(root,name);}};
        File source=new File(root,"pressure-fixture.jsonl");byte[] data="first\n".getBytes(StandardCharsets.UTF_8);
        try{
            java.nio.file.Files.write(source.toPath(),data);assertTrue(LongTermEvidence.preserve(c,"pressure",source));assertFalse(source.exists());
            java.nio.file.Files.write(source.toPath(),data);assertTrue(LongTermEvidence.preserve(c,"pressure",source));assertFalse(source.exists());
            java.nio.file.Files.write(source.toPath(),"different\n".getBytes(StandardCharsets.UTF_8));
            try{LongTermEvidence.preserve(c,"pressure",source);fail("Conflicting content accepted");}catch(IOException expected){}
            assertTrue(source.isFile());
            try(SQLiteDatabase db=SQLiteDatabase.openDatabase(c.getDatabasePath(LongTermEvidence.NAME).getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY)){
                assertEquals(1,android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM evidence",null));
                try(android.database.Cursor r=db.rawQuery("SELECT raw_bytes,gzip FROM evidence",null)){assertTrue(r.moveToFirst());assertArrayEquals(data,LongTermEvidence.expand(r.getBlob(1),r.getInt(0)));}
            }
        }finally{removeTree(root);}
    }
    @Test public void datedInstrumentMemoryAndLongTermFeatureNames()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"dated-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getFilesDir(){return root;}@Override public File getDatabasePath(String name){return new File(root,name);}};
        try{
            long now=System.currentTimeMillis();String market="linear:XAUTUSDT-27MAR";
            AutoScalpMemory.save(c,market,new AutoScalp(),now);
            assertEquals(now,AutoScalpMemory.read(c,market,now+1).restoredThrough());
            File feature=new File(root,"feature-123-linear-XAUTUSDT-27MAR.json");
            java.nio.file.Files.write(feature.toPath(),"{}".getBytes(StandardCharsets.UTF_8));assertTrue(LongTermEvidence.preserve(c,"feature",feature));assertFalse(feature.exists());
        }finally{removeTree(root);}
    }
    @Test public void actualDatabaseArchiveAndManifest()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"zip-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getDatabasePath(String name){return new File(root,name);}@Override public File getFilesDir(){return root;}};
        File db=c.getDatabasePath("enacore7.db"),archive=new File(root,"export.zip"),extracted=new File(root,"copy.db");
        File dir=new File(root,"research-datasets");assertTrue(dir.mkdirs());File sample=new File(dir,"fixture.end");byte[] expected={1,2,3};
        try{
            try(SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(db,null)){d.execSQL("CREATE TABLE fixture(value INTEGER)");d.execSQL("INSERT INTO fixture VALUES(42)");}
            try(OutputStream o=new FileOutputStream(sample)){o.write(expected);}
            try(OutputStream o=new FileOutputStream(new File(dir,"fixture.pending"))){o.write(1);}
            try(OutputStream o=new FileOutputStream(c.getDatabasePath("assistant-auth-v1.db"))){o.write(2);}
            long t=1800000000000L,now=t+2*Market.MIN;String symbol="linear:BTCUSDT";
            Book book=new Book();Market.Quote quote=book.apply(true,1,now,now,new double[][]{{100,2},{99,3}},new double[][]{{101,4}});
            OrderFlow flow=new OrderFlow();assertTrue(flow.add(t,100,2,true,"a",false,t));NavigableMap<Long,Market.Bar> bars=new TreeMap<>();bars.put(t,new Market.Bar(t,100,100,100,100,2));
            DerivativeState deriv=new DerivativeState();assertTrue(deriv.accept(true,now,now,1,100d,100d,.001,42d));
            // Use the real Context for SQLiteOpenHelper absolute-path resolution. The wrapper is only for ZIP enumeration.
            try(MarketObservationArchive evidence=new MarketObservationArchive(app,c.getDatabasePath(MarketObservationArchive.NAME).getAbsolutePath())){
                MarketObservationArchive.Input observed=new MarketObservationArchive.Input(symbol,now,0,quote,book.levels(now,0),deriv.snapshot(now),null,flow.archiveMinutes(now,bars),false);
                MarketObservationArchive.Result saved=evidence.append(Collections.singletonList(observed),now,"UNKNOWN");assertEquals(2,saved.inserted);
                assertEquals(2,evidence.append(Collections.singletonList(observed),now+1,"UNKNOWN").duplicates);
                JSONObject depth=evidence.load(symbol,MarketObservationArchive.MARKET,t,now+1,10).get(0);
                assertEquals(now,depth.getLong("archive_attempt_at_ms"));assertEquals(2,depth.getJSONObject("payload").getJSONObject("book_l50").getJSONArray("bids").length());
                assertEquals(42d,depth.getJSONObject("payload").getJSONObject("derivatives").getJSONObject("OPEN_INTEREST").getDouble("value"),0);
                JSONObject bins=evidence.load(symbol,MarketObservationArchive.FOOTPRINT,t,now+1,10).get(0).getJSONObject("payload");
                assertEquals("RECONCILED",bins.getString("coverage"));assertEquals(200d,bins.getDouble("buy_quote_notional"),0);
                ChartEvidence chart=ChartEvidence.read(evidence,symbol,now+1);
                assertEquals("OK",chart.status);assertEquals(1,chart.minutes.size());assertEquals(1,chart.depth.size());
                assertEquals(3,chart.depth.get(0).levels.size());assertEquals(now,chart.depth.get(0).publishedAt);
                com.enaclee.enaverse.ui.ChartViewport.Time time=new com.enaclee.enaverse.ui.ChartViewport.Time(Long.MAX_VALUE,t,now,Market.MIN,8,0,400);
                com.enaclee.enaverse.ui.FootprintModel.Frame archived=com.enaclee.enaverse.ui.FootprintModel.capture(Collections.emptyList(),chart,time);
                assertEquals(1,archived.archivedMinutes);assertEquals(1,archived.cells.size());assertEquals(200d,archived.cells.get(0).buy,0);
                com.enaclee.enaverse.ui.FootprintModel.Frame merged=com.enaclee.enaverse.ui.FootprintModel.capture(flow.snapshot(now,bars),chart,time);
                assertEquals(1,merged.observedMinutes);assertEquals(1,merged.cells.size());assertEquals(200d,merged.cells.get(0).buy,0);assertEquals(0,merged.archivedMinutes);
                com.enaclee.enaverse.ui.FootprintModel.Frame partial=com.enaclee.enaverse.ui.FootprintModel.capture(flow.snapshot(now),chart,time);
                assertEquals(1,partial.archivedMinutes);assertFalse(partial.cells.get(0).partial);
                com.enaclee.enaverse.ui.HeatmapModel.Frame heat=com.enaclee.enaverse.ui.HeatmapModel.capture(chart,time);
                assertEquals(1,heat.samples.size());assertEquals(4d,heat.maxQuantity,0);
                com.enaclee.enaverse.ui.ChartViewport.Time earlier=new com.enaclee.enaverse.ui.ChartViewport.Time(t,t,now,Market.MIN,8,0,400);
                assertEquals(com.enaclee.enaverse.ui.HeatmapModel.State.NO_OBSERVATIONS,com.enaclee.enaverse.ui.HeatmapModel.capture(chart,earlier).state);
                ChartEvidence mismatch=ChartEvidence.parse("spot:ETHUSDT",now+1,evidence.load(symbol,MarketObservationArchive.FOOTPRINT,t,now+1,10),evidence.load(symbol,MarketObservationArchive.MARKET,t,now+1,10));
                assertEquals("REJECTED_ROWS_2",mismatch.status);assertTrue(mismatch.minutes.isEmpty());assertTrue(mismatch.depth.isEmpty());
                java.util.List<com.enaclee.enaverse.ui.FlowSeries.Point> delta=com.enaclee.enaverse.ui.FlowSeries.capture(flow.snapshot(now),chart,time);
                assertEquals(1,delta.size());assertTrue(delta.get(0).archived);assertEquals(200d,delta.get(0).cvd,0);
                long later=now+MarketObservationArchive.RETAIN_MS+1;
                MarketObservationArchive.Input absent=new MarketObservationArchive.Input(symbol,later,0,null,null,null,null,Collections.emptyList(),false);
                MarketObservationArchive.Result expiry=evidence.append(Collections.singletonList(absent),later,"UNKNOWN");assertEquals(0,expiry.inserted);assertEquals(0,expiry.expired);
                assertEquals(1,evidence.load(symbol,MarketObservationArchive.MARKET,t,now+1,10).size());
                // New snapshot after expiry uses its own actual fixture timestamp, not a backwards write.
                Book laterBook=new Book();Market.Quote laterQuote=laterBook.apply(true,1,later,later,new double[][]{{100,2}},new double[][]{{101,4}});
                MarketObservationArchive.Input latest=new MarketObservationArchive.Input(symbol,later,0,laterQuote,laterBook.levels(later,0),null,null,Collections.emptyList(),false);
                assertEquals(1,evidence.append(Collections.singletonList(latest),later,"UNKNOWN").inserted);
            }
            String session=UUID.randomUUID().toString();
            long pressureAt=System.currentTimeMillis();LiveMarketState live=new LiveMarketState();
            LiveMarketState.Snapshot observed=live.snapshot(null,pressureAt,0,false);
            LivePressure.Result pressure=LivePressure.assess(observed,null,null,null,pressureAt,0);
            AutoScalp.Frame frame=new AutoScalp().step(pressureAt,null,false);
            LivePressureArchive.append(c,session,symbol,pressure,null,null,observed,frame,0);
            AutoScalpMemory.save(c,symbol,new AutoScalp(),pressureAt);
            assertEquals(pressureAt,AutoScalpMemory.read(c,symbol,pressureAt+1).restoredThrough());
            String pressurePath="09_live_pressure/"+LivePressureArchive.DIR+"/pressure-"+(pressureAt/300000)+"-"+session+".jsonl";
            File scenarioDb=c.getDatabasePath(ScenarioEventJournal.NAME);
            // Exact prior schema v1, created on disk before SQLiteOpenHelper upgrades it.
            try(SQLiteDatabase old=SQLiteDatabase.openOrCreateDatabase(scenarioDb,null)){
                old.execSQL("CREATE TABLE scenario_events(session TEXT NOT NULL,seq INTEGER NOT NULL,build TEXT NOT NULL,m TEXT NOT NULL,generation INTEGER NOT NULL,origin INTEGER NOT NULL,observed INTEGER NOT NULL,kind TEXT NOT NULL,reason TEXT NOT NULL,journaled INTEGER NOT NULL,bid REAL,ask REAL,PRIMARY KEY(session,seq)) WITHOUT ROWID");
                old.execSQL("CREATE INDEX scenario_market_origin ON scenario_events(m,origin,observed)");
                old.execSQL("INSERT INTO scenario_events(session,seq,build,m,generation,origin,observed,kind,reason,journaled,bid,ask) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)",new Object[]{session,1,com.enaclee.enaverse.BuildConfig.SOURCE_SHA,symbol,1,t,now,"INVALIDATED","QUOTE_CONFLICT",0,100,101});
                old.setVersion(1);
            }
            try(ScenarioEventJournal journal=new ScenarioEventJournal(app,scenarioDb.getAbsolutePath())){
                assertEquals(2,journal.getReadableDatabase().getVersion());
                assertEquals(1,android.database.DatabaseUtils.longForQuery(journal.getReadableDatabase(),"SELECT count(*) FROM scenario_events WHERE seq=1 AND horizon_evidence IS NULL AND reason='QUOTE_CONFLICT'",null));
                ScenarioEventJournal.Event event=new ScenarioEventJournal.Event(session,1,symbol,1,t,now,"INVALIDATED","QUOTE_CONFLICT",false,100,101);
                journal.append(Collections.singletonList(event));journal.append(Collections.singletonList(event));
                try{journal.append(Collections.singletonList(new ScenarioEventJournal.Event(session,1,symbol,1,t,now,"INVALIDATED","SESSION_RESET",false,100,101)));fail("Identity collision accepted");}catch(IllegalStateException expectedCollision){}
                assertEquals(1,android.database.DatabaseUtils.longForQuery(journal.getReadableDatabase(),"SELECT count(*) FROM scenario_events",null));
                assertEquals(0,android.database.DatabaseUtils.longForQuery(journal.getReadableDatabase(),"SELECT journaled FROM scenario_events",null));
                ScenarioEventJournal.Event attempt=new ScenarioEventJournal.Event(session,2,symbol,1,t,now,"ATTEMPT","HORIZON_SCREEN_NOT_PASSED",false,100,101,"historical fixture +1m FAIL");
                journal.append(Collections.singletonList(attempt));
                assertEquals("historical fixture +1m FAIL",android.database.DatabaseUtils.stringForQuery(journal.getReadableDatabase(),"SELECT horizon_evidence FROM scenario_events WHERE seq=2",null));
            }
            MarketQualityFile.write(c,new JSONObject().put("schema","market-quality-v1").put("status","INCOMPLETE_SESSION"));
            MarketQualityFile.write(c,new JSONObject().put("schema","market-quality-v1").put("status","RUNNING_CHECKPOINT"));
            assertEquals("RUNNING_CHECKPOINT",new JSONObject(new String(java.nio.file.Files.readAllBytes(MarketQualityFile.path(c).toPath()),StandardCharsets.UTF_8)).getString("status"));
            MarketQualityFile.write(c,new JSONObject().put("schema","market-quality-v1").put("status","STOPPED_SNAPSHOT"));
            File coldFixture=new File(root,"pressure-cold-fixture.jsonl");java.nio.file.Files.write(coldFixture.toPath(),"{\"fixture\":true}\n".getBytes(StandardCharsets.UTF_8));assertTrue(LongTermEvidence.preserve(c,"pressure",coldFixture));
            ResearchZip.build(c,archive,"linear:BTCUSDT","fixture snapshot");
            try(ZipFile f=new ZipFile(archive)){
                JSONObject review=new JSONObject(new String(read(f,"01_snapshot/session-review.json"),StandardCharsets.UTF_8));
                assertEquals(12,review.getJSONArray("markets").length());
                assertEquals("NO_SESSION",review.getString("scope"));
                assertFalse(review.getBoolean("verified_stop"));
                assertNotNull(f.getEntry("01_snapshot/history-progress.json"));
                JSONObject build=new JSONObject(new String(read(f,"01_snapshot/build.json"),StandardCharsets.UTF_8));
                assertTrue(build.getLong("archive_free_bytes")>0);
                assertEquals(128L*1024*1024,build.getLong("archive_reserve_bytes"));
                assertTrue(build.has("archive_allocatable_hint_bytes"));
                assertTrue(build.isNull("archive_allocatable_hint_bytes")||build.getLong("archive_allocatable_hint_bytes")>=0);
                assertNull(f.getEntry("05_datasets/research-datasets/fixture.pending"));assertNotNull(f.getEntry("02_market/enacore7.db"));assertNotNull(f.getEntry("02_market/"+MarketObservationArchive.NAME));assertNotNull(f.getEntry("03_forecasts/"+ScenarioEventJournal.NAME));assertNotNull(f.getEntry("01_snapshot/evaluation-index.json"));
                JSONObject m=new JSONObject(new String(read(f,"manifest.json"),StandardCharsets.UTF_8));assertEquals("linear:BTCUSDT",m.getString("market"));assertFalse(m.getBoolean("personal_notes_included"));
                JSONArray entries=m.getJSONArray("entries");assertEquals(f.size()-1,entries.length());
                for(int i=0;i<entries.length();i++){JSONObject e=entries.getJSONObject(i);String path=e.getString("path");assertFalse(path.contains("assistant"));byte[] bytes=read(f,path);assertEquals(bytes.length,e.getLong("bytes"));assertEquals(ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(bytes)),e.getString("sha256"));}
                assertArrayEquals(expected,read(f,"05_datasets/research-datasets/fixture.end"));
                assertNotNull(f.getEntry("10_learning/"+AutoScalpMemory.DIR+"/linear-BTCUSDT.json"));assertNotNull(f.getEntry("01_snapshot/evidence-contract.json"));assertNotNull(f.getEntry("12_long_term/"+LongTermEvidence.NAME));
                JSONObject pressureRow=new JSONObject(new String(read(f,pressurePath),StandardCharsets.UTF_8).trim());
                assertEquals("NO_DATA",pressureRow.getString("state"));assertEquals("OBSERVATION_UNVALIDATED",pressureRow.getString("scope"));
                assertTrue(pressureRow.isNull("bid"));assertEquals(session,pressureRow.getString("session"));assertEquals(3,pressureRow.getJSONArray("windows").length());
                JSONObject auto=pressureRow.getJSONObject("auto_scalp");assertEquals("SHADOW_UNVALIDATED",auto.getString("scope"));assertEquals(0,auto.getJSONArray("decisions").length());assertEquals(3,auto.getJSONArray("session_scores").length());assertEquals(60,auto.getJSONArray("session_scores").getJSONObject(2).getInt("horizon_s"));JSONArray events=auto.getJSONArray("timeline_events");assertEquals(1,events.length());assertEquals("PAUSE",events.getJSONObject(0).getString("type"));assertEquals("NO_INPUT",events.getJSONObject(0).getString("reason"));assertEquals(pressureAt,events.getJSONObject(0).getLong("at"));
                JSONObject index=new JSONObject(new String(read(f,"01_snapshot/evaluation-index.json"),StandardCharsets.UTF_8));assertEquals("NO_LIVE_PROMOTION",index.getString("qualification"));assertEquals("MISSING",index.getJSONObject("attempts").getString("state"));assertEquals(com.enaclee.enaverse.core.WalkForward.VERSION,index.getJSONObject("versions").getString("walk_forward"));
                JSONObject quality=new JSONObject(new String(read(f,"01_snapshot/market-quality-last.json"),StandardCharsets.UTF_8));assertEquals("STOPPED_SNAPSHOT",quality.getString("status"));
                try(OutputStream o=new FileOutputStream(extracted)){o.write(read(f,"02_market/enacore7.db"));}
            }
            try(SQLiteDatabase d=SQLiteDatabase.openDatabase(extracted.getPath(),null,SQLiteDatabase.OPEN_READONLY)){assertEquals(42,android.database.DatabaseUtils.longForQuery(d,"SELECT value FROM fixture",null));}
            assertTrue(db.isFile());assertTrue(sample.isFile());
        }finally{remove(root);}
    }
    @Test public void completedPersistentJournalDoesNotBlockExportButUnknownJournalDoes()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"persist-zip-fixture-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getDatabasePath(String name){return new File(root,name);}@Override public File getFilesDir(){return root;}};
        File db=c.getDatabasePath(MarketObservationArchive.NAME),journal=new File(db.getPath()+"-journal"),zip=new File(root,"export.zip"),copy=new File(root,"copy.db");
        try{
            try(SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(db,null)){
                d.execSQL("CREATE TABLE fixture(value INTEGER)");d.execSQL("INSERT INTO fixture VALUES(42)");
            }
            // Deterministic representative of a completed SQLite PERSIST rollback journal:
            // inactive 28-byte header and nonzero retained page bytes. Not a real phone DB.
            byte[] residual=new byte[4096];Arrays.fill(residual,28,residual.length,(byte)0x55);
            try(OutputStream o=new FileOutputStream(journal)){o.write(residual);}
            byte[] original=java.nio.file.Files.readAllBytes(db.toPath());
            assertFalse(ResearchZip.unresolvedJournal(journal));
            ResearchZip.build(c,zip,"linear:BTCUSDT","fixture");
            try(ZipFile f=new ZipFile(zip)){
                assertNull(f.getEntry("02_market/"+MarketObservationArchive.NAME+"-journal"));
                assertArrayEquals(original,read(f,"02_market/"+MarketObservationArchive.NAME));
                try(OutputStream o=new FileOutputStream(copy)){o.write(read(f,"02_market/"+MarketObservationArchive.NAME));}
            }
            try(SQLiteDatabase d=SQLiteDatabase.openDatabase(copy.getPath(),null,SQLiteDatabase.OPEN_READONLY)){
                assertEquals(42,android.database.DatabaseUtils.longForQuery(d,"SELECT value FROM fixture",null));
                assertEquals("ok",android.database.DatabaseUtils.stringForQuery(d,"PRAGMA quick_check",null));
            }
            assertArrayEquals(original,java.nio.file.Files.readAllBytes(db.toPath()));
            assertArrayEquals(residual,java.nio.file.Files.readAllBytes(journal.toPath()));
            residual[0]=(byte)0xd9;try(OutputStream o=new FileOutputStream(journal)){o.write(residual);}
            assertTrue(ResearchZip.unresolvedJournal(journal));
            try{ResearchZip.build(c,zip,"linear:BTCUSDT","fixture");fail("Unresolved journal accepted");}catch(IOException expected){assertTrue(expected.getMessage().contains(MarketObservationArchive.NAME));}
            assertArrayEquals(original,java.nio.file.Files.readAllBytes(db.toPath()));
            assertArrayEquals(residual,java.nio.file.Files.readAllBytes(journal.toPath()));
            try(OutputStream o=new FileOutputStream(journal)){o.write(new byte[8]);}assertTrue(ResearchZip.unresolvedJournal(journal));
        }finally{remove(root);}
    }
    @Test @android.annotation.TargetApi(29) public void oneTouchDownloadsExportPublishesVerifiedArchive()throws Exception{
        if(android.os.Build.VERSION.SDK_INT<29)return;
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(app.getCacheDir(),"download-export-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getDatabasePath(String name){return new File(root,name);}@Override public File getFilesDir(){return root;}};
        android.net.Uri uri=null;
        try{
            long now=System.currentTimeMillis();FeatureFrame.Builder b=new FeatureFrame.Builder("linear:BTCUSDT","fixture",now,"fixture-input");
            b.add("test.value","unit","fixture","fixture","fixture",FeatureFrame.Role.DESCRIPTIVE,FeatureFrame.Quality.AVAILABLE,42,1,1,now,now);
            AutomaticFeatureArchive.save(c,b.finish());
            String id=UUID.randomUUID().toString();
            AutoScalpAudit evidence=new AutoScalpAudit(id,now);
            evidence.attempt("linear:BTCUSDT",now);
            evidence.saved("linear:BTCUSDT",1,new AutoScalp().step(now,null,false),1,false,AutoScalpAudit.InputGap.INGRESS_GAP);
            MarketQualityFile.write(c,new JSONObject().put("status","STOPPED_SNAPSHOT").put("agent_lanes_quiesced",true)
                .put("captured_ms",now).put("autoscalp_audit",evidence.json(now)));
            String report=ResearchZip.exportDownloads(c,"linear:BTCUSDT","fixture snapshot",id);
            assertTrue(report.contains("1 из 12"));assertFalse(report.contains("Проверьте время"));
            assertTrue(report.contains("Файл повторно прочитан и проверен"));
            String first=report.split("\\n",2)[0];String name=first.substring("Загрузки / ".length());
            android.net.Uri collection=android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            try(android.database.Cursor r=app.getContentResolver().query(collection,new String[]{"_id","is_pending"},"_display_name=?",new String[]{name},null)){
                assertNotNull(r);assertTrue(r.moveToFirst());assertEquals(0,r.getInt(1));uri=ContentUris.withAppendedId(collection,r.getLong(0));assertFalse(r.moveToNext());
            }
            boolean manifest=false,feature=false;
            try(InputStream in=app.getContentResolver().openInputStream(uri);ZipInputStream zip=new ZipInputStream(in)){
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){if(entry.getName().equals("manifest.json"))manifest=true;if(entry.getName().startsWith("08_features/live-features/feature-"))feature=true;zip.closeEntry();}
            }
            assertTrue(manifest);assertTrue(feature);
        }finally{if(uri!=null)app.getContentResolver().delete(uri,null,null);remove(root);}
    }
    @Test public void exportBeyondLegacyEntryCeilingPreservesEveryFile()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getCacheDir(),"large-inventory-"+UUID.randomUUID());assertTrue(root.mkdirs());
        Context c=new ContextWrapper(app){@Override public File getDatabasePath(String name){return new File(root,name);}@Override public File getFilesDir(){return root;}};
        File datasets=new File(root,"research-datasets"),archive=new File(root,"export.zip");assertTrue(datasets.mkdirs());
        try{
            int count=1025;
            for(int i=0;i<count;i++){
                File f=new File(datasets,"fixture-"+i+".json");
                try(OutputStream out=new FileOutputStream(f)){out.write(("fixture-"+i).getBytes(StandardCharsets.UTF_8));}
            }
            ResearchZip.build(c,archive,"linear:BTCUSDT","synthetic inventory fixture");
            try(ZipFile zip=new ZipFile(archive)){
                JSONObject m=new JSONObject(new String(read(zip,"manifest.json"),StandardCharsets.UTF_8));
                JSONArray entries=m.getJSONArray("entries");assertEquals(zip.size()-1,entries.length());
                Set<String> seen=new HashSet<>();
                for(int i=0;i<entries.length();i++){
                    JSONObject e=entries.getJSONObject(i);String path=e.getString("path");assertTrue(seen.add(path));
                    byte[] data=read(zip,path);assertEquals(data.length,e.getLong("bytes"));
                    assertEquals(ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(data)),e.getString("sha256"));
                }
                for(int i=0;i<count;i++)assertArrayEquals(("fixture-"+i).getBytes(StandardCharsets.UTF_8),read(zip,"05_datasets/research-datasets/fixture-"+i+".json"));
            }
            assertEquals(count,Objects.requireNonNull(datasets.list()).length);
        }finally{remove(root);}
    }
    private static byte[] read(ZipFile f,String name)throws Exception{ZipEntry e=f.getEntry(name);assertNotNull(name,e);try(InputStream in=f.getInputStream(e);ByteArrayOutputStream o=new ByteArrayOutputStream()){byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)o.write(b,0,n);return o.toByteArray();}}
    private static void remove(File f){File[] files=f.listFiles();if(files!=null)for(File x:files)remove(x);f.delete();}
}
