package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class DeviceBudgetTest {
    @Test public void thermalMemoryAndPowerPolicy(){assertEquals(0,DeviceBudget.classify(false,0,false,70,false));assertEquals(1,DeviceBudget.classify(false,2,false,70,false));assertEquals(1,DeviceBudget.classify(false,0,true,70,false));assertEquals(1,DeviceBudget.classify(false,0,false,10,false));assertEquals(0,DeviceBudget.classify(false,0,false,10,true));assertEquals(2,DeviceBudget.classify(false,3,false,90,true));assertEquals(2,DeviceBudget.classify(true,0,false,90,true));}
    private static java.io.File disk(long available){
        return new java.io.File("unused-test-filesystem"){
            @Override public long getUsableSpace(){return available;}
        };
    }

    @Test public void reserveIncludesEveryRequestedByteWithoutOverflow(){
        assertTrue(DeviceBudget.hasSpace(disk(1024),1024,0));
        assertTrue(DeviceBudget.hasSpace(disk(1024),512,512));
        assertFalse(DeviceBudget.hasSpace(disk(1024),512,513));
        assertFalse(DeviceBudget.hasSpace(disk(1024),1025,0));
        assertFalse(DeviceBudget.hasSpace(disk(Long.MAX_VALUE),Long.MAX_VALUE,1));
        assertFalse(DeviceBudget.hasSpace(disk(Long.MAX_VALUE),1,Long.MAX_VALUE));
        assertTrue(DeviceBudget.hasSpace(disk(Long.MAX_VALUE),1,Long.MAX_VALUE-1));
        assertFalse(DeviceBudget.hasSpace(disk(1024),-1,512));
        assertFalse(DeviceBudget.hasSpace(disk(1024),100,-1));
    }

    @Test public void unknownAndInaccessibleStorageFailClosed(){
        assertEquals(0,DeviceBudget.usableBytes(null));
        assertEquals(0,DeviceBudget.usableBytes(disk(-1)));
        assertFalse(DeviceBudget.hasSpace(null,0,0));
        assertFalse(DeviceBudget.hasSpace(disk(0),0,0));
        java.io.File denied=new java.io.File("denied"){
            @Override public long getUsableSpace(){throw new SecurityException("unavailable");}
        };
        assertEquals(0,DeviceBudget.usableBytes(denied));
        assertFalse(DeviceBudget.hasSpace(denied,DeviceBudget.ARCHIVE_MIN,512));
    }
}
