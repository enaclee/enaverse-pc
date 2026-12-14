package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.*;
import java.security.*;
import java.util.Arrays;
import java.util.zip.*;

/** Durable compressed cold tier. No age-based deletion; source removed only after committed readback.
 * Not a full tick recorder. Existing hot records are preserved on any failure. */
public final class LongTermEvidence {
    public static final String NAME="long-term-evidence.db";
    public static final int MAX_RAW=1024*1024;
    private static final long RESERVE=256L*1024*1024;
    private LongTermEvidence(){}
    private static byte[] read(File f)throws IOException{
        if(!f.isFile()||f.length()<=0||f.length()>MAX_RAW)throw new IOException("Cold source size");
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        try(InputStream in=new FileInputStream(f)){byte[] buf=new byte[8192];for(int n;(n=in.read(buf))!=-1;){if(b.size()+n>MAX_RAW)throw new IOException("Cold source grew");b.write(buf,0,n);}}
        return b.toByteArray();
    }
    private static byte[] sha(byte[] b)throws IOException{try{return MessageDigest.getInstance("SHA-256").digest(b);}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
    private static byte[] compress(byte[] b)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();try(GZIPOutputStream g=new GZIPOutputStream(out)){g.write(b);}return out.toByteArray();}
    static byte[] expand(byte[] b,int size)throws IOException{
        if(size<=0||size>MAX_RAW||b.length>MAX_RAW+65536)throw new IOException("Cold row bounds");
        ByteArrayOutputStream out=new ByteArrayOutputStream(size);
        try(GZIPInputStream g=new GZIPInputStream(new ByteArrayInputStream(b))){byte[] buf=new byte[8192];for(int n;(n=g.read(buf))!=-1;){if(out.size()+n>size)throw new IOException("Cold row expansion");out.write(buf,0,n);}}
        if(out.size()!=size)throw new IOException("Cold row length");return out.toByteArray();
    }
    /** Serializes moves across pressure and quality writers, including crash retries. */
    public static synchronized boolean preserve(Context c,String kind,File f)throws IOException{
        if(!("pressure".equals(kind)||"quality".equals(kind)||"feature".equals(kind))||!f.getName().matches("[A-Za-z0-9-]+[.](json|jsonl)"))throw new IOException("Cold identity");
        File dbFile=c.getDatabasePath(NAME);File dir=dbFile.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Cold directory");
        if(!DeviceBudget.hasSpace(dir,RESERVE,0))throw new IOException("Cold storage reserve");
        long modified=f.lastModified();byte[] raw=read(f),digest=sha(raw),packed=compress(raw);
        String id=kind+"/"+f.getName();
        try(SQLiteDatabase db=SQLiteDatabase.openOrCreateDatabase(dbFile,null)){
            db.execSQL("PRAGMA synchronous=FULL");
            db.execSQL("CREATE TABLE IF NOT EXISTS evidence (id TEXT PRIMARY KEY NOT NULL, kind TEXT NOT NULL, archived_at INTEGER NOT NULL, source_modified INTEGER NOT NULL, raw_bytes INTEGER NOT NULL, sha256 BLOB NOT NULL, gzip BLOB NOT NULL) WITHOUT ROWID");
            db.beginTransaction();
            try{
                ContentValues v=new ContentValues();v.put("id",id);v.put("kind",kind);v.put("archived_at",System.currentTimeMillis());v.put("source_modified",modified);v.put("raw_bytes",raw.length);v.put("sha256",digest);v.put("gzip",packed);
                db.insertWithOnConflict("evidence",null,v,SQLiteDatabase.CONFLICT_IGNORE);
                verify(db,id,raw,digest);
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            verify(db,id,raw,digest);
        }catch(RuntimeException e){throw new IOException("Cold transaction",e);}
        if(f.lastModified()!=modified||!Arrays.equals(raw,read(f)))throw new IOException("Cold source changed");
        // Crash before deletion leaves duplicate copies, not lost evidence.
        return f.delete();
    }
    private static void verify(SQLiteDatabase db,String id,byte[] raw,byte[] digest)throws IOException{
        try(Cursor row=db.rawQuery("SELECT raw_bytes,sha256,gzip FROM evidence WHERE id=?",new String[]{id})){
            if(!row.moveToFirst()||row.getInt(0)!=raw.length||!Arrays.equals(digest,row.getBlob(1))||!Arrays.equals(raw,expand(row.getBlob(2),row.getInt(0))))throw new IOException("Cold identity/checksum conflict");
        }
    }
}
