package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class FeedRepairPolicyTest {
    @Test public void allStaleTopicsReceiveAttemptBeforeAnyRepeat(){
        List<String> active=new ArrayList<>();for(int i=0;i<42;i++)active.add("market"+i);
        FeedRepairPolicy p=new FeedRepairPolicy();Set<String> all=new HashSet<>(active),seen=new HashSet<>();
        for(int tick=0;tick<21;tick++){List<String> chosen=p.select(active,all,30000+tick*20000L,2);assertEquals(2,chosen.size());for(String key:chosen)assertTrue("duplicate before coverage",seen.add(key));}
        assertEquals(all,seen);
    }
    @Test public void cooldownAndEligibilityAndReset(){
        FeedRepairPolicy p=new FeedRepairPolicy();List<String> active=Arrays.asList("A","B","C");Set<String> only=Collections.singleton("B");
        assertEquals(Arrays.asList("B"),p.select(active,only,100,2));assertTrue(p.select(active,only,120099,2).isEmpty());
        assertEquals(Arrays.asList("B"),p.select(active,only,120100,2));assertTrue(p.select(active,only,1,2).isEmpty());
        assertTrue(p.select(active,Collections.emptySet(),250000,2).isEmpty());
        p.reset();assertEquals(Arrays.asList("B"),p.select(active,only,1,2));
        assertEquals(Arrays.asList("D"),p.select(Arrays.asList("D"),Collections.singleton("D"),2,2));
    }
}
