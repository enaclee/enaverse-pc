package com.enaclee.enaverse.data;
import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import okhttp3.*;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
/** User-initiated official GitHub release downloads, checked against installed signer and SHA-256. */
public final class AppUpdater {
    private static final String REPO="enaclee/enaverse-pc",PACKAGE="com.enaclee.enaverse",ASSET="ENAVERSE-android.apk";
    private static final long MAX=100L*1024*1024;
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(5,TimeUnit.MINUTES).followRedirects(false).followSslRedirects(false).build();
    public static final class Release{
        public final long version,size;public final String tag,digest,url;
        Release(long v,long s,String t,String d,String u){version=v;size=s;tag=t;digest=d;url=u;}
    }
    private static long version(PackageInfo p){return androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(p);}
    public static long installed(Context c)throws Exception{return version(c.getPackageManager().getPackageInfo(PACKAGE,0));}
    public static String installedName(Context c){try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionName;}catch(Exception e){return "—";}}
    private static byte[] read(InputStream in,long cap)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[16384];int n;long size=0;while((n=in.read(b))!=-1){size+=n;if(size>cap)throw new IOException("Response limit");out.write(b,0,n);}return out.toByteArray();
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
    public static Release check(Context c)throws Exception{
        Request req=new Request.Builder().url("https://api.github.com/repos/"+REPO+"/releases?per_page=30").header("Accept","application/vnd.github+json").build();
        try(Response r=HTTP.newCall(req).execute()){
            if(!r.isSuccessful()||r.body()==null)throw new IOException("GitHub HTTP "+r.code());
            JSONArray a=new JSONArray(new String(read(r.body().byteStream(),4*1024*1024),java.nio.charset.StandardCharsets.UTF_8));return select(a,installed(c));
        }
    }
    // API 26–27 only: signingInfo and GET_SIGNING_CERTIFICATES were introduced in API 28.
    @SuppressWarnings("deprecation")
    private static Signature[] legacySignatures(PackageInfo p){return p.signatures;}
    @SuppressWarnings("deprecation")
    private static int legacySigningFlag(){return PackageManager.GET_SIGNATURES;}
    private static Set<String> signers(PackageInfo p)throws Exception{
        Signature[] signatures=Build.VERSION.SDK_INT>=28?(p.signingInfo==null?null:p.signingInfo.getApkContentsSigners()):legacySignatures(p);
        if(signatures==null||signatures.length==0)throw new IOException("Missing signing certificate");
        Set<String> out=new TreeSet<>();for(Signature s:signatures)out.add(ResearchBackup.hex(MessageDigest.getInstance("SHA-256").digest(s.toByteArray())));return out;
    }
    public static void verify(Context c,File apk,long code)throws Exception{
        PackageManager pm=c.getPackageManager();int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:legacySigningFlag();
        PackageInfo old=pm.getPackageInfo(PACKAGE,flags),next=pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags);
        if(next==null||!PACKAGE.equals(next.packageName)||version(next)!=code||version(next)<=version(old))throw new IOException("Неверный пакет или версия APK");
        if(!signers(old).equals(signers(next)))throw new IOException("Подпись APK отличается. Сохрани резервную копию; обновление заблокировано.");
    }
    /** Validate each hop before issuing a request; do not forward to arbitrary hosts. */
    static boolean assetHost(HttpUrl u){
        return u!=null&&u.isHttps()&&u.port()==443&&u.username().isEmpty()&&u.password().isEmpty()&&
            Arrays.asList("github.com","release-assets.githubusercontent.com","objects.githubusercontent.com").contains(u.host());
    }
    static HttpUrl redirect(HttpUrl from,String location)throws IOException{
        HttpUrl next=location==null?null:from.resolve(location);
        if(!assetHost(next))throw new IOException("Unexpected asset redirect");
        return next;
    }
    private static Response assetResponse(Release release)throws IOException{
        HttpUrl url=HttpUrl.parse(release.url);
        for(int hop=0;hop<=5;hop++){
            if(!assetHost(url))throw new IOException("Unexpected asset host");
            Response r=HTTP.newCall(new Request.Builder().url(url).build()).execute();
            int code=r.code();
            if(code!=301&&code!=302&&code!=303&&code!=307&&code!=308)return r;
            try{url=redirect(url,r.header("Location"));}finally{r.close();}
        }
        throw new IOException("Too many asset redirects");
    }
    static void verifyBytes(File apk,Release release)throws Exception{
        if(release==null||apk==null||!apk.isFile()||apk.length()!=release.size||release.size<=0||release.size>MAX||!release.digest.matches("[a-f0-9]{64}"))throw new IOException("APK size/identity mismatch");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");long total=0;
        try(InputStream in=new FileInputStream(apk)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){total+=n;if(total>release.size)throw new IOException("APK size mismatch");sha.update(b,0,n);}}
        if(total!=release.size||!ResearchBackup.hex(sha.digest()).equals(release.digest))throw new IOException("APK SHA-256 mismatch");
    }
    public static void verifyDownload(Context c,File apk,Release release)throws Exception{
        verifyBytes(apk,release);verify(c,apk,release.version);
    }
    public static synchronized File download(Context c,Release release)throws Exception{
        File dir=new File(c.getCacheDir(),"updates");if(!dir.exists()&&!dir.mkdirs())throw new IOException("No update directory");
        File tmp=new File(dir,"download.part.apk"),apk=new File(dir,"ENAVERSE-android.apk");if(tmp.exists()&&!tmp.delete())throw new IOException("Old temporary file");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try{
            try(Response r=assetResponse(release)){
                if(!r.isSuccessful()||r.body()==null||!r.request().url().isHttps())throw new IOException("Download HTTP "+r.code());
                String host=r.request().url().host();if(!host.equals("github.com")&&!host.equals("release-assets.githubusercontent.com")&&!host.equals("objects.githubusercontent.com"))throw new IOException("Unexpected asset host");
                long size=0;try(InputStream in=r.body().byteStream();FileOutputStream out=new FileOutputStream(tmp)){
                    byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){size+=n;if(size>release.size||size>MAX)throw new IOException("APK size mismatch");sha.update(b,0,n);out.write(b,0,n);}out.getFD().sync();
                }
                if(size!=release.size||!ResearchBackup.hex(sha.digest()).equals(release.digest))throw new IOException("APK SHA-256 mismatch");
            }
            // PackageManager reads APK signature from a file, irrespective of filename suffix.
            verify(c,tmp,release.version);
            if(apk.exists()&&!apk.delete())throw new IOException("Cannot replace old download");
            if(!tmp.renameTo(apk))throw new IOException("Cannot finalize download");return apk;
        }finally{if(tmp.exists())tmp.delete();}
    }
}
