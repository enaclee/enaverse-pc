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
    private static String entry(String q,String a){return "Пользователь: "+q+"\nАссистент: "+a+"\n\n";}
    public static final class DialogueContext{
        public final String recent,relevant;
        DialogueContext(String recent,String relevant){this.recent=recent;this.relevant=relevant;}
    }
    private static final class Recent{
        final Set<Long> included=new HashSet<>();final List<String> entries=new ArrayList<>();int size;
        String text(){List<String> ordered=new ArrayList<>(entries);Collections.reverse(ordered);return String.join("",ordered);}
    }
    private Recent recent(String profile,int budget){
        Recent out=new Recent();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,question,answer FROM turns WHERE profile=? ORDER BY id DESC LIMIT 20",new String[]{profile})){
            while(c.moveToNext()){
                String value=entry(c.getString(1),c.getString(2));
                if(value.length()>budget-out.size)continue;
                out.entries.add(value);out.included.add(c.getLong(0));out.size+=value.length();
            }
        }
        return out;
    }
    public synchronized String history(String profile){return recent(profile,32000).text();}
    private static String excerpt(String value,int at,int limit){
        if(value.length()<=limit)return value;
        String prefix="[Выдержка из сохранённого диалога]\n";
        int room=limit-prefix.length()-3;
        if(room<1)return "";
        int start=Math.max(0,Math.min(at-room/3,value.length()-room));
        int end=Math.min(value.length(),start+room);
        if(start>0&&Character.isLowSurrogate(value.charAt(start)))start++;
        if(end<value.length()&&Character.isHighSurrogate(value.charAt(end-1)))end--;
        return prefix+value.substring(start,end)+"…\n\n";
    }
    private String recall(String profile,String question,Set<Long> exclude){
        LinkedHashSet<String> terms=new LinkedHashSet<>();
        for(String t:question.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))if(t.length()>=4&&terms.size()<6)terms.add(t);
        if(terms.isEmpty())return "";
        StringBuilder out=new StringBuilder();int matched=0;
        // Exact IDs, not OFFSET 20: a character limit may omit recent rows.
        // Bound search to the same maximum 1000 older rows plus the recent 20.
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,question,answer FROM turns WHERE profile=? ORDER BY id DESC LIMIT 1020",new String[]{profile})){
            while(c.moveToNext()&&matched<8){
                if(exclude.contains(c.getLong(0)))continue;
                String value=entry(c.getString(1),c.getString(2)),normalized=value.toLowerCase(Locale.ROOT);
                int at=-1;for(String term:terms){int pos=normalized.indexOf(term);if(pos>=0&&(at<0||pos<at))at=pos;}
                if(at<0)continue;
                int remaining=16000-out.length();if(remaining<128)break;
                String selected=excerpt(value,at,Math.min(8000,remaining));
                if(selected.isEmpty())continue;
                out.append(selected);matched++;
            }
        }
        return out.toString();
    }
    /** One synchronized selection; recall excludes only records actually included in recent context. */
    public synchronized DialogueContext dialogueContext(String profile,String question,int recentBudget){
        if(recentBudget<0||recentBudget>32000)throw new IllegalArgumentException("Invalid recent context budget");
        Recent r=recent(profile,recentBudget);
        return new DialogueContext(r.text(),recall(profile,question,r.included));
    }
    public synchronized String relevant(String profile,String question){return dialogueContext(profile,question,32000).relevant;}
    public synchronized int noteCount(){try(Cursor c=getReadableDatabase().rawQuery("SELECT count(*) FROM notes",null)){c.moveToFirst();return c.getInt(0);}}
    public synchronized void clearNotes(){getWritableDatabase().delete("notes",null,null);}
    public synchronized void clearHistory(String profile){getWritableDatabase().delete("turns","profile=?",new String[]{profile});}
}
