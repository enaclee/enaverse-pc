package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class TrainingMembershipTest {
    @Test public void exactSplitAndNeighborOrderAreCommitted(){
        long a=1800000000000L,b=a+5*Market.MIN,c=b+10*Market.MIN;
        List<Long> train=Arrays.asList(a,b),test=Collections.singletonList(c);
        TrainingMembership x=TrainingMembership.create(train,test,train,test,Arrays.asList(b,a));
        assertEquals(x.sha256,TrainingMembership.create(train,test,train,test,Arrays.asList(b,a)).sha256);
        assertNotEquals(x.sha256,TrainingMembership.create(train,test,train,test,Arrays.asList(a,b)).sha256);
        assertTrue(x.payload.contains("neighbors:2:"+b/Market.MIN+",-5,"));
        try{TrainingMembership.create(train,test,train,test,Collections.singletonList(c));fail();}catch(IllegalArgumentException expected){}
        try{TrainingMembership.create(train,train,train,train,train);fail();}catch(IllegalArgumentException expected){}
    }
}
