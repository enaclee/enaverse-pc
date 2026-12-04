package com.enaclee.enaverse.core;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.BuildConfig;
import org.junit.Test;
import static org.junit.Assert.*;
public class BuildIdentityDeviceTest {
    @Test public void installedArtifactMatchesRequestedCommit(){
        String expected=InstrumentationRegistry.getArguments().getString("expected_sha");
        assertNotNull("CI must provide exact checked-out SHA",expected);
        assertTrue(expected.matches("[0-9a-f]{40}"));
        assertEquals(expected,BuildConfig.SOURCE_SHA);
        assertEquals("debug",BuildConfig.BUILD_TYPE);
        assertTrue(BuildIdentity.report().contains(expected));
        android.content.Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="identity-"+java.util.UUID.randomUUID()+".db";
        try(com.enaclee.enaverse.data.Store store=new com.enaclee.enaverse.data.Store(c,name)){
            int version=store.getReadableDatabase().getVersion();
            assertEquals(7,version);
            assertTrue(BuildIdentity.report().contains("рынок v"+version));
        }finally{c.deleteDatabase(name);}
    }
}
