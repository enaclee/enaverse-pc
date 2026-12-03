package com.enaclee.enaverse.data;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.*;
import java.io.*;
import java.nio.charset.*;
import java.util.*;
/** Encrypted logical archive of one existing local ChatGPT profile.
 * Shared project notes included only by explicit choice; no auth vault or settings. */
public final class MemoryBackup {
    private static final String MAGIC="ENAVERSE-MEMORY-1";
    private static final int MAX_ROWS=100000;
    private MemoryBackup(){}
    public static final class Result {
        public final long turns,notes;
        Result(long turns,long notes){this.turns=turns;this.notes=notes;}
    }
    private static final class WipingBuffer extends ByteArrayOutputStream {
        void line(String s)throws IOException{
            byte[] data=(s+"\n").getBytes(StandardCharsets.UTF_8);
            try{if(data.length>MemoryCipher.MAX_PLAIN-count)throw new IOException("Архив превышает лимит 16 МиБ");write(data);}
            finally{Arrays.fill(data,(byte)0);}
        }
        void wipe(){Arrays.fill(buf,(byte)0);reset();}
    }
    private static void profile(String p){if(p==null||!p.matches("chatgpt:[A-Za-z0-9_-]{43}"))throw new SecurityException("Требуется локальный профиль ChatGPT");}
    private static String text(Object v,int max)throws JSONException{
        if(!(v instanceof String)||((String)v).trim().isEmpty()||((String)v).length()>max)throw new JSONException("Invalid memory text");return (String)v;
    }
    private static long integer(Object v)throws JSONException{if(!(v instanceof Long||v instanceof Integer))throw new JSONException("Expected integer");return ((Number)v).longValue();}
    private static long time(Object v)throws JSONException{long n=integer(v);if(n<=0)throw new JSONException("Invalid memory timestamp");return n;}
    public static Result exportTo(SQLiteDatabase db,String p,boolean notes,char[] password,OutputStream out)throws Exception{
        profile(p);MemoryCipher.validatePassword(password);WipingBuffer buffer=new WipingBuffer();byte[] plain=null;long turns=0,shared=0;
        try{
            db.beginTransactionNonExclusive();
            try{
                buffer.line(new JSONObject().put("format",MAGIC).put("profile",p).put("shared_notes",notes).toString());
                try(Cursor c=db.rawQuery("SELECT created,question,answer FROM turns WHERE profile=? ORDER BY id",new String[]{p})){
                    while(c.moveToNext()){
                        if(++turns>MAX_ROWS)throw new IOException("Лимит записей архива");
                        buffer.line(new JSONArray().put("turn").put(time(c.getLong(0))).put(text(c.getString(1),AssistantMemory.MAX_MESSAGE)).put(text(c.getString(2),AssistantMemory.MAX_MESSAGE)).toString());
                    }
                }
                if(notes)try(Cursor c=db.rawQuery("SELECT created,title,body FROM notes ORDER BY id",null)){
                    while(c.moveToNext()){
                        if(++shared+turns>MAX_ROWS)throw new IOException("Лимит записей архива");
                        buffer.line(new JSONArray().put("note").put(time(c.getLong(0))).put(text(c.getString(1),200)).put(text(c.getString(2),AssistantMemory.MAX_NOTE)).toString());
                    }
                }
                buffer.line(new JSONObject().put("turns",turns).put("notes",shared).toString());db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            plain=buffer.toByteArray();MemoryCipher.encrypt(plain,password,out);return new Result(turns,shared);
        }finally{buffer.wipe();if(plain!=null)Arrays.fill(plain,(byte)0);}
    }
    private static void requireEmpty(SQLiteDatabase db,String sql,String[] args,String message)throws IOException{
        try(Cursor c=db.rawQuery(sql,args)){if(c.moveToFirst())throw new IOException(message);}
    }
    public static Result restoreFrom(SQLiteDatabase db,String p,boolean allowSharedNotes,char[] password,InputStream in)throws Exception{
        profile(p);
        // Authenticate before any SQLite writes.
        byte[] plain=MemoryCipher.decrypt(in,password);
        try(BufferedReader r=new BufferedReader(new InputStreamReader(new ByteArrayInputStream(plain),StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))){
            String first=r.readLine();if(first==null)throw new IOException("Пустой архив памяти");
            JSONObject h=new JSONObject(first);if(!MAGIC.equals(h.getString("format")))throw new IOException("Неизвестная версия памяти");
            if(!p.equals(h.get("profile")))throw new SecurityException("Архив относится к другому локальному профилю");
            Object sharedFlag=h.get("shared_notes");if(!(sharedFlag instanceof Boolean))throw new JSONException("Invalid notes flag");
            boolean shared=(Boolean)sharedFlag;
            if(shared&&!allowSharedNotes)throw new IOException("Требуется отдельное согласие на восстановление общих заметок");
            db.beginTransactionNonExclusive();
            try{
                requireEmpty(db,"SELECT 1 FROM turns WHERE profile=? LIMIT 1",new String[]{p},"История текущего профиля не пуста; перезапись запрещена");
                if(shared)requireEmpty(db,"SELECT 1 FROM notes LIMIT 1",null,"Общие заметки не пусты; перезапись запрещена");
                long turns=0,notes=0;boolean complete=false;String line;
                while((line=r.readLine())!=null){
                    if(line.startsWith("{")){
                        JSONObject end=new JSONObject(line);if(integer(end.get("turns"))!=turns||integer(end.get("notes"))!=notes||r.readLine()!=null)throw new IOException("Некорректный итог архива");
                        complete=true;break;
                    }
                    JSONArray row=new JSONArray(line);if(row.length()!=4||turns+notes>=MAX_ROWS)throw new JSONException("Invalid memory row");
                    String type=text(row.get(0),4);ContentValues v=new ContentValues();v.put("created",time(row.get(1)));
                    if("turn".equals(type)&&notes==0){
                        v.put("profile",p);v.put("question",text(row.get(2),AssistantMemory.MAX_MESSAGE));v.put("answer",text(row.get(3),AssistantMemory.MAX_MESSAGE));db.insertOrThrow("turns",null,v);turns++;
                    }else if("note".equals(type)&&shared){
                        v.put("title",text(row.get(2),200));v.put("body",text(row.get(3),AssistantMemory.MAX_NOTE));db.insertOrThrow("notes",null,v);notes++;
                    }else throw new JSONException("Unexpected memory row");
                }
                if(!complete)throw new IOException("Незавершённый архив памяти");
                db.setTransactionSuccessful();return new Result(turns,notes);
            }finally{db.endTransaction();}
        }finally{Arrays.fill(plain,(byte)0);}
    }
}
