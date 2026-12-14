package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import com.enaclee.enaverse.BuildConfig;
/** Append-only display/research lifecycle sidecar. Not a forecast, outcome or model-training store. */
public final class ScenarioEventJournal extends SQLiteOpenHelper {
    public static final String NAME="scenario-events.db";
    public static final int BATCH=128;
    private final java.io.File databaseDir;
    public static final class Event{
        public final String session,market,kind,reason,horizonEvidence;
        public final long sequence,generation,origin,observed;
        public final boolean journaled;
        public final double bid,ask;
        public Event(String session,long sequence,String market,long generation,long origin,long observed,String kind,String reason,boolean journaled,double bid,double ask){this(session,sequence,market,generation,origin,observed,kind,reason,journaled,bid,ask,null);}
        public Event(String session,long sequence,String market,long generation,long origin,long observed,String kind,String reason,boolean journaled,double bid,double ask,String horizonEvidence){
            if(horizonEvidence!=null&&(!"ATTEMPT".equals(kind)||horizonEvidence.length()>4096))throw new IllegalArgumentException("Invalid horizon evidence");
            this.horizonEvidence=horizonEvidence;
            if(session==null||!session.matches("[0-9a-f-]{36}")||sequence<1||!com.enaclee.enaverse.core.Market.validId(market)||generation<0||origin<0||origin%60000!=0||observed<=0||!Arrays.asList("ATTEMPT","INVALIDATED","DISPLAY_ENDED").contains(kind)||reason==null||!reason.matches("[A-Z0-9_]{1,80}")||Double.isFinite(bid)!=Double.isFinite(ask)||Double.isFinite(bid)&&(bid<=0||ask<bid))throw new IllegalArgumentException("Invalid scenario event");
            this.session=session;this.sequence=sequence;this.market=market;this.generation=generation;this.origin=origin;this.observed=observed;this.kind=kind;this.reason=reason;this.journaled=journaled;this.bid=bid;this.ask=ask;
        }
    }
    public ScenarioEventJournal(Context c,String name){super(c,name,null,2);databaseDir=DeviceBudget.databaseDirectory(c,name);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE scenario_events(session TEXT NOT NULL,seq INTEGER NOT NULL,build TEXT NOT NULL,m TEXT NOT NULL,generation INTEGER NOT NULL,origin INTEGER NOT NULL,observed INTEGER NOT NULL,kind TEXT NOT NULL,reason TEXT NOT NULL,journaled INTEGER NOT NULL,bid REAL,ask REAL,horizon_evidence TEXT,PRIMARY KEY(session,seq)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX scenario_market_origin ON scenario_events(m,origin,observed)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){if(old==1&&next==2){d.execSQL("ALTER TABLE scenario_events ADD COLUMN horizon_evidence TEXT");return;}throw new IllegalStateException("Unsupported scenario journal migration");}
    /** Idempotent exact replay; free-storage guard, no fixed lifetime row count. */
    public synchronized void append(List<Event> rows){
        if(rows.isEmpty())return;if(rows.size()>BATCH)throw new IllegalArgumentException("Scenario batch");
        if(!DeviceBudget.hasSpace(databaseDir,256L*1024*1024,0))throw new IllegalStateException("Scenario journal storage reserve; archive retained");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            for(Event e:rows){
                try(android.database.Cursor c=d.rawQuery("SELECT m,generation,origin,observed,kind,reason,journaled,bid,ask,horizon_evidence FROM scenario_events WHERE session=? AND seq=?",new String[]{e.session,Long.toString(e.sequence)})){
                    if(c.moveToFirst()){
                        boolean quotes=Double.isFinite(e.bid)?!c.isNull(7)&&!c.isNull(8)&&e.bid==c.getDouble(7)&&e.ask==c.getDouble(8):c.isNull(7)&&c.isNull(8);
                        if(!e.market.equals(c.getString(0))||e.generation!=c.getLong(1)||e.origin!=c.getLong(2)||e.observed!=c.getLong(3)||!e.kind.equals(c.getString(4))||!e.reason.equals(c.getString(5))||(e.journaled?1:0)!=c.getInt(6)||!quotes||!Objects.equals(e.horizonEvidence,c.getString(9)))throw new IllegalStateException("Scenario event identity collision");
                        continue;
                    }
                }
                ContentValues v=new ContentValues();v.put("session",e.session);v.put("seq",e.sequence);v.put("build",BuildConfig.SOURCE_SHA);v.put("m",e.market);v.put("generation",e.generation);v.put("origin",e.origin);v.put("observed",e.observed);v.put("kind",e.kind);v.put("reason",e.reason);v.put("journaled",e.journaled?1:0);
                if(Double.isFinite(e.bid)){v.put("bid",e.bid);v.put("ask",e.ask);}if(e.horizonEvidence!=null)v.put("horizon_evidence",e.horizonEvidence);
                d.insertOrThrow("scenario_events",null,v);
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
}
