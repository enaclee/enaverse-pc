package com.enaclee.enaverse.data;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import java.util.*;
/** Separate app-private SQLite database. Never included in market backup or sent automatically. */
public final class AssistantMemory extends SQLiteOpenHelper {
    public static final int MAX_NOTE=32000,MAX_MESSAGE=24000;
    public AssistantMemory(Context c){this(c,"assistant-memory.db");}
    public AssistantMemory(Context c,String name){super(c,name,null,1);setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase d){d.execSQL("CREATE TABLE notes(id INTEGER PRIMARY KEY, created INTEGER NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL)");d.execSQL("CREATE TABLE turns(id INTEGER PRIMARY KEY, profile TEXT NOT NULL, created INTEGER NOT NULL, question TEXT NOT NULL, answer TEXT NOT NULL)");d.execSQL("CREATE INDEX turns_profile ON turns(profile,id)");}
    @Override public void onUpgrade(SQLiteDatabase d,int old,int next){throw new IllegalStateException("Unsupported memory migration");}
    public synchronized void addNote(String title,String body){body=checked(body,MAX_NOTE);ContentValues v=new ContentValues();v.put("created",System.currentTimeMillis());v.put("title",checked(title,200));v.put("body",body);getWritableDatabase().insertOrThrow("notes",null,v);}
    public synchronized void addTurn(String profile,String question,String answer){ContentValues v=new ContentValues();v.put("profile",checked(profile,300));v.put("created",System.currentTimeMillis());v.put("question",checked(question,MAX_MESSAGE));v.put("answer",checked(answer,MAX_MESSAGE));getWritableDatabase().insertOrThrow("turns",null,v);}
    private static String checked(String s,int n){if(s==null||s.trim().isEmpty()||s.length()>n)throw new IllegalArgumentException("Invalid or oversized text");return s;}
    public synchronized String notes(){StringBuilder b=new StringBuilder();try(Cursor c=getReadableDatabase().rawQuery("SELECT title,body FROM notes ORDER BY id DESC LIMIT 50",null)){while(c.moveToNext()){String entry=c.getString(0)+"\n"+c.getString(1)+"\n\n";if(b.length()+entry.length()>64000)break;b.append(entry);}}return b.toString();}
    /** Bounded query-aware selection of saved project context; all original notes remain stored. */
    public synchronized String notesFor(String question){
        LinkedHashSet<String> terms=new LinkedHashSet<>();for(String t:question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(t.length()>=4&&terms.size()<8)terms.add(t);
        class Note{String title,body;int score,order;Note(String t,String b,int o){title=t;body=b;order=o;String l=(t+" "+b).toLowerCase(Locale.ROOT);for(String s:terms)if(l.contains(s))score++;}}
        Comparator<Note> best=Comparator.comparingInt((Note n)->n.score).reversed().thenComparingInt(n->n.order);
        PriorityQueue<Note> queue=new PriorityQueue<>(best.reversed());int order=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT title,body FROM notes ORDER BY id DESC LIMIT 1000",null)){while(c.moveToNext()){Note n=new Note(c.getString(0),c.getString(1),order++);if(n.score==0&&n.order>=3)continue;if(queue.size()<12)queue.add(n);else if(best.compare(n,queue.peek())<0){queue.poll();queue.add(n);}}}
        List<Note> hits=new ArrayList<>(queue);hits.sort(best);StringBuilder out=new StringBuilder();int count=0;
        for(Note n:hits){if(count++>=12)break;String excerpt=n.body;if(excerpt.length()>16000){String lower=excerpt.toLowerCase(Locale.ROOT);int at=-1;for(String term:terms){at=lower.indexOf(term);if(at>=0)break;}int begin=at<0?Math.max(0,excerpt.length()-16000):Math.max(0,Math.min(at-2000,excerpt.length()-16000));excerpt="[Выдержка из полной локальной заметки]\n"+excerpt.substring(begin,Math.min(excerpt.length(),begin+16000));}String entry=n.title+"\n"+excerpt+"\n\n";if(out.length()+entry.length()<=64000)out.append(entry);}
        return out.toString();
    }
    /** UI pagination is separate from the bounded model-context history. No rows are removed. */
    public static final class Turn {
        public final long id,created;public final String question,answer;
        Turn(long id,long created,String question,String answer){this.id=id;this.created=created;this.question=question;this.answer=answer;}
    }
    public synchronized List<Turn> page(String profile,long before,int limit){
        int cap=Math.max(1,Math.min(20,limit));List<Turn> out=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,created,question,answer FROM turns WHERE profile=? AND id<? ORDER BY id DESC LIMIT ?",new String[]{profile,Long.toString(before),Integer.toString(cap)})){
            while(c.moveToNext())out.add(new Turn(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3)));
        }Collections.reverse(out);return Collections.unmodifiableList(out);
    }
    public synchronized String history(String profile){StringBuilder b=new StringBuilder();List<String> entries=new ArrayList<>();int size=0;try(Cursor c=getReadableDatabase().rawQuery("SELECT question,answer FROM turns WHERE profile=? ORDER BY id DESC LIMIT 20",new String[]{profile})){while(c.moveToNext()){String entry="Пользователь: "+c.getString(0)+"\nАссистент: "+c.getString(1)+"\n\n";if(size+entry.length()>32000)break;entries.add(entry);size+=entry.length();}}Collections.reverse(entries);for(String entry:entries)b.append(entry);return b.toString();}
    public synchronized String relevant(String profile,String question){
        LinkedHashSet<String> terms=new LinkedHashSet<>();for(String t:question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(t.length()>=4&&terms.size()<6)terms.add(t);
        if(terms.isEmpty())return "";
        // SQLite lower() is ASCII-only by default; use Unicode-aware Java lowercase for Russian.
        StringBuilder b=new StringBuilder();try(Cursor c=getReadableDatabase().rawQuery("SELECT question,answer FROM turns WHERE profile=? ORDER BY id DESC LIMIT 1000 OFFSET 20",new String[]{profile})){
            int matched=0;while(c.moveToNext()&&matched<8){String q=c.getString(0),a=c.getString(1),normalized=(q+" "+a).toLowerCase(Locale.ROOT);
                boolean hit=false;for(String t:terms)if(normalized.contains(t)){hit=true;break;}if(!hit)continue;
                String entry="Пользователь: "+q+"\nАссистент: "+a+"\n\n";if(b.length()+entry.length()>16000)continue;b.append(entry);matched++;}
        }return b.toString();
    }
    public synchronized int noteCount(){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM notes",null)){c.moveToFirst();return c.getInt(0);}}
    public synchronized void clearNotes(){getWritableDatabase().delete("notes",null,null);}
    public synchronized void clearHistory(String profile){getWritableDatabase().delete("turns","profile=?",new String[]{profile});}
}
