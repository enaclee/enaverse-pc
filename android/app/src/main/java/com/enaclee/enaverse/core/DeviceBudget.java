package com.enaclee.enaverse.core;
import android.app.ActivityManager;
import android.content.Context;
import android.os.*;
/** Read-only Android resource policy. Only research cadence changes, never ingestion or recorded history. */
public final class DeviceBudget {
    private final ActivityManager activity;
    private final PowerManager power;
    private final BatteryManager battery;private final java.io.File files;
    private long checked=-1;private int mode;private String reason="ожидание измерения";
    public DeviceBudget(Context c){activity=c.getSystemService(ActivityManager.class);power=c.getSystemService(PowerManager.class);battery=c.getSystemService(BatteryManager.class);files=c.getFilesDir();}
    public static int classify(boolean lowMemory,int thermal,boolean saver,int charge,boolean charging){if(lowMemory||thermal>=3)return 2;if(thermal==2||saver||(!charging&&charge>=0&&charge<=15))return 1;return 0;}
    public synchronized int sample(){
        long now=SystemClock.elapsedRealtime();if(checked>=0&&now-checked<10000)return mode;checked=now;
        try{ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();if(activity!=null)activity.getMemoryInfo(info);
            int thermal=Build.VERSION.SDK_INT>=29&&power!=null?power.getCurrentThermalStatus():-1;
            boolean saver=power!=null&&power.isPowerSaveMode(),charging=battery!=null&&battery.isCharging();
            int charge=battery==null?-1:battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);if(charge<0||charge>100)charge=-1;
            long free=files.getUsableSpace();mode=free<128L*1024*1024?2:classify(info.lowMemory,thermal,saver,charge,charging);
            android.os.Debug.MemoryInfo process=new android.os.Debug.MemoryInfo();Debug.getMemoryInfo(process);
            reason="PSS MiB="+process.getTotalPss()/1024+" · ABI="+java.util.Arrays.toString(Build.SUPPORTED_ABIS)+" · device="+Build.MODEL+" · disk free MiB="+free/1048576+" · Java used MiB="+(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1048576+" · native heap MiB="+Debug.getNativeHeapAllocatedSize()/1048576+" · RAM avail MiB="+info.availMem/1048576+" · thermal="+(thermal<0?"—":thermal)+" · low memory="+info.lowMemory+" · saver="+saver+" · battery="+(charge<0?"—":charge+"%");
        }catch(RuntimeException e){mode=1;reason="ресурсные данные недоступны";}
        return mode;
    }
    /** Admission only: optional heavy stopped-session work must not begin under resource pressure.
     * Backups, read-only history and core ingestion do not use this gate. */
    public static void requireNormalResearch(Context c)throws java.io.IOException{
        DeviceBudget budget=new DeviceBudget(c);
        if(budget.sample()!=0)throw new java.io.IOException("Исследование отложено: "+budget.report());
    }
    public synchronized String report(){return "Ресурсный режим: "+(mode==2?"исследования приостановлены":mode==1?"экономный":"обычный")+" · "+reason;}
}
