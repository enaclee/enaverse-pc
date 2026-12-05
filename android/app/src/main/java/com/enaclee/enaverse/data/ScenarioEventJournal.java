package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.*;
import com.enaclee.enaverse.BuildConfig;
/** Append-only display/research lifecycle sidecar. Not a forecast, outcome or model-training store. */
public final class ScenarioEventJournal extends SQLiteOpenHelper {
    public static final String NAME="scenario-events.db";
    public static final int CAP=100000,BATCH=128;
    public static final class Event{
        public final String session,market,kind,reason;
        public final long sequence,generation,origin,observed;
        public final boolean journaled;
        public final double bid,ask;
        public Event(String session,long sequence,String market,long generation,long origin,long observed,String kind,String reason,boolean journaled,double bid,double ask){
            if(session==null||!session.matches("[0-9a-f-]{36}")||sequence<1||market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||generation<0||origin<0||origin%60000!=0||observed<=0||!Arrays.asList("ATTEMPT","INVALIDATED","DISPLAY_ENDED").contains(kind)||reason==null||!reason.matches("[A-Z0-9_]{1,80}")||Double.isFinite(bid)!=Double.isFinite(ask)||Double.isFinite(bid)&&(bid<=0||ask<bid))throw new IllegalArgumentException("Invalid scenario event");
            this.session=session;this.sequence=sequence;this.market=market;this.generation=generation;this.origin=origin;this.observed=observed;this.kind=kind;this.reason=reason;this.journaled=journaled;this.bid=bid;this.ask=ask;
        }
    }
    public ScenarioEventJournal(Context c,String name){super(c,name,null,1);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE scenario_events(session TEXT NOT NULL,seq INTEGER NOT NULL,build TEXT NOT NULL,m TEXT NOT NULL,generation INTEGER NOT NULL,origin INTEGER NOT NULL,observed INTEGER NOT NULL,kind TEXT NOT NULL,reason TEXT NOT NULL,journaled INTEGER NOT NULL,bid REAL,ask REAL,PRIMARY KEY(session,seq)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX scenario_market_origin ON scenario_events(m,origin,observed)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported scenario journal migration");}
    /** Idempotent exact replay, no mutation or eviction; quota failure explicit. */
    public synchronized void append(List<Event> rows){
        if(rows.isEmpty())return;if(rows.size()>BATCH)throw new IllegalArgumentException("Scenario batch");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            long n=android.database.DatabaseUtils.longForQuery(d,"SELECT count(*) FROM scenario_events",null);
            for(Event e:rows){
                if(n>=CAP)throw new IllegalStateException("Scenario journal quota; archive retained");
                ContentValues v=new ContentValues();v.put("session",e.session);v.put("seq",e.sequence);v.put("build",BuildConfig.SOURCE_SHA);v.put("m",e.market);v.put("generation",e.generation);v.put("origin",e.origin);v.put("observed",e.observed);v.put("kind",e.kind);v.put("reason",e.reason);v.put("journaled",e.journaled?1:0);
                if(Double.isFinite(e.bid)){v.put("bid",e.bid);v.put("ask",e.ask);}
                if(d.insertWithOnConflict("scenario_events",null,v,SQLiteDatabase.CONFLICT_IGNORE)!=-1)n++;
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
}
