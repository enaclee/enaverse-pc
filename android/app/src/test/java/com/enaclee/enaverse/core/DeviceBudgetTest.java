package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
public class DeviceBudgetTest {
    @Test public void thermalMemoryAndPowerPolicy(){assertEquals(0,DeviceBudget.classify(false,0,false,70,false));assertEquals(1,DeviceBudget.classify(false,2,false,70,false));assertEquals(1,DeviceBudget.classify(false,0,true,70,false));assertEquals(1,DeviceBudget.classify(false,0,false,10,false));assertEquals(0,DeviceBudget.classify(false,0,false,10,true));assertEquals(2,DeviceBudget.classify(false,3,false,90,true));assertEquals(2,DeviceBudget.classify(true,0,false,90,true));}
}
