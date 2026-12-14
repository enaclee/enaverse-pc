package com.enaclee.enaverse.core;
import android.app.ActivityManager;
import android.content.Context;
import android.os.*;
import android.os.storage.StorageManager;
import java.io.File;
import java.io.IOException;
/** Read-only Android resource policy. Only research cadence changes, never ingestion or recorded history. */
public final class DeviceBudget {
    private final ActivityManager activity;
    private final PowerManager power;
    private final BatteryManager battery;private final java.io.File files;
    private long checked=-1;private int mode;private String reason="ожидание измерения";private org.json.JSONObject measured;
    public DeviceBudget(Context c){activity=c.getSystemService(ActivityManager.class);power=c.getSystemService(PowerManager.class);battery=c.getSystemService(BatteryManager.class);files=c.getFilesDir();}
    public static final long ARCHIVE_MIN=256L*1024*1024;
    /** Admission uses space already available on the target filesystem. Allocatable
     * capacity can include caches that Android could evict. ENAVERSE never requests
     * eviction or treats those bytes as available for an ongoing write. IO can still fail.
     * An inaccessible location is not evidence that the disk has space. */
    public static long usableBytes(File disk){
        if(disk==null)return 0;
        try{return Math.max(0,disk.getUsableSpace());}
        catch(SecurityException inaccessible){return 0;}
    }
    /** Check extra separately so reserve + extra cannot wrap around. */
    public static boolean hasSpace(File disk,long reserve,long extra){
        if(reserve<0||extra<0)return false;
        long free=usableBytes(disk);
        return free>0&&free>=reserve&&extra<=free-reserve;
    }
    /** Resolve SQLite's actual directory, including absolute-path test databases.
     * On first open Android can still need to create its databases subdirectory. */
    public static File databaseDirectory(Context c,String name){
        try{
            File parent=c.getDatabasePath(name).getAbsoluteFile().getParentFile();
            if(parent==null||parent.isDirectory())return parent;
            return parent.exists()?null:parent.getParentFile();
        }catch(SecurityException inaccessible){return null;}
    }
    /** Optional diagnostic once per ZIP, outside ingestion, rendering and write loops.
     * A storage service failure must not invalidate an otherwise complete export. */
    public static Long allocatableHint(Context c,File disk){
        if(disk==null)return null;
        try{
            StorageManager storage=c.getSystemService(StorageManager.class);
            if(storage==null)return null;
            long bytes=storage.getAllocatableBytes(storage.getUuidForPath(disk));
            return bytes>=0?bytes:null;
        }catch(IOException|RuntimeException unavailable){return null;}
    }
    public static boolean canArchive(long bytes,boolean paused){return bytes>=ARCHIVE_MIN+(paused?64L*1024*1024:0);}
    public static int classify(boolean lowMemory,int thermal,boolean saver,int charge,boolean charging){if(lowMemory||thermal>=3)return 2;if(thermal==2||saver||(!charging&&charge>=0&&charge<=15))return 1;return 0;}
    public synchronized int sample(){
        long now=SystemClock.elapsedRealtime();if(checked>=0&&now-checked<10000)return mode;checked=now;
        try{ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();if(activity!=null)activity.getMemoryInfo(info);
            int thermal=Build.VERSION.SDK_INT>=29&&power!=null?power.getCurrentThermalStatus():-1;
            boolean saver=power!=null&&power.isPowerSaveMode(),charging=battery!=null&&battery.isCharging();
            int charge=battery==null?-1:battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);if(charge<0||charge>100)charge=-1;
            long free=usableBytes(files);mode=free<128L*1024*1024?2:classify(info.lowMemory,thermal,saver,charge,charging);
            android.os.Debug.MemoryInfo process=new android.os.Debug.MemoryInfo();Debug.getMemoryInfo(process);
            measured=new org.json.JSONObject().put("elapsed_ms",now).put("utc_ms",System.currentTimeMillis()).put("mode",mode).put("api",Build.VERSION.SDK_INT).put("abis",new org.json.JSONArray(java.util.Arrays.asList(Build.SUPPORTED_ABIS))).put("pss_kib",process.getTotalPss()).put("free_bytes",free).put("java_used_bytes",Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory()).put("native_heap_bytes",Debug.getNativeHeapAllocatedSize()).put("available_ram_bytes",info.availMem).put("thermal_status",thermal<0?org.json.JSONObject.NULL:thermal).put("low_memory",info.lowMemory).put("power_saver",saver).put("charging",charging).put("battery_pct",charge<0?org.json.JSONObject.NULL:charge);
            reason="PSS MiB="+process.getTotalPss()/1024+" · ABI="+java.util.Arrays.toString(Build.SUPPORTED_ABIS)+" · device="+Build.MODEL+" · disk free MiB="+free/1048576+" · Java used MiB="+(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576+" · native heap MiB="+Debug.getNativeHeapAllocatedSize()/1048576+" · RAM avail MiB="+info.availMem/1048576+" · thermal="+(thermal<0?"—":thermal)+" · low memory="+info.lowMemory+" · saver="+saver+" · battery="+(charge<0?"—":charge+"%");
        }catch(RuntimeException|org.json.JSONException e){mode=1;measured=null;reason="ресурсные данные недоступны";}
        return mode;
    }
    /** Admission only: optional heavy stopped-session work must not begin under resource pressure.
     * Backups, read-only history and core ingestion do not use this gate. */
    public static void requireNormalResearch(Context c)throws java.io.IOException{
        DeviceBudget budget=new DeviceBudget(c);
        if(budget.sample()!=0)throw new java.io.IOException("Исследование отложено: "+budget.report());
    }
    public synchronized org.json.JSONObject json()throws org.json.JSONException{return measured==null?new org.json.JSONObject().put("state","UNAVAILABLE").put("mode",mode):new org.json.JSONObject(measured.toString()).put("state","OBSERVED");}
    /** Cache policy only, not a statistical lookback or a hard process RAM quota. */
    public static int learnerCapacity(long available,long heapHeadroom,boolean low){
        if(low||heapHeadroom<32L*1024*1024||available<128L*1024*1024)return 2;
        if(heapHeadroom>=128L*1024*1024&&available>=1024L*1024*1024)return 32;
        return 16;
    }
    public synchronized int learnerCapacity(){
        sample();Runtime r=Runtime.getRuntime();long headroom=r.maxMemory()-(r.totalMemory()-r.freeMemory());
        return learnerCapacity(measured==null?0:measured.optLong("available_ram_bytes",0),headroom,measured==null||measured.optBoolean("low_memory",true));
    }
    public synchronized String report(){return "Ресурсный режим: "+(mode==2?"исследования приостановлены":mode==1?"экономный":"обычный")+" · "+reason;}
}
