package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.core.RegimeDetector;
import java.util.*;
import org.json.*;
/** Independent observed-state journal. Append only; storage reserve, never age/count prunes history. */
public final class RegimeJournal extends SQLiteOpenHelper {
    @Deprecated public static final int CAP=20000; // old policy, no longer enforced
    private final java.io.File disk;
    public RegimeJournal(Context c,String name){super(c,name,null,1);java.io.File parent=c.getDatabasePath(name).getAbsoluteFile().getParentFile();disk=parent!=null&&parent.exists()?parent:c.getFilesDir();setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE observations(m TEXT NOT NULL,version TEXT NOT NULL,origin INTEGER NOT NULL,published INTEGER NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(m,version,origin)) WITHOUT ROWID");
        d.execSQL("CREATE TABLE markers(m TEXT NOT NULL,version TEXT NOT NULL,origin INTEGER NOT NULL,h INTEGER NOT NULL,known INTEGER NOT NULL,confirmed INTEGER NOT NULL,state TEXT NOT NULL,PRIMARY KEY(m,version,origin,h)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX regime_markers_time ON markers(m,confirmed)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported regime migration");}
    public synchronized boolean append(RegimeDetector.Snapshot s)throws JSONException{
        if(!"LIVE_OBSERVED".equals(s.scope)||s.publishedAt<s.decision)throw new IllegalArgumentException("Only actual live observations may enter regime journal");
        String payload=s.json().toString();if(payload.length()>32768)throw new IllegalArgumentException("Regime payload too large");
        if(disk.getUsableSpace()<256L*1024*1024)throw new IllegalStateException("Regime storage reserve; previous observations preserved");
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();
        try{
            try(Cursor c=d.rawQuery("SELECT origin,published FROM observations WHERE m=? AND version=? ORDER BY origin DESC LIMIT 1",new String[]{s.market,RegimeDetector.VERSION})){
                if(c.moveToFirst()&&(s.origin<=c.getLong(0)||s.publishedAt<c.getLong(1))){d.setTransactionSuccessful();return false;}
            }
            ContentValues row=new ContentValues();row.put("m",s.market);row.put("version",RegimeDetector.VERSION);row.put("origin",s.origin);row.put("published",s.publishedAt);row.put("payload",payload);
            d.insertOrThrow("observations",null,row);
            for(RegimeDetector.Track t:s.tracks)if(t.changed){
                ContentValues marker=new ContentValues();marker.put("m",s.market);marker.put("version",RegimeDetector.VERSION);marker.put("origin",s.origin);marker.put("h",t.reading.minutes);marker.put("known",t.knownAt);marker.put("confirmed",t.confirmedAt);marker.put("state",t.confirmed.name());
                d.insertOrThrow("markers",null,marker);
            }
            d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    public static final class Marker {
        public final long knownAt,confirmedAt,origin;public final int minutes;public final RegimeDetector.State state;
        Marker(long k,long c,long o,int h,RegimeDetector.State s){knownAt=k;confirmedAt=c;origin=o;minutes=h;state=s;}
        public JSONObject json()throws JSONException{return new JSONObject().put("known_at_ms",knownAt).put("confirmed_at_ms",confirmedAt).put("origin_ms",origin).put("minutes",minutes).put("state",state.name());}
    }
    public synchronized List<Marker> markers(String id){
        List<Marker> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT known,confirmed,origin,h,state FROM markers WHERE m=? AND version=? ORDER BY confirmed DESC,h DESC LIMIT 120",new String[]{id,RegimeDetector.VERSION})){
            while(c.moveToNext())out.add(new Marker(c.getLong(0),c.getLong(1),c.getLong(2),c.getInt(3),RegimeDetector.State.valueOf(c.getString(4))));
        }Collections.reverse(out);return Collections.unmodifiableList(out);
    }
    public synchronized JSONObject recent(String id,int limit)throws JSONException{
        if(limit<1||limit>30)throw new IllegalArgumentException("Regime history limit");
        JSONArray a=new JSONArray();try(Cursor c=getReadableDatabase().rawQuery("SELECT payload FROM observations WHERE m=? AND version=? ORDER BY origin DESC LIMIT ?",new String[]{id,RegimeDetector.VERSION,Integer.toString(limit)})){
            while(c.moveToNext())a.put(new JSONObject(c.getString(0)));
        }return new JSONObject().put("scope","immutable live observed-state journal; not forecast results").put("rows",a);
    }
}
