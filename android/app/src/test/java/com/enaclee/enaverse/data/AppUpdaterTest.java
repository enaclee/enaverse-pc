package com.enaclee.enaverse.data;
import java.io.*;
import java.nio.file.*;
import okhttp3.HttpUrl;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class AppUpdaterTest {
    @Test public void redirectPolicyRejectsUnsafeHops()throws Exception{
        HttpUrl from=HttpUrl.parse("https://github.com/enaclee/enaverse-pc/releases/download/enaverse-android-v70008/ENAVERSE-android.apk");
        assertTrue(AppUpdater.assetHost(from));
        assertEquals("release-assets.githubusercontent.com",AppUpdater.redirect(from,"https://release-assets.githubusercontent.com/a?token=fixture").host());
        for(String target:new String[]{"http://github.com/a","https://github.com:444/a","https://github.com.evil.invalid/a","https://user:pass@github.com/a","//evil.invalid/a","https://127.0.0.1/a"}){
            try{AppUpdater.redirect(from,target);fail(target);}catch(IOException expected){}
        }
        try{AppUpdater.redirect(from,null);fail();}catch(IOException expected){}
    }
    @Test public void changedDownloadedBytesRefused()throws Exception{
        File f=Files.createTempFile("apk-test-",".apk").toFile();
        try{
            byte[] a={1,2,3};Files.write(f.toPath(),a);
            String h=ResearchBackup.hex(java.security.MessageDigest.getInstance("SHA-256").digest(a));
            AppUpdater.Release r=new AppUpdater.Release(70008,3,"enaverse-android-v70008",h,"https://github.com/fixture");
            AppUpdater.verifyBytes(f,r);
            Files.write(f.toPath(),new byte[]{1,2,4});try{AppUpdater.verifyBytes(f,r);fail();}catch(IOException expected){}
            Files.write(f.toPath(),new byte[]{1,2});try{AppUpdater.verifyBytes(f,r);fail();}catch(IOException expected){}
        }finally{f.delete();}
    }
}
