package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
/** Separate app-private SQLite database. Never included in market backup or sent automatically. */
public final class AssistantMemory extends SQLiteOpenHelper {
    public static final int MAX_NOTE=32000,MAX_MESSAGE=24000;
    public AssistantMemory(Context c){super(c,"assistant-memory.db",null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY, created INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL)");d.execSQL("CREATE TABLE turns(id INTEGER PRIMARY KEY, profile TEXT NOT NULL, created INTEGER NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL)");d.execSQL("CREATE INDEX turns_profile ON turns(profile,id)");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported memory migration");}
    public synchronized void addNote(String title,String body){body=checked(body,MAX_NOTE);ContentValues v=new ContentValues();v.put("created",System.currentTimeMillis());v.put("title",checked(title,200));v.put("body",body);getWritableDatabase().insertOrThrow("notes",null,v);}
    public synchronized void addTurn(String profile,String question,String answer){ContentValues v=new ContentValues();v.put("profile",checked(profile,300));v.put("created",System.currentTimeMillis());v.put("question",checked(question,MAX_MESSAGE));v.put("answer",checked(answer,MAX_MESSAGE));getWritableDatabase().insertOrThrow("turns",null,v);}
    private static String checked(String s,int n){if(s==null||s.trim().isEmpty()||s.length()>n)throw new IllegalArgumentException("Invalid or oversized text");return s;}
    public synchronized String notes(){StringBuilder b=new StringBuilder();try(Cursor c=getReadableDatabase().rawQuery("SELECT title,body FROM notes ORDER BY id DESC LIMIT 50",null)){while(c.moveToNext()){String entry=c.getString(0)+"\n"+c.getString(1)+"\n\n";if(b.length()+entry.length()>64000)break;b.append(entry);}}return b.toString();}
    public synchronized String history(String profile){StringBuilder b=new StringBuilder();List<String> entries=new ArrayList<>();int size=0;try(Cursor c=getReadableDatabase().rawQuery("SELECT question,answer FROM turns WHERE profile=? ORDER BY id DESC LIMIT 20",new String[]{profile})){while(c.moveToNext()){String entry="Пользователь: "+c.getString(0)+"\nАссистент: "+c.getString(1)+"\n\n";if(size+entry.length()>32000)break;entries.add(entry);size+=entry.length();}}Collections.reverse(entries);for(String entry:entries)b.append(entry);return b.toString();}
    public synchronized String relevant(String profile,String question){
        LinkedHashSet<String> terms=new LinkedHashSet<>();for(String t:question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(t.length()>=4&&terms.size()<6)terms.add(t);
        if(terms.isEmpty())return "";
        StringBuilder where=new StringBuilder();List<String> args=new ArrayList<>();args.add(profile);
        for(String t:terms){if(where.length()>0)where.append(" OR ");where.append("(instr(lower(question),?)>0 OR instr(lower(answer),?)>0)");args.add(t);args.add(t);}
        StringBuilder b=new StringBuilder();try(Cursor c=getReadableDatabase().rawQuery("SELECT question,answer FROM turns WHERE profile=? AND ("+where+") AND id NOT IN (SELECT id FROM turns WHERE profile=? ORDER BY id DESC LIMIT 20) ORDER BY id DESC LIMIT 8",appendProfile(args,profile))){while(c.moveToNext()){String entry="Пользователь: "+c.getString(0)+"\nАссистент: "+c.getString(1)+"\n\n";if(b.length()+entry.length()>16000)break;b.append(entry);}}return b.toString();
    }
    private static String[] appendProfile(List<String> args,String profile){args.add(profile);return args.toArray(new String[0]);}
    public synchronized int noteCount(){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM notes",null)){c.moveToFirst();return c.getInt(0);}}
    public synchronized void clearNotes(){getWritableDatabase().delete("notes",null,null);}
    public synchronized void clearHistory(String profile){getWritableDatabase().delete("turns","profile=?",new String[]{profile});}
}
