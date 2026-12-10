package com.enaclee.enaverse.cfd;

import android.app.*;
import android.content.Intent;
import android.os.*;

/** Lifecycle isolated from AnalysisService: stopping MT5 cannot stop or reset crypto models. */
public final class Mt5BridgeService extends Service {
    public static final String STOP = "com.enaclee.enaverse.MT5_STOP";
    private Mt5Bridge bridge;
    private String failure = "Подключение не запущено";
    private final Binder binder = new LocalBinder();
    public final class LocalBinder extends Binder { public Mt5BridgeService service() { return Mt5BridgeService.this; } }
    @Override public IBinder onBind(Intent intent) { return binder; }
    public Mt5Bridge bridge() { return bridge; }
    public String failure() { return failure; }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) { halt("Подключение остановлено"); return START_NOT_STICKY; }
        String server = intent.getStringExtra("server");
        if (!Mt5Protocol.validServer(server)) { halt("Укажи точное имя сервера MT5"); return START_NOT_STICKY; }
        if (bridge != null && bridge.snapshot().running) return START_NOT_STICKY;
        if (bridge != null) bridge.close();
        try {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("mt5-quotes", "MT5: приём котировок", NotificationManager.IMPORTANCE_LOW));
            PendingIntent open = PendingIntent.getActivity(this, 702, new Intent(this, Mt5Activity.class), PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            PendingIntent stop = PendingIntent.getService(this, 703, new Intent(this, Mt5BridgeService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            startForeground(702, new Notification.Builder(this, "mt5-quotes")
                    .setSmallIcon(android.R.drawable.ic_menu_info_details).setContentTitle("ENAVERSE · MT5")
                    .setContentText("Приём котировок на этом телефоне · без сделок").setOngoing(true).setContentIntent(open)
                    .addAction(new Notification.Action.Builder(null, "Остановить", stop).build()).build());
            bridge = new Mt5Bridge(server, intent.getBooleanExtra("demo", true), SystemClock::elapsedRealtime);
            bridge.start(); failure = "";
        } catch (RuntimeException e) { halt("Android не разрешил запустить приём котировок"); }
        return START_NOT_STICKY;
    }
    public void halt(String reason) {
        if (bridge != null) bridge.close();
        failure = reason; stopForeground(STOP_FOREGROUND_REMOVE); stopSelf();
    }
    @Override public void onTimeout(int startId, int fgsType) { halt("Android остановил фоновую сессию; запусти подключение заново"); }
    @Override public void onDestroy() { if (bridge != null) bridge.close(); super.onDestroy(); }
}
