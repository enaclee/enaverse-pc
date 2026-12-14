package com.enaclee.enaverse.data;
import okhttp3.*;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
/** Offline test fixture for archived release metadata. No runtime installer or HTTP requests. */
public final class AppUpdater {
    private static final String REPO="enaclee/enaverse-pc",ASSET="ENAVERSE-android.apk";
    private static final long MAX=100L*1024*1024;
    public static final class Release{
        public final long version,size;public final String tag,digest,url;
        Release(long v,long s,String t,String d,String u){version=v;size=s;tag=t;digest=d;url=u;}
    }
    public static Release select(JSONArray releases,long current)throws JSONException{
        Release best=null;
        for(int i=0;i<releases.length();i++){
            JSONObject r=releases.getJSONObject(i);String tag=r.optString("tag_name");
            if(r.optBoolean("draft")||!tag.matches("enaverse-android-v[0-9]{5,9}"))continue;
            long code=Long.parseLong(tag.substring("enaverse-android-v".length()));if(code<=current||best!=null&&code<=best.version)continue;
            JSONArray assets=r.optJSONArray("assets");if(assets==null)continue;
            for(int j=0;j<assets.length();j++){
                JSONObject a=assets.getJSONObject(j);
                if(!ASSET.equals(a.optString("name"))||!"uploaded".equals(a.optString("state")))continue;
                String digest=a.optString("digest"),url=a.optString("browser_download_url"),expected="https://github.com/"+REPO+"/releases/download/"+tag+"/"+ASSET;
                long size=a.optLong("size",-1);
                if(size<=0||size>MAX||!digest.matches("sha256:[a-f0-9]{64}")||!expected.equals(url))continue;
                best=new Release(code,size,tag,digest.substring(7),url);
            }
        }return best;
    }
    static boolean assetHost(HttpUrl u){
        return u!=null&&u.isHttps()&&u.port()==443&&u.username().isEmpty()&&u.password().isEmpty()&&
            Arrays.asList("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com").contains(u.host());
    }
    static HttpUrl redirect(HttpUrl from,String location)throws IOException{
        HttpUrl next=location==null?null:from.resolve(location);
        if(!assetHost(next))throw new IOException("Unexpected asset redirect");
        return next;
    }
    static void verifyBytes(File apk,Release release)throws Exception{
        if(release==null||apk==null||!apk.isFile()||apk.length()!=release.size||release.size<=0||release.size>MAX||!release.digest.matches("[a-f0-9]{64}"))throw new IOException("APK size/identity mismatch");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");long total=0;
        try(InputStream in=new FileInputStream(apk)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){total+=n;if(total>release.size)throw new IOException("APK size mismatch");sha.update(b,0,n);}}
        if(total!=release.size||!ResearchBackup.hex(sha.digest()).equals(release.digest))throw new IOException("APK SHA-256 mismatch");
    }
}
