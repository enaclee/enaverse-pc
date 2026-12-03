package com.enaclee.enaverse.core;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;
/** Stateless Responses tool loop. All output items, including encrypted reasoning, are replayed unchanged. */
public final class AssistantLoop {
    public static final int MAX_ROUNDS=8,MAX_CALLS=12,MAX_INPUT=900000;
    private AssistantLoop(){}
    public interface Transport {JSONArray round(JSONArray input,JSONArray tools,Consumer<String> delta)throws Exception;}
    public interface Tools {JSONArray definitions()throws Exception;String execute(String namespace,String name,JSONObject args)throws Exception;}
    public static String run(String prompt,Transport transport,Tools tools,Consumer<String> progress,Consumer<String> delta)throws Exception{
        JSONArray input=new JSONArray().put(new JSONObject().put("role","user").put("content",prompt));
        JSONArray defs=tools.definitions();Set<String> seen=new HashSet<>();int calls=0;
        for(int round=0;round<MAX_ROUNDS;round++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(input.toString().length()>MAX_INPUT)throw new IllegalStateException("Tool context limit reached");
            JSONArray output=transport.round(input,defs,delta);if(output==null||output.length()==0)throw new IllegalStateException("Empty response");
            List<JSONObject> pending=new ArrayList<>();StringBuilder text=new StringBuilder();
            for(int i=0;i<output.length();i++){
                JSONObject item=output.getJSONObject(i);String type=item.getString("type");
                input.put(item);
                if("function_call".equals(type))pending.add(item);
                else if("message".equals(type)){JSONArray content=item.optJSONArray("content");if(content!=null)for(int j=0;j<content.length();j++){
                    JSONObject part=content.getJSONObject(j);String kind=part.optString("type");
                    if("output_text".equals(kind))text.append(part.optString("text"));else if("refusal".equals(kind))text.append(part.optString("refusal"));
                }}
            }
            if(pending.isEmpty()){
                if(text.toString().trim().isEmpty()||text.length()>24000)throw new IllegalStateException("Empty or oversized answer");
                return text.toString();
            }
            if(round==MAX_ROUNDS-1||calls+pending.size()>MAX_CALLS)throw new IllegalStateException("Tool call limit reached");
            // Reject malformed or duplicate call identifiers before dispatching any call in this round.
            for(JSONObject call:pending){String id=call.getString("call_id");if(id.isEmpty()||id.length()>256||!seen.add(id))throw new IllegalStateException("Invalid duplicate call");}
            for(JSONObject call:pending){
                calls++;String name=call.getString("name"),ns=call.optString("namespace","");String value;
                if(name.length()>80||ns.length()>80)throw new IllegalStateException("Invalid tool name");
                progress.accept(name);
                try{String raw=call.getString("arguments");if(raw.length()>50000)throw new IllegalArgumentException("Arguments too large");value=tools.execute(ns,name,new JSONObject(raw));if(value==null||value.length()>65000)throw new IllegalArgumentException("Tool output limit");}
                catch(java.util.concurrent.CancellationException e){throw e;}
                catch(Exception e){JSONObject error=new JSONObject().put("ok",false).put("error",e.getClass().getSimpleName());String detail=e.getMessage();if(detail!=null&&(detail.matches("GitHub HTTP [0-9]{3}")||Arrays.asList("Engine stopped","Unknown market","Source read budget","Invalid source selection","Line outside file","Line exceeds read limit","Unknown table","Only one proposal per turn","Read editable file first","Patch must match exactly once","Tool output limit").contains(detail)))error.put("detail",detail);value=error.toString();}
                input.put(new JSONObject().put("type","function_call_output").put("call_id",call.getString("call_id")).put("output",value));
            }
        }
        throw new IllegalStateException("Tool loop limit reached");
    }
}
