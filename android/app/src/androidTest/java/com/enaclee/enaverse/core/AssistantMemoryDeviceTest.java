package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.AssistantMemory;
public class AssistantMemoryDeviceTest {
    @Test public void unicodeRecall() {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-test-"+java.util.UUID.randomUUID()+".db";
        try(AssistantMemory m=new AssistantMemory(c,name)){m.addTurn("A","ЗОЛОТО не обновляется","Старое решение");for(int i=0;i<21;i++)m.addTurn("A","Другой вопрос "+i,"Ответ");assertTrue(m.relevant("A","золото").contains("Старое решение"));assertTrue(m.relevant("B","золото").isEmpty());}finally{c.deleteDatabase(name);}
    }
    @Test public void historyPersistsAndProfilesSeparate(){Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="assistant-test-"+java.util.UUID.randomUUID()+".db";try{
        try(AssistantMemory m=new AssistantMemory(c,name)){m.addNote("project","real note");m.addTurn("A","question","answer");m.addTurn("B","other","secret");}
        try(AssistantMemory m=new AssistantMemory(c,name)){assertEquals(1,m.noteCount());assertTrue(m.notes().contains("real note"));assertTrue(m.history("A").contains("answer"));assertFalse(m.history("A").contains("secret"));m.clearHistory("A");assertTrue(m.history("A").isEmpty());assertTrue(m.history("B").contains("secret"));assertEquals(1,m.noteCount());}
    }finally{c.deleteDatabase(name);}}
}
