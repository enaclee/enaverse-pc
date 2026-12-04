package com.enaclee.enaverse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import org.json.*;

/**
 * Rolling descriptive evidence, separate from immutable research/model and original OHLCV stores.
 * All values originate in observed public feeds. No synthetic bins, no inferred historical book.
 * First observed record per market/kind/UTC bucket is immutable until explicit rolling retention.
 * archive_attempt_at is captured before encoding/write; not proof of database availability.
 * This store is descriptive chart evidence, never a point-in-time model input.
 */
public final class MarketObservationArchive extends SQLiteOpenHelper {
    public static final String NAME="market-observations.db", MARKET="MARKET_SAMPLE", FOOTPRINT="FOOTPRINT_LOG_BIN";
    public static final long RETAIN_MS=6*60*60*1000L;
    private static final int MAX_ROWS=24000,MAX_COMPRESSED=8192,MAX_JSON=65536,MAX_BATCH=192;
    private static final long MAX_DATABASE=160L*1024*1024;
    private final Context app;
    public MarketObservationArchive(Context c,String name){super(c,name,null,1);app=c;}
    @Override public void onCreate(SQLiteDatabase d){
        d.execSQL("CREATE TABLE observations(m TEXT NOT NULL,kind TEXT NOT NULL,t INTEGER NOT NULL,observed_at INTEGER NOT NULL,archive_attempt_at INTEGER NOT NULL,source_sha TEXT NOT NULL,payload BLOB NOT NULL,CHECK(t<=observed_at AND observed_at<=archive_attempt_at),PRIMARY KEY(m,kind,t)) WITHOUT ROWID");
        d.execSQL("CREATE INDEX observations_retention ON observations(archive_attempt_at)");
    }
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Missing observation migration "+old+"->"+next);}
    @Override public void onOpen(SQLiteDatabase d){super.onOpen(d);if(!d.isReadOnly())d.setMaximumSize(MAX_DATABASE);}
    /** Detached snapshot inputs; JSON encoding and SQLite I/O run outside Engine monitor. */
    public static final class Input{
        public final String market;public final long observed;
        public final Market.Quote quote;public final Book.Levels levels;public final DerivativeState.Snapshot derivatives;
        public final InstrumentRegistry.View instrument;public final List<OrderFlow.ArchiveMinute> minutes;
        public final long elapsed;public final boolean blocked;
        public Input(String m,long observed,long elapsed,Market.Quote q,Book.Levels l,DerivativeState.Snapshot d,InstrumentRegistry.View i,List<OrderFlow.ArchiveMinute> minutes,boolean blocked){
            if(m==null||!m.matches("(spot|linear):[A-Z0-9-]{2,45}")||observed<=0||elapsed<0||minutes==null||minutes.size()>5)throw new IllegalArgumentException("Observation input");
            market=m;this.observed=observed;this.elapsed=elapsed;quote=q;levels=l;derivatives=d;instrument=i;this.minutes=Collections.unmodifiableList(new ArrayList<>(minutes));this.blocked=blocked;
        }
    }
    public static final class Result{
        public final int inserted,duplicates,dropped,expired;public final long bytes,elapsedMs;
        Result(int i,int d,int drop,int expire,long bytes,long ms){inserted=i;duplicates=d;dropped=drop;expired=expire;this.bytes=bytes;elapsedMs=ms;}
        public String report(){return "Rolling observations: inserted="+inserted+" existing="+duplicates+" dropped="+dropped+" expired="+expired+" compressed bytes="+bytes+" write_ms="+elapsedMs;}
    }
    private static Object number(double v){return Double.isFinite(v)?Double.valueOf(v):JSONObject.NULL;}
    private static JSONObject quote(Market.Quote q)throws JSONException{
        if(q==null)return null;
        return new JSONObject().put("bid",q.bid).put("ask",q.ask).put("depth",q.depth).put("published_ms",q.publishedAt)
            .put("matching_ms",q.matchingAt==0?JSONObject.NULL:q.matchingAt).put("received_ms",q.received)
            .put("sequence",q.sequence).put("update_id",q.updateId).put("reset_at_ms",q.sequenceResetAt);
    }
    private static JSONArray levels(double[][] rows)throws JSONException{
        JSONArray a=new JSONArray();for(double[] row:rows)a.put(new JSONArray().put(row[0]).put(row[1]));return a;
    }
    private static JSONObject metadata(Input i)throws JSONException{
        return i.instrument==null?new JSONObject().put("spec",JSONObject.NULL):i.instrument.json(i.observed,i.elapsed);
    }
    private static JSONObject market(Input i)throws JSONException{
        if(i.blocked)return null;
        JSONObject row=new JSONObject().put("schema","market-sample-v1").put("source","Bybit public websocket").put("observed_at_ms",i.observed)
            .put("sampling","at most one snapshot per UTC minute; not all exchange updates").put("instrument",metadata(i));
        boolean any=false;
        if(i.quote!=null&&i.quote.fresh(i.observed,i.elapsed)&&i.quote.received<=i.observed){row.put("quote",quote(i.quote));any=true;}else row.put("quote",JSONObject.NULL);
        if(i.levels!=null&&i.levels.quote.fresh(i.observed,i.elapsed)&&i.levels.quote.received<=i.observed){
            row.put("book_l50",new JSONObject().put("quote",quote(i.levels.quote)).put("bids",levels(i.levels.bids)).put("asks",levels(i.levels.asks))
                .put("quantity_unit","as received from Bybit; use instrument metadata, no conversion"));any=true;
        }else row.put("book_l50",JSONObject.NULL);
        JSONObject d=new JSONObject();
        if(i.derivatives!=null&&i.market.startsWith("linear:"))for(DerivativeState.Field f:DerivativeState.Field.values()){
            DerivativeState.Observation o=i.derivatives.get(f);
            boolean fresh=o.quality==DerivativeState.Quality.FRESH&&o.receivedAt<=i.observed;
            d.put(f.name(),new JSONObject().put("quality",o.quality.name()).put("value",fresh?number(o.value):JSONObject.NULL)
                .put("published_ms",o.publishedAt).put("received_ms",o.receivedAt));any|=fresh;
        }
        row.put("derivatives",d).put("oi_unit","exchange field as received; no cross-contract normalization");
        return any?row:null;
    }
    private static JSONObject footprint(Input i,OrderFlow.ArchiveMinute minute)throws JSONException{
        OrderFlow.Candle c=minute.candle;
        JSONArray bins=new JSONArray();for(int k=0;k<c.prices.length;k++)bins.put(new JSONArray().put(number(c.prices[k])).put(number(c.buys[k])).put(number(c.sells[k])));
        return new JSONObject().put("schema","footprint-log-bin-v1").put("source","Bybit public executed trades")
            .put("observed_at_ms",i.observed).put("minute_open_ms",c.t).put("minute_close_ms",c.t+Market.MIN)
            .put("coverage",minute.state.name()).put("aggregate_partial",c.aggregatePartial).put("footprint_partial",c.footprintPartial)
            .put("buy_quote_notional",number(c.buy)).put("sell_quote_notional",number(c.sell)).put("block_quote_notional",number(c.block))
            .put("trade_quantity_raw",number(c.base)).put("confirmed_bar_volume_raw",number(minute.barVolume)).put("regular_trade_count",c.count)
            .put("bin_method","log_price_step_0.0005_center; executed trades aggregated, not exact tick prices")
            .put("bin_columns",new JSONArray().put("price_center").put("buy_quote_notional").put("sell_quote_notional"))
            .put("bins",bins).put("instrument",metadata(i));
    }
    private static byte[] encode(JSONObject payload)throws IOException{
        byte[] raw=payload.toString().getBytes(StandardCharsets.UTF_8);if(raw.length>MAX_JSON)throw new IOException("Observation JSON limit");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(GZIPOutputStream gzip=new GZIPOutputStream(bytes)){gzip.write(raw);}
        if(bytes.size()>MAX_COMPRESSED)throw new IOException("Observation compressed limit");return bytes.toByteArray();
    }
    private static JSONObject decode(byte[] payload)throws IOException,JSONException{
        if(payload.length>MAX_COMPRESSED)throw new IOException("Observation compressed limit");
        ByteArrayOutputStream raw=new ByteArrayOutputStream();try(GZIPInputStream in=new GZIPInputStream(new ByteArrayInputStream(payload))){byte[] b=new byte[4096];for(int n;(n=in.read(b))!=-1;){if(raw.size()+n>MAX_JSON)throw new IOException("Observation expansion limit");raw.write(b,0,n);}}
        return new JSONObject(new String(raw.toByteArray(),StandardCharsets.UTF_8));
    }
    private static final class Row{final String market,kind;final long t,observed;final byte[] payload;Row(Input i,String kind,long t,JSONObject p)throws IOException{market=i.market;this.kind=kind;this.t=t;observed=i.observed;payload=encode(p);}}
    public synchronized Result append(List<Input> inputs,long attemptAt,String source)throws Exception{
        long started=System.nanoTime();if(inputs.size()>32||attemptAt<=0||source==null||!source.matches("(?:[0-9a-f]{40}|UNKNOWN)"))throw new IllegalArgumentException("Observation batch");
        if(app.getFilesDir().getUsableSpace()<256L*1024*1024)throw new IOException("Observation storage below 256 MiB");
        List<Row> rows=new ArrayList<>();int dropped=0;
        for(Input i:inputs){
            if(i.observed>attemptAt)throw new IllegalArgumentException("Observation time reversal");
            try{JSONObject p=market(i);if(p!=null)rows.add(new Row(i,MARKET,i.observed/Market.MIN*Market.MIN,p));}catch(IOException|JSONException e){dropped++;}
            if(!i.blocked)for(OrderFlow.ArchiveMinute f:i.minutes){
                if(f.candle.t>i.observed-2*Market.MIN||f.candle.t<i.observed-6*Market.MIN){dropped++;continue;}
                try{rows.add(new Row(i,FOOTPRINT,f.candle.t,footprint(i,f)));}catch(IOException|JSONException e){dropped++;}
            }
        }
        if(rows.size()>MAX_BATCH)throw new IllegalArgumentException("Observation batch limit");
        SQLiteDatabase d=getWritableDatabase();int inserted=0,duplicates=0,expired=0;long bytes=0;
        d.beginTransaction();
        try{
            expired+=d.delete("observations","archive_attempt_at<?",new String[]{Long.toString(Math.max(0,attemptAt-RETAIN_MS))});
            for(Row r:rows){
                ContentValues v=new ContentValues();v.put("m",r.market);v.put("kind",r.kind);v.put("t",r.t);v.put("observed_at",r.observed);v.put("archive_attempt_at",attemptAt);v.put("source_sha",source);v.put("payload",r.payload);
                if(d.insertWithOnConflict("observations",null,v,SQLiteDatabase.CONFLICT_IGNORE)==-1)duplicates++;else{inserted++;bytes+=r.payload.length;}
            }
            long count=android.database.DatabaseUtils.longForQuery(d,"SELECT count(*) FROM observations",null);
            if(count>MAX_ROWS){
                List<String[]> keys=new ArrayList<>();
                try(Cursor c=d.rawQuery("SELECT m,kind,t FROM observations ORDER BY archive_attempt_at,m,kind,t LIMIT "+(count-MAX_ROWS),null)){
                    while(c.moveToNext())keys.add(new String[]{c.getString(0),c.getString(1),Long.toString(c.getLong(2))});
                }
                for(String[] key:keys)expired+=d.delete("observations","m=? AND kind=? AND t=?",key);
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
        return new Result(inserted,duplicates,dropped,expired,bytes,(System.nanoTime()-started)/1000000);
    }
    /** Bounded read-only chart evidence; preserve the observation and archive-attempt clocks. */
    public synchronized List<JSONObject> load(String market,String kind,long start,long end,int limit)throws IOException,JSONException{
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||!(MARKET.equals(kind)||FOOTPRINT.equals(kind))||start<0||end<=start||end-start>RETAIN_MS||limit<1||limit>512)throw new IllegalArgumentException("Observation query");
        List<JSONObject> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT t,observed_at,archive_attempt_at,source_sha,payload FROM observations WHERE m=? AND kind=? AND t>=? AND t<? ORDER BY t LIMIT ?",new String[]{market,kind,Long.toString(start),Long.toString(end),Integer.toString(limit)})){
            while(c.moveToNext())out.add(new JSONObject().put("market",market).put("kind",kind).put("bucket_ms",c.getLong(0)).put("observed_at_ms",c.getLong(1)).put("archive_attempt_at_ms",c.getLong(2)).put("source_sha",c.getString(3)).put("payload",decode(c.getBlob(4))));
        }
        return Collections.unmodifiableList(out);
    }
}
