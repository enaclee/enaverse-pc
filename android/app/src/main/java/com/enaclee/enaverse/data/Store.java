package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import com.enaclee.enaverse.core.JournalValidation;
import com.enaclee.enaverse.core.LifecycleStudy;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.Forecast;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.core.ScalpStudy;
import com.enaclee.enaverse.core.PredictionGate;
import com.enaclee.enaverse.core.ReplayWindow;
import com.enaclee.enaverse.core.ResearchDataset;
import com.enaclee.enaverse.core.HistoryPlan;
public final class Store extends SQLiteOpenHelper {
    public Store(Context c){this(c,"enacore7.db");}
    private static final long PUBLICATION_DISK_RESERVE=256L*1024*1024;
    private final java.io.File storageDirectory;
    public Store(Context c,String name){super(c,name,null,7);storageDirectory=DeviceBudget.databaseDirectory(c,name);setWriteAheadLoggingEnabled(true);}
    private long publicationFreeBytes(){return Math.max(0,DeviceBudget.usableBytes(storageDirectory)-PUBLICATION_DISK_RESERVE);}

    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE bars(m TEXT NOT NULL,t INTEGER NOT NULL,o REAL,h REAL,l REAL,c REAL,v REAL,PRIMARY KEY(m,t)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE forecasts(m TEXT NOT NULL,origin INTEGER NOT NULL,created INTEGER NOT NULL,path TEXT NOT NULL,lo TEXT,hi TEXT,expected REAL,actual REAL,actual_at INTEGER,PRIMARY KEY(m,origin)) WITHOUT ROWID");
        createPoints(d);createFlow(d);createScalp(d);createLineage(d);createOutcomes(d);PredictionProvenance.create(d);
    }
    private void createPoints(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS forecast_points(m TEXT NOT NULL,origin INTEGER NOT NULL,h INTEGER NOT NULL,anchor REAL NOT NULL,median REAL NOT NULL,lo REAL NOT NULL,hi REAL NOT NULL,actual REAL,PRIMARY KEY(m,origin,h)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX IF NOT EXISTS forecast_points_due ON forecast_points(m,h,origin)");
    }
    private void createFlow(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS flow_minutes(m TEXT NOT NULL,t INTEGER NOT NULL,available_at INTEGER NOT NULL,buy REAL NOT NULL,sell REAL NOT NULL,block REAL NOT NULL,base REAL NOT NULL,n INTEGER NOT NULL,method INTEGER NOT NULL,PRIMARY KEY(m,t)) WITHOUT ROWID");
    }
    private void createScalp(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS scalp_points(m TEXT NOT NULL,origin INTEGER NOT NULL,h INTEGER NOT NULL,model TEXT NOT NULL,created INTEGER NOT NULL,anchor REAL NOT NULL,median REAL NOT NULL,lo REAL NOT NULL,hi REAL NOT NULL,actual REAL,PRIMARY KEY(m,origin,h)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX IF NOT EXISTS scalp_points_pending ON scalp_points(m,origin,h) WHERE actual IS NULL");
        d.execSQL("CREATE INDEX IF NOT EXISTS forecast_points_pending ON forecast_points(m,origin,h) WHERE actual IS NULL");
        d.execSQL("CREATE INDEX IF NOT EXISTS forecasts_pending ON forecasts(m,origin) WHERE actual IS NULL");
    }
    private void createLineage(SQLiteDatabase d){
        d.execSQL("CREATE TABLE IF NOT EXISTS bar_lineage(m TEXT NOT NULL,t INTEGER NOT NULL,source TEXT NOT NULL,received_at INTEGER NOT NULL,published_at INTEGER,available_at INTEGER,PRIMARY KEY(m,t)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE IF NOT EXISTS bar_conflicts(m TEXT NOT NULL,t INTEGER NOT NULL,n INTEGER NOT NULL,first_seen INTEGER NOT NULL,last_seen INTEGER NOT NULL,source TEXT NOT NULL,o REAL NOT NULL,h REAL NOT NULL,l REAL NOT NULL,c REAL NOT NULL,v REAL NOT NULL,PRIMARY KEY(m,t)) WITHOUT ROWID");
    }
    private void createOutcomes(SQLiteDatabase d){
        for(String table:new String[]{"forecast_outcomes","scalp_outcomes"})
            d.execSQL("CREATE TABLE IF NOT EXISTS "+table+"(m TEXT NOT NULL,origin INTEGER NOT NULL,h INTEGER NOT NULL CHECK(h BETWEEN 1 AND 5),target_close INTEGER NOT NULL,received_at INTEGER NOT NULL,available_at INTEGER NOT NULL,recorded_at INTEGER NOT NULL,CHECK(target_close=origin+h*60000 AND target_close<=received_at AND received_at<=available_at AND available_at<=recorded_at),PRIMARY KEY(m,origin,h)) WITHOUT ROWID");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){
        if(next==7&&old>=1&&old<=6){if(old==1)createPoints(d);if(old<=2)createFlow(d);if(old<=3)createScalp(d);if(old<=4)createLineage(d);if(old<=5)createOutcomes(d);PredictionProvenance.create(d);return;}
        throw new IllegalStateException("Missing non-destructive migration "+old+"->"+next);
    }
    public synchronized int writeFlow(Map<String,List<OrderFlow.Sample>> data,long now){
        SQLiteDatabase d=getWritableDatabase();int inserted=0;d.beginTransaction();
        try{for(Map.Entry<String,List<OrderFlow.Sample>> e:data.entrySet())for(OrderFlow.Sample s:e.getValue()){
            if(s.t+2*Market.MIN>now)continue;
            ContentValues v=new ContentValues();v.put("m",e.getKey());v.put("t",s.t);v.put("available_at",now);v.put("buy",s.buy);v.put("sell",s.sell);v.put("block",s.block);v.put("base",s.base);v.put("n",s.count);v.put("method",1);
            if(d.insertWithOnConflict("flow_minutes",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1)inserted++;
        }d.setTransactionSuccessful();return inserted;}finally{d.endTransaction();}
    }
    public synchronized NavigableMap<Long,Market.Bar> load(String id){return loadResearch(id,4500);}
    public synchronized List<com.enaclee.enaverse.core.FlowResearch.Observation> flowResearch(String id){
        List<com.enaclee.enaverse.core.FlowResearch.Observation> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,available_at,buy,sell FROM flow_minutes WHERE m=? AND method=1 ORDER BY t DESC LIMIT 5000",new String[]{id})){
            while(c.moveToNext())out.add(new com.enaclee.enaverse.core.FlowResearch.Observation(c.getLong(0),c.getLong(1),c.getDouble(2),c.getDouble(3)));
        }return out;
    }
    /** Fixed read-only archive query shapes. No arbitrary SQL. */
    public synchronized org.json.JSONObject archiveRows(String id,String table,long before,int afterH,int limit)throws org.json.JSONException{
        if(limit<1||limit>200||before<0||afterH<0||afterH>5)throw new IllegalArgumentException("Invalid query bounds");
        String columns,time;switch(table){
            case "bars":columns="t,o,h,l,c,v";time="t";break;
            case "bar_lineage":columns="t,source,received_at,published_at,available_at";time="t";break;
            case "bar_conflicts":columns="t,n,first_seen,last_seen,source,o,h,l,c,v";time="t";break;
            case "flow_minutes":columns="t,available_at,buy,sell,block,base,n,method";time="t";break;
            case "forecast_points":columns="origin,h,anchor,median,lo,hi,actual";time="origin";break;
            case "scalp_points":columns="origin,h,model,created,anchor,median,lo,hi,actual";time="origin";break;
            case "forecast_outcomes":case "scalp_outcomes":columns="origin,h,target_close,received_at,available_at,recorded_at";time="origin";break;
            default:throw new IllegalArgumentException("Unknown table");
        }
        long cutoff=before==0?Long.MAX_VALUE:before;JSONArray rows=new JSONArray();boolean points="origin".equals(time);
        if(afterH>0&&(!points||before==0))throw new IllegalArgumentException("Invalid horizon cursor");
        String order=time+" DESC"+(points?",h ASC":"");long next=0;int nextH=0;
        String where=points&&afterH>0?"(origin<? OR (origin=? AND h>?))":time+"<?";
        String[] args=points&&afterH>0?new String[]{id,Long.toString(cutoff),Long.toString(cutoff),Integer.toString(afterH),Integer.toString(limit)}:new String[]{id,Long.toString(cutoff),Integer.toString(limit)};
        try(Cursor c=getReadableDatabase().rawQuery("SELECT "+columns+" FROM "+table+" WHERE m=? AND "+where+" ORDER BY "+order+" LIMIT ?",args)){
            while(c.moveToNext()){next=c.getLong(0);nextH=points?c.getInt(1):0;JSONArray row=new JSONArray();for(int i=0;i<c.getColumnCount();i++){switch(c.getType(i)){case Cursor.FIELD_TYPE_NULL:row.put(org.json.JSONObject.NULL);break;case Cursor.FIELD_TYPE_INTEGER:row.put(c.getLong(i));break;case Cursor.FIELD_TYPE_FLOAT:double v=c.getDouble(i);row.put(Double.isFinite(v)?v:org.json.JSONObject.NULL);break;case Cursor.FIELD_TYPE_STRING:row.put(c.getString(i));break;default:throw new IllegalStateException("Unexpected column");}}rows.put(row);}
        }
        return new org.json.JSONObject().put("market",id).put("table",table).put("columns",new JSONArray(Arrays.asList(columns.split(",")))).put("rows",rows).put("limit",limit).put("before_ms",before).put("after_h",afterH).put("next_before_ms",next).put("next_after_h",nextH).put("may_have_more",rows.length()==limit).put("captured_at_ms",System.currentTimeMillis());
    }
    public synchronized long oldest(String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT min(t) FROM bars WHERE m=?",new String[]{id})){return c.moveToFirst()&&!c.isNull(0)?c.getLong(0):0;}}
    public synchronized NavigableMap<Long,Market.Bar> loadResearch(String id,int cap){
        cap=Math.max(1,Math.min(20160,cap));
        TreeMap<Long,Market.Bar> out=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,o,h,l,c,v FROM bars WHERE m=? ORDER BY t DESC LIMIT ?",new String[]{id,Integer.toString(cap)})){
            while(c.moveToNext()){try{Market.Bar b=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));out.put(b.t,b);}catch(IllegalArgumentException ignored){}}
        }return out;
    }
    public synchronized NavigableSet<Long> conflictTimes(String id,long first,long last){
        NavigableSet<Long> result=new TreeSet<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t FROM bar_conflicts WHERE m=? AND t BETWEEN ? AND ?",new String[]{id,Long.toString(first),Long.toString(last)})){
            while(c.moveToNext())result.add(c.getLong(0));
        }
        return result;
    }
    // Writers are serialized by Store. A calculation may also read this fence on a
    // non-publishing path under Engine's monitor, where taking the store lock would invert order.
    private volatile long conflictRevision;
    public long conflictRevision(){return conflictRevision;}
    public enum BarSource { WS_CONFIRMED, REST_HISTORY, REST_RESEARCH }
    public static final class WriteResult {
        public final NavigableMap<Long,Market.Bar> canonical;public final int inserted,conflicts;
        public final NavigableSet<Long> conflicting=new TreeSet<>();
        WriteResult(NavigableMap<Long,Market.Bar> c,int n,int conflicts){canonical=Collections.unmodifiableNavigableMap(c);inserted=n;this.conflicts=conflicts;}
    }
    /** Compatibility import/test path: unknown lineage is deliberately not synthesized. */
    public synchronized void write(String id,Collection<Market.Bar> bars){writeInternal(id,bars,null,0,0);}
    public synchronized WriteResult writeObserved(String id,Collection<Market.Bar> bars,BarSource source,long received,long published){
        if(source==null||received<=0||published<0||published>received+2000)throw new IllegalArgumentException("Invalid observation");
        for(Market.Bar b:bars)if(b.t>received-Market.MIN)throw new IllegalArgumentException("Unclosed observed bar");
        return writeInternal(id,bars,source,received,published);
    }
    private static ContentValues barValues(String id,Market.Bar b){ContentValues v=new ContentValues();v.put("m",id);v.put("t",b.t);v.put("o",b.o);v.put("h",b.h);v.put("l",b.l);v.put("c",b.c);v.put("v",b.v);return v;}
    private static boolean sameBar(Market.Bar a,Market.Bar b){return a.o==b.o&&a.h==b.h&&a.l==b.l&&a.c==b.c&&a.v==b.v;}
    private WriteResult writeInternal(String id,Collection<Market.Bar> bars,BarSource source,long received,long published){
        NavigableMap<Long,Market.Bar> canonical=new TreeMap<>();List<Long> observed=new ArrayList<>(),reobserved=new ArrayList<>();int inserted=0,conflicts=0;NavigableSet<Long> disputed=new TreeSet<>();
        if(bars.isEmpty())return new WriteResult(canonical,0,0);
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            for(Market.Bar b:bars){
                ContentValues v=barValues(id,b);
                if(d.insertWithOnConflict("bars",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1){
                    inserted++;canonical.put(b.t,b);
                    if(source!=null){ContentValues meta=new ContentValues();meta.put("m",id);meta.put("t",b.t);meta.put("source",source.name());meta.put("received_at",received);if(published>0)meta.put("published_at",published);d.insertOrThrow("bar_lineage",null,meta);observed.add(b.t);}
                }else{
                    Market.Bar saved;boolean pendingLineage;
                    try(Cursor c=d.rawQuery("SELECT b.o,b.h,b.l,b.c,b.v,l.received_at,l.available_at FROM bars b LEFT JOIN bar_lineage l ON l.m=b.m AND l.t=b.t WHERE b.m=? AND b.t=?",new String[]{id,Long.toString(b.t)})){
                        if(!c.moveToFirst())throw new IllegalStateException("Missing canonical bar");
                        saved=new Market.Bar(b.t,c.getDouble(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4));
                        pendingLineage=!c.isNull(5)&&c.isNull(6)&&c.getLong(5)>=b.t+Market.MIN&&c.getLong(5)<=received;
                    }
                    canonical.put(b.t,saved);
                    boolean identical=sameBar(saved,b);
                    if(source!=null&&identical&&pendingLineage)reobserved.add(b.t);
                    if(!identical&&source!=null){
                        conflicts++;disputed.add(b.t);
                        d.execSQL("INSERT OR IGNORE INTO bar_conflicts(m,t,n,first_seen,last_seen,source,o,h,l,c,v) VALUES(?,?,0,?,?,?,?,?,?,?,?)",new Object[]{id,b.t,received,received,source.name(),b.o,b.h,b.l,b.c,b.v});
                        d.execSQL("UPDATE bar_conflicts SET n=n+1,last_seen=max(last_seen,?),source=CASE WHEN ?>=last_seen THEN ? ELSE source END,o=CASE WHEN ?>=last_seen THEN ? ELSE o END,h=CASE WHEN ?>=last_seen THEN ? ELSE h END,l=CASE WHEN ?>=last_seen THEN ? ELSE l END,c=CASE WHEN ?>=last_seen THEN ? ELSE c END,v=CASE WHEN ?>=last_seen THEN ? ELSE v END WHERE m=? AND t=?",new Object[]{received,received,source.name(),received,b.o,received,b.h,received,b.l,received,b.c,received,b.v,id,b.t});
                    }
                }
            }
            // Legacy import/test compatibility only: no invented observation or resolution metadata.
            if(source==null){
            d.execSQL("UPDATE forecasts SET actual=(SELECT b.c FROM bars b WHERE b.m=forecasts.m AND b.t=forecasts.origin+240000),actual_at=origin+300000 WHERE m=? AND actual IS NULL AND created<origin+300000 AND EXISTS(SELECT 1 FROM bars b WHERE b.m=forecasts.m AND b.t=forecasts.origin+240000)",new Object[]{id});
            d.execSQL("UPDATE forecast_points SET actual=(SELECT b.c FROM bars b WHERE b.m=forecast_points.m AND b.t=forecast_points.origin+(forecast_points.h-1)*60000) WHERE m=? AND actual IS NULL AND EXISTS(SELECT 1 FROM forecasts f WHERE f.m=forecast_points.m AND f.origin=forecast_points.origin AND f.created>=f.origin AND f.created<f.origin+forecast_points.h*60000) AND EXISTS(SELECT 1 FROM bars b WHERE b.m=forecast_points.m AND b.t=forecast_points.origin+(forecast_points.h-1)*60000)",new Object[]{id});
            d.execSQL("UPDATE scalp_points SET actual=(SELECT b.c FROM bars b WHERE b.m=scalp_points.m AND b.t=scalp_points.origin+(scalp_points.h-1)*60000) WHERE m=? AND actual IS NULL AND created<origin+h*60000 AND EXISTS(SELECT 1 FROM bars b WHERE b.m=scalp_points.m AND b.t=scalp_points.origin+(scalp_points.h-1)*60000)",new Object[]{id});
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        if(conflicts>0)conflictRevision++;
        // Timestamp only after successful bar transaction: store-readable, not exchange availability.
        // After a crash, only an exact observed retry can confirm availability now; never backdate it.
        if(!observed.isEmpty()||!reobserved.isEmpty()){
            long available=System.currentTimeMillis();
            if(available>=received){
                d.beginTransaction();
                try{
                    for(long t:observed)d.execSQL("UPDATE bar_lineage SET available_at=? WHERE m=? AND t=? AND available_at IS NULL",new Object[]{available,id,t});
                    for(long t:reobserved)d.execSQL("UPDATE bar_lineage SET available_at=? WHERE m=? AND t=? AND available_at IS NULL AND source IN ('WS_CONFIRMED','REST_HISTORY','REST_RESEARCH') AND NOT EXISTS(SELECT 1 FROM bar_conflicts WHERE m=? AND t=?)",new Object[]{available,id,t,id,t});
                    d.setTransactionSuccessful();
                }finally{d.endTransaction();}
            }
        }
        if(source!=null)resolveObserved(d,id);
        WriteResult result=new WriteResult(canonical,inserted,conflicts);result.conflicting.addAll(disputed);return result;
    }
    /** Resolve pending points using observed, committed bar lineage only.
     * recorded_at is the local UTC sample inside the resolution transaction, not exact disk commit time.
     * Both point actual and evidence row commit atomically. Legacy actuals never receive invented metadata. */
    private static void resolveObserved(SQLiteDatabase d,String id){
        d.beginTransaction();
        try{
            long recorded=System.currentTimeMillis();
            resolveFamily(d,id,recorded,false);
            resolveFamily(d,id,recorded,true);
            // Old aggregate column retains its original target-close meaning for backward compatibility.
            d.execSQL("UPDATE forecasts SET actual=(SELECT p.actual FROM forecast_points p WHERE p.m=forecasts.m AND p.origin=forecasts.origin AND p.h=5),actual_at=origin+300000 WHERE m=? AND actual IS NULL AND EXISTS(SELECT 1 FROM forecast_outcomes o JOIN forecast_points p ON p.m=o.m AND p.origin=o.origin AND p.h=o.h WHERE o.m=forecasts.m AND o.origin=forecasts.origin AND o.h=5 AND p.actual IS NOT NULL)",new Object[]{id});
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
    private static void resolveFamily(SQLiteDatabase d,String id,long recorded,boolean scalp){
        // Identifiers selected from fixed internal constants, never supplied by model or user.
        String points=scalp?"scalp_points":"forecast_points",outcomes=scalp?"scalp_outcomes":"forecast_outcomes";
        String parent=scalp?"":" JOIN forecasts f ON f.m=p.m AND f.origin=p.origin";
        String created=scalp?"p.created":"f.created";
        d.execSQL("INSERT INTO "+outcomes+"(m,origin,h,target_close,received_at,available_at,recorded_at) "+
            "SELECT p.m,p.origin,p.h,p.origin+p.h*60000,l.received_at,l.available_at,? FROM "+points+" p"+parent+
            " JOIN bars b ON b.m=p.m AND b.t=p.origin+(p.h-1)*60000 JOIN bar_lineage l ON l.m=b.m AND l.t=b.t"+
            " WHERE p.m=? AND p.actual IS NULL AND p.h BETWEEN 1 AND 5 AND "+created+">=p.origin AND "+created+"<p.origin+p.h*60000"+
            " AND l.received_at>=p.origin+p.h*60000 AND l.available_at>=l.received_at AND l.available_at<=?"+
            " AND NOT EXISTS(SELECT 1 FROM bar_conflicts x WHERE x.m=b.m AND x.t=b.t)",new Object[]{recorded,id,recorded});
        d.execSQL("UPDATE "+points+" SET actual=(SELECT b.c FROM bars b WHERE b.m="+points+".m AND b.t="+points+".origin+("+points+".h-1)*60000)"+
            " WHERE m=? AND actual IS NULL AND EXISTS(SELECT 1 FROM "+outcomes+" o WHERE o.m="+points+".m AND o.origin="+points+".origin AND o.h="+points+".h)",new Object[]{id});
    }
    /** Read-only catalog includes retired instruments; no subscription is opened. */
    public synchronized org.json.JSONObject archivedMarkets(String after,int limit)throws org.json.JSONException{
        if(after==null||!after.isEmpty()&&!after.matches("(spot|linear):[A-Z0-9-]{2,45}")||limit<1||limit>100)throw new IllegalArgumentException("Invalid archive cursor");
        JSONArray ids=new JSONArray();String next=after;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT DISTINCT m FROM bars WHERE m>? ORDER BY m LIMIT ?",new String[]{after,Integer.toString(limit+1)})){
            boolean more=false;
            while(c.moveToNext()){
                if(ids.length()==limit){more=true;break;}
                String id=c.getString(0);if(!id.matches("(spot|linear):[A-Z0-9-]{2,45}"))throw new IllegalStateException("Unsupported archived market identity");
                ids.put(id);next=id;
            }
            return new org.json.JSONObject().put("markets",ids).put("has_more",more).put("next_after",more?next:org.json.JSONObject.NULL);
        }
    }
    public synchronized boolean hasArchivedMarket(String id){
        if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}"))return false;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM bars WHERE m=? LIMIT 1",new String[]{id})){return c.moveToFirst();}
    }
    /** Exact canonical slot count for one bounded history page. No assumption of completeness. */
    public synchronized int historySlotCount(String id,long start,long end){
        if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}")||start<=0||end<=start||start%Market.MIN!=0||end%Market.MIN!=0||end-start>HistoryPlan.PAGE_MINUTES*Market.MIN)throw new IllegalArgumentException("Invalid history page range");
        return (int)android.database.DatabaseUtils.longForQuery(getReadableDatabase(),"SELECT count(*) FROM bars WHERE m=? AND t>=? AND t<?",new String[]{id,Long.toString(start),Long.toString(end)});
    }
    /** Calendar slot coverage, never proof that every slot should trade. */
    public synchronized String historyCoverage(String id,long start,long end){
        if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}")||start<=0||end<=start||start%Market.MIN!=0||end%Market.MIN!=0||end-start>HistoryPlan.DAYS*1440L*Market.MIN)throw new IllegalArgumentException("Invalid coverage range");
        long total=(end-start)/Market.MIN;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*),coalesce(sum(CASE WHEN l.available_at IS NOT NULL AND l.received_at>=b.t+60000 AND l.available_at>=l.received_at THEN 1 ELSE 0 END),0),coalesce(sum(CASE WHEN x.first_seen IS NOT NULL THEN 1 ELSE 0 END),0),coalesce(sum(CASE WHEN x.first_seen IS NULL AND l.available_at IS NOT NULL AND l.received_at>=b.t+60000 AND l.available_at>=l.received_at THEN 1 ELSE 0 END),0) FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t>=? AND b.t<?",new String[]{id,Long.toString(start),Long.toString(end)})){
            if(!c.moveToFirst())throw new IllegalStateException("Coverage unavailable");
            return "Календарные M1: "+total+" · сохранено "+c.getLong(0)+" · отсутствует "+(total-c.getLong(0))+" · известная доступность "+c.getLong(1)+" · конфликты "+c.getLong(2)+" · известная доступность без конфликта "+c.getLong(3)+" · время доступности не подтверждено "+(c.getLong(0)-c.getLong(1));
        }
    }
    /** Capture bars and archived execution summaries in the same stopped-maintenance snapshot. */
    public synchronized String freezeFlowStudy(String id,long start,long end,int horizon,java.io.File datasets,java.io.File reports)throws Exception{return freezeFlowStudy(id,start,end,horizon,datasets,reports,null,false);}
    public synchronized String freezeFlowStudy(String id,long start,long end,int horizon,java.io.File datasets,java.io.File reports,HypothesisJournal jobs,boolean retest)throws Exception{
        long train=start+(end-start)/Market.MIN*3/5*Market.MIN,validation=start+(end-start)/Market.MIN*4/5*Market.MIN;
        SQLiteDatabase db=getReadableDatabase();ResearchDataset ds;List<com.enaclee.enaverse.core.FlowResearch.Observation> flow=new ArrayList<>();
        db.beginTransactionNonExclusive();
        try{
            ds=freezeDataset(id,start,end,train,validation,jobs==null?2:com.enaclee.enaverse.core.HypothesisEngine.LOOKBACK,horizon,horizon,30000);
            try(Cursor c=db.rawQuery("SELECT t,available_at,buy,sell FROM flow_minutes WHERE m=? AND method=1 AND t>=? AND t<? AND available_at<=? ORDER BY t LIMIT 5001",new String[]{id,Long.toString(start),Long.toString(validation),Long.toString(ds.frozen)})){
                while(c.moveToNext()){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Flow snapshot interrupted");flow.add(new com.enaclee.enaverse.core.FlowResearch.Observation(c.getLong(0),c.getLong(1),c.getDouble(2),c.getDouble(3)));}
            }db.setTransactionSuccessful();
        }finally{db.endTransaction();}
        java.io.File file=DatasetArchive.save(datasets,ds);DatasetArchive.Verified verified=DatasetArchive.open(datasets,file.getName());
        return jobs==null?WalkForwardArchive.runFlow(reports,verified,flow):jobs.run(new com.enaclee.enaverse.core.HypothesisEngine.Input(verified.dataset,verified.sha256,null,null,false,com.enaclee.enaverse.core.FlowAblationStudy.evidence(verified.dataset,flow)),retest);
    }
    /** Freeze current archive rows in one read transaction; no synthetic historical availability. */
    public synchronized ResearchDataset freezeDataset(String id,long start,long end,long trainEnd,long validationEnd,int lookback,int horizon,int embargo,int delay){
        long frozen=System.currentTimeMillis();
        if(end>frozen||start<=0||end<=start||end-start>ResearchDataset.MAX_MINUTES*Market.MIN)throw new IllegalArgumentException("Dataset range");
        List<ResearchDataset.Row> rows=new ArrayList<>();
        SQLiteDatabase db=getReadableDatabase();db.beginTransactionNonExclusive();
        try(Cursor c=db.rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v,l.source,l.received_at,l.available_at,x.first_seen FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t>=? AND b.t<? ORDER BY b.t",new String[]{id,Long.toString(start),Long.toString(end)})){
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Dataset interrupted");
                Market.Bar b=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));
                rows.add(new ResearchDataset.Row(b,c.isNull(6)?null:c.getString(6),c.isNull(7)?0:c.getLong(7),c.isNull(8)?0:c.getLong(8),c.isNull(9)?0:c.getLong(9)));
            }
            ResearchDataset result=new ResearchDataset(id,start,end,frozen,trainEnd,validationEnd,lookback,horizon,embargo,delay,rows);
            db.setTransactionSuccessful();return result;
        }finally{db.endTransaction();}
    }
    /** Freeze fixed catalog together in one stopped-maintenance SQLite read transaction. */
    public synchronized com.enaclee.enaverse.core.MultiMarketStudy.Dataset freezeMultiMarket(String id,long start,long end){
        long frozen=System.currentTimeMillis();if(start<=0||end<=start||end>frozen||end-start>com.enaclee.enaverse.core.MultiMarketStudy.MAX_MINUTES*Market.MIN)throw new IllegalArgumentException("Multi-market bounds");
        Map<String,List<ResearchDataset.Row>> rows=new LinkedHashMap<>();SQLiteDatabase d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            for(Market m:Market.defaults()){
                List<ResearchDataset.Row> list=new ArrayList<>();rows.put(m.id,list);
                try(Cursor c=d.rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v,l.source,l.received_at,l.available_at,x.first_seen FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t>=? AND b.t<? ORDER BY b.t",new String[]{m.id,Long.toString(start),Long.toString(end)})){
                    while(c.moveToNext()){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Dataset interrupted");list.add(auditRow(c,0));}
                }
            }
            com.enaclee.enaverse.core.MultiMarketStudy.Dataset result=new com.enaclee.enaverse.core.MultiMarketStudy.Dataset(id,start,end,frozen,rows);d.setTransactionSuccessful();return result;
        }finally{d.endTransaction();}
    }
    /** Exact canonical row and its stored lineage, no synthetic timestamps. */
    public synchronized ResearchDataset.Row prospectiveRow(String id,long t){
        try(Cursor c=getReadableDatabase().rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v,l.source,l.received_at,l.available_at,x.first_seen FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t=?",new String[]{id,Long.toString(t)})){
            if(!c.moveToFirst())return null;
            return new ResearchDataset.Row(new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5)),c.isNull(6)?null:c.getString(6),c.isNull(7)?0:c.getLong(7),c.isNull(8)?0:c.getLong(8),c.isNull(9)?0:c.getLong(9));
        }
    }
    /** Refuse prospective publication if any bar in its future outcome interval already exists. */
    public synchronized boolean hasTargetWindow(String id,long origin,int horizon){
        if(horizon<1||horizon>5||origin<=0||origin%Market.MIN!=0)throw new IllegalArgumentException("Invalid target window");
        try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM bars WHERE m=? AND t>=? AND t<? LIMIT 1",new String[]{id,Long.toString(origin),Long.toString(origin+horizon*Market.MIN)})){return c.moveToFirst();}
    }
    /** Single cursor snapshot over a fixed M1 interval. Never fills gaps or mutates live state. */
    public synchronized ReplayWindow replayWindow(String id,long decision,int minutes){
        if(decision>System.currentTimeMillis())throw new IllegalArgumentException("Replay decision is in the future");
        ReplayWindow.Builder b=new ReplayWindow.Builder(id,decision,minutes);
        try(Cursor c=getReadableDatabase().rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v,l.source,l.received_at,l.available_at,x.first_seen FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t>=? AND b.t<? ORDER BY b.t",new String[]{id,Long.toString(b.start()),Long.toString(b.end())})){
            while(c.moveToNext()){
                if(Thread.currentThread().isInterrupted())throw new IllegalStateException("Replay interrupted");
                Market.Bar bar=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));
                b.add(new ReplayWindow.Observation(bar,c.isNull(6)?null:c.getString(6),c.isNull(7)?0:c.getLong(7),c.isNull(8)?0:c.getLong(8)),c.isNull(9)?0:c.getLong(9));
            }
        }
        return b.finish();
    }
    /** Known availability only; conflicts conservatively quarantined at all times. */
    public synchronized NavigableMap<Long,Market.Bar> loadAsOf(String id,long decision,int cap){
        if(decision<=0||cap<1||cap>20160)throw new IllegalArgumentException("Invalid as-of bounds");
        NavigableMap<Long,Market.Bar> out=new TreeMap<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v FROM bars b JOIN bar_lineage l ON b.m=l.m AND b.t=l.t WHERE b.m=? AND b.t<=? AND l.available_at<=? AND NOT EXISTS(SELECT 1 FROM bar_conflicts x WHERE x.m=b.m AND x.t=b.t) ORDER BY b.t DESC LIMIT ?",new String[]{id,Long.toString(decision-Market.MIN),Long.toString(decision),Integer.toString(cap)})){
            while(c.moveToNext()){Market.Bar b=new Market.Bar(c.getLong(0),c.getDouble(1),c.getDouble(2),c.getDouble(3),c.getDouble(4),c.getDouble(5));out.put(b.t,b);}
        }return out;
    }
    private static String array(double[] a){JSONArray j=new JSONArray();for(double x:a)try{j.put(x);}catch(Exception e){throw new IllegalArgumentException(e);}return j.toString();}
    /** Same database checks for both journals. Legacy anchor without metadata is allowed
     * only as existing research behavior; this is not full point-in-time validation. */
    private static boolean publicationAllowed(SQLiteDatabase d,String id,long origin,long now,double anchor){
        try(Cursor c=d.rawQuery("SELECT b.c,l.source,l.available_at FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t WHERE b.m=? AND b.t=? AND NOT EXISTS(SELECT 1 FROM bar_conflicts x WHERE x.m=b.m AND x.t=b.t)",new String[]{id,Long.toString(origin-Market.MIN)})){
            if(!c.moveToFirst()||Double.compare(c.getDouble(0),anchor)!=0)return false;
            if(!c.isNull(1)&&(c.isNull(2)||c.getLong(2)>now))return false;
        }
        try(Cursor c=d.rawQuery("SELECT 1 FROM bars WHERE m=? AND t>=? LIMIT 1",new String[]{id,Long.toString(origin)})){return !c.moveToFirst();}
    }
    public synchronized boolean forecast(String id,Forecast.Result f,long now,double anchor){return forecastInternal(id,f,now,anchor,0,null,false);}
    public synchronized boolean forecastWithEvidence(String id,Forecast.Result f,long now,double anchor,long calculated,com.enaclee.enaverse.core.ModelInputIdentity input){return forecastInternal(id,f,now,anchor,calculated,input,true);}
    private boolean forecastInternal(String id,Forecast.Result f,long now,double anchor,long calculated,com.enaclee.enaverse.core.ModelInputIdentity input,boolean required){
        if(f==null||!f.available()||!PredictionGate.valid(f.origin,now,anchor,f.low,f.median,f.high)||required&&publicationFreeBytes()==0)return false;
        ContentValues v=new ContentValues();v.put("m",id);v.put("origin",f.origin);v.put("created",now);v.put("path",array(f.median));v.put("lo",array(f.low));v.put("hi",array(f.high));v.put("expected",f.median[Forecast.H-1]);
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            if(!publicationAllowed(d,id,f.origin,now,anchor))return false;
            if(d.insertWithOnConflict("forecasts",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1)return false;
            for(int i=0;i<Forecast.H;i++){
                ContentValues point=new ContentValues();point.put("m",id);point.put("origin",f.origin);point.put("h",i+1);point.put("anchor",anchor);point.put("median",f.median[i]);point.put("lo",f.low[i]);point.put("hi",f.high[i]);d.insertOrThrow("forecast_points",null,point);
            }
            if(required&&!PredictionProvenance.insert(d,id,"FORECAST","forecast-legacy",f.origin,calculated,now,input,f.membership(),f.train,f.test,anchor,f.low,f.median,f.high))return false;
            d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    /** Separate immutable, versioned prospective journal. Never rewrites the original Forecast model. */
    public synchronized boolean scalpForecast(String id,ScalpStudy.Result r,long now){return scalpInternal(id,r,now,0,null,false);}
    public synchronized boolean scalpForecastWithEvidence(String id,ScalpStudy.Result r,long now,long calculated,com.enaclee.enaverse.core.ModelInputIdentity input){return scalpInternal(id,r,now,calculated,input,true);}
    private boolean scalpInternal(String id,ScalpStudy.Result r,long now,long calculated,com.enaclee.enaverse.core.ModelInputIdentity input,boolean required){
        if(r==null||!r.available()||!r.passed||required&&(!r.historicalPathPassed()||publicationFreeBytes()==0)||!PredictionGate.valid(r.origin,now,r.anchor,r.low,r.median,r.high))return false;
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            if(!publicationAllowed(d,id,r.origin,now,r.anchor))return false;
            for(int i=0;i<5;i++){ContentValues v=new ContentValues();v.put("m",id);v.put("origin",r.origin);v.put("h",i+1);v.put("model",r.peer?"cscalp-knn-v1-peer":"cscalp-knn-v1-own");v.put("created",now);v.put("anchor",r.anchor);v.put("median",r.median[i]);v.put("lo",r.low[i]);v.put("hi",r.high[i]);
                if(i==0){if(d.insertWithOnConflict("scalp_points",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1)return false;}else d.insertOrThrow("scalp_points",null,v);}
            if(required&&!PredictionProvenance.insert(d,id,"CSCALP",r.peer?"cscalp-knn-v1-peer":"cscalp-knn-v1-own",r.origin,calculated,now,input,r.membership(),r.train,r.test,r.anchor,r.low,r.median,r.high))return false;
            d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    /** Calendar-rate estimate from the last 24 hours, not a reservation or guarantee.
     * Count distinct newly stored memberships by first publication time; disk free space is shared. */
    public synchronized String cohortCapacity(long now){
        SQLiteDatabase d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            long records,bytes,recentRecords,recentBytes,oldest;
            try(Cursor c=d.rawQuery("SELECT count(*),coalesce(min(created),0) FROM prediction_provenance",null)){c.moveToFirst();records=c.getLong(0);oldest=c.getLong(1);}
            try(Cursor c=d.rawQuery("SELECT coalesce(sum(bytes),0) FROM prediction_membership",null)){c.moveToFirst();bytes=c.getLong(0);}
            long since=now-1440L*Market.MIN;
            try(Cursor c=d.rawQuery("SELECT count(*) FROM prediction_provenance WHERE created>=? AND created<=?",new String[]{Long.toString(since),Long.toString(now)})){c.moveToFirst();recentRecords=c.getLong(0);}
            try(Cursor c=d.rawQuery("SELECT coalesce(sum(b.bytes),0) FROM prediction_membership b JOIN (SELECT training_sha,min(created) AS first_created FROM prediction_provenance GROUP BY training_sha) p ON p.training_sha=b.sha WHERE p.first_created>=? AND p.first_created<=?",new String[]{Long.toString(since),Long.toString(now)})){c.moveToFirst();recentBytes=c.getLong(0);}
            long remainingBytes=publicationFreeBytes();
            boolean observed=oldest>0&&oldest<=since&&recentRecords>0;
            String state=remainingBytes==0?"DISK_RESERVE_REACHED":!observed?"INSUFFICIENT_CAPACITY_HISTORY":recentBytes>remainingBytes/14?"DISK_RISK_14D":"NO_PAYLOAD_RISK_AT_OBSERVED_RATE";
            String report="14-дневная когорта · "+state+"\nСвободно сверх резерва: "+remainingBytes+" байт.\nСохранено: "+records+" записей, "+bytes+" байт составов.\nЗа последние 24ч: "+recentRecords+" записей, "+recentBytes+" новых байт.\n"+(observed?"При неизменном темпе за 14 суток: "+recentRecords*14+" записей, "+recentBytes*14+" байт составов.":"Недостаточно календарной истории для оценки темпа.")+"\nЭто оценка только состава выборок, не всего роста SQLite, WAL или других архивов. Фиксированного пожизненного лимита нет; резерв накопителя и фактическое свободное место ограничивают запись. История не удаляется.";
            d.setTransactionSuccessful();return report;
        }finally{d.endTransaction();}
    }
    /** Stopped-analysis integrity and capacity report. Does not prune or rewrite records. */
    public synchronized String researchIntegrity()throws java.io.IOException{
        SQLiteDatabase d=getReadableDatabase();d.beginTransactionNonExclusive();
        try{
            long records,bytes,legacyForecast,legacyScalp;
            try(Cursor c=d.rawQuery("SELECT count(*) FROM prediction_provenance",null)){c.moveToFirst();records=c.getLong(0);}
            try(Cursor c=d.rawQuery("SELECT coalesce(sum(bytes),0) FROM prediction_membership",null)){c.moveToFirst();bytes=c.getLong(0);}
            try(Cursor c=d.rawQuery("SELECT count(*) FROM forecasts f WHERE NOT EXISTS(SELECT 1 FROM prediction_provenance p WHERE p.m=f.m AND p.origin=f.origin AND p.family='FORECAST')",null)){c.moveToFirst();legacyForecast=c.getLong(0);}
            try(Cursor c=d.rawQuery("SELECT count(*) FROM scalp_points f WHERE f.h=1 AND NOT EXISTS(SELECT 1 FROM prediction_provenance p WHERE p.m=f.m AND p.origin=f.origin AND p.family='CSCALP')",null)){c.moveToFirst();legacyScalp=c.getLong(0);}
            PredictionProvenance.verify(d);
            String report="PROVENANCE_LOCAL_INTEGRITY_CHECKED\nЗаписи "+records+"\nСоставы выборок "+bytes+" байт\nИсторические записи без доказательств: Forecast "+legacyForecast+", CScalp "+legacyScalp+"\nСвободно сверх резерва: "+publicationFreeBytes()+" байт · "+(publicationFreeBytes()==0?"DISK_RESERVE_REACHED":"DISK_AVAILABLE")+"\nИстория не удаляется. Проверены хеши состава и опубликованного пути, не исходные признаки и не точность.";
            d.setTransactionSuccessful();return report;
        }finally{d.endTransaction();}
    }
    /** Bounded stopped-analysis audit of existing journals. One cursor per family, no model invocation. */
    /** Fixed L10 OOS input snapshot in one read transaction; no imputed lineage. */
    public synchronized Map<Long,ResearchDataset.Row> lifecycleRows(String id,long start,long end){
        if(start<=0||start%Market.MIN!=0||end%Market.MIN!=0||end<=start||end-start>ResearchDataset.MAX_MINUTES*Market.MIN||end>System.currentTimeMillis())throw new IllegalArgumentException("Lifecycle source range");
        SQLiteDatabase db=getReadableDatabase();TreeMap<Long,ResearchDataset.Row> out=new TreeMap<>();db.beginTransactionNonExclusive();
        try(Cursor c=db.rawQuery("SELECT b.t,b.o,b.h,b.l,b.c,b.v,l.source,l.received_at,l.available_at,x.first_seen FROM bars b LEFT JOIN bar_lineage l ON b.m=l.m AND b.t=l.t LEFT JOIN bar_conflicts x ON b.m=x.m AND b.t=x.t WHERE b.m=? AND b.t>=? AND b.t<? ORDER BY b.t",new String[]{id,Long.toString(start),Long.toString(end)})){
            while(c.moveToNext()){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Lifecycle source interrupted");ResearchDataset.Row r=auditRow(c,0);if(out.put(r.bar.t,r)!=null||out.size()>ResearchDataset.MAX_MINUTES)throw new IllegalStateException("Lifecycle row quota");}
            db.setTransactionSuccessful();return Collections.unmodifiableMap(out);
        }finally{db.endTransaction();}
    }
    /** Read-only paged publication journal. Filter values are bound; audit uses the same canonical outcome checks as L06. */
    public synchronized JSONObject historyPage(String id,String model,int h,int days,String build,long before,long asOf)throws org.json.JSONException{
        if(id==null||!id.matches("(spot|linear):[A-Z0-9-]{2,45}")||h<1||h>5||days<1||days>7||build==null||(!build.isEmpty()&&!"UNKNOWN".equals(build)&&!build.matches("[0-9a-f]{40}"))||asOf<=0||before<0||before>asOf)throw new IllegalArgumentException("Invalid history filter");
        boolean scalp=!"forecast-legacy".equals(model);
        if(scalp&&!"cscalp-knn-v1-own".equals(model)&&!"cscalp-knn-v1-peer".equals(model))throw new IllegalArgumentException("Unknown model");
        long end=asOf/Market.MIN*Market.MIN,start=end-days*1440L*Market.MIN;
        if(start<=0)throw new IllegalArgumentException("History time");
        String points=scalp?"scalp_points":"forecast_points",outcomes=scalp?"scalp_outcomes":"forecast_outcomes",family=scalp?"CSCALP":"FORECAST",created=scalp?"p.created":"f.created";
        String label=scalp?model:"Forecast (legacy)";
        JournalValidation audit=new JournalValidation(id,start,end,asOf);
        String sql="SELECT p.origin,"+created+",p.anchor,p.median,p.lo,p.hi,p.actual,o.target_close,o.received_at,o.available_at,o.recorded_at,v.build,v.input_sha,v.training_sha,v.output_sha"
            +auditColumns("a")+auditColumns("q")+auditColumns("b")+" FROM "+points+" p"+(scalp?"":" LEFT JOIN forecasts f ON f.m=p.m AND f.origin=p.origin")
            +" LEFT JOIN "+outcomes+" o ON o.m=p.m AND o.origin=p.origin AND o.h=p.h LEFT JOIN prediction_provenance v ON v.m=p.m AND v.origin=p.origin AND v.family='"+family+"'"
            +auditJoin("a","p.origin-60000")+auditJoin("q","p.origin-120000")+auditJoin("b","p.origin+(p.h-1)*60000")
            +" WHERE p.m=? AND p.h=? AND p.origin>=? AND p.origin<?"+(scalp?" AND p.model=?":"")+("UNKNOWN".equals(build)?" AND v.build IS NULL":build.isEmpty()?"":" AND v.build=?")+" ORDER BY p.origin DESC LIMIT 31";
        List<String> args=new ArrayList<>(Arrays.asList(id,Integer.toString(h),Long.toString(start),Long.toString(before==0?end:Math.min(end,before))));if(scalp)args.add(model);if(!build.isEmpty()&&!"UNKNOWN".equals(build))args.add(build);
        JSONArray rows=new JSONArray();long next=0;boolean more=false;int n=0,covered=0;double err=0,zero=0;
        try(Cursor c=getReadableDatabase().rawQuery(sql,args.toArray(new String[0]))){
            while(c.moveToNext()){
                if(rows.length()==30){more=true;break;}
                long o=c.getLong(0);double anchor=c.getDouble(2),mid=c.getDouble(3),lo=c.getDouble(4),hi=c.getDouble(5),actual=c.isNull(6)?Double.NaN:c.getDouble(6);
                ResearchDataset.Row a=auditRow(c,15),prior=auditRow(c,25),y=auditRow(c,35);
                JournalValidation.Disposition d=audit.add(new JournalValidation.Point(label,o,h,c.getLong(1),anchor,mid,lo,hi,actual,c.getLong(7),c.getLong(8),c.getLong(9),c.getLong(10),a,prior,y));
                boolean conflict=a!=null&&a.conflict!=0||y!=null&&y.conflict!=0;
                JSONObject r=new JSONObject().put("origin",o).put("created",c.getLong(1)).put("horizon",h).put("anchor",anchor).put("median",mid).put("low",lo).put("high",hi).put("actual",Double.isFinite(actual)?actual:JSONObject.NULL)
                    .put("outcome_available",c.getLong(9)).put("outcome_recorded",c.getLong(10)).put("build",c.isNull(11)?JSONObject.NULL:c.getString(11)).put("input_sha",c.isNull(12)?JSONObject.NULL:c.getString(12)).put("training_sha",c.isNull(13)?JSONObject.NULL:c.getString(13)).put("output_sha",c.isNull(14)?JSONObject.NULL:c.getString(14)).put("state",conflict?"CONFLICT_QUARANTINED":d.name());
                if(!conflict&&d==JournalValidation.Disposition.SCORED){n++;err+=Math.abs(LifecycleStudy.log(actual,mid));zero+=Math.abs(LifecycleStudy.log(actual,anchor));if(actual>=lo&&actual<=hi)covered++;}
                rows.put(r);next=o;
            }
        }
        return new JSONObject().put("market",id).put("model",model).put("horizon",h).put("days",days).put("build_filter",build).put("as_of",asOf).put("start",start).put("end",end).put("next_before",next).put("more",more).put("rows",rows).put("scored",n)
            .put("page_mae_bps",n==0?JSONObject.NULL:err/n).put("page_zero_mae_bps",n==0?JSONObject.NULL:zero/n).put("page_coverage",n==0?JSONObject.NULL:covered/(double)n)
            .put("limitations","Current retrospective page, published rows only; unknown build retained, conditional matched persistence on same scored origins. Not independent OOS, not calibrated; no scheduled denominator.");
    }
    public synchronized String journalValidation(String id,long now){
        long end=now/Market.MIN*Market.MIN,start=end-com.enaclee.enaverse.core.JournalValidation.DAYS*1440L*Market.MIN;
        com.enaclee.enaverse.core.JournalValidation audit=new com.enaclee.enaverse.core.JournalValidation(id,start,end,now);
        SQLiteDatabase d=getReadableDatabase();
        d.beginTransaction();
        try{
            for(boolean scalp:new boolean[]{false,true}){
                String points=scalp?"scalp_points":"forecast_points",outcomes=scalp?"scalp_outcomes":"forecast_outcomes";
                String parent=scalp?"":" LEFT JOIN forecasts f ON f.m=p.m AND f.origin=p.origin";
                String model=scalp?"p.model":"'Forecast (legacy)'",created=scalp?"p.created":"f.created";
                String sql="SELECT "+model+",p.origin,p.h,"+created+",p.anchor,p.median,p.lo,p.hi,p.actual,o.target_close,o.received_at,o.available_at,o.recorded_at"
                    +auditColumns("a")+auditColumns("q")+auditColumns("b")+" FROM "+points+" p"+parent
                    +" LEFT JOIN "+outcomes+" o ON o.m=p.m AND o.origin=p.origin AND o.h=p.h"
                    +auditJoin("a","p.origin-60000")+auditJoin("q","p.origin-120000")+auditJoin("b","p.origin+(p.h-1)*60000")
                    +" WHERE p.m=? AND p.origin>=? AND p.origin<? ORDER BY p.origin,p.h";
                try(Cursor c=d.rawQuery(sql,new String[]{id,Long.toString(start),Long.toString(end)})){
                    int rows=0;while(c.moveToNext()){
                        if(++rows>com.enaclee.enaverse.core.JournalValidation.DAYS*1440*5||Thread.currentThread().isInterrupted())throw new IllegalStateException("Journal audit limit/interrupted");
                        audit.add(new com.enaclee.enaverse.core.JournalValidation.Point(c.getString(0),c.getLong(1),c.getInt(2),c.isNull(3)?0:c.getLong(3),
                            c.getDouble(4),c.getDouble(5),c.getDouble(6),c.getDouble(7),c.isNull(8)?Double.NaN:c.getDouble(8),
                            c.getLong(9),c.getLong(10),c.getLong(11),c.getLong(12),auditRow(c,13),auditRow(c,23),auditRow(c,33)));
                    }
                }
            }
            d.setTransactionSuccessful();return audit.report();
        }finally{d.endTransaction();}
    }
    private static String auditColumns(String a){return ","+a+".t,"+a+".o,"+a+".h,"+a+".l,"+a+".c,"+a+".v,"+a+"l.source,"+a+"l.received_at,"+a+"l.available_at,"+a+"x.first_seen";}
    private static String auditJoin(String a,String time){return " LEFT JOIN bars "+a+" ON "+a+".m=p.m AND "+a+".t="+time+" LEFT JOIN bar_lineage "+a+"l ON "+a+"l.m="+a+".m AND "+a+"l.t="+a+".t LEFT JOIN bar_conflicts "+a+"x ON "+a+"x.m="+a+".m AND "+a+"x.t="+a+".t";}
    private static ResearchDataset.Row auditRow(Cursor c,int i){
        if(c.isNull(i))return null;
        return new ResearchDataset.Row(new Market.Bar(c.getLong(i),c.getDouble(i+1),c.getDouble(i+2),c.getDouble(i+3),c.getDouble(i+4),c.getDouble(i+5)),c.isNull(i+6)?null:c.getString(i+6),c.getLong(i+7),c.getLong(i+8),c.getLong(i+9));
    }
    /** Conservative current quality filter. Original records remain immutable for audit.
     * This is retrospective quarantine, not a reconstruction of past conflict knowledge. */
    private static final String NO_POINT_CONFLICT=" AND NOT EXISTS(SELECT 1 FROM bar_conflicts x WHERE x.m=p.m AND x.t=p.origin-60000) AND NOT EXISTS(SELECT 1 FROM bar_conflicts x WHERE x.m=p.m AND x.t=p.origin+(p.h-1)*60000)";
    private static final String FORECAST_OBSERVED="EXISTS(SELECT 1 FROM forecast_outcomes o WHERE o.m=p.m AND o.origin=p.origin AND o.h=p.h)";
    private static final String SCALP_OBSERVED="EXISTS(SELECT 1 FROM scalp_outcomes o WHERE o.m=p.m AND o.origin=p.origin AND o.h=p.h)";
    /** Read-only bounded prospective observations; quarantines known bad anchor/target data. */
    public synchronized List<com.enaclee.enaverse.core.ResearchExperience.Row> scalpExperience(String id){
        List<com.enaclee.enaverse.core.ResearchExperience.Row> out=new ArrayList<>();long now=System.currentTimeMillis(),start=now-14*1440*Market.MIN;
        String sql="SELECT p.model,p.origin,p.h,p.created,p.anchor,p.median,p.lo,p.hi,p.actual,v.build,v.model,v.created,o.target_close,o.received_at,o.available_at,o.recorded_at"
            +auditColumns("a")+auditColumns("b")+" FROM scalp_points p LEFT JOIN prediction_provenance v ON v.m=p.m AND v.origin=p.origin AND v.family='CSCALP'"
            +" LEFT JOIN scalp_outcomes o ON o.m=p.m AND o.origin=p.origin AND o.h=p.h"+auditJoin("a","p.origin-60000")+auditJoin("b","p.origin+(p.h-1)*60000")
            +" WHERE p.m=? AND p.origin>=? AND p.origin<=? AND p.origin%1800000=0 AND p.actual IS NOT NULL"+NO_POINT_CONFLICT+" ORDER BY p.origin DESC,p.h LIMIT 5000";
        try(Cursor c=getReadableDatabase().rawQuery(sql,new String[]{id,Long.toString(start),Long.toString(now)})){
            while(c.moveToNext()){
                long origin=c.getLong(1),created=c.getLong(3),available=c.getLong(14),recorded=c.getLong(15),target=c.getLong(12);int h=c.getInt(2);
                ResearchDataset.Row anchor=auditRow(c,16),y=auditRow(c,26);
                boolean proof=!c.isNull(9)&&c.getString(0).equals(c.getString(10))&&created==c.getLong(11)&&target==origin+h*Market.MIN&&available>=target&&recorded>=available&&recorded<=now
                    &&com.enaclee.enaverse.core.LifecycleStudy.eligible(anchor,created)&&com.enaclee.enaverse.core.LifecycleStudy.eligible(y,now)&&Double.compare(anchor.bar.c,c.getDouble(4))==0&&Double.compare(y.bar.c,c.getDouble(8))==0
                    &&y.received==c.getLong(13)&&y.available==available&&y.received>created;
                out.add(new com.enaclee.enaverse.core.ResearchExperience.Row(c.getString(0),proof?c.getString(9):null,origin,h,created,proof?available:0,proof?recorded:0,c.getDouble(4),c.getDouble(5),c.getDouble(6),c.getDouble(7),c.getDouble(8)));
            }
        }return out;
    }
    public synchronized String scalpScore(String id){
        StringBuilder s=new StringBuilder();try(Cursor c=getReadableDatabase().rawQuery("SELECT model,count(*),avg(abs(actual-median)/anchor*10000),avg(abs(actual-anchor)/anchor*10000),avg(CASE WHEN actual BETWEEN lo AND hi THEN 1.0 ELSE 0.0 END),sum(CASE WHEN "+SCALP_OBSERVED+" THEN 1 ELSE 0 END) FROM scalp_points p WHERE p.m=? AND p.h=5 AND p.actual IS NOT NULL"+NO_POINT_CONFLICT+" GROUP BY model ORDER BY model",new String[]{id})){
            while(c.moveToNext())s.append(String.format(Locale.US,"%s · n=%d · MAE %.2f / базовая %.2f б.п. · покрытие %.1f%% · время исхода: известно %d / неизвестно %d\n",c.getString(0).endsWith("-peer")?"Со связанным рынком":"Только актив",c.getInt(1),c.getDouble(2),c.getDouble(3),100*c.getDouble(4),c.getInt(5),c.getInt(1)-c.getInt(5)));
        }return s.length()==0?"0 оценённых прогнозов CScalp":s.toString().trim()+"\nКонфликтующие опорные/целевые свечи исключены из статистики. Окна могут пересекаться; не независимые наблюдения.";
    }
    public synchronized String score(String id){
        StringBuilder s=new StringBuilder("Проверка по каждому горизонту (не калибровка)");int n=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT h,count(*),avg(abs(actual-median)/anchor*10000),avg(abs(actual-anchor)/anchor*10000),avg(CASE WHEN actual BETWEEN lo AND hi THEN 1.0 ELSE 0.0 END),sum(CASE WHEN "+FORECAST_OBSERVED+" THEN 1 ELSE 0 END) FROM forecast_points p WHERE p.m=? AND p.actual IS NOT NULL"+NO_POINT_CONFLICT+" GROUP BY h ORDER BY h",new String[]{id})){
            while(c.moveToNext()){n++;s.append(String.format(Locale.US,"\n+%dм: n=%d · MAE %.2f / baseline %.2f bps · покрытие %.1f%% · время исхода: известно %d / неизвестно %d",c.getInt(0),c.getInt(1),c.getDouble(2),c.getDouble(3),100*c.getDouble(4),c.getInt(5),c.getInt(1)-c.getInt(5)));}
        }
        return n==0?"0 оценённых прогнозов":s.append("\nКонфликтующие опорные/целевые свечи исключены из статистики.").toString();
    }
}
