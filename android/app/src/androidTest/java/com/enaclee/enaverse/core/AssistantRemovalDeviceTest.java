package com.enaclee.enaverse.core;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.MainActivity;
import java.io.*;
import java.lang.reflect.Method;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

/** Verifies the one-time removal of old chat artifacts without touching analytical storage. */
public class AssistantRemovalDeviceTest {
    @Test public void removesLegacyChatOnlyAndPreservesMarketDatabase() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File chat=app.getDatabasePath("assistant-memory.db");
        try(SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(chat,null)){
            d.execSQL("CREATE TABLE IF NOT EXISTS legacy_turns(id INTEGER PRIMARY KEY, body TEXT)");
            d.execSQL("INSERT INTO legacy_turns(body) VALUES('retired test chat')");
        }
        for(String suffix:new String[]{"-wal","-shm","-journal"})
            try(OutputStream out=new FileOutputStream(chat.getPath()+suffix)){out.write(1);}
        app.getSharedPreferences("MainActivity",Context.MODE_PRIVATE).edit().putBoolean("retired_chat_login_v1",false).commit();
        app.getSharedPreferences("assistant-auth-v1",Context.MODE_PRIVATE).edit().putString("access_token","test-only").commit();
        app.getSharedPreferences("AssistantActivity",Context.MODE_PRIVATE).edit().putString("model:test","old-model").commit();
        File cacheExport=new File(app.getCacheDir(),"memory-legacy-test.enm");
        try(OutputStream out=new FileOutputStream(cacheExport)){out.write(1);}
        File market=app.getDatabasePath("enacore7.db");boolean marketExisted=market.exists();
        try(SQLiteDatabase d=SQLiteDatabase.openOrCreateDatabase(market,null)){
            d.execSQL("CREATE TABLE IF NOT EXISTS cleanup_guard(id INTEGER PRIMARY KEY, value TEXT)");
            d.delete("cleanup_guard",null,null);d.execSQL("INSERT INTO cleanup_guard(value) VALUES('preserve')");
        }
        try {
            Method cleanup=MainActivity.class.getDeclaredMethod("retireLegacyLogin",Context.class);
            cleanup.setAccessible(true);cleanup.invoke(null,app);
            assertFalse(chat.exists());
            for(String suffix:new String[]{"-wal","-shm","-journal"})assertFalse(new File(chat.getPath()+suffix).exists());
            File prefs=new File(app.getApplicationInfo().dataDir,"shared_prefs");
            assertFalse(new File(prefs,"assistant-auth-v1.xml").exists());
            assertFalse(new File(prefs,"AssistantActivity.xml").exists());
            assertFalse(cacheExport.exists());
            assertTrue(app.getSharedPreferences("MainActivity",Context.MODE_PRIVATE).getBoolean("retired_chat_login_v1",false));
            try(SQLiteDatabase d=SQLiteDatabase.openDatabase(market.getPath(),null,SQLiteDatabase.OPEN_READWRITE)){
                assertEquals(1,android.database.DatabaseUtils.longForQuery(d,"SELECT count(*) FROM cleanup_guard WHERE value='preserve'",null));
                d.execSQL("DROP TABLE cleanup_guard");
            }
        } finally {
            if(!marketExisted)app.deleteDatabase("enacore7.db");
        }
    }
}
