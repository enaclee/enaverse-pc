package com.enaclee.enaverse.cfd;

import android.content.*;
import android.content.pm.*;
import android.os.Build;
import androidx.core.content.FileProvider;
import java.io.*;
import java.util.Arrays;

/** The ARM64 host has a separate UID. Only the matching preview can receive a session. */
final class Mt5Runtime {
    static final String HOST="com.ena.mt5x";
    static final String ENTRY="com.winlator.EnaverseTerminalActivity";
    static final int VERSION=70036;
    enum State { UNAVAILABLE, UNSUPPORTED, INSTALL, CONFLICT, READY }
    private Mt5Runtime() {}

    static boolean packaged(Context c) {
        try {
            return Arrays.asList(c.getAssets().list("mt5")).contains("terminal.apk");
        } catch (IOException e) { return false; }
    }
    static State state(Context c) {
        if (!packaged(c)) return State.UNAVAILABLE;
        if (!Arrays.asList(Build.SUPPORTED_ABIS).contains("arm64-v8a")) return State.UNSUPPORTED;
        PackageManager pm=c.getPackageManager();
        try {
            PackageInfo host=pm.getPackageInfo(HOST,0);
            if (pm.checkSignatures(c.getPackageName(),HOST)!=PackageManager.SIGNATURE_MATCH) return State.CONFLICT;
            if (version(host)<VERSION) return State.INSTALL;
            if (version(host)!=VERSION) return State.CONFLICT;
            ActivityInfo info=pm.getActivityInfo(new ComponentName(HOST,ENTRY),0);
            return info.exported&&info.enabled?State.READY:State.CONFLICT;
        } catch (PackageManager.NameNotFoundException e) { return State.INSTALL; }
    }
    @SuppressWarnings("deprecation")
    private static long version(PackageInfo p) {
        return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;
    }

    /** Source APK comes from the signed app. Validate identity again before asking Android to install. */
    @SuppressWarnings("deprecation")
    static File unpack(Context c) throws IOException {
        File dir=new File(c.getCacheDir(),"updates");
        if (!dir.isDirectory()&&!dir.mkdirs()) throw new IOException();
        File apk=File.createTempFile("terminal-",".apk",dir);
        boolean valid=false;
        try {
            try (InputStream in=c.getAssets().open("mt5/terminal.apk");OutputStream out=new FileOutputStream(apk)) {
                byte[] buffer=new byte[65536];
                for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);
            }
            PackageManager pm=c.getPackageManager();
            PackageInfo host=pm.getPackageArchiveInfo(apk.getPath(),PackageManager.GET_SIGNATURES);
            PackageInfo self=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_SIGNATURES);
            if (host==null||!HOST.equals(host.packageName)||version(host)!=VERSION||
                    host.signatures==null||host.signatures.length!=1||!Arrays.equals(host.signatures,self.signatures))
                throw new IOException("Unexpected terminal signature");
            valid=true;
            return apk;
        } catch (PackageManager.NameNotFoundException e) { throw new IOException(e); }
        finally { if (!valid) apk.delete(); }
    }
    static Intent installer(Context c,File file) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(
                FileProvider.getUriForFile(c,c.getPackageName()+".updates",file),"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }
    static byte[] read(Context c,String asset,int max) throws IOException {
        try(InputStream in=c.getAssets().open("mt5/"+asset); ByteArrayOutputStream data=new ByteArrayOutputStream()) {
            byte[] buf=new byte[4096];
            for(int n;(n=in.read(buf))!=-1;) {
                if (data.size()+n>max) throw new IOException();
                data.write(buf,0,n);
            }
            if(data.size()==0) throw new IOException();
            return data.toByteArray();
        }
    }
    static Intent open(Context c,Mt5Bridge b) throws IOException {
        if(state(c)!=State.READY) throw new IOException();
        Intent intent=new Intent().setClassName(HOST,ENTRY).putExtra("digest",read(c,"setup.digest",32));
        if(b==null) return intent.putExtra("setup",true);
        Mt5Bridge.Snapshot s=b.snapshot();
        if(!s.running||s.port==0) throw new IOException();
        return intent.putExtra("sender",read(c,"EnaverseQuotes.ex5",262144))
                .putExtra("key",b.pairingToken()).putExtra("server",b.server)
                .putExtra("demo",b.demo).putExtra("port",s.port);
    }
}
