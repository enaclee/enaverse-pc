package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.enaclee.enaverse.core.Market;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
/** Portable logical research snapshot; never executes SQL from a backup. */
public final class ResearchBackup {
    private static final String MAGIC="ENACORE-RESEARCH-1";
    private static final long LIMIT=512L*1024*1024, ROW_LIMIT=5_000_000;
    private static final String[][] TABLES={
        {"bars","m","t","o","h","l","c","v"},
        {"forecasts","m","origin","created","path","lo","hi","expected","actual","actual_at"},
        {"forecast_points","m","origin","h","anchor","median","lo","hi","actual"},
        {"flow_minutes","m","t","available_at","buy","sell","block","base","n","method"},
        {"scalp_points","m","origin","h","model","created","anchor","median","lo","hi","actual"},
        {"bar_lineage","m","t","source","received_at","published_at","available_at"},
        {"bar_conflicts","m","t","n","first_seen","last_seen","source","o","h","l","c","v"},
        {"forecast_outcomes","m","origin","h","target_close","received_at","available_at","recorded_at"},
        {"scalp_outcomes","m","origin","h","target_close","received_at","available_at","recorded_at"},
        {"prediction_membership","sha","payload","bytes"},
        {"prediction_provenance","m","origin","family","model","build","calculation","created","input_sha","training_sha","output_sha","source_count","row_count","train","test"}
    };
    public static String hex(byte[] data){StringBuilder s=new StringBuilder();for(byte b:data)s.append(String.format(Locale.US,"%02x",b&255));return s.toString();}
    private static void writeLine(OutputStream out,MessageDigest sha,String line)throws IOException{
        byte[] bytes=(line+"\n").getBytes(StandardCharsets.UTF_8);out.write(bytes);sha.update(bytes);
    }
    public static long exportTo(SQLiteDatabase db,OutputStream out)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");long rows=0;final OutputStream target=out;out=new FilterOutputStream(target){long written=0;@Override public void write(byte[] b,int off,int len)throws IOException{if(written+len>LIMIT)throw new IOException("Backup size limit");out.write(b,off,len);written+=len;}@Override public void write(int b)throws IOException{if(++written>LIMIT)throw new IOException("Backup size limit");out.write(b);}};
        db.beginTransactionNonExclusive();
        try{
            writeLine(out,sha,new JSONObject().put("format",MAGIC).put("schema",7).toString());
            for(int t=0;t<TABLES.length;t++){
                String[] spec=TABLES[t],columns=Arrays.copyOfRange(spec,1,spec.length);
                try(Cursor c=db.query(spec[0],columns,null,null,null,null,null)){
                    while(c.moveToNext()){
                        JSONArray a=new JSONArray().put(t);
                        for(int i=0;i<columns.length;i++)switch(c.getType(i)){
                            case Cursor.FIELD_TYPE_NULL:a.put(JSONObject.NULL);break;
                            case Cursor.FIELD_TYPE_INTEGER:a.put(c.getLong(i));break;
                            case Cursor.FIELD_TYPE_FLOAT:a.put(c.getDouble(i));break;
                            case Cursor.FIELD_TYPE_STRING:a.put(c.getString(i));break;
                            default:throw new IOException("Unknown column type");
                        }
                        if(++rows>ROW_LIMIT)throw new IOException("Backup row limit");
                        writeLine(out,sha,a.toString());
                    }
                }
            }
            out.write((new JSONObject().put("rows",rows).put("sha256",hex(sha.digest())).toString()+"\n").getBytes(StandardCharsets.UTF_8));out.flush();db.setTransactionSuccessful();return rows;
        }finally{db.endTransaction();}
    }
    private static final class Lines{
        final BufferedInputStream in;long count;
        Lines(InputStream i){in=new BufferedInputStream(i,65536);}
        String next()throws IOException{
            ByteArrayOutputStream b=new ByteArrayOutputStream(256);
            for(;;){int ch=in.read();if(ch<0){if(b.size()==0)return null;throw new IOException("Truncated backup");}if(++count>LIMIT||b.size()>131072)throw new IOException("Backup limit");if(ch==10)return b.toString("UTF-8");b.write(ch);}
        }
    }
    private static void hash(MessageDigest d,String line){d.update((line+"\n").getBytes(StandardCharsets.UTF_8));}
    private static long integer(JSONArray a,int i)throws JSONException{Object o=a.get(i);if(!(o instanceof Integer||o instanceof Long))throw new JSONException("Expected integer");return ((Number)o).longValue();}
    private static double number(JSONArray a,int i)throws JSONException{Object o=a.get(i);if(!(o instanceof Number)||!Double.isFinite(((Number)o).doubleValue()))throw new JSONException("Invalid number");return ((Number)o).doubleValue();}
    private static double positive(JSONArray a,int i)throws JSONException{double n=number(a,i);if(n<=0)throw new JSONException("Invalid price");return n;}
    private static double nonnegative(JSONArray a,int i)throws JSONException{double n=number(a,i);if(n<0)throw new JSONException("Negative volume");return n;}
    private static String string(JSONArray a,int i)throws JSONException{Object o=a.get(i);if(!(o instanceof String))throw new JSONException("Expected string");return (String)o;}
    private static long minute(JSONArray a,int i)throws JSONException{long t=integer(a,i);if(t<=0||t%Market.MIN!=0||t>System.currentTimeMillis()+Market.MIN)throw new JSONException("Invalid minute");return t;}
    private static double[] path(JSONArray a,int i)throws JSONException{JSONArray p=new JSONArray(string(a,i));if(p.length()!=5)throw new JSONException("Invalid forecast path");double[] v=new double[5];for(int j=0;j<5;j++)v[j]=positive(p,j);return v;}
    private static ContentValues row(JSONArray a,int t)throws Exception{
        String[] spec=TABLES[t];if(a.length()!=spec.length)throw new JSONException("Invalid row length");
        if(t==9){
            String sha=string(a,1),payload=string(a,2);long bytes=integer(a,3);
            com.enaclee.enaverse.core.TrainingMembership m=com.enaclee.enaverse.core.TrainingMembership.parse(payload);
            if(!sha.equals(m.sha256)||bytes!=payload.getBytes(StandardCharsets.UTF_8).length)throw new IOException("Membership digest mismatch");
            ContentValues v=new ContentValues();v.put("sha",sha);v.put("payload",payload);v.put("bytes",bytes);return v;
        }
        String market=string(a,1);if(!market.matches("(spot|linear):[A-Z0-9-]{2,45}"))throw new JSONException("Invalid market");
        long stamp=minute(a,2);
        ContentValues v=new ContentValues();v.put("m",market);v.put(spec[2],stamp);
        switch(t){
            case 0:
                Market.Bar b=new Market.Bar(stamp,positive(a,3),positive(a,4),positive(a,5),positive(a,6),nonnegative(a,7));
                v.put("o",b.o);v.put("h",b.h);v.put("l",b.l);v.put("c",b.c);v.put("v",b.v);break;
            case 1:
                long created=integer(a,3);if(created<stamp||created>stamp+30000)throw new JSONException("Invalid forecast origin");
                double[] mid=path(a,4),lo=path(a,5),hi=path(a,6);
                for(int i=0;i<5;i++)if(lo[i]>mid[i]||mid[i]>hi[i])throw new JSONException("Invalid range");
                double expected=positive(a,7);if(Double.compare(expected,mid[4])!=0)throw new JSONException("Invalid terminal");
                v.put("created",created);v.put("path",string(a,4));v.put("lo",string(a,5));v.put("hi",string(a,6));v.put("expected",expected);
                if(a.isNull(8)!=a.isNull(9))throw new JSONException("Invalid actual");
                if(!a.isNull(8)){long at=integer(a,9);if(at!=stamp+5*Market.MIN||at>System.currentTimeMillis())throw new JSONException("Invalid outcome timestamp");v.put("actual",positive(a,8));v.put("actual_at",at);}break;
            case 2:
                long h=integer(a,3);if(h<1||h>5)throw new JSONException("Invalid horizon");
                double anchor=positive(a,4),median=positive(a,5),low=positive(a,6),high=positive(a,7);
                if(low>median||median>high)throw new JSONException("Invalid range");
                v.put("h",h);v.put("anchor",anchor);v.put("median",median);v.put("lo",low);v.put("hi",high);
                if(!a.isNull(8)){if(stamp+h*Market.MIN>System.currentTimeMillis())throw new JSONException("Future actual");v.put("actual",positive(a,8));}break;
            case 3:
                long available=integer(a,3),n=integer(a,8),method=integer(a,9);
                if(available<stamp+2*Market.MIN||available>System.currentTimeMillis()+Market.MIN||n<0||method!=1)throw new JSONException("Invalid flow metadata");
                v.put("available_at",available);v.put("buy",nonnegative(a,4));v.put("sell",nonnegative(a,5));v.put("block",nonnegative(a,6));v.put("base",nonnegative(a,7));v.put("n",n);v.put("method",method);break;
            case 4:
                long horizon=integer(a,3),made=integer(a,5);String model=string(a,4);
                if(horizon<1||horizon>5||made<stamp||made>stamp+30000||!model.matches("cscalp-knn-v1-(peer|own)"))throw new JSONException("Invalid CScalp record");
                double start=positive(a,6),middle=positive(a,7),lower=positive(a,8),upper=positive(a,9);
                if(lower>middle||middle>upper)throw new JSONException("Invalid CScalp interval");
                v.put("h",horizon);v.put("model",model);v.put("created",made);v.put("anchor",start);v.put("median",middle);v.put("lo",lower);v.put("hi",upper);
                if(!a.isNull(10)){if(stamp+horizon*Market.MIN>System.currentTimeMillis())throw new JSONException("Future CScalp actual");v.put("actual",positive(a,10));}break;
            case 5:{
                String source=string(a,3);Store.BarSource.valueOf(source);long received=integer(a,4);
                if(received<stamp+Market.MIN||received>System.currentTimeMillis()+Market.MIN)throw new JSONException("Invalid bar receipt");
                v.put("source",source);v.put("received_at",received);
                if(!a.isNull(5)){long p=integer(a,5);if(p<=0||p>received+2000)throw new JSONException("Invalid publication time");v.put("published_at",p);}
                if(!a.isNull(6)){long at=integer(a,6);if(at<received||at>System.currentTimeMillis()+Market.MIN)throw new JSONException("Invalid availability");v.put("available_at",at);}break;
            }
            case 6:{
                long conflictCount=integer(a,3),first=integer(a,4),seen=integer(a,5);String source=string(a,6);Store.BarSource.valueOf(source);
                if(conflictCount<=0||first<stamp+Market.MIN||seen<first||seen>System.currentTimeMillis()+Market.MIN)throw new JSONException("Invalid conflict");
                Market.Bar other=new Market.Bar(stamp,positive(a,7),positive(a,8),positive(a,9),positive(a,10),nonnegative(a,11));
                v.put("n",conflictCount);v.put("first_seen",first);v.put("last_seen",seen);v.put("source",source);v.put("o",other.o);v.put("h",other.h);v.put("l",other.l);v.put("c",other.c);v.put("v",other.v);break;
            }
            case 7:case 8:{
                long horizonValue=integer(a,3),target=integer(a,4),receipt=integer(a,5),ready=integer(a,6),recorded=integer(a,7);
                if(horizonValue<1||horizonValue>5||target!=stamp+horizonValue*Market.MIN||receipt<target||ready<receipt||recorded<ready||recorded>System.currentTimeMillis()+Market.MIN)throw new JSONException("Invalid observed outcome");
                v.put("h",horizonValue);v.put("target_close",target);v.put("received_at",receipt);v.put("available_at",ready);v.put("recorded_at",recorded);break;
            }
            case 10:{
                String family=string(a,3),proofModel=string(a,4),build=string(a,5),input=string(a,8),membership=string(a,9),output=string(a,10);
                long calculated=integer(a,6),proofCreated=integer(a,7),sources=integer(a,11),rows=integer(a,12),train=integer(a,13),test=integer(a,14);
                if(!("FORECAST".equals(family)&&"forecast-legacy".equals(proofModel)||"CSCALP".equals(family)&&proofModel.matches("cscalp-knn-v1-(own|peer)"))||!build.matches("[0-9a-f]{40}")||!input.matches("[0-9a-f]{64}")||!membership.matches("[0-9a-f]{64}")||!output.matches("[0-9a-f]{64}")||calculated<=0||calculated>proofCreated||proofCreated<stamp||proofCreated>stamp+30000||proofCreated>System.currentTimeMillis()||sources<0||sources>32||rows<0||rows>32L*20160||train<0||train>20160||test<0||test>20160)throw new IOException("Invalid prediction provenance");
                v.put("family",family);v.put("model",proofModel);v.put("build",build);v.put("calculation",calculated);v.put("created",proofCreated);v.put("input_sha",input);v.put("training_sha",membership);v.put("output_sha",output);v.put("source_count",sources);v.put("row_count",rows);v.put("train",train);v.put("test",test);break;
            }
            default:throw new JSONException("Invalid table");
        }return v;
    }
    private static void requireEmpty(SQLiteDatabase db,String sql,String message)throws IOException{
        try(Cursor c=db.rawQuery(sql,null)){if(c.moveToFirst())throw new IOException(message);}
    }
    private static void verifyOutcomeRelationships(SQLiteDatabase db,boolean scalp)throws IOException{
        String outcomes=scalp?"scalp_outcomes":"forecast_outcomes",points=scalp?"scalp_points":"forecast_points";
        String parent=scalp?"":" LEFT JOIN forecasts f ON f.m=p.m AND f.origin=p.origin",created=scalp?"p.created":"f.created";
        requireEmpty(db,"SELECT 1 FROM "+outcomes+" o LEFT JOIN "+points+" p ON p.m=o.m AND p.origin=o.origin AND p.h=o.h"+parent+
            " LEFT JOIN bars b ON b.m=o.m AND b.t=o.target_close-60000 LEFT JOIN bar_lineage l ON l.m=b.m AND l.t=b.t"+
            " WHERE p.actual IS NULL OR b.c IS NULL OR p.actual!=b.c OR l.available_at IS NULL OR l.received_at!=o.received_at OR l.available_at!=o.available_at OR "+created+" IS NULL OR "+created+"<o.origin OR "+created+">=o.target_close LIMIT 1","Observed outcome relationship mismatch");
    }
    private static void verifyRelationships(SQLiteDatabase db)throws IOException{
        verifyOutcomeRelationships(db,false);verifyOutcomeRelationships(db,true);PredictionProvenance.verify(db);
        requireEmpty(db,"SELECT 1 FROM bar_lineage l LEFT JOIN bars b ON l.m=b.m AND l.t=b.t WHERE b.m IS NULL LIMIT 1","Orphan bar lineage");
        requireEmpty(db,"SELECT 1 FROM bar_conflicts x LEFT JOIN bars b ON x.m=b.m AND x.t=b.t WHERE b.m IS NULL OR (x.o=b.o AND x.h=b.h AND x.l=b.l AND x.c=b.c AND x.v=b.v) LIMIT 1","Invalid bar conflict");
        requireEmpty(db,"SELECT 1 FROM forecast_points p LEFT JOIN forecasts f ON p.m=f.m AND p.origin=f.origin WHERE f.m IS NULL LIMIT 1","Orphan forecast point");
        requireEmpty(db,"SELECT 1 FROM forecasts f LEFT JOIN bars b ON f.m=b.m AND b.t=f.origin+240000 WHERE f.actual IS NOT NULL AND (b.c IS NULL OR b.c!=f.actual) LIMIT 1","Forecast outcome mismatch");
        requireEmpty(db,"SELECT 1 FROM forecast_points p LEFT JOIN bars b ON p.m=b.m AND b.t=p.origin+(p.h-1)*60000 WHERE p.actual IS NOT NULL AND (b.c IS NULL OR b.c!=p.actual) LIMIT 1","Forecast point outcome mismatch");
        requireEmpty(db,"SELECT 1 FROM flow_minutes f LEFT JOIN bars b ON f.m=b.m AND f.t=b.t WHERE b.v IS NULL OR abs(f.base-b.v)>max(0.00000001,b.v*0.01) LIMIT 1","Flow/candle volume mismatch");
        requireEmpty(db,"SELECT 1 FROM scalp_points p LEFT JOIN bars b ON p.m=b.m AND b.t=p.origin+(p.h-1)*60000 WHERE p.actual IS NOT NULL AND (b.c IS NULL OR b.c!=p.actual) LIMIT 1","CScalp outcome mismatch");
        requireEmpty(db,"SELECT 1 FROM scalp_points p LEFT JOIN bars b ON p.m=b.m AND b.t=p.origin-60000 WHERE b.c IS NULL OR b.c!=p.anchor LIMIT 1","CScalp anchor mismatch");
        requireEmpty(db,"SELECT 1 FROM scalp_points GROUP BY m,origin HAVING count(*)!=5 OR min(created)!=max(created) OR min(model)!=max(model) OR min(anchor)!=max(anchor) LIMIT 1","Incomplete CScalp forecast");
        try(Cursor c=db.rawQuery("SELECT p.h,p.median,p.lo,p.hi,f.path,f.lo,f.hi FROM forecast_points p JOIN forecasts f ON p.m=f.m AND p.origin=f.origin",null)){
            while(c.moveToNext()){
                int i=c.getInt(0)-1;
                try{if(Double.compare(c.getDouble(1),new JSONArray(c.getString(4)).getDouble(i))!=0||Double.compare(c.getDouble(2),new JSONArray(c.getString(5)).getDouble(i))!=0||Double.compare(c.getDouble(3),new JSONArray(c.getString(6)).getDouble(i))!=0)throw new IOException("Forecast path mismatch");}
                catch(JSONException e){throw new IOException("Invalid forecast path",e);}
            }
        }
    }
    /** Restore into an empty research database only, all-or-nothing. Existing rows are never overwritten. */
    public static long restoreFrom(SQLiteDatabase db,InputStream in)throws Exception{
        Lines lines=new Lines(in);MessageDigest sha=MessageDigest.getInstance("SHA-256");String header=lines.next();
        if(header==null)throw new IOException("Empty backup");
        JSONObject h=new JSONObject(header);int schema=h.getInt("schema");if(!MAGIC.equals(h.getString("format"))||(schema!=3&&schema!=4&&schema!=5&&schema!=6&&schema!=7))throw new IOException("Unsupported backup");
        hash(sha,header);long rows=0;int last=0;
        db.beginTransactionNonExclusive();
        try{
            for(String[] table:TABLES)try(Cursor c=db.rawQuery("SELECT 1 FROM "+table[0]+" LIMIT 1",null)){if(c.moveToFirst())throw new IOException("База уже содержит данные. Восстановление не перезаписывает историю.");}
            String line;boolean footer=false;
            while((line=lines.next())!=null){
                if(line.startsWith("{")){
                    JSONObject end=new JSONObject(line);if(end.getLong("rows")!=rows||!hex(sha.digest()).equals(end.getString("sha256"))||lines.next()!=null)throw new IOException("Backup checksum mismatch");
                    footer=true;break;
                }
                JSONArray a=new JSONArray(line);long index=integer(a,0);if(index<last||index>=(schema==3?4:schema==4?5:schema==5?7:schema==6?9:TABLES.length))throw new IOException("Invalid table order");int t=(int)index;last=t;
                if(++rows>ROW_LIMIT)throw new IOException("Backup row limit");
                db.insertOrThrow(TABLES[t][0],null,row(a,t));hash(sha,line);
            }
            if(!footer)throw new IOException("Missing backup checksum");
            verifyRelationships(db);
            db.setTransactionSuccessful();return rows;
        }finally{db.endTransaction();}
    }
}
