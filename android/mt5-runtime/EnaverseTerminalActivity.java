// ENAVERSE 2026-12-12, LGPL-2.1. Dedicated entry point for the isolated ARM64 package.
package com.winlator;

import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.AtomicFile;
import android.widget.TextView;
import com.winlator.container.*;
import com.winlator.core.*;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;

public final class EnaverseTerminalActivity extends Activity {
    private static final String APP = "com.enaclee.enaverse.studio";
    private static final String URL_SETUP = "https://download.terminal.free/cdn/web/metaquotes.ltd/mt5/mt5setup.exe";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private TextView status;
    private boolean setup;
    private byte[] sender, installerHash, settings;
    private static final String START = "[Experts]\r\nEnabled=1\r\nAllowLiveTrading=0\r\nAllowDllImport=0\r\n"
            +"[StartUp]\r\nExpert=EnaverseQuotes\r\nSymbol=XAUUSD.s\r\nPeriod=M1\r\n";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!APP.equals(getCallingPackage()) ||
                getPackageManager().checkSignatures(APP,getPackageName()) != PackageManager.SIGNATURE_MATCH) {
            finish(); return;
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        status=new TextView(this);
        status.setTextSize(17); status.setPadding(44,100,44,40);
        setContentView(status);
        Intent data=getIntent();
        String key=data.getStringExtra("key"), server=data.getStringExtra("server");
        int port=data.getIntExtra("port",0);
        sender=data.getByteArrayExtra("sender");
        installerHash=data.getByteArrayExtra("digest");
        setup=data.getBooleanExtra("setup",false);
        boolean demo=data.getBooleanExtra("demo",true);
        data.replaceExtras((Bundle)null);
        if ((!setup && (key==null || !key.matches("[0-9a-f]{64}") || server==null
                || !server.matches("[A-Za-z0-9][A-Za-z0-9 ._-]{0,95}") || port<1 || port>65535
                || sender==null || sender.length==0 || sender.length>262144)) || installerHash==null || installerHash.length!=32) {
            fail("Открой подключение заново из ENAVERSE"); return;
        }
        if (!setup) settings=(port+"\r\n"+key+"\r\n"+server+"\r\n"+(demo?"DEMO":"REAL")+"\r\n").getBytes(StandardCharsets.UTF_8);
        status.setText("ENAVERSE · MT5\n\nПодготовка Wine и Box64…");
        WORK.execute(()->{
            try {
                RootFS fs=RootFS.find(this);
                if (!fs.isValid()) {
                    File root=fs.getRootDir(), temp=new File(getFilesDir(),"rootfs-pending");
                    if (root.exists() && new File(root,"home/xuser-1").exists()) throw new IOException();
                    if (temp.exists()) FileUtils.delete(temp);
                    if (!temp.mkdirs() || !TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD,this,RootFSInstaller.FILENAME,temp)) throw new IOException();
                    if (root.exists() && !root.delete()) throw new IOException();
                    if (!temp.renameTo(root)) throw new IOException();
                    fs.createRFSVersionFile(RootFSInstaller.LATEST_VERSION);
                    if (!fs.isValid()) throw new IOException();
                }
                ContainerManager manager=new ContainerManager(this);
                if (manager.getContainers().isEmpty()) {
                    JSONObject profile=new JSONObject().put("name","ENAVERSE MT5").put("drives","")
                            .put("graphicsDriver","none,gladio").put("screenSize","1024x768").put("dxwrapper",DXWrappers.WINED3D)
                            .put("wincomponents",Container.FALLBACK_WINCOMPONENTS);
                    runOnUiThread(()->{
                        if (alive()) manager.createContainerAsync(profile,this::prepare);
                    });
                } else prepare(manager.getContainers().get(0));
            } catch (Exception e) { fail("Не удалось подготовить Wine. Проверь свободное место и повтори запуск."); }
        });
    }

    private boolean alive() { return !isFinishing() && !isDestroyed(); }
    private void fail(String text) {
        runOnUiThread(()->{ if (alive()) status.setText("ENAVERSE · MT5\n\n"+text); });
    }
    private void prepare(Container profile) {
        if (profile==null) { fail("Профиль Wine не создан. Проверь свободное место."); return; }
        File drive=new File(profile.getRootDir(),".wine/drive_c");
        File folder=new File(drive,"Program Files/MetaTrader 5");
        File terminal=new File(folder,"terminal64.exe");
        if (!terminal.isFile()) {
            runOnUiThread(()->{
                if (!alive()) return;
                status.setText("Для продолжения нужен Windows MT5 в стандартной папке.");
                new AlertDialog.Builder(this).setTitle("Установить MetaTrader 5?")
                    .setMessage("Модуль скачает установщик MetaQuotes, проверит SHA-256 и запустит его в Wine. Оставь стандартную папку. После установки закрой терминал и снова запусти его из ENAVERSE. Для проверки используй демо-счёт.")
                    .setNegativeButton("Отмена",(d,w)->finish())
                    .setPositiveButton("Скачать и открыть",(d,w)->{
                        status.setText("Загрузка и проверка установщика MetaQuotes…");
                        WORK.execute(()->install(profile,drive));
                    }).show();
            });
            return;
        }
        if (setup) { launch(profile,terminal); return; }
        WORK.execute(()->{
            try {
                write(new File(folder,"MQL5/Experts/EnaverseQuotes.ex5"),sender);
                write(new File(folder,"MQL5/Files/EnaversePhone.txt"),settings);
                write(new File(drive,"Enaverse.ini"),START.getBytes(StandardCharsets.US_ASCII));
                launch(profile,terminal);
            } catch (Exception e) { fail("Не удалось записать настройки MT5. Закрой терминал и повтори."); }
        });
    }
    private void install(Container profile, File drive) {
        File exe=new File(drive,"mt5setup.exe");
        try {
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            HttpsURLConnection http=(HttpsURLConnection)new URL(URL_SETUP).openConnection();
            http.setConnectTimeout(15000); http.setReadTimeout(30000);
            try (InputStream in=http.getInputStream(); OutputStream out=new FileOutputStream(exe)) {
                byte[] block=new byte[32768]; int total=0;
                for (int n;(n=in.read(block))!=-1;) {
                    if ((total+=n)>64*1024*1024) throw new IOException();
                    hash.update(block,0,n); out.write(block,0,n);
                }
            } finally { http.disconnect(); }
            if (!MessageDigest.isEqual(installerHash,hash.digest())) {
                exe.delete(); fail("Установщик отличается от проверенного в GitHub. Нужна новая проверенная сборка."); return;
            }
            launch(profile,exe);
        } catch (Exception e) { exe.delete(); fail("Не удалось скачать установщик. Проверь сеть и свободное место."); }
    }
    private void launch(Container profile,File exe) {
        runOnUiThread(()->{
            if (!alive()) return;
            startActivity(new Intent(this,XServerDisplayActivity.class)
                    .putExtra("setup",setup).putExtra("container_id",profile.id).putExtra("exec_path",exe.getAbsolutePath()));
            finish();
        });
    }
    private static void write(File file,byte[] content) throws IOException {
        AtomicFile target=new AtomicFile(file);
        FileOutputStream out=target.startWrite();
        try { out.write(content); target.finishWrite(out); }
        catch (IOException e) { target.failWrite(out); throw e; }
    }
}
