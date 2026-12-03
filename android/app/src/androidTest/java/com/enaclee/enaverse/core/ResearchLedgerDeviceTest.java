package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.ResearchLedger;
import java.util.*;
public class ResearchLedgerDeviceTest {
    @Test public void archiveOnlyStateChangesAndPreserveTransitions()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="evidence-test-"+UUID.randomUUID()+".db";
        try{try(ResearchLedger l=new ResearchLedger(c,name)){
            assertTrue(l.record("A",ResearchGraph.build("A","B",1000,null,null,null,Collections.emptyList()),1000));
            assertFalse(l.record("A",ResearchGraph.build("A","B",2000,null,null,null,Collections.emptyList()),2000));
            assertTrue(l.record("A",ResearchGraph.build("A","C",3000,null,null,null,Collections.emptyList()),3000));
            assertTrue(l.record("A",ResearchGraph.build("A","B",4000,null,null,null,Collections.emptyList()),4000));
        }try(ResearchLedger l=new ResearchLedger(c,name)){assertEquals(3,l.count("A"));assertEquals(0,l.count("B"));assertTrue(l.report("A").contains("FIXED_PEER"));}}finally{c.deleteDatabase(name);}
    }
}
