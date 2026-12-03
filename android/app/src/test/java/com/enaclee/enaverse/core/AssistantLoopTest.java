package com.enaclee.enaverse.core;
import org.junit.Test;
import org.json.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;
public class AssistantLoopTest {
    private JSONObject call(String id)throws Exception{return new JSONObject().put("type","function_call").put("namespace","enaverse").put("name","list_files").put("call_id",id).put("arguments","{}");}
    private JSONObject message(String s)throws Exception{return new JSONObject().put("type","message").put("content",new JSONArray().put(new JSONObject().put("type","output_text").put("text",s)));}
    @Test public void actualToolOutputAndReasoningReplay()throws Exception{
        AtomicInteger round=new AtomicInteger(),calls=new AtomicInteger();
        JSONObject reasoning=new JSONObject().put("type","reasoning").put("id","rs_fixture").put("encrypted_content","fixture");
        AssistantLoop.Tools tools=new AssistantLoop.Tools(){public JSONArray definitions(){return new JSONArray();}public String execute(String ns,String name,JSONObject args){assertEquals("enaverse",ns);assertEquals("list_files",name);calls.incrementAndGet();return "real fixture result";}};
        String answer=AssistantLoop.run("question",(input,defs,delta)->{if(round.getAndIncrement()==0)return new JSONArray().put(reasoning).put(call("c1"));assertEquals(4,input.length());assertEquals(reasoning.toString(),input.getJSONObject(1).toString());assertEquals("c1",input.getJSONObject(3).getString("call_id"));assertEquals("real fixture result",input.getJSONObject(3).getString("output"));return new JSONArray().put(message("done"));},tools,s->{},s->{});
        assertEquals("done",answer);assertEquals(1,calls.get());
    }
    @Test public void duplicateCallsNeverExecute()throws Exception{
        AtomicInteger n=new AtomicInteger();AssistantLoop.Tools tools=new AssistantLoop.Tools(){public JSONArray definitions(){return new JSONArray();}public String execute(String ns,String name,JSONObject args){n.incrementAndGet();return "x";}};
        try{AssistantLoop.run("q",(i,t,d)->new JSONArray().put(call("dup")).put(call("dup")),tools,s->{},s->{});fail();}catch(IllegalStateException expected){}assertEquals(0,n.get());
    }
    @Test public void completedSseRequired()throws Exception{
        AssistantEvents e=new AssistantEvents(s->{});e.event("{\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}");try{e.output();fail();}catch(IllegalStateException expected){}
        e.event(new JSONObject().put("type","response.completed").put("response",new JSONObject().put("status","completed").put("output",new JSONArray().put(message("hello")))).toString());assertEquals("message",e.output().getJSONObject(0).getString("type"));
    }
    @Test public void readScope(){assertTrue(com.enaclee.enaverse.data.AssistantGitHub.readable("android/docs/ASSISTANT.md"));assertTrue(com.enaclee.enaverse.data.AssistantGitHub.readable(".github/workflows/windows.yml"));assertFalse(com.enaclee.enaverse.data.AssistantGitHub.readable("android/../secret.java"));assertFalse(com.enaclee.enaverse.data.AssistantGitHub.readable("android/.env"));assertFalse(SourcePatch.allowed(".github/workflows/windows.yml"));}
}
