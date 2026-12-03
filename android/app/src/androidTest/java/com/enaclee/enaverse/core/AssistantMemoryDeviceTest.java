package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.AssistantMemory;
public class AssistantMemoryDeviceTest {
    @Test public void historyPersistsAndProfilesSeparate(){Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();c.deleteDatabase("assistant-memory.db");try{
        try(AssistantMemory m=new AssistantMemory(c)){m.addNote("project","real note");m.addTurn("A","question","answer");m.addTurn("B","other","secret");}
        try(AssistantMemory m=new AssistantMemory(c)){assertEquals(1,m.noteCount());assertTrue(m.notes().contains("real note"));assertTrue(m.history("A").contains("answer"));assertFalse(m.history("A").contains("secret"));m.clearHistory("A");assertTrue(m.history("A").isEmpty());assertTrue(m.history("B").contains("secret"));assertEquals(1,m.noteCount());}
    }finally{c.deleteDatabase("assistant-memory.db");}}
}
