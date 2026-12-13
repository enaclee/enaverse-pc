package com.enaclee.enaverse.core;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.BuildConfig;
import org.junit.Test;
import static org.junit.Assert.*;
public class BuildIdentityDeviceTest {
    @org.junit.Test public void studioDoesNotRequestInstallation(){
        android.content.Context c=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().getTargetContext();
        if(!c.getPackageName().endsWith(".studio"))return;
        android.content.pm.PackageManager pm=c.getPackageManager();
        try{
            String[] permissions=pm.getPackageInfo(c.getPackageName(),android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions;
            assertFalse(java.util.Arrays.asList(permissions).contains("android.permission.REQUEST_INSTALL_PACKAGES"));
            assertNull(pm.resolveContentProvider(c.getPackageName()+".updates",0));
        }catch(android.content.pm.PackageManager.NameNotFoundException e){throw new AssertionError(e);}
    }
    @Test public void upgradeFixtureSurvivesAndMigrates()throws Exception{
        String expected=InstrumentationRegistry.getArguments().getString("upgrade_fixture");
        android.content.Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        if(!"true".equals(expected)){assertFalse("Unexpected upgrade fixture",c.getDatabasePath("r06-upgrade-fixture.db").exists());return;}
        assertEquals(70009,BuildConfig.VERSION_CODE);
        java.io.File marker=new java.io.File(c.getFilesDir(),"r06-upgrade-marker.txt");
        assertTrue(marker.isFile());
        try(java.io.InputStream in=new java.io.FileInputStream(marker)){
            byte[] b=new byte[128];int n=in.read(b);assertTrue(n>0);
            assertEquals("R06-old-70008-data",new String(b,0,n,java.nio.charset.StandardCharsets.UTF_8));
        }
        String name="r06-upgrade-fixture.db";
        assertTrue(c.getDatabasePath(name).isFile());
        try(com.enaclee.enaverse.data.Store store=new com.enaclee.enaverse.data.Store(c,name)){
            assertEquals(7,store.getReadableDatabase().getVersion());
            assertEquals(123.25,store.load("linear:BTCUSDT").get(1800000000000L).c,0);
            assertEquals(1,android.database.DatabaseUtils.longForQuery(store.getReadableDatabase(),"SELECT count(*) FROM forecasts",null));
            assertEquals(0,android.database.DatabaseUtils.longForQuery(store.getReadableDatabase(),"SELECT count(*) FROM prediction_provenance",null));
            try(android.database.Cursor r=store.getReadableDatabase().rawQuery("PRAGMA quick_check",null)){assertTrue(r.moveToFirst());assertEquals("ok",r.getString(0));}
        }
    }
    @Test public void installedArtifactMatchesRequestedCommit(){
        String expected=InstrumentationRegistry.getArguments().getString("expected_sha");
        assertNotNull("CI must provide exact checked-out SHA",expected);
        assertTrue(expected.matches("[0-9a-f]{40}"));
        assertEquals(expected,BuildConfig.SOURCE_SHA);
        assertEquals("debug",BuildConfig.BUILD_TYPE);
        assertTrue(BuildIdentity.report().contains(expected));
        android.content.Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals(BuildConfig.APPLICATION_ID,c.getPackageName());
        assertEquals(BuildConfig.VERSION_NAME,com.enaclee.enaverse.data.AppUpdater.installedName(c));
        String name="identity-"+java.util.UUID.randomUUID()+".db";
        try(com.enaclee.enaverse.data.Store store=new com.enaclee.enaverse.data.Store(c,name)){
            int version=store.getReadableDatabase().getVersion();
            assertEquals(7,version);
            assertTrue(BuildIdentity.report().contains("рынок v"+version));
        }finally{c.deleteDatabase(name);}
    }
}
