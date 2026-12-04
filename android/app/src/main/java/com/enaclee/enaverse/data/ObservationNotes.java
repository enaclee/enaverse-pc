package com.enaclee.enaverse.data;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.UUID;
/** Explicit user observations, bounded and separate from model evidence. No automatic deletion or training. */
public final class ObservationNotes{
    public static final int MAX=64,MAX_NOTE=1200;
    private static final String NAME="workspace-observations-v1";
    private ObservationNotes(){}
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(NAME,Context.MODE_PRIVATE);}
    public static synchronized JSONArray read(Context c)throws JSONException{
        String raw=prefs(c).getString("records","[]");if(raw.length()>512*1024)throw new IllegalStateException("Observation storage quota");
        JSONArray a=new JSONArray(raw);if(a.length()>MAX)throw new IllegalStateException("Observation count");return a;
    }
    public static synchronized void save(Context c,JSONObject observation,String note)throws Exception{
        if(note==null||note.trim().isEmpty()||note.length()>MAX_NOTE||observation==null||observation.toString().length()>8192)throw new IllegalArgumentException("Invalid observation");
        JSONArray a=read(c);if(a.length()>=MAX)throw new IllegalStateException("Лимит 64 наблюдения; старые записи не удаляются автоматически. Экспорт доступен.");
        long now=System.currentTimeMillis(),captured=observation.getLong("captured");if(captured<=0||captured>now)throw new IllegalArgumentException("Observation clock");
        a.put(new JSONObject().put("id",UUID.randomUUID().toString()).put("saved",now).put("observation",new JSONObject(observation.toString())).put("note",note.trim()).put("role","USER_NOTE_NOT_MODEL_EVIDENCE"));
        String raw=a.toString();if(raw.length()>512*1024||!prefs(c).edit().putString("records",raw).commit())throw new java.io.IOException("Observation save failed");
    }
}
