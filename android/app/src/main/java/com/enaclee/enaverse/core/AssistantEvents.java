package com.enaclee.enaverse.core;
import org.json.*;
import java.util.function.Consumer;
/** Only completed response output is authoritative. Deltas are temporary UI content. */
public final class AssistantEvents {
    private final Consumer<String> delta;
    private final StringBuilder text=new StringBuilder();
    private JSONArray output;
    private long last;
    public AssistantEvents(Consumer<String> delta){this.delta=delta;}
    public void event(String raw)throws Exception{
        if(output!=null)throw new IllegalStateException("Data after completion");
        JSONObject e=new JSONObject(raw);String type=e.optString("type");
        if("response.output_text.delta".equals(type)){String d=e.getString("delta");if(text.length()+d.length()>24000)throw new IllegalStateException("Answer too large");text.append(d);long now=System.nanoTime();if(now-last>80000000L){last=now;delta.accept(text.toString());}}
        else if("response.completed".equals(type)){JSONObject response=e.getJSONObject("response");if(!"completed".equals(response.optString("status")))throw new IllegalStateException("Response not completed");output=response.getJSONArray("output");}
        else if("response.failed".equals(type)||"response.incomplete".equals(type)||"error".equals(type))throw new IllegalStateException("Model response did not complete");
    }
    public boolean completed(){return output!=null;}
    public JSONArray output(){if(output==null)throw new IllegalStateException("Incomplete SSE");return output;}
}
