package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ProspectiveJournal;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
public class ProspectiveDeviceTest {
    @Test public void registrationPersistsAndCannotBeReplaced(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="prospective-"+UUID.randomUUID()+".db";
        try{
            long start;
            try(ProspectiveJournal j=new ProspectiveJournal(c,name)){
                assertNull(j.plan());ProspectivePlan p=j.register("linear:BTCUSDT");start=p.start;assertTrue(start>System.currentTimeMillis());
                assertFalse(j.commit(null));assertTrue(j.report().contains("288"));
            }
            try(ProspectiveJournal j=new ProspectiveJournal(c,name)){
                assertEquals(start,j.plan().start);assertEquals("linear:BTCUSDT",j.plan().market);
                try{j.register("linear:ETHUSDT");fail();}catch(IllegalStateException expected){}
                assertEquals(start,j.plan().start);
            }
        }finally{c.deleteDatabase(name);}
    }
}
