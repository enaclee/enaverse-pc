package com.enaclee.enaverse.core;
import com.enaclee.enaverse.data.AppUpdater;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class UpdateSelectionTest{
    private JSONObject release(String tag,String digest,String url,boolean draft)throws Exception{
        return new JSONObject().put("tag_name",tag).put("draft",draft).put("assets",new JSONArray().put(new JSONObject().put("name","ENAVERSE-android.apk").put("state","uploaded").put("size",10000).put("digest",digest).put("browser_download_url",url)));
    }
    private String url(String tag){return "https://github.com/enaclee/enaverse-pc/releases/download/"+tag+"/ENAVERSE-android.apk";}
    private String digest(){return "sha256:"+new String(new char[64]).replace('\0','a');}
    @Test public void onlyNewMatchingReleaseIsSelected()throws Exception{
        JSONArray a=new JSONArray();String t="enaverse-android-v70006";a.put(release(t,digest(),url(t),false));String old="enaverse-android-v70004";a.put(release(old,digest(),url(old),false));String wrong="enaverse-android-v70007";a.put(release(wrong,digest(),"https://example.com/ENAVERSE-android.apk",false));String draft="enaverse-android-v70008";a.put(release(draft,digest(),url(draft),true));
        assertEquals(70006,AppUpdater.select(a,70005).version);assertNull(AppUpdater.select(a,70006));
    }
    @Test public void missingDigestIsRejected()throws Exception{
        String tag="enaverse-android-v70006";assertNull(AppUpdater.select(new JSONArray().put(release(tag,"",url(tag),false)),70005));
    }
}
