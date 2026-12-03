package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.util.*;
public class ChatExportTest{
    private static JSONObject node(String parent,String role,String text)throws Exception{return new JSONObject().put("parent",parent==null?JSONObject.NULL:parent).put("message",new JSONObject().put("author",new JSONObject().put("role",role)).put("content",new JSONObject().put("content_type","text").put("parts",new JSONArray().put(text))));}
    @Test public void onlyChosenBranchAndTextRoles()throws Exception{
        JSONObject map=new JSONObject().put("a",node(null,"system","hidden")).put("b",node("a","user","question")).put("c",node("b","assistant","answer")).put("d",node("b","assistant","alternate")).put("e",node("c","tool","tool output"));
        String json=new JSONArray().put(new JSONObject().put("title","Project").put("mapping",map).put("current_node","e")).toString();List<ChatExport.Entry> r=ChatExport.parse(json);
        assertEquals(1,r.size());assertTrue(r.get(0).text.indexOf("question")<r.get(0).text.indexOf("answer"));assertFalse(r.get(0).text.contains("hidden"));assertFalse(r.get(0).text.contains("alternate"));assertFalse(r.get(0).text.contains("tool output"));
    }
}
