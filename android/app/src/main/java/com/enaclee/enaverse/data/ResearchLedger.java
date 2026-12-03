package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import com.enaclee.enaverse.core.ResearchGraph;
import java.util.*;
import org.json.*;
/** Separate durable research state-transition journal; does not change or delete market history. */
public final class ResearchLedger extends SQLiteOpenHelper {
    public ResearchLedger(Context c){this(c,"research-evidence.db");}
    public ResearchLedger(Context c,String name){super(c,name,null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE transitions(id INTEGER PRIMARY KEY, market TEXT NOT NULL, captured INTEGER NOT NULL, signature TEXT NOT NULL, graph TEXT NOT NULL)");d.execSQL("CREATE INDEX transitions_market ON transitions(market,id)");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported evidence migration");}
    public synchronized boolean record(String id,ResearchGraph graph,long now)throws JSONException{
        if(graph==null||id==null||id.isEmpty()||now<=0)return false;List<String> states=new ArrayList<>();JSONArray links=new JSONArray();
        for(ResearchGraph.Link l:graph.links){states.add(new JSONArray().put(l.from).put(l.to).put(l.relation.name()).put(l.state).toString());links.put(new JSONObject().put("from",l.from).put("to",l.to).put("relation",l.relation.name()).put("state",l.state).put("source_at_ms",l.at));}
        Collections.sort(states);String signature=new JSONArray(states).toString();
        SQLiteDatabase d=getWritableDatabase();d.beginTransaction();try{
            try(Cursor c=d.rawQuery("SELECT signature FROM transitions WHERE market=? ORDER BY id DESC LIMIT 1",new String[]{id})){if(c.moveToFirst()&&signature.equals(c.getString(0))){d.setTransactionSuccessful();return false;}}
            ContentValues v=new ContentValues();v.put("market",id);v.put("captured",now);v.put("signature",signature);v.put("graph",links.toString());d.insertOrThrow("transitions",null,v);d.setTransactionSuccessful();return true;
        }finally{d.endTransaction();}
    }
    public synchronized int count(String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM transitions WHERE market=?",new String[]{id})){c.moveToFirst();return c.getInt(0);}}
    public synchronized String report(String id){StringBuilder b=new StringBuilder("Архив состояний гипотез: ").append(count(id));try(Cursor c=getReadableDatabase().rawQuery("SELECT captured,graph FROM transitions WHERE market=? ORDER BY id DESC LIMIT 3",new String[]{id})){while(c.moveToNext())b.append("\n").append(c.getLong(0)).append(" · ").append(c.getString(1));}return b.toString();}
}
