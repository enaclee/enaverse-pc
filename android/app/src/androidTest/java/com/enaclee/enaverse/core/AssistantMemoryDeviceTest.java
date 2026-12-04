package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.AssistantMemory;
public class AssistantMemoryDeviceTest {
    @Test public void encryptedBackupIsProfileScopedAndTransactional()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="mem-src-"+java.util.UUID.randomUUID()+".db",b="mem-dst-"+java.util.UUID.randomUUID()+".db";
        String p="chatgpt:"+"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",q="chatgpt:"+"BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB";char[] pass="test-password-1234".toCharArray();
        try(AssistantMemory src=new AssistantMemory(c,a);AssistantMemory dst=new AssistantMemory(c,b)){
            src.addTurn(p,"Золото","Ответ");src.addTurn(p,"Второй","Ответ 2");src.addTurn(q,"other","private-other");src.addNote("project","shared note");dst.addTurn(q,"existing","keep");
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
            com.enaclee.enaverse.data.MemoryBackup.Result exported=com.enaclee.enaverse.data.MemoryBackup.exportTo(src.getReadableDatabase(),p,true,pass,out);
            assertEquals(2,exported.turns);assertEquals(1,exported.notes);
            byte[] blob=out.toByteArray();
            assertFalse(new String(blob,java.nio.charset.StandardCharsets.UTF_8).contains("shared note"));
            try{com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),q,true,pass,new java.io.ByteArrayInputStream(blob));fail();}catch(SecurityException expected){}
            try{com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,false,pass,new java.io.ByteArrayInputStream(blob));fail();}catch(java.io.IOException expected){}
            byte[] damaged=blob.clone();damaged[damaged.length-1]^=1;
            try{com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,true,pass,new java.io.ByteArrayInputStream(damaged));fail();}catch(java.io.IOException expected){}
            assertTrue(dst.history(p).isEmpty());assertEquals(0,dst.noteCount());
            String malformed=new org.json.JSONObject().put("format","ENAVERSE-MEMORY-1").put("profile",p).put("shared_notes",false).toString()+"\n"+new org.json.JSONArray().put("turn").put(1000).put("first").put("answer").toString()+"\n"+new org.json.JSONArray().put("invalid").put(1001).put("second").put("answer").toString()+"\n";
            java.io.ByteArrayOutputStream bad=new java.io.ByteArrayOutputStream();com.enaclee.enaverse.data.MemoryCipher.encrypt(malformed.getBytes(java.nio.charset.StandardCharsets.UTF_8),pass,bad);
            try{com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,true,pass,new java.io.ByteArrayInputStream(bad.toByteArray()));fail();}catch(org.json.JSONException expected){}
            assertTrue(dst.history(p).isEmpty());
            com.enaclee.enaverse.data.MemoryBackup.Result imported=com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,true,pass,new java.io.ByteArrayInputStream(blob));
            assertEquals(2,imported.turns);assertEquals(1,imported.notes);assertEquals(src.history(p),dst.history(p));assertEquals(src.page(p,Long.MAX_VALUE,20).get(0).created,dst.page(p,Long.MAX_VALUE,20).get(0).created);
            assertTrue(dst.history(q).contains("keep"));assertFalse(dst.history(p).contains("private-other"));
            try{com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,true,pass,new java.io.ByteArrayInputStream(blob));fail();}catch(java.io.IOException expected){}
            assertEquals(2,dst.page(p,Long.MAX_VALUE,20).size());
            java.io.ByteArrayOutputStream only=new java.io.ByteArrayOutputStream();assertEquals(0,com.enaclee.enaverse.data.MemoryBackup.exportTo(src.getReadableDatabase(),p,false,pass,only).notes);
            dst.clearHistory(p);assertEquals(2,com.enaclee.enaverse.data.MemoryBackup.restoreFrom(dst.getWritableDatabase(),p,false,pass,new java.io.ByteArrayInputStream(only.toByteArray())).turns);assertEquals(1,dst.noteCount());
        }finally{java.util.Arrays.fill(pass,'\0');c.deleteDatabase(a);c.deleteDatabase(b);}
    }

    @Test public void chatPaginationKeepsAccountAndOrder(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-test-"+java.util.UUID.randomUUID()+".db";
        try(AssistantMemory m=new AssistantMemory(c,name)){for(int i=0;i<25;i++)m.addTurn("A","q"+i,"a"+i);m.addTurn("B","other","private");java.util.List<AssistantMemory.Turn> recent=m.page("A",Long.MAX_VALUE,12);assertEquals(12,recent.size());assertEquals("q13",recent.get(0).question);assertEquals("q24",recent.get(11).question);java.util.List<AssistantMemory.Turn> earlier=m.page("A",recent.get(0).id,12);assertEquals("q1",earlier.get(0).question);assertEquals("q12",earlier.get(11).question);assertEquals(1,m.page("A",earlier.get(0).id,12).size());assertEquals("other",m.page("B",Long.MAX_VALUE,12).get(0).question);}finally{c.deleteDatabase(name);}
    }
    @Test public void unicodeRecall() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-test-"+java.util.UUID.randomUUID()+".db";
        try(AssistantMemory m=new AssistantMemory(c,name)){m.addTurn("A","ЗОЛОТО не обновляется","Старое решение");for(int i=0;i<21;i++)m.addTurn("A","Другой вопрос "+i,"Ответ");assertTrue(m.relevant("A","золото").contains("Старое решение"));assertTrue(m.relevant("B","золото").isEmpty());}finally{c.deleteDatabase(name);}
    }
    @Test public void historyPersistsAndProfilesSeparate(){Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-test-"+java.util.UUID.randomUUID()+".db";try{
        try(AssistantMemory m=new AssistantMemory(c,name)){m.addNote("project","real note");m.addTurn("A","question","answer");m.addTurn("B","other","secret");}
        try(AssistantMemory m=new AssistantMemory(c,name)){assertEquals(1,m.noteCount());assertTrue(m.notes().contains("real note"));assertTrue(m.history("A").contains("answer"));assertFalse(m.history("A").contains("secret"));m.clearHistory("A");assertTrue(m.history("A").isEmpty());assertTrue(m.history("B").contains("secret"));assertEquals(1,m.noteCount());}
    }finally{c.deleteDatabase(name);}}
    @Test public void actualContextExclusionsRecoverOmittedRecentAndOversizedTurns(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-context-"+java.util.UUID.randomUUID()+".db";
        try(AssistantMemory m=new AssistantMemory(c,name)){
            m.addTurn("A","ЗОЛОТО omitted-short","recover-short");
            m.addTurn("A","large "+ "x".repeat(22000),"y".repeat(18000)+" ЗОЛОТО recover-long");
            m.addTurn("A","newest "+ "n".repeat(9000),"r".repeat(9000)+" ЗОЛОТО included-recent");
            m.addTurn("B","ЗОЛОТО other-profile","private-other");
            AssistantMemory.DialogueContext d=m.dialogueContext("A","золото",32000);
            assertTrue(d.recent.contains("included-recent"));assertTrue(d.recent.contains("recover-short"));
            assertFalse(d.relevant.contains("included-recent"));assertFalse(d.relevant.contains("recover-short"));assertTrue(d.relevant.contains("recover-long"));
            AssistantMemory.DialogueContext small=m.dialogueContext("A","золото",1000);
            assertTrue(small.recent.contains("recover-short"));assertTrue(small.relevant.contains("included-recent"));assertTrue(small.relevant.contains("recover-long"));
            assertFalse(small.relevant.contains("private-other"));assertTrue(small.recent.length()<=1000);assertTrue(small.relevant.length()<=16000);
            assertTrue(m.dialogueContext("B","золото",0).relevant.contains("private-other"));
            assertEquals(3,m.page("A",Long.MAX_VALUE,20).size());
        }finally{c.deleteDatabase(name);}
    }
}
