package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.enaclee.enaverse.core.ResearchGraph;
import org.json.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;
/** Portable logical archive of research transitions only. No chat, credentials, or executable SQL. */
public final class EvidenceBackup {
    private static final String MAGIC="ENACORE-EVIDENCE-1";
    private static final long MAX_BYTES=128L*1024*1024,MAX_ROWS=500000;
    private static final int MAX_LINE=256*1024;
    private EvidenceBackup(){}
    private static class Writer{
        final OutputStream out;final MessageDigest sha;long bytes;
        Writer(OutputStream out)throws Exception{this.out=out;sha=MessageDigest.getInstance("SHA-256");}
        void line(String s,boolean hash)throws IOException{
            byte[] b=(s+"\n").getBytes(StandardCharsets.UTF_8);
            if(b.length>MAX_LINE||bytes+b.length>MAX_BYTES)throw new IOException("Evidence archive limit");
            out.write(b);bytes+=b.length;if(hash)sha.update(b);
        }
    }
    private static class Reader{
        final BufferedInputStream in;final MessageDigest sha;long bytes;
        Reader(InputStream in)throws Exception{this.in=new BufferedInputStream(in,65536);sha=MessageDigest.getInstance("SHA-256");}
        String line(boolean hash)throws IOException{
            ByteArrayOutputStream b=new ByteArrayOutputStream(256);
            for(;;){int ch=in.read();if(ch<0){if(b.size()==0)return null;throw new IOException("Truncated evidence archive");}
                if(++bytes>MAX_BYTES||b.size()>=MAX_LINE)throw new IOException("Evidence archive limit");
                if(ch==10)break;b.write(ch);}
            byte[] raw=b.toByteArray();String line=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
            if(hash){sha.update(raw);sha.update((byte)10);}return line;
        }
        void hash(String line){sha.update((line+"\n").getBytes(StandardCharsets.UTF_8));}
    }
    private static long integer(JSONArray a,int i)throws JSONException{Object o=a.get(i);if(!(o instanceof Integer||o instanceof Long))throw new JSONException("Expected integer");return ((Number)o).longValue();}
    private static String text(Object o,int cap)throws JSONException{if(!(o instanceof String)||((String)o).isEmpty()||((String)o).length()>cap)throw new JSONException("Invalid evidence text");return (String)o;}
    private static ContentValues validate(JSONArray row,long previous)throws Exception{
        if(row.length()!=5)throw new JSONException("Invalid transition row");
        long id=integer(row,0),captured=integer(row,2);
        String market=text(row.get(1),64),signature=text(row.get(3),65536),graph=text(row.get(4),131072);
        if(id<=previous||captured<=0||!market.matches("(spot|linear):[A-Z0-9-]{2,45}"))throw new JSONException("Invalid transition identity");
        JSONArray links=new JSONArray(graph);if(links.length()<1||links.length()>128)throw new JSONException("Invalid evidence graph size");
        List<String> states=new ArrayList<>();
        for(int i=0;i<links.length();i++){
            JSONObject l=links.getJSONObject(i);
            String from=text(l.get("from"),256),to=text(l.get("to"),256),relation=text(l.get("relation"),64),state=text(l.get("state"),128);
            ResearchGraph.Relation.valueOf(relation);
            Object source=l.get("source_at_ms");if(!(source instanceof Integer||source instanceof Long)||((Number)source).longValue()<0)throw new JSONException("Invalid source time");
            states.add(new JSONArray().put(from).put(to).put(relation).put(state).toString());
        }
        Collections.sort(states);if(!new JSONArray(states).toString().equals(signature))throw new JSONException("Evidence signature mismatch");
        ContentValues v=new ContentValues();v.put("id",id);v.put("market",market);v.put("captured",captured);v.put("signature",signature);v.put("graph",graph);return v;
    }
    public static long exportTo(SQLiteDatabase db,OutputStream out)throws Exception{
        Writer w=new Writer(out);long rows=0,previous=0;
        db.beginTransactionNonExclusive();
        try{
            w.line(new JSONObject().put("format",MAGIC).put("schema",1).toString(),true);
            try(Cursor c=db.rawQuery("SELECT id,market,captured,signature,graph FROM transitions ORDER BY id",null)){
                while(c.moveToNext()){
                    if(++rows>MAX_ROWS)throw new IOException("Evidence row limit");
                    JSONArray row=new JSONArray().put(c.getLong(0)).put(c.getString(1)).put(c.getLong(2)).put(c.getString(3)).put(c.getString(4));
                    validate(row,previous);previous=c.getLong(0);w.line(row.toString(),true);
                }
            }
            w.line(new JSONObject().put("rows",rows).put("sha256",ResearchBackup.hex(w.sha.digest())).toString(),false);out.flush();db.setTransactionSuccessful();return rows;
        }finally{db.endTransaction();}
    }
    public static long restoreFrom(SQLiteDatabase db,InputStream in)throws Exception{
        Reader r=new Reader(in);String header=r.line(true);if(header==null)throw new IOException("Empty evidence archive");
        JSONObject h=new JSONObject(header);if(!MAGIC.equals(h.getString("format"))||h.getInt("schema")!=1)throw new IOException("Unsupported evidence archive");
        long rows=0,previous=0;boolean footer=false;
        db.beginTransactionNonExclusive();
        try{
            try(Cursor c=db.rawQuery("SELECT 1 FROM transitions LIMIT 1",null)){if(c.moveToFirst())throw new IOException("Архив гипотез уже содержит записи; перезапись запрещена.");}
            String line;while((line=r.line(false))!=null){
                if(line.startsWith("{")){
                    JSONObject end=new JSONObject(line);if(end.getLong("rows")!=rows||!ResearchBackup.hex(r.sha.digest()).equals(end.getString("sha256"))||r.line(false)!=null)throw new IOException("Evidence checksum mismatch");
                    footer=true;break;
                }
                if(++rows>MAX_ROWS)throw new IOException("Evidence row limit");
                JSONArray row=new JSONArray(line);ContentValues v=validate(row,previous);previous=integer(row,0);db.insertOrThrow("transitions",null,v);r.hash(line);
            }
            if(!footer)throw new IOException("Missing evidence checksum");
            db.setTransactionSuccessful();return rows;
        }finally{db.endTransaction();}
    }
}
