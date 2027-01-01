package com.enaclee.enaverse;
import android.app.*;
import android.content.*;
import android.os.*;
import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.data.BybitFeed;
import com.enaclee.enaverse.data.VenueSession;
import com.enaclee.enaverse.core.VenueMatrix;
import com.enaclee.enaverse.data.EventRecorder;
import java.io.File;
import java.util.concurrent.*;
/** User-started foreground market analysis. CPU lease only while an opted-in session has no bound screen. */
public final class AnalysisService extends Service {
    private static final String CHANNEL="enacore_analysis";
    public static final String STOP="com.enaclee.enaverse.STOP_ANALYSIS";
    // Serialize teardown/start across service instances to avoid duplicate sockets and DB writers.
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static volatile String lastTermination="Не зафиксировано";
    private volatile long startupMs=-1;
    private static volatile String qualityStatus="Не зафиксировано";
    private static volatile boolean maintenance=false;
    // Shared across service instances; fail closed if a prior producer did not stop.
    private static volatile boolean writersQuiescent=true;
    public static boolean maintenance(){return maintenance;}
    public interface Maintenance {void run()throws Exception;}
    public static boolean maintain(AnalysisService service,Maintenance task,java.util.function.Consumer<String> done){
        if(maintenance||service==null||service.active())return false;maintenance=true;
        worker.execute(()->{String error=null;try{if(!writersQuiescent)throw new IllegalStateException("Предыдущие рабочие потоки не завершены; экспорт отменён, исходные данные сохранены. Перезапустите приложение.");task.run();}catch(Exception e){error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}final String result=error;new Handler(Looper.getMainLooper()).post(()->{maintenance=false;done.accept(result);});});return true;
    }
    /** UI thread: stop first, then queue export behind every start/teardown on the same worker.
     * User action explicitly requests a stopped snapshot; do not silently restart analysis. */
    public static boolean stopAndMaintain(AnalysisService service,Maintenance task,java.util.function.Consumer<String> done){
        if(maintenance||service==null||service.destroyed)return false;
        if(service.active()){lastTermination="USER_EXPORT";service.halt();}
        return maintain(service,task,done);
    }
    private final LocalBinder binder=new LocalBinder();
    public static final String CAPTURE_MARKET="capture_market",ARCHIVE_MARKET="archive_market";
    public String archiveReport(){BybitFeed f=feed;return f==null?"Расширенная история не активна; курсор сохраняется локально":f.archiveReport();}
    private volatile EventRecorder capture;private volatile String captureStatus="Запись событий не запрошена";
    public String captureReport(){EventRecorder r=capture;BybitFeed net=feed;return (r==null?captureStatus:r.report())+(net==null?"":"\n"+net.performanceReport());}
    public static final String PRIMARY="primary_market",COMPARE="compare_public_venues";
    private volatile VenueSession comparisons;
    private volatile String focusMarket="linear:BTCUSDT";
    private volatile boolean external=true;
    public synchronized void compare(String id,boolean enabled){
        if(focusMarket.equals(id)&&external==enabled)return;
        focusMarket=id;external=enabled;
        if(comparisons!=null)comparisons.select(enabled?id:"");
    }
    public VenueMatrix.Frame venueFrame(String id){
        VenueSession session=comparisons;
        return active&&external&&session!=null?session.get(id):null;
    }
    public String venueIssue(){VenueSession session=comparisons;return session==null?"":session.issue();}
    private volatile Engine engine;private volatile BybitFeed feed;
    private volatile boolean active=false, destroyed=false;
    private volatile String status="Остановлено";
    private volatile int generation=0;
    public final class LocalBinder extends Binder { public AnalysisService service(){return AnalysisService.this;} }
    public Engine engine(){return engine;}
    public String status(){return status+" · background="+background+" · CPU="+lease+" · startup="+(startupMs<0?"—":startupMs+"ms")+" · last stop="+lastTermination+" · quality="+qualityStatus;}
    public boolean active(){return active;}
    public String startProblem(){return !active&&(status.startsWith("Ошибка запуска")||status.startsWith("Не удалось")||status.startsWith("Фоновый запуск"))?status:"";}
    public static final String BACKGROUND="background_collection";
    private boolean background,screen;
    private PowerManager.WakeLock cpu;
    private Handler handler;
    private String lease="idle";
    private final Runnable renew=this::updateCpu;
    private void updateCpu(){
        if(handler==null)handler=new Handler(Looper.getMainLooper());
        handler.removeCallbacks(renew);
        try{
            if(!active||!background||screen||destroyed){
                if(cpu!=null&&cpu.isHeld())cpu.release();
                lease="idle";return;
            }
            if(cpu==null){
                cpu=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Enaverse:public-feed");
                cpu.setReferenceCounted(false);
            }
            cpu.acquire(20*60_000L);lease="background";
            handler.postDelayed(renew,15*60_000L);
        }catch(RuntimeException ex){lease="unavailable";android.util.Log.w("Enaverse","CPU lease unavailable");}
    }
    public boolean backgroundEnabled(){return background&&active;}
    public void resumeMarket(String market){BybitFeed current=feed;if(active&&current!=null)current.resumeMarket(market);}
    @Override public IBinder onBind(Intent intent){screen=true;updateCpu();return binder;}
    @Override public void onRebind(Intent intent){screen=true;updateCpu();}
    @Override public boolean onUnbind(Intent intent){
        screen=false;
        if(active&&!background){lastTermination="VISIBLE_SESSION_ENDED";halt();}
        else updateCpu();
        return true;
    }
    private Notification notification(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"ENACORE: анализ рынка",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,AnalysisService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_info_details).setContentTitle("ENACORE · анализ рынка").setContentText(background?"Фоновый сбор рынка включён":"Сбор до сворачивания экрана").setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Остановить",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null||STOP.equals(intent.getAction())){lastTermination="USER_STOP";halt();return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        if(maintenance){status="Выполняется резервное копирование";stopSelf();return START_NOT_STICKY;}
        background=intent.getBooleanExtra(BACKGROUND,false);
        String selected=intent.getStringExtra(PRIMARY);
        if(com.enaclee.enaverse.core.Market.validId(selected))focusMarket=selected;
        external=intent.getBooleanExtra(COMPARE,external);
        try{startForeground(701,notification());}catch(RuntimeException e){status="Фоновый запуск недоступен: "+e.getClass().getSimpleName();stopSelf();return START_NOT_STICKY;}
        active=true;updateCpu();lastTermination="RUNNING_OR_UNKNOWN";status="Загрузка локальной истории…";int g=++generation;final long startup=SystemClock.elapsedRealtime();startupMs=-1;
        final String captureMarket=intent.getStringExtra(CAPTURE_MARKET),archiveMarket=intent.getStringExtra(ARCHIVE_MARKET);capture=null;captureStatus="Запись событий не запрошена";
        worker.execute(()->{
            Engine local=null;BybitFeed network=null;
            try{
                if(!writersQuiescent)throw new IllegalStateException("Предыдущая сессия не завершена; требуется перезапуск процесса");
                writersQuiescent=false;
                local=new Engine(getApplicationContext());writeQuality(local,"INCOMPLETE_SESSION");EventRecorder recorder=null;
                if(captureMarket!=null){
                    try{boolean known=false;for(com.enaclee.enaverse.core.Market m:local.markets())if(m.id.equals(captureMarket))known=true;if(!known)throw new IllegalArgumentException("Unknown active market");
                        recorder=EventRecorder.open(new File(getFilesDir(),"event-captures"),captureMarket);capture=recorder;
                    }catch(Exception ex){captureStatus="Запись не запущена: "+ex.getClass().getSimpleName();}
                }
                network=new BybitFeed(local,recorder,getApplicationContext(),archiveMarket);
                if(!active||destroyed||g!=generation){finishStop(local,network,"START_CANCELLED");return;}
                network.prioritizeMarket(focusMarket);
                network.start();
                boolean admitted;
                synchronized(this){admitted=active&&!destroyed&&g==generation;if(admitted){
                    comparisons=new VenueSession(local,getApplicationContext().getFilesDir());
                    comparisons.select(external?focusMarket:"");
                    engine=local;feed=network;startupMs=Math.max(0,SystemClock.elapsedRealtime()-startup);status="LIVE · Аналитическое ядро запущено";}}
                // Never wait for socket/SQLite shutdown under the service monitor (UI lifecycle).
                if(!admitted)finishStop(local,network,"START_CANCELLED");
            }catch(Exception e){if(network!=null||local!=null)finishStop(local,network,"START_FAILED");
                else if(e instanceof Engine.StartFailure)writersQuiescent=((Engine.StartFailure)e).drained;
                if(g==generation){String error=writersQuiescent?"Ошибка запуска. Повторите запуск после проверки свободного места.":"Не удалось завершить предыдущий сеанс. Перезапустите приложение.";new Handler(Looper.getMainLooper()).post(()->{if(g==generation){halt();status=error;}});}}
        });
        return START_NOT_STICKY;
    }
    private synchronized void shutdown(){
        active=false;updateCpu();generation++;Engine old=engine;BybitFeed net=feed;engine=null;feed=null;status="Остановлено";
        final String reason=lastTermination;
        VenueSession session=comparisons;comparisons=null;
        if(old!=null||net!=null||session!=null)worker.execute(()->{
            boolean stopped=false;
            try{stopped=session==null||session.close();}
            finally{
                finishStop(old,net,reason);
                if(!stopped){writersQuiescent=false;qualityStatus="VENUE_DRAIN_INCOMPLETE";}
            }
        });
    }
    private void finishStop(Engine old,BybitFeed net,String reason){
        writersQuiescent=false;boolean drained=false,closedCleanly=false;
        try{
            try{if(net!=null)net.close();}finally{
                if(old!=null){
                    org.json.JSONObject perf=null;try{if(net!=null)perf=net.performanceJson();}catch(org.json.JSONException ignored){}
                    old.quiesceForFinalSnapshot();
                    drained=(net==null||net.terminated())&&old.producersTerminated();
                    old.terminationDiagnostics(drained?reason:reason+" · PRODUCER_DRAIN_INCOMPLETE",perf);
                    writeQuality(old,drained?"STOPPED_SNAPSHOT":"RUNNING_CHECKPOINT");
                }else drained=net==null||net.terminated();
            }
        }catch(RuntimeException ex){qualityStatus="STOP_FAILED "+ex.getClass().getSimpleName();}
        finally{
            try{if(old!=null)old.close();closedCleanly=true;}
            catch(RuntimeException ex){qualityStatus="CLOSE_FAILED "+ex.getClass().getSimpleName();}
            writersQuiescent=closedCleanly&&drained&&(net==null||net.terminated())&&(old==null||old.producersTerminated());
            if(!writersQuiescent)qualityStatus="PRODUCER_DRAIN_INCOMPLETE · экспорт заблокирован";
        }
    }
    private void writeQuality(Engine e,String state){
        try{if(e.persistMarketQuality(state))qualityStatus=state;}
        catch(Exception ex){qualityStatus="WRITE_FAILED "+ex.getClass().getSimpleName();}
    }
    private void halt(){shutdown();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
    @Override public void onTimeout(int startId,int fgsType){
        lastTermination="OS_FGS_TIMEOUT · coverage gap";halt();
        status="Фоновый запуск приостановлен системой. Открой приложение и запусти анализ снова.";
    }
    @Override public void onDestroy(){destroyed=true;if(active)lastTermination="SERVICE_DESTROYED · coverage gap";shutdown();super.onDestroy();}
}
