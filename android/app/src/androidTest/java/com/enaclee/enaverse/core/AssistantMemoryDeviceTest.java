package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.AssistantMemory;
public class AssistantMemoryDeviceTest {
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
}
