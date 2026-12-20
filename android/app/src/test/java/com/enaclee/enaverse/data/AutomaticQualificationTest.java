package com.enaclee.enaverse.data;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.core.LifecycleQualification;
import com.enaclee.enaverse.core.ChampionChallenger;

public class AutomaticQualificationTest {
    @Test public void holdoutAndShadowWaitThroughFullGrace(){
        long end=1_800_000_000_000L;
        for(long grace:new long[]{LifecycleQualification.GRACE, ChampionChallenger.FORWARD_GRACE}){
            assertFalse(AutomaticQualification.due(end,grace,end-1));
            assertFalse(AutomaticQualification.due(end,grace,end+grace-1));
            assertTrue(AutomaticQualification.due(end,grace,end+grace));
            assertFalse(AutomaticQualification.due(Long.MAX_VALUE-1,grace,Long.MAX_VALUE));
        }
    }
}
