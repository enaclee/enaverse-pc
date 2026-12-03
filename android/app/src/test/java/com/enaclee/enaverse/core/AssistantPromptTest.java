package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class AssistantPromptTest {
    @Test public void separatesEvidenceAndMemory(){String p=AssistantPrompt.build("Почему GOLD?", "quote=null","previous decision","recent answer","older");assertTrue(p.contains("quote=null"));assertTrue(p.contains("previous decision"));assertTrue(p.contains("older"));assertTrue(p.endsWith("Почему GOLD?\n\n"));}
    @Test public void stoppedSnapshotIsNotFabricated()throws Exception{String p=AssistantContext.capture(null,"linear:XAUUSDT",1000);assertTrue(p.contains("STOPPED"));assertFalse(p.contains("bid"));}
    @Test(expected=IllegalArgumentException.class) public void rejectsEmpty(){AssistantPrompt.build(" ",null,null,null,null);}
}
