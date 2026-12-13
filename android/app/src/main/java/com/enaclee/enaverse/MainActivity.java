package com.enaclee.enaverse;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import com.enaclee.enaverse.ui.MicrostructureChart;
import com.enaclee.enaverse.ui.DesignSystem;
import android.net.Uri;
import java.io.*;
import com.enaclee.enaverse.data.Store;
import com.enaclee.enaverse.data.EventCaptureReader;
import com.enaclee.enaverse.data.EventReplay;
import com.enaclee.enaverse.data.DatasetArchive;
import com.enaclee.enaverse.data.ProspectiveJournal;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import com.enaclee.enaverse.data.ActualModelCohort;
import com.enaclee.enaverse.data.AppUpdater;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import android.os.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.ui.MarketChart;
import com.enaclee.enaverse.ui.Workspace;
import com.enaclee.enaverse.ui.MarketPresentation;
import static com.enaclee.enaverse.core.Market.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private static final int EXPORT_CAPTURE=715,EXPORT_PROSPECTIVE=716,EXPORT_ACTUAL_COHORT=717;
    private String pendingCaptureName,pendingDatasetName,pendingZipMarket;private static final int EXPORT_ZIP=720;private com.enaclee.enaverse.ui.MarketPulse pulse;private final List<com.enaclee.enaverse.ui.AnalyticsPanel> analytics=new ArrayList<>();private com.enaclee.enaverse.ui.MicrostructureChart liveFootprint,liveHeatmap;private TextView pulseSummary;private String lastMarketSnapshot="",lastSnapshotSession="";private long lastSnapshotAt;private volatile long evidenceEpoch;private static final int EXPORT_DATASET=719;
    private TextView maintenanceStatus,updateStatus,captureStatus,archiveStatus,regimeText;private Button updateButton;private volatile boolean updating=false;private File pendingApk;private AppUpdater.Release pendingRelease;
    private final AtomicBoolean pending=new AtomicBoolean(),snapshotBusy=new AtomicBoolean();
    private final java.util.concurrent.ExecutorService snapshots=java.util.concurrent.Executors.newSingleThreadExecutor();
    private long lastChartMetricsElapsed=-1;
    private final java.util.concurrent.ExecutorService liveSnapshots=java.util.concurrent.Executors.newSingleThreadExecutor();
    private final AtomicBoolean evidenceBusy=new AtomicBoolean();
    private static final class EvidenceSnapshot {
        final String owner;final com.enaclee.enaverse.data.ChartEvidence evidence;
        EvidenceSnapshot(String owner,com.enaclee.enaverse.data.ChartEvidence evidence){this.owner=owner;this.evidence=evidence;}
    }
    private volatile EvidenceSnapshot evidenceSnapshot;
    private Engine.View lastView;private com.enaclee.enaverse.data.ChartEvidence lastChartEvidence;private boolean scalpMode=false;private boolean[] layers={false,false,false,false};private Button scalpButton;private TextView scalpInfo;private LinearLayout scalpCard;
    private AnalysisService service;private Engine listening;private boolean bound=false;private volatile boolean visible=false;
    private boolean dark=true,full=false,showDiag=false,showCross=false,showFoot=false,showResearch=false,orderFlow=true;
    private boolean boll=false,ema=false,vwap=false,range=false;private int printFilter=1,heatPreset=300;private Dialog microDialog;private MicrostructureChart expandedMicro;private final Map<String,Button> studyButtons=new LinkedHashMap<>();
    private String selected="linear:BTCUSDT",sourceKey="";
    private Button sessionButton;private TextView sessionContext,marketLinks;
    private Workspace workspace=Workspace.MARKET;
    private final EnumMap<Workspace,LinearLayout> panels=new EnumMap<>(Workspace.class);
    private final EnumMap<Workspace,Button> navigation=new EnumMap<>(Workspace.class);
    private LinearLayout chartPanel,marketHeader;private Button zipButton;private TextView exportNote,exportSpace;private ScrollView workspaceScroll;private TextView workspaceTitle,marketFacts,marketUnknown,historyIntro;
    private int modelHorizon=5;private long layoutRevision;private boolean historyBusy;private String pendingHistoryFile;private static final int EXPORT_HISTORY=718;
    private int interval=60;private long savedAnchor=Long.MAX_VALUE,savedSelection=-1;private int savedBars=55;private double savedPriceScale=1,savedPriceCenter=Double.NaN,savedPriceExtent=Double.NaN;
    private LinearLayout root,assetRow,sourceRow,intervalRow;private TextView status,price,quoteNote,forecast,structure,profile,flow,deriv,frames,footprint,cross,diag,research,fullInfo;private Button run,theme,diagToggle,crossToggle,footToggle,researchToggle;private MarketChart chart;
    private final Map<String,Button> assets=new LinkedHashMap<>(),sources=new LinkedHashMap<>();private final Map<Integer,Button> intervals=new LinkedHashMap<>();
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder binder){service=((AnalysisService.LocalBinder)binder).service();render();}
        @Override public void onServiceDisconnected(ComponentName n){detach();service=null;render();}
    };
    private final Runnable tick=new Runnable(){@Override public void run(){if(!visible)return;render();ui.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);dark=getPreferences(MODE_PRIVATE).getBoolean("dark",true);orderFlow=getPreferences(MODE_PRIVATE).getBoolean("orderFlowOverlay",true);
        boll=getPreferences(MODE_PRIVATE).getBoolean("chartBoll",false);ema=getPreferences(MODE_PRIVATE).getBoolean("chartEma",false);vwap=getPreferences(MODE_PRIVATE).getBoolean("chartVwap",false);range=getPreferences(MODE_PRIVATE).getBoolean("chartRange",false);
        printFilter=getPreferences(MODE_PRIVATE).getInt("printFilter",1);if(printFilter!=1&&printFilter!=2&&printFilter!=5)printFilter=1;
        heatPreset=getPreferences(MODE_PRIVATE).getInt("heatPreset",300);if(heatPreset!=60&&heatPreset!=180&&heatPreset!=300&&heatPreset!=600)heatPreset=300;
        savedBars=(int)com.enaclee.enaverse.ui.ChartViewport.bars(getPreferences(MODE_PRIVATE).getInt("chartBars",55));selected=getPreferences(MODE_PRIVATE).getString("market","linear:BTCUSDT");interval=getPreferences(MODE_PRIVATE).getInt("interval",60);if(!ChartSeries.valid(interval))interval=60;scalpMode=getPreferences(MODE_PRIVATE).getBoolean("cscalp",false)&&interval==60;
        layers[1]=getPreferences(MODE_PRIVATE).getBoolean("profileOnly",false);layers[2]=getPreferences(MODE_PRIVATE).getBoolean("structureOnly",false);
        workspace=Workspace.restore(getPreferences(MODE_PRIVATE).getString("workspace",scalpMode?"SCALP":"MARKET"));
        if(b!=null){workspace=Workspace.restore(b.getString("workspace",workspace.name()));modelHorizon=Math.max(1,Math.min(5,b.getInt("modelHorizon",5)));historyMarket=b.getString("historyMarket","");pendingHistoryFile=b.getString("pendingHistoryFile");pendingCaptureName=b.getString("pendingCaptureName");pendingDatasetName=b.getString("pendingDatasetName");pendingZipMarket=b.getString("pendingZipMarket");selected=b.getString("market",selected);interval=b.getInt("interval",interval);full=b.getBoolean("full");scalpMode=b.getBoolean("scalp",scalpMode)&&interval==60;savedAnchor=b.getLong("anchor",Long.MAX_VALUE);savedBars=b.getInt("bars",55);savedPriceScale=b.getDouble("priceScale",1);savedPriceCenter=b.getDouble("priceCenter",Double.NaN);savedPriceExtent=b.getDouble("priceExtent",Double.NaN);savedSelection=b.getLong("selection",-1);}
        final Context app=getApplicationContext();snapshots.execute(()->retireLegacyLogin(app));
        // Migrate the retired market selection without touching market or research databases.
        boolean retiredMode=(b!=null&&b.getBoolean("cfdMode",false))||getPreferences(MODE_PRIVATE).getBoolean("cfdMode",false);
        if(!activeMarket(selected)||retiredMode){selected="linear:BTCUSDT";full=false;savedAnchor=Long.MAX_VALUE;savedSelection=-1;savedPriceScale=1;savedPriceCenter=Double.NaN;savedPriceExtent=Double.NaN;}
        getPreferences(MODE_PRIVATE).edit().remove("cfdMode").putString("market",selected).apply();
        app.deleteSharedPreferences("cfd_firebase_config");
        if(!ChartSeries.valid(interval))interval=60;scalpMode=interval==60;build();setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }
    /** One-time removal of retired chat data only; market and research databases are never touched. */
    private static void retireLegacyLogin(Context app){
        android.content.SharedPreferences marker=app.getSharedPreferences("MainActivity",Context.MODE_PRIVATE);
        if(marker.getBoolean("retired_chat_login_v1",false))return;
        try{
            java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            String alias="enaverse-assistant-oauth-v1";
            if(ks.containsAlias(alias))ks.deleteEntry(alias);
            if(ks.containsAlias(alias))throw new IOException("Legacy login key remains");
            // Attempt both deletions independently: a missing first file must not skip the second.
            app.deleteSharedPreferences("assistant-auth-v1");
            app.deleteSharedPreferences("AssistantActivity");
            File prefs=new File(app.getApplicationInfo().dataDir,"shared_prefs");
            if(new File(prefs,"assistant-auth-v1.xml").exists()||new File(prefs,"AssistantActivity.xml").exists())
                throw new IOException("Legacy login preferences remain");
            // Old chat history and its SQLite sidecars are not analytical evidence.
            app.deleteDatabase("assistant-memory.db");
            File chatDb=app.getDatabasePath("assistant-memory.db");
            for(String suffix:new String[]{"","-wal","-shm","-journal"})
                if(new File(chatDb.getPath()+suffix).exists())throw new IOException("Legacy chat database remains");
            File cache=app.getCacheDir();
            File[] oldExports=cache.listFiles((dir,name)->name.matches("memory-[A-Za-z0-9_-]{1,80}\\.enm"));
            if(cache.isDirectory()&&oldExports==null)throw new IOException("Could not inspect legacy chat cache");
            if(oldExports!=null)for(File f:oldExports)if(f.exists()&&!f.delete())throw new IOException("Legacy chat export remains");
            if(!marker.edit().putBoolean("retired_chat_login_v1",true).commit())
                throw new IOException("Could not persist legacy cleanup marker");
        }catch(Exception e){android.util.Log.w("ENAVERSE","Legacy chat cleanup will retry on next launch");}
    }
    @Override protected void onSaveInstanceState(Bundle b){saveViewport();b.putString("market",selected);b.putString("workspace",workspace.name());b.putInt("modelHorizon",modelHorizon);b.putString("historyMarket",historyMarket);b.putString("pendingCaptureName",pendingCaptureName);b.putString("pendingDatasetName",pendingDatasetName);b.putString("pendingZipMarket",pendingZipMarket);b.putString("pendingHistoryFile",pendingHistoryFile);b.putInt("interval",interval);b.putBoolean("full",full);b.putBoolean("scalp",scalpMode);b.putLong("anchor",savedAnchor);b.putInt("bars",savedBars);b.putDouble("priceScale",savedPriceScale);b.putDouble("priceCenter",savedPriceCenter);b.putDouble("priceExtent",savedPriceExtent);b.putLong("selection",savedSelection);super.onSaveInstanceState(b);}
    @Override protected void onStart(){super.onStart();visible=true;bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);ui.post(tick);}
    @Override protected void onStop(){saveViewport();visible=false;ui.removeCallbacks(tick);detach();if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){if(microDialog!=null)microDialog.dismiss();if(Build.VERSION.SDK_INT>=33)updateBackCallback(false);snapshots.shutdownNow();liveSnapshots.shutdownNow();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);windowMode();if(!full&&microDialog==null&&chart!=null){saveViewport();build();render();}}
    private boolean handleInternalBack(){if(full){toggleFull();return true;}if(workspace!=Workspace.MARKET){selectWorkspace(workspace==Workspace.RESEARCH||workspace==Workspace.HISTORY?Workspace.EXPORT:Workspace.MARKET);return true;}return false;}
    // Android 8–12 have no OnBackInvokedDispatcher; keep their framework Back behavior.
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed(){if(!handleInternalBack())super.onBackPressed();}
    private android.window.OnBackInvokedCallback backCallback;
    @androidx.annotation.RequiresApi(33)
    private void updateBackCallback(boolean needed){
        if(needed&&backCallback==null){
            backCallback=()->handleInternalBack();
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);
        }else if(!needed&&backCallback!=null){
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);backCallback=null;
        }
    }
    private void syncBack(){if(Build.VERSION.SDK_INT>=33)updateBackCallback(full||workspace!=Workspace.MARKET);}
    private void detach(){
        evidenceEpoch++;evidenceSnapshot=null;lastView=null;lastChartEvidence=null;
        if(listening!=null){listening.listen(null);listening=null;}
        if(chart!=null)chart.releaseSnapshot();
        if(pulse!=null)pulse.update(null);
        for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.update(null);
        updateLivePanels(null,null);
    }
    private Engine engine(){return service==null?null:service.engine();}
    private int dp(float x){return DesignSystem.dp(this,x);}
    private int widthDp(){return getResources().getConfiguration().screenWidthDp;}
    private int pageInset(){return DesignSystem.pageInset(widthDp());}
    private int fg(){return DesignSystem.ink(dark);}private int bg(){return DesignSystem.background(dark);}
    private int surface(){return DesignSystem.surface(dark);}private int muted(){return DesignSystem.muted(dark);}
    private int border(){return DesignSystem.border(dark);}
    private GradientDrawable shape(int color,int edge,int radius){return DesignSystem.shape(this,color,edge,radius);}
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);DesignSystem.typography(v,size,secondary,dark);v.setPadding(0,dp(DesignSystem.XS),0,dp(DesignSystem.XS));return v;}
    private void set(TextView v,String s){if(v!=null&&!s.contentEquals(v.getText()))v.setText(s);if(v!=null&&(v==maintenanceStatus||v==marketUnknown||v==pulseSummary||v==footprint))v.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);}
    private Button btn(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);DesignSystem.typography(b,DesignSystem.CONTROL,false,dark);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setGravity(Gravity.CENTER);b.setElevation(0);style(b,false);return b;}
    private void style(Button b,boolean active){if(b.getTag() instanceof Boolean&&((Boolean)b.getTag())==active)return;b.setTag(active);DesignSystem.control(b,dark,active);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private void addButton(LinearLayout row,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(0,0,dp(DesignSystem.XS),0);row.addView(b,lp);}
    private HorizontalScrollView scroller(LinearLayout row){HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);scroll.setFillViewport(false);scroll.addView(row,new android.widget.FrameLayout.LayoutParams(-2,-2));return scroll;}
    private void horizontalScroll(LinearLayout parent,LinearLayout row){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(DesignSystem.XS);parent.addView(scroller(row),lp);}
    private void section(LinearLayout parent,View view,int height){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,height<0?height:dp(height));lp.bottomMargin=dp(DesignSystem.S);parent.addView(view,lp);}
    private LinearLayout card(String title){LinearLayout box=column();box.setPadding(dp(DesignSystem.L),dp(DesignSystem.M),dp(DesignSystem.L),dp(DesignSystem.M));box.setBackground(shape(surface(),border(),DesignSystem.CARD_RADIUS));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(DesignSystem.M);root.addView(box,lp);TextView header=text(title,DesignSystem.TITLE,false);header.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));if(Build.VERSION.SDK_INT>=28)header.setAccessibilityHeading(true);box.addView(header);return box;}
    private TextView cardBody(String title){LinearLayout box=card(title);TextView body=text("—",DesignSystem.BODY,false);box.addView(body);return body;}
    private TextView collapsible(String title,String hint,boolean opened,Runnable action){LinearLayout box=card(title);Button toggle=btn(opened?"Свернуть":"Подробнее");if(title.startsWith("Выбранная свеча"))footToggle=toggle;box.addView(toggle);TextView body=text(hint,13,false);body.setVisibility(opened?View.VISIBLE:View.GONE);box.addView(body);toggle.setOnClickListener(v->{action.run();boolean open=body.getVisibility()!=View.VISIBLE;body.setVisibility(open?View.VISIBLE:View.GONE);toggle.setText(open?"Свернуть":"Подробнее");render();});return body;}
    private void windowMode(){
        Window window=getWindow();
        WindowCompat.setDecorFitsSystemWindows(window,false);
        if(Build.VERSION.SDK_INT<35)legacyBarColors(window);
        WindowInsetsControllerCompat controller=WindowCompat.getInsetsController(window,window.getDecorView());
        controller.setAppearanceLightStatusBars(!dark);controller.setAppearanceLightNavigationBars(!dark);
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if(full)controller.hide(WindowInsetsCompat.Type.systemBars());else controller.show(WindowInsetsCompat.Type.systemBars());
        syncBack();
    }
    // These color setters are necessary only before enforced edge-to-edge on Android 15.
    @SuppressWarnings("deprecation")
    private void legacyBarColors(Window window){window.setStatusBarColor(bg());window.setNavigationBarColor(bg());}
    private void protectInsets(View target,boolean immersive){
        ViewCompat.setOnApplyWindowInsetsListener(target,(v,i)->{
            Insets safe=i.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            int side=immersive?dp(DesignSystem.S):0,vertical=immersive?dp(DesignSystem.XS):0;
            v.setPadding(side+safe.left,vertical+safe.top,side+safe.right,vertical+safe.bottom);return i;
        });
        ViewCompat.requestApplyInsets(target);
    }
    private void recordEndpoint(String market,long origin){
        Engine owner=listening;
        if(owner!=null)ui.post(()->{if(visible&&owner==listening)owner.chartEndpoint(market,origin);});
    }
    private void saveViewport(){if(chart!=null){savedAnchor=chart.anchor();savedBars=chart.visibleBars();savedPriceScale=chart.priceScale();savedPriceCenter=chart.priceCenter();savedPriceExtent=chart.priceExtent();savedSelection=chart.selectedMinute();getPreferences(MODE_PRIVATE).edit().putInt("chartBars",savedBars).apply();}}
    private void toggleFull(){saveViewport();full=!full;if(!full){workspace=Workspace.MARKET;getPreferences(MODE_PRIVATE).edit().putString("workspace",workspace.name()).apply();}setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);build();render();}
    private static boolean activeMarket(String id){for(Market m:Market.activeDefaults())if(m.id.equals(id))return true;return false;}
    private void choose(String id){if(!activeMarket(id))return;if(!selected.equals(id)){layoutRevision++;selected=id;getPreferences(MODE_PRIVATE).edit().putString("market",id).apply();lastView=null;chart.update(null,dark);updateLivePanels(null,null);chart.resetViewport();applyWorkspace();populateSources(Market.activeDefaults(),id);render();}}
    private void setInterval(int sec){interval=sec;scalpMode=sec==60;getPreferences(MODE_PRIVATE).edit().putInt("interval",sec).putBoolean("cscalp",scalpMode).apply();lastView=null;chart.update(null,dark);updateLivePanels(null,null);chart.interval(sec);syncChartMode();for(Map.Entry<Integer,Button> item:intervals.entrySet())style(item.getValue(),item.getKey()==sec);render();}
    private void syncChartMode(){if(chart!=null){chart.mode(scalpMode);chart.layers(orderFlow,layers[1],layers[2],scalpMode);chart.footprint(false);chart.heatmap(false);chart.indicators(boll,ema,vwap,range);chart.printFilter(printFilter);}}
    private void toggleOrderFlow(){orderFlow=!orderFlow;getPreferences(MODE_PRIVATE).edit().putBoolean("orderFlowOverlay",orderFlow).apply();syncChartMode();}
    private void saveStudies(){
        getPreferences(MODE_PRIVATE).edit().putBoolean("chartBoll",boll).putBoolean("chartEma",ema).putBoolean("chartVwap",vwap).putBoolean("chartRange",range)
            .putBoolean("orderFlowOverlay",orderFlow).putBoolean("structureOnly",layers[2]).putBoolean("profileOnly",layers[1]).putInt("printFilter",printFilter).apply();
        syncChartMode();refreshStudyButtons();
    }
    private boolean studyActive(String key){
        switch(key){case "OF":return orderFlow;case "BOLL":return boll;case "EMA":return ema;case "VWAP":return vwap;case "RNG":return range;case "LVL":return layers[2];case "VP":return layers[1];default:return false;}
    }
    private void toggleStudy(String key){
        switch(key){case "OF":orderFlow=!orderFlow;break;case "BOLL":boll=!boll;break;case "EMA":ema=!ema;break;case "VWAP":vwap=!vwap;break;case "RNG":range=!range;break;case "LVL":layers[2]=!layers[2];break;case "VP":layers[1]=!layers[1];break;default:return;}
        saveStudies();
    }
    private void refreshStudyButtons(){for(Map.Entry<String,Button> e:studyButtons.entrySet()){if(e.getKey().equals("FILTER"))e.getValue().setText("×"+printFilter);else style(e.getValue(),studyActive(e.getKey()));}}
    private void showPrintFilter(){
        int[] values={1,2,5};int index=printFilter==5?2:printFilter==2?1:0;
        dialog().setTitle("Крупные исполнения: порог от P99").setSingleChoiceItems(new String[]{"Авто ×1","×2","×5"},index,(dialog,i)->{
            printFilter=values[i];saveStudies();dialog.dismiss();
        }).setNegativeButton("Отмена",null).show();
    }
    private void showStudies(){
        String[] keys={"OF","BOLL","EMA","VWAP","RNG","LVL","VP"};
        boolean[] active=new boolean[keys.length];for(int i=0;i<keys.length;i++)active[i]=studyActive(keys[i]);
        dialog().setTitle("Слои графика").setMultiChoiceItems(new String[]{"Крупные исполнения","BOLL (20, 2)","EMA 20","VWAP ≈ HLC3 / 20м","Диапазон 10 свечей","Уровни","Volume Profile"},active,(d,i,on)->{if(studyActive(keys[i])!=on)toggleStudy(keys[i]);})
            .setNeutralButton("Фильтр OF",(d,w)->showPrintFilter()).setPositiveButton("Готово",null).show();
    }
    private void addStudyRail(LinearLayout plot){
        ScrollView scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout rail=column();scroll.addView(rail);
        for(String key:new String[]{"OF","FILTER","BOLL","EMA","VWAP","RNG","LVL","VP","FP","HM"}){
            Button b=smallControl(key.equals("FILTER")?"×"+printFilter:key);b.setTextSize(12);
            b.setContentDescription(key.equals("FILTER")?"Фильтр крупных исполнений":key.equals("FP")?"Footprint на весь экран":key.equals("HM")?"Heatmap на весь экран":key);
            rail.addView(b,new LinearLayout.LayoutParams(-1,-2));
            if(key.equals("FP")||key.equals("HM"))b.setOnClickListener(v->openMicro(key.equals("FP")?MicrostructureChart.Mode.FOOTPRINT:MicrostructureChart.Mode.HEATMAP));
            else{studyButtons.put(key,b);b.setOnClickListener(v->{if(key.equals("FILTER"))showPrintFilter();else toggleStudy(key);});}
        }
        LinearLayout.LayoutParams railParams=new LinearLayout.LayoutParams(dp(64),-1);railParams.leftMargin=dp(DesignSystem.XS);plot.addView(scroll,railParams);refreshStudyButtons();
    }
    private int chartMode(){return layers[1]?1:layers[2]?2:0;}
    private void layerDialog(){
        dialog().setTitle("Основной график").setSingleChoiceItems(new String[]{"Свечи","Volume Profile","Свечи + уровни"},chartMode(),(dialog,index)->{
            layers=new boolean[]{false,index==1,index==2,false};
            getPreferences(MODE_PRIVATE).edit().putBoolean("profileOnly",index==1).putBoolean("structureOnly",index==2).apply();
            layoutRevision++;syncChartMode();refreshStudyButtons();dialog.dismiss();render();
        }).setNeutralButton("Индикаторы",(d,w)->showStudies()).setNegativeButton("Отмена",null).show();
    }
    private void addExecutionPanel(LinearLayout parent){
        liveFootprint=new com.enaclee.enaverse.ui.MicrostructureChart(this,com.enaclee.enaverse.ui.MicrostructureChart.Mode.FOOTPRINT);
        liveHeatmap=new com.enaclee.enaverse.ui.MicrostructureChart(this,com.enaclee.enaverse.ui.MicrostructureChart.Mode.HEATMAP);
        liveFootprint.update(null,dark,null);liveHeatmap.update(null,dark,null);liveHeatmap.preferredHeatWindow(heatPreset);
        LinearLayout fpTools=horizontal();TextView fpTitle=text("Footprint",DesignSystem.TITLE,false);if(Build.VERSION.SDK_INT>=28)fpTitle.setAccessibilityHeading(true);fpTools.addView(fpTitle,new LinearLayout.LayoutParams(0,-2,1));
        Button fpFull=smallControl("На весь экран");fpFull.setContentDescription("Footprint на весь экран");fpFull.setOnClickListener(v->openMicro(MicrostructureChart.Mode.FOOTPRINT));fpTools.addView(fpFull);parent.addView(fpTools);
        section(parent,liveFootprint,DesignSystem.panelHeight(widthDp(),320,384));
        LinearLayout heatTools=horizontal();
        TextView heatTitle=text("Heatmap",DesignSystem.TITLE,false);if(Build.VERSION.SDK_INT>=28)heatTitle.setAccessibilityHeading(true);heatTools.addView(heatTitle,new LinearLayout.LayoutParams(0,-2,1));
        Button hmFull=smallControl("На весь экран");hmFull.setContentDescription("Heatmap на весь экран");hmFull.setOnClickListener(v->openMicro(MicrostructureChart.Mode.HEATMAP));heatTools.addView(hmFull);
        parent.addView(heatTools);addHeatTools(parent,liveHeatmap);section(parent,liveHeatmap,DesignSystem.panelHeight(widthDp(),280,352));
        pulse=new com.enaclee.enaverse.ui.MarketPulse(this);pulse.setTag("market-flow-panel");pulse.deltaMode(true);pulse.theme(dark);
        section(parent,pulse,176);
        for(com.enaclee.enaverse.ui.AnalyticsPanel.Mode mode:com.enaclee.enaverse.ui.AnalyticsPanel.Mode.values()){
            if(mode==com.enaclee.enaverse.ui.AnalyticsPanel.Mode.NONE)continue;
            com.enaclee.enaverse.ui.AnalyticsPanel panel=new com.enaclee.enaverse.ui.AnalyticsPanel(this);
            panel.setTag("market-analytics-"+mode.name());panel.mode(mode);panel.theme(dark);analytics.add(panel);
            section(parent,panel,mode==com.enaclee.enaverse.ui.AnalyticsPanel.Mode.FORECAST?120:176);
        }
        chart.onPanelFrame(frame->{pulse.update(frame);for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.update(frame);});
    }
    private Button smallControl(String label){Button b=btn(label);b.setTextSize(12);return b;}
    private void addHeatTools(LinearLayout parent,MicrostructureChart target){
        LinearLayout row=horizontal();
        for(int seconds:new int[]{60,180,300,600}){
            Button b=smallControl(seconds/60+"м");b.setContentDescription("Heatmap "+seconds/60+" минут");style(b,seconds==heatPreset);
            b.setOnClickListener(v->{heatPreset=seconds;getPreferences(MODE_PRIVATE).edit().putInt("heatPreset",seconds).apply();target.preferredHeatWindow(seconds);if(liveHeatmap!=null&&liveHeatmap!=target)liveHeatmap.preferredHeatWindow(seconds);for(int i=0;i<row.getChildCount()-1;i++){View child=row.getChildAt(i);if(child instanceof Button)style((Button)child,child==b);}});
            addButton(row,b);
        }
        Button reset=smallControl("↺");reset.setContentDescription("Сброс масштаба Heatmap");reset.setOnClickListener(v->target.resetHeat());row.addView(reset);
        horizontalScroll(parent,row);
    }
    private void openMicro(MicrostructureChart.Mode mode){
        if(microDialog!=null)return;
        Dialog dialog=new Dialog(this,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout content=column();content.setPadding(dp(8),dp(4),dp(8),dp(4));content.setBackgroundColor(bg());
        LinearLayout top=horizontal();content.addView(top);TextView title=text((mode==MicrostructureChart.Mode.FOOTPRINT?"Footprint":"Heatmap")+" · "+selected,15,false);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        Button close=smallControl("Выйти");top.addView(close);close.setOnClickListener(v->dialog.dismiss());
        MicrostructureChart target=new MicrostructureChart(this,mode);target.setTag("expanded-microstructure");
        if(mode==MicrostructureChart.Mode.HEATMAP){target.preferredHeatWindow(heatPreset);addHeatTools(content,target);}
        content.addView(target,new LinearLayout.LayoutParams(-1,0,1));
        microDialog=dialog;expandedMicro=target;
        dialog.setContentView(content);dialog.setOnDismissListener(d->{if(microDialog==dialog){microDialog=null;expandedMicro=null;}});
        dialog.show();Window window=dialog.getWindow();if(window!=null)window.setLayout(-1,-1);
        target.update(lastView,dark,lastChartEvidence);render();
    }
    private void updateLivePanels(Engine.View view,com.enaclee.enaverse.data.ChartEvidence evidence){
        if(liveFootprint!=null)liveFootprint.update(view,dark,evidence);
        if(liveHeatmap!=null)liveHeatmap.update(view,dark,evidence);
        if(expandedMicro!=null)expandedMicro.update(view,dark,evidence);
    }
    private void compactChartControl(Button b){if(full)b.setTextSize(12);}
    private void toolbar(LinearLayout parent){
        intervalRow=horizontal();intervals.clear();for(int sec:ChartSeries.INTERVALS){Button b=btn(MarketChart.label(sec));compactChartControl(b);intervals.put(sec,b);style(b,sec==interval);b.setOnClickListener(v->setInterval(sec));addButton(intervalRow,b);}horizontalScroll(parent,intervalRow);
        if(full)return;
        LinearLayout row=horizontal();Button layer=btn("График"),minus=btn("−"),plus=btn("+"),screen=btn("На весь экран");
        layer.setOnClickListener(v->layerDialog());minus.setOnClickListener(v->chart.zoom(.75f));plus.setOnClickListener(v->chart.zoom(1.33f));screen.setOnClickListener(v->toggleFull());
        for(Button b:Arrays.asList(layer,minus,plus,screen))compactChartControl(b);
        addButton(row,layer);addButton(row,minus);addButton(row,plus);addButton(row,screen);horizontalScroll(parent,row);
    }
    private void build(){
        
        layoutRevision++;exportSpace=null;studyButtons.clear();panels.clear();navigation.clear();chartPanel=null;workspaceScroll=null;marketFacts=marketUnknown=historyIntro=marketLinks=sessionContext=null;sessionButton=null;pulse=null;analytics.clear();liveFootprint=liveHeatmap=null;pulseSummary=null;footprint=null;fullInfo=null;
        windowMode();sourceKey="";assets.clear();sources.clear();scalpCard=null;scalpInfo=null;
        root=column();root.setBackgroundColor(bg());root.setPadding(dp(pageInset()),dp(DesignSystem.S),dp(pageInset()),dp(DesignSystem.L));
        if(full){
            ScrollView fullScroll=new ScrollView(this);fullScroll.setFillViewport(true);fullScroll.setVerticalScrollBarEnabled(false);fullScroll.addView(root);setContentView(fullScroll);protectInsets(root,true);
            LinearLayout header=column(),top=horizontal();root.addView(header);header.addView(top);
            price=text(selected,DesignSystem.TITLE,false);price.setMaxLines(2);price.setEllipsize(android.text.TextUtils.TruncateAt.END);top.addView(price,new LinearLayout.LayoutParams(0,-2,1));
            Button layer=btn("График"),minus=btn("−"),plus=btn("+"),exit=btn("Выйти");
            LinearLayout actions=horizontal();for(Button button:Arrays.asList(layer,minus,plus,exit)){compactChartControl(button);addButton(actions,button);}
            HorizontalScrollView actionScroll=scroller(actions);top.addView(actionScroll,new LinearLayout.LayoutParams(-2,-2));
            final TextView fullPrice=price;
            top.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                boolean stack=(r-l)<dp(440)||getResources().getConfiguration().fontScale>1.3f;
                int wanted=stack?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL;
                if(top.getOrientation()!=wanted){top.setOrientation(wanted);fullPrice.setLayoutParams(stack?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));actionScroll.setLayoutParams(new LinearLayout.LayoutParams(stack?-1:-2,-2));}
            });
            layer.setOnClickListener(v->layerDialog());minus.setOnClickListener(v->chart.zoom(.75f));plus.setOnClickListener(v->chart.zoom(1.33f));exit.setOnClickListener(v->toggleFull());
            LinearLayout timeAndCalc=horizontal();header.addView(timeAndCalc);LinearLayout times=column();timeAndCalc.addView(times,new LinearLayout.LayoutParams(0,-2,1));toolbar(times);
            Button lower=smallControl("Расчёты ↓");timeAndCalc.addView(lower);
            chart=new MarketChart(this);chart.onDrawn(this::recordEndpoint);chart.update(null,dark);chart.setTag("market-chart");chart.setContentDescription("График рынка; касание — свеча; масштаб двумя пальцами; двойное касание — к текущей цене");
            chart.expanded(true);chart.interval(interval);chart.restoreViewport(savedAnchor,savedBars,savedSelection);chart.restorePriceScale(savedPriceScale);chart.restoreManualPrice(savedPriceCenter,savedPriceExtent);syncChartMode();chart.onSelection(this::render);
            LinearLayout plot=horizontal();root.addView(plot,new LinearLayout.LayoutParams(-1,dp(260)));plot.addView(chart,new LinearLayout.LayoutParams(0,-1,1));addStudyRail(plot);
            fullInfo=text("",DesignSystem.BODY,false);fullInfo.setPadding(dp(DesignSystem.S),dp(DesignSystem.M),dp(DesignSystem.S),dp(DesignSystem.M));fullInfo.setBackground(shape(surface(),border(),DesignSystem.CARD_RADIUS));section(root,fullInfo,-2);
            Button upper=btn("↑ К графику");compactChartControl(upper);root.addView(upper);
            marketLinks=cardBody("Связи рынков");
            addExecutionPanel(root);
            lower.setOnClickListener(v->fullScroll.smoothScrollTo(0,fullInfo.getTop()));upper.setOnClickListener(v->fullScroll.smoothScrollTo(0,0));
            final MarketChart expandedChart=chart;final LinearLayout expandedRoot=root;
            Runnable resize=()->{
                if(chart!=expandedChart||!full)return;
                int h=Math.max(dp(120),fullScroll.getHeight()-expandedRoot.getPaddingTop()-expandedRoot.getPaddingBottom()-header.getHeight());
                ViewGroup.LayoutParams lp=plot.getLayoutParams();if(h>0&&lp.height!=h){lp.height=h;plot.setLayoutParams(lp);}
            };
            fullScroll.addOnLayoutChangeListener((v,l,t,r,bot,ol,ot,or,ob)->resize.run());header.addOnLayoutChangeListener((v,l,t,r,bot,ol,ot,or,ob)->resize.run());fullScroll.post(resize);
            return;}
        LinearLayout content=root,shell=column();shell.setBackgroundColor(bg());setContentView(shell);
        protectInsets(shell,false);
        LinearLayout title=horizontal();title.setPadding(dp(pageInset()),dp(DesignSystem.XS),dp(pageInset()),dp(DesignSystem.XS));TextView name=text("enaverse",DesignSystem.BRAND,false);name.setTypeface(null,Typeface.BOLD);title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        workspaceTitle=text(workspace.label,DesignSystem.CAPTION,true);workspaceTitle.setPadding(dp(DesignSystem.S),0,dp(DesignSystem.S),0);title.addView(workspaceTitle);Button menu=btn("⋯");menu.setContentDescription("Настройки");menu.setOnClickListener(v->selectWorkspace(Workspace.SETTINGS));title.addView(menu);shell.addView(title);
        workspaceScroll=new ScrollView(this);workspaceScroll.setFillViewport(true);workspaceScroll.setBackgroundColor(bg());workspaceScroll.addView(content);shell.addView(workspaceScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=horizontal();nav.setPadding(dp(pageInset()),dp(DesignSystem.XS),dp(pageInset()),dp(DesignSystem.XS));nav.setBackgroundColor(surface());
        for(Workspace w:new Workspace[]{Workspace.MARKET,Workspace.EXPORT,Workspace.SETTINGS}){
            Button button=btn(w.label);button.setTextSize(12);button.setContentDescription(w.label);button.setId(View.generateViewId());navigation.put(w,button);
            button.setOnClickListener(v->selectWorkspace(w));LinearLayout.LayoutParams navParams=new LinearLayout.LayoutParams(0,-2,1);if(w!=Workspace.SETTINGS)navParams.rightMargin=dp(DesignSystem.XS);nav.addView(button,navParams);
        }shell.addView(nav);
        shell.requestApplyInsets();
        root=content;marketHeader=column();content.addView(marketHeader);root=marketHeader;
        LinearLayout state=horizontal();root.addView(state);status=text("Подключение…",12,true);state.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        run=btn("Запустить анализ");run.setOnClickListener(v->{if(service!=null&&service.active())stopSession();else startSession();});state.addView(run);
        assetRow=horizontal();for(Market m:Market.activeDefaults()){if(!m.category.equals("linear"))continue;String a=m.asset;Button b=btn(a);assets.put(a,b);b.setOnClickListener(v->choose(m.id));addButton(assetRow,b);}horizontalScroll(root,assetRow);
        sourceRow=horizontal();horizontalScroll(root,sourceRow);
        sessionButton=btn("Сессии");sessionButton.setContentDescription("Торговые сессии и ликвидность");sessionButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);sessionButton.setOnClickListener(v->showSessions());section(root,sessionButton,-2);
        sessionContext=text("",DesignSystem.CAPTION,true);root.addView(sessionContext);root=content;
        chartPanel=column();chartPanel.setTag("panel-CHART");content.addView(chartPanel);root=chartPanel;
        LinearLayout quote=horizontal();price=text("—",DesignSystem.PRICE,false);price.setTypeface(null,Typeface.BOLD);quote.addView(price,new LinearLayout.LayoutParams(0,-2,1));quoteNote=text("Нет котировки",DesignSystem.CAPTION,true);quoteNote.setMaxWidth(dp(Math.max(100,widthDp()/3)));quoteNote.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);quote.addView(quoteNote);section(root,quote,-2);
        marketFacts=text("Ожидание данных",14,false);marketUnknown=text("",12,true);
        toolbar(root);
        chart=new MarketChart(this);chart.onDrawn(this::recordEndpoint);chart.update(null,dark);chart.setTag("market-chart");chart.setContentDescription("График рынка; масштаб двумя пальцами; двойное касание — к текущей цене");chart.interval(interval);chart.restoreViewport(savedAnchor,savedBars,savedSelection);chart.restorePriceScale(savedPriceScale);chart.restoreManualPrice(savedPriceCenter,savedPriceExtent);syncChartMode();chart.onSelection(this::render);section(root,chart,DesignSystem.portraitChartHeight(widthDp(),getResources().getConfiguration().screenHeightDp));

        scalpInfo=text("Ожидание свежих данных",DesignSystem.BODY,false);LinearLayout quick=card("Скальпинг · 1 минута");quick.addView(scalpInfo);
        Button explain=smallControl("Как идёт обучение");
        explain.setOnClickListener(v->{
            Engine.View view=lastView;
            String detail=view!=null&&view.market.id.equals(selected)?MarketPresentation.autoScalp(view,System.currentTimeMillis()):"Сначала запустите анализ на минутном графике.";
            dialog().setTitle("Обучение · "+selected).setMessage(
                "Приложение проверяет цену через 15, 30 и 60 секунд. В статистику ошибок входят готовые оценки. Обучение использует и завершённые учебные примеры.\n\n"+
                "Чем меньше средняя ошибка, тем лучше. Для сравнения берётся вариант, при котором цена не меняется. 1 б.п. = 0,01 %.\n\n"+
                "Когда направление не подтверждено, важнее разброс цен. Время до закрытия свечи и горизонт оценки от текущей цены могут различаться.\n\n"+detail)
                .setNeutralButton("Все рынки",(d,which)->showAllLearning())
                .setPositiveButton("Закрыть",null).show();
        });
        quick.addView(explain);
        marketLinks=cardBody("Связи рынков");
        addExecutionPanel(root);
        LinearLayout facts=card("Наблюдаемое состояние");facts.addView(marketFacts);facts.addView(marketUnknown);
        pulseSummary=text("Нет наблюдавшихся сделок.",13,true);root.addView(pulseSummary);
        footprint=text("",12,true);root.addView(footprint);

        root=panel(content,Workspace.EXPORT);
        LinearLayout export=card("Экспорт для проверки");
        exportNote=text("В архив войдут история, ошибки прогнозов и диагностика всех рынков. Анализ остановится. Отправьте ZIP вручную после проверки.",13,true);export.addView(exportNote);
        exportSpace=text("Оценка размера архива…",12,true);export.addView(exportSpace);
        zipButton=btn("Сохранить ZIP");style(zipButton,true);zipButton.setContentDescription("Сохранить ZIP");zipButton.setOnClickListener(v->chooseZip());export.addView(zipButton);
        root=panel(content,Workspace.SETTINGS);
        theme=btn(dark?"Светлая тема":"Тёмная тема");theme.setOnClickListener(v->{saveViewport();dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();build();render();});section(root,theme,-2);
        LinearLayout updates=card("Обновление приложения");
        updateStatus=text("Установлено: "+AppUpdater.installedName(this),13,true);updates.addView(updateStatus);
        updateButton=btn("Проверить обновления");updateButton.setOnClickListener(v->checkUpdate());if(BuildConfig.APPLICATION_ID.equals("com.enaclee.enaverse"))updates.addView(updateButton);else updates.addView(text("Тестовая Studio установлена отдельно. История прежней версии остаётся в ней и автоматически не переносится.",12,true));
        maintenanceStatus=text("",12,true);root.addView(maintenanceStatus);
        root=panels.get(Workspace.SETTINGS);
        LinearLayout diagnostics=card("Диагностика");diagToggle=btn(showDiag?"Свернуть":"Показать технические данные");diagnostics.addView(diagToggle);
        Button about=btn("О приложении");about.setOnClickListener(v->dialog().setTitle("О приложении").setMessage(BuildIdentity.report()).setPositiveButton("Закрыть",null).show());diagnostics.addView(about);
        Button copy=btn("Копировать диагностику");
        copy.setOnClickListener(v->{
            Engine current=engine();copy.setEnabled(false);
            snapshots.execute(()->{
                try{
                    String message=current==null?BuildIdentity.report()+"\nАнализ остановлен":current.diagnostics(System.currentTimeMillis());
                    ui.post(()->{
                        if(!visible||isDestroyed()||current!=engine())return;
                        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENACORE",message));
                        Toast.makeText(this,"Диагностика скопирована",Toast.LENGTH_SHORT).show();
                    });
                }catch(RuntimeException failure){
                    ui.post(()->{if(visible)Toast.makeText(this,"Не удалось получить диагностику",Toast.LENGTH_SHORT).show();});
                }finally{ui.post(()->copy.setEnabled(true));}
            });
        });diagnostics.addView(copy);
        diag=text("",12,true);diag.setVisibility(showDiag?View.VISIBLE:View.GONE);diagnostics.addView(diag);diagToggle.setOnClickListener(v->{showDiag=!showDiag;diag.setVisibility(showDiag?View.VISIBLE:View.GONE);diagToggle.setText(showDiag?"Свернуть":"Показать технические данные");render();});
        root=content;applyWorkspace();populateSources(Market.activeDefaults(),selected);
    }
    private void compareMarkets(){
        Engine e=engine();if(e==null){Toast.makeText(this,"Запусти анализ для синхронного сравнения.",Toast.LENGTH_LONG).show();return;}
        final String first=selected;List<String> ids=new ArrayList<>();for(Market m:e.markets())if(!first.equals(m.id))ids.add(m.id);
        dialog().setTitle("Сравнить с "+first).setItems(ids.toArray(new String[0]),(d,n)->{
            final String second=ids.get(n);snapshots.execute(()->{try{List<Engine.QuoteObservation> pair=e.observeQuotes(first,second);String report=MarketPresentation.comparison(pair.get(0),pair.get(1));ui.post(()->{if(!isDestroyed()&&visible)dialog().setTitle("Синхронное наблюдение").setMessage(report).setPositiveButton("Закрыть",null).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
        }).setNegativeButton("Отмена",null).show();
    }
    private void captureObservation(){
        Engine e=engine();if(e==null){Toast.makeText(this,"Запусти анализ, чтобы сохранить наблюдение.",Toast.LENGTH_LONG).show();return;}
        final String id=selected;snapshots.execute(()->{try{org.json.JSONObject observed=MarketPresentation.observation(e.observeQuotes(id,null).get(0));ui.post(()->{if(isDestroyed()||!visible)return;EditText note=new EditText(this);note.setHint("Что заметил на рынке?");note.setMaxLines(5);note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(com.enaclee.enaverse.data.ObservationNotes.MAX_NOTE)});
            dialog().setTitle("Заметка · "+id).setMessage("Снимок "+java.time.Instant.ofEpochMilli(observed.optLong("captured"))+"\n"+observed.optString("state")+"\nЭто личное наблюдение, не доказательство модели.").setView(note).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{
                final String value=note.getText().toString();Context app=getApplicationContext();snapshots.execute(()->{String error=null;try{com.enaclee.enaverse.data.ObservationNotes.save(app,observed,value);}catch(Exception ex){error=ex.getMessage();}final String result=error;ui.post(()->{if(!isDestroyed())Toast.makeText(this,result==null?"Наблюдение сохранено":result,Toast.LENGTH_LONG).show();});});
            }).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
    }
    private void showObservations(){
        try{org.json.JSONArray a=com.enaclee.enaverse.data.ObservationNotes.read(this);ScrollView scroll=new ScrollView(this);LinearLayout list=column();list.setPadding(dp(16),dp(10),dp(16),dp(10));list.setBackgroundColor(bg());scroll.addView(list);
            list.addView(text("Локальные личные наблюдения · "+a.length()+"/"+com.enaclee.enaverse.data.ObservationNotes.MAX+"\nНе входят в обучение или резервную копию рынка. Экспортируются отдельно.",13,true));
            for(int i=a.length()-1;i>=0;i--){org.json.JSONObject r=a.getJSONObject(i),o=r.getJSONObject("observation");list.addView(text(o.getString("market")+" · "+java.time.Instant.ofEpochMilli(o.getLong("captured")),14,false));list.addView(text(r.getString("note"),14,false));Button details=btn("Снимок источника");details.setOnClickListener(v->dialog().setTitle("Наблюдение").setMessage(o.toString()).setPositiveButton("Закрыть",null).show());list.addView(details);}
            org.json.JSONObject export=new org.json.JSONObject().put("kind","user-observations-v1").put("rows",a);dialog().setTitle("Наблюдения").setView(scroll).setNeutralButton("Экспорт JSON",(d,w)->exportHistoryPage(export)).setPositiveButton("Закрыть",null).show();
        }catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private LinearLayout panel(LinearLayout parent,Workspace w){LinearLayout l=column();l.setTag("panel-"+w.name());parent.addView(l);panels.put(w,l);return l;}
    private void populateSources(List<Market> markets,String id){
        if(sourceRow==null||full)return;
        Market active=null;for(Market m:markets)if(m.id.equals(id)){active=m;break;}
        if(active==null)return;String asset=active.asset;StringBuilder key=new StringBuilder(asset);for(Market m:markets)if(m.asset.equals(asset))key.append("|").append(m.id);
        if(!key.toString().equals(sourceKey)){sourceKey=key.toString();sourceRow.removeAllViews();sources.clear();for(Market m:markets)if(m.asset.equals(asset)){Button b=btn(m.symbol+" · "+(m.category.equals("spot")?"спот":"фьючерс"));b.setOnClickListener(v->choose(m.id));sources.put(m.id,b);addButton(sourceRow,b);}}
        for(Map.Entry<String,Button> e:assets.entrySet())style(e.getValue(),e.getKey().equals(asset));for(Map.Entry<String,Button> e:sources.entrySet())style(e.getValue(),e.getKey().equals(id));
    }
    private void showAllLearning(){
        Engine source=engine();
        if(source==null){Toast.makeText(this,"Сначала запустите анализ",Toast.LENGTH_SHORT).show();return;}
        snapshots.execute(()->{
            String table;
            try{table=MarketPresentation.progressTable(source.learningProgress(),System.currentTimeMillis());}
            catch(org.json.JSONException|RuntimeException ex){table="Нет сводки текущего сеанса";}
            String report=table;
            ui.post(()->{if(visible&&!isDestroyed()&&source==engine())dialog().setTitle("Обучение по рынкам")
                .setMessage(report).setPositiveButton("Закрыть",null).show();});
        });
    }
    private void refreshExportSpace(){
        TextView target=exportSpace;
        if(target==null||workspace!=Workspace.EXPORT||snapshots.isShutdown())return;
        Context application=getApplicationContext();
        target.setText("Оценка размера архива…");
        snapshots.execute(()->{
            String result;
            try{result=com.enaclee.enaverse.data.ResearchZip.estimate(application);}
            catch(RuntimeException unavailable){result="Не удалось оценить размер архива";}
            String value=result;
            ui.post(()->{if(!isDestroyed()&&target==exportSpace)target.setText(value);});
        });
    }
    private void applyWorkspace(){
        syncBack();
        if(full)return;refreshExportSpace();workspaceTitle.setText(workspace==Workspace.HISTORY||workspace==Workspace.RESEARCH?"Экспорт":workspace.label);
        if(marketHeader!=null)marketHeader.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        if(chartPanel!=null)chartPanel.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,LinearLayout> e:panels.entrySet())e.getValue().setVisibility(e.getKey()==workspace?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,Button> e:navigation.entrySet())style(e.getValue(),e.getKey()==workspace||e.getKey()==Workspace.EXPORT&&(workspace==Workspace.HISTORY||workspace==Workspace.RESEARCH));
        if(historyIntro!=null)set(historyIntro,archiveSelection()+"\nОпубликованные точки и наблюдаемые причины отсутствия прогноза — раздельно.");
    }
    private void selectWorkspace(Workspace w){
        workspace=w==Workspace.HISTORY||w==Workspace.RESEARCH?Workspace.EXPORT:w;layoutRevision++;
        scalpMode=interval==60;
        getPreferences(MODE_PRIVATE).edit().putString("workspace",w.name()).putBoolean("cscalp",scalpMode).apply();syncChartMode();applyWorkspace();if(workspaceScroll!=null)workspaceScroll.scrollTo(0,0);render();
    }
    private String historyMarket="";
    private String archiveSelection(){return historyMarket.isEmpty()?selected:historyMarket;}
    private void archiveMarkets(String after){
        final Context app=getApplicationContext();Engine e=engine();snapshots.execute(()->{try{org.json.JSONObject r;if(e!=null)r=e.archivedMarkets(after,50);else try(Store store=new Store(app)){r=store.archivedMarkets(after,50);}org.json.JSONArray rows=r.getJSONArray("markets");List<String> names=new ArrayList<>();for(int i=0;i<rows.length();i++)names.add(rows.getString(i));if(r.getBoolean("has_more"))names.add("Следующая страница");ui.post(()->{if(isDestroyed()||!visible)return;dialog().setTitle("Архивные рынки").setItems(names.toArray(new String[0]),(d,n)->{if(n==rows.length()){archiveMarkets(r.optString("next_after"));return;}historyMarket=names.get(n);set(historyIntro,"Архив: "+historyMarket+" · отдельно от live");}).setNeutralButton("Текущий рынок",(d,n)->{historyMarket="";applyWorkspace();}).setNegativeButton("Закрыть",null).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
    }
    private void historyQuality(){final String id=archiveSelection();final Context app=getApplicationContext();boolean ok=AnalysisService.maintain(service,()->{long end=System.currentTimeMillis()/MIN*MIN;try(Store store=new Store(app)){String r=store.historyCoverage(id,end-7*1440*MIN,end);ui.post(()->{if(!isDestroyed())dialog().setTitle("Качество M1 · "+id).setMessage(r).setPositiveButton("Закрыть",null).show();});}},error->{if(error!=null&&!isDestroyed())Toast.makeText(this,error,Toast.LENGTH_LONG).show();});if(!ok)Toast.makeText(this,"Останови анализ для проверки архива.",Toast.LENGTH_LONG).show();}
    private ArrayAdapter<String> historyAdapter(String[] labels){return new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,labels){@Override public View getView(int p,View old,android.view.ViewGroup parent){TextView v=text(getItem(p),15,false);v.setPadding(dp(6),dp(10),dp(6),dp(10));return v;}@Override public View getDropDownView(int p,View old,android.view.ViewGroup parent){TextView v=text(getItem(p),15,false);v.setBackgroundColor(surface());v.setPadding(dp(12),dp(12),dp(12),dp(12));return v;}};}
    private void attemptHistoryDialog(){
        final String id=archiveSelection();
        LinearLayout form=column();form.setPadding(dp(20),dp(10),dp(20),dp(10));form.setBackgroundColor(bg());
        ScrollView scroll=new ScrollView(this);scroll.addView(form);
        form.addView(text("Модель",14,false));Spinner family=new Spinner(this);family.setAdapter(historyAdapter(new String[]{"Все семейства","Forecast","CScalp"}));form.addView(family);
        form.addView(text("Период",14,false));Spinner period=new Spinner(this);period.setAdapter(historyAdapter(new String[]{"1 сутки","3 суток","7 суток"}));period.setSelection(2);form.addView(period);
        form.addView(text("Сборка",14,false));Spinner builds=new Spinner(this);builds.setAdapter(historyAdapter(new String[]{"Все сборки","Текущая сборка","Неизвестная версия","Точная SHA"}));form.addView(builds);
        EditText buildSha=new EditText(this);buildSha.setSingleLine(true);buildSha.setTextColor(fg());buildSha.setHintTextColor(muted());buildSha.setHint("40 символов SHA");buildSha.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});buildSha.setVisibility(View.GONE);form.addView(buildSha);
        builds.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long itemId){buildSha.setVisibility(pos==3?View.VISIBLE:View.GONE);buildSha.setError(null);}
            @Override public void onNothingSelected(android.widget.AdapterView<?> p){buildSha.setVisibility(View.GONE);}
        });
        form.addView(text("Статус",14,false));Spinner statuses=new Spinner(this);statuses.setAdapter(historyAdapter(new String[]{"Не опубликовано","Все статусы","Опубликовано","Точная причина"}));form.addView(statuses);
        EditText reason=new EditText(this);reason.setTextColor(fg());reason.setHintTextColor(muted());reason.setSingleLine(true);reason.setHint("QUOTE_UNAVAILABLE");reason.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(80)});reason.setVisibility(View.GONE);form.addView(reason);
        statuses.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long itemId){reason.setVisibility(pos==3?View.VISIBLE:View.GONE);reason.setError(null);}
            @Override public void onNothingSelected(android.widget.AdapterView<?> p){reason.setVisibility(View.GONE);}
        });
        form.addView(text("Одна минута может содержать несколько статусов. Пропущенные записи не означают отказ модели. Это не статистика точности.",12,false));
        AlertDialog dialog=dialog().setTitle("Статусы · "+id).setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Открыть",null).create();dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int pos=statuses.getSelectedItemPosition();String filter=pos==0?"NOT_PUBLISHED":pos==1?"":pos==2?"PUBLISHED":reason.getText().toString().trim().toUpperCase(Locale.ROOT);
            if(pos==3&&(!filter.matches("[A-Z0-9_]{1,80}")||"NOT_PUBLISHED".equals(filter))){reason.setError("Введи точный код причины");return;}
            if(historyBusy){Toast.makeText(this,"Предыдущий запрос ещё выполняется",Toast.LENGTH_SHORT).show();return;}
            int buildPosition=builds.getSelectedItemPosition();String build=buildPosition==0?"":buildPosition==1?BuildConfig.SOURCE_SHA:buildPosition==2?"UNKNOWN":buildSha.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(buildPosition==3&&!build.matches("[0-9a-f]{40}")){buildSha.setError("Нужны 40 шестнадцатеричных символов");return;}
            loadAttemptHistory(id,new String[]{"","FORECAST","CSCALP"}[family.getSelectedItemPosition()],new int[]{1,3,7}[period.getSelectedItemPosition()],build,filter,System.currentTimeMillis());dialog.dismiss();
        });
    }
    private void loadAttemptHistory(String id,String family,int days,String build,String filter,long asOf){
        if(historyBusy||isDestroyed())return;historyBusy=true;Engine e=engine();Context app=getApplicationContext();
        snapshots.execute(()->{
            org.json.JSONObject result=null;String error=null;
            try{if(e!=null)result=e.attemptHistory(id,family,days,build,filter,asOf);else try(ModelAttemptJournal j=new ModelAttemptJournal(app,ModelAttemptJournal.NAME)){result=j.statusHistory(id,family,days,build,filter,asOf);}}catch(Exception ex){error=ex.getClass().getSimpleName()+": "+ex.getMessage();}
            final org.json.JSONObject page=result;final String failure=error;
            ui.post(()->{historyBusy=false;if(isDestroyed()||!visible||workspace!=Workspace.HISTORY)return;if(failure!=null){dialog().setMessage(failure).setPositiveButton("Закрыть",null).show();return;}showAttemptHistory(page);});
        });
    }
    private void showAttemptHistory(org.json.JSONObject p){
        ScrollView scroll=new ScrollView(this);LinearLayout list=column();list.setPadding(dp(16),dp(8),dp(16),dp(8));list.setBackgroundColor(bg());scroll.addView(list);
        list.addView(text(p.optString("market")+" · "+java.time.Instant.ofEpochMilli(p.optLong("as_of"))+"\nНаблюдаемых статусов: "+p.optLong("total_observed_status_rows")+"\nЭто не число прогнозов, отказов за все минуты или показатель точности.",14,true));
        org.json.JSONArray summary=p.optJSONArray("summary"),rows=p.optJSONArray("rows");
        if(rows.length()==0)list.addView(text("Нет записей по фильтру. Причина отсутствия записей неизвестна.",14,false));
        for(int i=0;i<summary.length();i++){org.json.JSONObject r=summary.optJSONObject(i);list.addView(text(attemptLabel(r.optString("status"))+" · "+r.optLong("count")+"\n"+r.optString("status"),13,false));}
        if(p.optBoolean("summary_truncated"))list.addView(text("Показано 50 наиболее частых статусов.",12,false));
        list.addView(text("Последние "+rows.length()+" записей"+(p.optBoolean("details_truncated")?" (выборка ограничена)":""),14,true));
        for(int i=0;i<rows.length();i++){org.json.JSONObject r=rows.optJSONObject(i);Button item=btn(java.time.Instant.ofEpochMilli(r.optLong("observed"))+"\n"+r.optString("family")+" · "+attemptLabel(r.optString("status")));item.setOnClickListener(v->dialog().setTitle("Запись статуса · UTC").setMessage(r.toString()).setPositiveButton("Закрыть",null).show());list.addView(item);}
        dialog().setTitle("Причины и статусы").setView(scroll).setNeutralButton("Экспорт JSON",(d,w)->exportHistoryPage(p)).setPositiveButton("Закрыть",null).show();
    }
    private static String attemptLabel(String code){switch(code){case "PUBLISHED":return "Опубликован исследовательский прогноз";case "QUOTE_UNAVAILABLE":return "Нет свежей котировки";case "INSTRUMENT_BLOCKED":return "Источник не готов";case "PROVENANCE_UNAVAILABLE":return "Нет подтверждённого происхождения входов";case "ORIGIN_CHANGED":return "Начальная свеча изменилась";case "CALCULATION_NO_RESULT":return "Нет результата расчёта";case "JOURNAL_REJECTED":return "Журнал отклонил публикацию";default:return code;}}
    private void historyDialog(){
        final String requestedMarket=archiveSelection();
        LinearLayout form=column();form.setPadding(dp(20),dp(10),dp(20),dp(10));form.setBackgroundColor(bg());
        ScrollView filters=new ScrollView(this);filters.setFillViewport(true);filters.addView(form);
        form.addView(text("Модель",14,false));Spinner family=new Spinner(this);family.setAdapter(historyAdapter(new String[]{"Forecast","CScalp Own","CScalp Peer"}));form.addView(family);
        form.addView(text("Горизонт прогноза",14,false));Spinner horizon=new Spinner(this);horizon.setAdapter(historyAdapter(new String[]{"+1м","+2м","+3м","+4м","+5м"}));horizon.setSelection(modelHorizon-1);form.addView(horizon);
        form.addView(text("Период",14,false));Spinner period=new Spinner(this);period.setAdapter(historyAdapter(new String[]{"1 сутки","3 суток","7 суток"}));period.setSelection(2);form.addView(period);
        form.addView(text("Версия сборки",14,false));Spinner builds=new Spinner(this);builds.setAdapter(historyAdapter(new String[]{"Все версии","Текущая сборка","Неизвестная версия","Точная SHA"}));form.addView(builds);
        EditText sha=new EditText(this);sha.setSingleLine(true);sha.setTextColor(fg());sha.setHintTextColor(muted());sha.setHint("40 символов SHA");sha.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});form.addView(sha);
        sha.setVisibility(View.GONE);
        builds.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long itemId){sha.setVisibility(position==3?View.VISIBLE:View.GONE);sha.setError(null);}
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent){sha.setVisibility(View.GONE);}
        });
        AlertDialog dialog=dialog().setTitle("История · "+requestedMarket).setView(filters).setNegativeButton("Отмена",null).setPositiveButton("Открыть",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String build=builds.getSelectedItemPosition()==0?"":builds.getSelectedItemPosition()==1?BuildConfig.SOURCE_SHA:builds.getSelectedItemPosition()==2?"UNKNOWN":sha.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(builds.getSelectedItemPosition()==3&&!build.matches("[0-9a-f]{40}")){sha.setError("Нужна полная SHA сборки");sha.requestFocus();return;}
            if(historyBusy){Toast.makeText(this,"Предыдущий запрос ещё выполняется",Toast.LENGTH_SHORT).show();return;}
            loadHistory(requestedMarket,new String[]{"forecast-legacy","cscalp-knn-v1-own","cscalp-knn-v1-peer"}[family.getSelectedItemPosition()],horizon.getSelectedItemPosition()+1,new int[]{1,3,7}[period.getSelectedItemPosition()],build,0,System.currentTimeMillis());
            dialog.dismiss();
        });
    }
    private void loadHistory(String id,String model,int h,int days,String build,long before,long asOf){
        if(historyBusy||isDestroyed())return;historyBusy=true;Engine e=engine();Context app=getApplicationContext();
        snapshots.execute(()->{
            org.json.JSONObject result=null;String error=null;
            try{if(e!=null)result=e.historyPage(id,model,h,days,build,before,asOf);else try(Store store=new Store(app)){result=store.historyPage(id,model,h,days,build,before,asOf);}}catch(Exception ex){error=ex.getClass().getSimpleName()+": "+ex.getMessage();}
            final org.json.JSONObject page=result;final String failure=error;
            ui.post(()->{historyBusy=false;if(isDestroyed()||!visible)return;if(failure!=null){dialog().setMessage(failure).setPositiveButton("Закрыть",null).show();return;}showHistory(page,id,model,h,days,build,asOf);});
        });
    }
    private void showHistory(org.json.JSONObject p,String id,String model,int h,int days,String build,long asOf){
        ScrollView scroll=new ScrollView(this);LinearLayout list=column();list.setPadding(dp(16),dp(8),dp(16),dp(8));list.setBackgroundColor(bg());scroll.addView(list);
        list.addView(text(id+" · "+model+" · +"+h+"м\n"+days+" суток · "+(build.isEmpty()?"все версии":build)+"\nСнимок "+java.time.Instant.ofEpochMilli(asOf),14,false));
        org.json.JSONArray rows=p.optJSONArray("rows");
        list.addView(text("На этой странице оценено "+p.optInt("scored")+" из "+rows.length()+" опубликованных точек\nMAE модель / неизменная цена: "+p.optString("page_mae_bps")+" / "+p.optString("page_zero_mae_bps")+" лог. б.п.\nПокрытие: "+(p.isNull("page_coverage")?"—":pc(p.optDouble("page_coverage")))+" · не калибровка\nОтсутствующие публикации не учтены. При выборе всех сборок статистика смешанная.",13,true));
        if(rows.length()==0)list.addView(text("Нет записей по фильтру.",15,false));
        for(int i=0;i<rows.length();i++){org.json.JSONObject r=rows.optJSONObject(i);if(r==null)continue;LinearLayout item=column();item.setPadding(dp(10),dp(8),dp(10),dp(8));item.setBackground(shape(surface(),border(),8));
            item.addView(text(java.time.Instant.ofEpochMilli(r.optLong("origin"))+" · "+historyState(r.optString("state")),13,false));
            item.addView(text("Прогноз "+price(r.optDouble("median"))+" · факт "+price(r.optDouble("actual"))+"\nP10–P90 "+price(r.optDouble("low"))+" – "+price(r.optDouble("high"))+"\nBuild "+(r.isNull("build")?"неизвестен":r.optString("build")),12,true));
            Button details=btn("Данные и доказательства");details.setOnClickListener(v->dialog().setTitle("Запись · UTC").setMessage(r.toString()).setPositiveButton("Закрыть",null).show());item.addView(details);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);list.addView(item,lp);
        }
        AlertDialog.Builder d=dialog().setTitle("Опубликованные прогнозы").setView(scroll).setNegativeButton("Закрыть",null).setNeutralButton("Экспорт JSON",(x,w)->exportHistoryPage(p));
        if(p.optBoolean("more"))d.setPositiveButton("Ранее",(x,w)->loadHistory(id,model,h,days,build,p.optLong("next_before"),asOf));d.show();
    }
    private static String historyState(String s){switch(s){case "SCORED":return "Исход проверен";case "CONFLICT_QUARANTINED":return "Конфликт данных";case "NOT_DUE":return "Горизонт не завершён";case "UNRESOLVED":return "Нет исхода";case "UNKNOWN_OUTCOME_TIME":return "Время исхода неизвестно";case "OFF_GRID":return "Вне независимой сетки";case "ANCHOR_UNVERIFIED":return "Якорь не проверен";case "TARGET_UNVERIFIED":return "Исход не проверен";default:return s;}}
    private void exportHistoryPage(org.json.JSONObject p){
        try{
            File f=File.createTempFile("history-page-",".json",getCacheDir());try(OutputStream o=new FileOutputStream(f)){o.write(p.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            pendingHistoryFile=f.getName();Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"user-observations-v1".equals(p.optString("kind"))?"ENAVERSE-observations.json":"observed-model-status-v1".equals(p.optString("kind"))?"ENAVERSE-status-history.json":"ENAVERSE-history.json");startActivityForResult(create,EXPORT_HISTORY);
        }catch(Exception e){Toast.makeText(this,"Экспорт не подготовлен: "+e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void writeHistory(Uri uri,String name){
        if(name==null||!name.matches("history-page-[0-9]+\\.json"))return;
        Context app=getApplicationContext();snapshots.execute(()->{String error=null;File f=new File(app.getCacheDir(),name);try(InputStream in=new FileInputStream(f);OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){if(out==null||f.length()>1024*1024)throw new IOException("Файл недоступен");byte[] b=new byte[8192];for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);out.flush();}catch(Exception e){error=e.getMessage();}finally{f.delete();}final String result=error;ui.post(()->{if(!isDestroyed())Toast.makeText(this,result==null?"Страница сохранена":"Ошибка: "+result,Toast.LENGTH_LONG).show();});});
    }
    private void researchIndex(){
        final Context app=getApplicationContext();final String id=selected;final org.json.JSONArray[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(com.enaclee.enaverse.data.HypothesisJournal j=new com.enaclee.enaverse.data.HypothesisJournal(app);com.enaclee.enaverse.data.ModelLifecycle life=new com.enaclee.enaverse.data.ModelLifecycle(app)){org.json.JSONArray a=j.workspaceRows(id),b=life.workspaceRows(id);for(int i=0;i<b.length();i++)a.put(b.getJSONObject(i));report[0]=a;}},error->{if(!isDestroyed()){if(error==null)showResearchRows(id,report[0]);else dialog().setTitle("Исследования · "+id).setMessage(error).setPositiveButton("Закрыть",null).show();}});
        if(!ok)dialog().setMessage("Для чтения полного сохранённого реестра останови анализ. Рыночные данные сохраняются.").setPositiveButton("Закрыть",null).show();
    }
    private void showResearchRows(String id,org.json.JSONArray records){
        LinearLayout view=column();view.setPadding(dp(12),dp(8),dp(12),dp(8));view.setBackgroundColor(bg());EditText search=new EditText(this);search.setSingleLine(true);search.setTextColor(fg());search.setHintTextColor(muted());search.setHint("Поиск по гипотезе, модели, статусу");view.addView(search);
        ScrollView scroll=new ScrollView(this);LinearLayout list=column();scroll.addView(list);view.addView(scroll,new LinearLayout.LayoutParams(-1,dp(360)));
        Runnable refresh=()->{list.removeAllViews();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for(int i=0;i<records.length();i++){org.json.JSONObject r=records.optJSONObject(i);if(r==null||!r.toString().toLowerCase(Locale.ROOT).contains(q))continue;
                String kind=r.optString("kind"),state=r.optString("state");LinearLayout item=column();item.setPadding(dp(10),dp(8),dp(10),dp(8));item.setBackground(shape(surface(),border(),8));
                item.addView(text(("model".equals(kind)?"Ridge · модель":"Гипотезы · "+r.optString("scope"))+" · +"+r.optInt("horizon")+"м",15,false));item.addView(text(state+"\n"+java.time.Instant.ofEpochMilli(r.optLong("start"))+" — "+java.time.Instant.ofEpochMilli(r.optLong("end"))+"\n"+java.time.Instant.ofEpochMilli(r.optLong("created")),12,true));
                if(r.has("training")){for(String stage:new String[]{"training","oos","forward"}){org.json.JSONObject m=r.optJSONObject(stage);if(m!=null)item.addView(text(stage+" · "+m.optString("state")+" · n="+m.optInt("scored")+"/"+m.optInt("scheduled")+"\nMAE "+m.optString("mae")+" / "+m.optString("zero_mae")+" · покрытие "+m.optString("coverage"),13,false));}}
                org.json.JSONObject metrics=r.optJSONObject("metrics");if(metrics!=null)for(CandidateGenerator.Template t:CandidateGenerator.Template.values()){org.json.JSONObject m=metrics.optJSONObject(t.id());if(m!=null&&(q.isEmpty()||t.id().contains(q)||m.toString().toLowerCase(Locale.ROOT).contains(q)||state.toLowerCase(Locale.ROOT).contains(q)))item.addView(text(t.id()+" · "+m.optString("state")+"\nn="+m.optInt("scored")+" · MAE "+m.optString("mae_augmented")+" / "+m.optString("mae_base"),12,false));}
                Button detail=btn("Методика и доказательства");detail.setOnClickListener(v->{String detailText;try{detailText=r.toString(2);}catch(Exception ex){detailText=r.toString();}dialog().setTitle("Проверенная запись").setMessage(detailText).setPositiveButton("Закрыть",null).show();});item.addView(detail);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);list.addView(item,lp);
            }if(list.getChildCount()==0)list.addView(text("Нет результатов по запросу.",14,true));};
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){refresh.run();}public void afterTextChanged(android.text.Editable e){}});refresh.run();
        dialog().setTitle("Исследования · "+id).setView(view).setPositiveButton("Закрыть",null).show();
    }
    private void updateMessage(String message){if(!isDestroyed()){set(updateStatus,message);if(updateButton!=null)updateButton.setEnabled(!updating);}}
    private void checkUpdate(){
        if(updating)return;updating=true;updateMessage("Проверка GitHub Releases…");
        new Thread(()->{
            try{AppUpdater.Release release=AppUpdater.check(getApplicationContext());ui.post(()->{updating=false;if(isDestroyed())return;
                if(release==null){updateMessage("Нет опубликованной более новой подписанной версии.");return;}
                updateMessage("Доступна версия "+release.version);
                dialog().setTitle("Обновление ENAVERSE").setMessage("Скачать проверяемый APK напрямую? Рекомендуется заранее сохранить резервную копию. Android запросит подтверждение установки.").setNegativeButton("Отмена",null).setPositiveButton("Скачать",(d,w)->downloadUpdate(release)).show();
            });}catch(Exception e){ui.post(()->{updating=false;updateMessage("Не удалось проверить: "+e.getMessage());});}
        },"enaverse-update-check").start();
    }
    private void downloadUpdate(AppUpdater.Release release){
        if(updating)return;updating=true;updateMessage("Скачивание и проверка подписи APK…");
        new Thread(()->{try{File apk=AppUpdater.download(getApplicationContext(),release);ui.post(()->{updating=false;if(isDestroyed())return;pendingApk=apk;pendingRelease=release;updateMessage("APK проверен. Подтверди установку.");installUpdate();});}
        catch(Exception e){ui.post(()->{updating=false;updateMessage("Обновление отклонено: "+e.getMessage());});}},"enaverse-update-download").start();
    }
    private void installUpdate(){
        if(updating||pendingApk==null||!pendingApk.isFile()||pendingRelease==null)return;
        if(AnalysisService.maintenance()||service==null||service.active()){updateMessage("Останови анализ и заверши обслуживание перед установкой. Повтори проверку обновления.");return;}
        if(!getPackageManager().canRequestPackageInstalls()){
            dialog().setTitle("Разрешение установки").setMessage("Разреши ENAVERSE устанавливать обновления. Установка всегда требует твоего подтверждения.").setNegativeButton("Отмена",null).setPositiveButton("Открыть настройки",(d,w)->startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())),712)).show();return;
        }
        final File apk=pendingApk;final AppUpdater.Release release=pendingRelease;updating=true;updateMessage("Повторная проверка SHA-256 и подписи…");
        new Thread(()->{
            try{AppUpdater.verifyDownload(getApplicationContext(),apk,release);ui.post(()->{
                updating=false;if(isDestroyed())return;
                if(AnalysisService.maintenance()||service==null||service.active()){updateMessage("Установка отложена: анализ или обслуживание активны.");return;}
                try{
                    Uri uri=FileProvider.getUriForFile(this,getPackageName()+".updates",apk);
                    Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(i);updateMessage("APK проверен. Подтверди установку в Android.");
                }catch(Exception e){updateMessage("Установка недоступна: "+e.getMessage());}
            });}catch(Exception e){ui.post(()->{updating=false;updateMessage("Установка отклонена: "+e.getClass().getSimpleName());});}
        },"enaverse-update-recheck").start();
    }
    private void showFeatures(Button button){
        Engine e=engine();if(e==null){dialog().setTitle("Признаки").setMessage("Запусти анализ или используй Replay сохранённого датасета.").setPositiveButton("Закрыть",null).show();return;}
        String id=selected;button.setEnabled(false);
        snapshots.execute(()->{
            String report;boolean ok;try{report=e.features(id).report();ok=true;}catch(RuntimeException ex){report="Расчёт недоступен: "+ex.getClass().getSimpleName();ok=false;}
            final String result=report;final boolean success=ok;ui.post(()->{if(isDestroyed())return;button.setEnabled(true);if(engine()!=e||!selected.equals(id))return;dialog().setTitle(success?"Признаки · "+id:"Ошибка признаков").setMessage(result).setPositiveButton("Закрыть",null).show();});
        });
    }
    private void researchIntegrity(){
        final Context app=getApplicationContext();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            StringBuilder s=new StringBuilder();
            try(Store store=new Store(app)){s.append(store.researchIntegrity()).append("\n\n").append(store.cohortCapacity(System.currentTimeMillis()));}
            catch(java.io.IOException ex){s.append("PROVENANCE_REVIEW_REQUIRED: ").append(ex.getMessage());}
            try(com.enaclee.enaverse.data.HoldoutRegistry registry=new com.enaclee.enaverse.data.HoldoutRegistry(app,com.enaclee.enaverse.data.HoldoutRegistry.NAME)){s.append("\n\n").append(registry.history());}
            s.append("\n\nСвободно на устройстве: ").append(app.getFilesDir().getUsableSpace()/1048576).append(" МиБ. Физический размер БД и WAL не равен логическому бюджету.");
            report[0]=s.toString();
        },error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("Целостность исследований").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Research integrity",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void attemptReport(){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(ModelAttemptJournal j=new ModelAttemptJournal(app,ModelAttemptJournal.NAME)){report[0]=j.report(id,System.currentTimeMillis());}},
            error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("Происхождение прогнозов").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENAVERSE input audit",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void flowAblationDialog(){
        final String id=selected;final Context app=getApplicationContext();
        dialog().setTitle("Поток исполнений · "+id+" · горизонт").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(d,i)->{
            final int h=i+1;final long end=System.currentTimeMillis()/MIN*MIN,start=end-4320*MIN;final File datasets=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(app);try(Store store=new Store(app)){report[0]=store.freezeFlowStudy(id,start,end,h,datasets,reports);}},
                error->{if(!isDestroyed()){AlertDialog.Builder a=dialog().setTitle(error==null?"L07 · Trade imbalance":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)a.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Flow ablation",report[0])));a.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).setNegativeButton("Отмена",null).show();
    }
    private void multiMarketDialog(int mode){
        final String id=selected;final Context app=getApplicationContext();
        dialog().setTitle((mode==2?"Калибровка CScalp · ":mode==1?"CScalp v2 · ":"Многорыночный replay · ")+id).setMessage("Последние 72 часа фиксированного каталога. До 32 внешних окон, без TEST, без публикации прогнозов. Только локальные фактические данные; отсутствующие источники не заполняются. Останови анализ перед запуском.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать и проверить",(x,y)->{
            final long end=System.currentTimeMillis()/MIN*MIN,start=end-4320*MIN;final File dir=new File(getFilesDir(),"multi-market-research");final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(app);try(Store store=new Store(app)){com.enaclee.enaverse.core.MultiMarketStudy.Dataset ds=store.freezeMultiMarket(id,start,end);report[0]=mode==2?com.enaclee.enaverse.data.MultiMarketArchive.runScalpCalibration(dir,ds):mode==1?com.enaclee.enaverse.data.MultiMarketArchive.runScalpV2(dir,ds):com.enaclee.enaverse.data.MultiMarketArchive.run(dir,ds);}},
                error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle(error==null?"Многорыночный replay":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)d.setPositiveButton("Копировать",(a,b)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Multi-market replay",report[0])));d.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).show();
    }
    private void journalAudit(){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(Store store=new Store(app)){report[0]=store.journalValidation(id,System.currentTimeMillis());}},
            error->{if(!isDestroyed()){
                AlertDialog.Builder d=dialog().setTitle(error==null?"Проверка моделей · "+id:"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENAVERSE journal audit",report[0])));
                d.show();
            }});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void actualCohortDialog(){
        dialog().setTitle("Будущая проверка моделей")
            .setItems(new String[]{"Зарегистрировать","Статус","Зафиксировать итог / экспорт"},(d,i)->{
                if(i==0)dialog().setTitle("Когорта · "+selected).setMessage("Один неизменяемый локальный эксперимент: 14 суток, 672 окна с шагом 30 минут, горизонты 1–5 минут. Это длительный сбор, не гарантия достаточности данных. Старые зарегистрированные когорты не меняются. Останови анализ, зарегистрируй, затем запусти снова. CScalp должен оставаться выбран на этом рынке. Не обновляй сборку до окончания. Никаких сделок.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",(x,y)->actualCohortAction(0)).show();
                else actualCohortAction(i);
            }).setNegativeButton("Отмена",null).show();
    }
    private void actualCohortAction(int action){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(ActualModelCohort j=new ActualModelCohort(app,ActualModelCohort.NAME);Store store=new Store(app)){
            if(action==0)j.register(id);report[0]=action==2?j.seal(store):j.status()+"\n\n"+store.cohortCapacity(System.currentTimeMillis());
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("Будущая проверка моделей").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null&&action==2)d.setPositiveButton("Экспорт",(x,w)->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"ENAVERSE-actual-cohort.env");try{startActivityForResult(i,EXPORT_ACTUAL_COHORT);}catch(ActivityNotFoundException ex){set(maintenanceStatus,"Выбор файла недоступен");}});d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void exportActualCohort(Uri uri,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->exportActualCohort(uri,attempt+1),150);return;}
        if(isDestroyed())return;final Context app=getApplicationContext();
        boolean ok=AnalysisService.maintain(service,()->{
            byte[] expected;try(ActualModelCohort j=new ActualModelCohort(app,ActualModelCohort.NAME)){expected=j.exportEvidence();}
            try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Файл недоступен");out.write(expected);out.flush();}
            try(InputStream raw=app.getContentResolver().openInputStream(uri)){if(raw==null)throw new IOException("Проверка копии недоступна");try(InputStream in=new BufferedInputStream(raw)){for(byte b:expected)if(in.read()!=(b&255))throw new IOException("Копия отличается");if(in.read()!=-1)throw new IOException("Лишние данные");}}
        },error->{if(!isDestroyed())set(maintenanceStatus,error==null?"Экспорт доказательств проверен":"Ошибка экспорта: "+error);});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори экспорт.");
    }
    private void prospectiveDialog(){
        final String id=selected;final Context app=getApplicationContext();
        dialog().setTitle("Будущая проверка")
            .setMessage("Один неизменяемый локальный эксперимент: "+id+" · 24 часа · горизонт 5 минут. Останови анализ для регистрации, затем снова запусти. Никаких сделок. Изменение сборки остановит сбор. Итог доступен после окончания + 30 минут; не удаляй данные приложения.")
            .setNegativeButton("Отмена",null).setNeutralButton("Статус",(d,w)->prospectiveAction(app,id,false))
            .setPositiveButton("Зафиксировать",(d,w)->prospectiveAction(app,id,true)).show();
    }
    private void prospectiveAction(Context app,String id,boolean register){
        final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            try(ProspectiveJournal journal=new ProspectiveJournal(app,ProspectiveJournal.NAME)){
                if(register)journal.register(id);report[0]=journal.report();
            }
        },error->{if(!isDestroyed())dialog().setTitle(error==null?"Будущая проверка":"Проверка недоступна").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void prospectiveResult(){
        final Context app=getApplicationContext();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            try(Store store=new Store(app);ProspectiveJournal journal=new ProspectiveJournal(app,ProspectiveJournal.NAME)){report[0]=journal.seal(store);}
        },error->{if(!isDestroyed()){
            AlertDialog.Builder d=dialog().setTitle(error==null?"Итог будущей проверки":"Итог недоступен").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Экспорт",(x,w)->{
                Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"ENAVERSE-prospective.env");
                try{startActivityForResult(i,EXPORT_PROSPECTIVE);}catch(ActivityNotFoundException ex){set(maintenanceStatus,"Выбор файла недоступен");}
            });d.show();
        }});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void exportProspective(Uri uri,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->exportProspective(uri,attempt+1),150);return;}
        if(isDestroyed())return;final Context app=getApplicationContext();
        boolean ok=AnalysisService.maintain(service,()->{
            byte[] expected;try(ProspectiveJournal j=new ProspectiveJournal(app,ProspectiveJournal.NAME)){expected=j.exportEvidence();}
            try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Файл недоступен");out.write(expected);out.flush();}
            try(InputStream in=app.getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Проверка копии недоступна");
                for(byte b:expected)if(in.read()!=(b&255))throw new IOException("Экспорт не подтверждён: копия отличается");
                if(in.read()!=-1)throw new IOException("Экспорт не подтверждён: лишние данные");
            }
        },error->{if(!isDestroyed())set(maintenanceStatus,error==null?"Экспорт доказательств проверен":"Ошибка экспорта: "+error);});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори экспорт.");
    }
    private File datasetDirectory(){return new File(getFilesDir(),"research-datasets");}
    private void chooseDataset(){
        if(service==null||service.active()||AnalysisService.maintenance()){set(maintenanceStatus,"Сначала останови анализ.");return;}
        final String id=selected;LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        EditText days=new EditText(this);days.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);days.setText("14");days.setHint("Дней: 1–14");form.addView(days);
        EditText until=new EditText(this);until.setSingleLine(true);until.setText(java.time.Instant.ofEpochMilli(System.currentTimeMillis()/MIN*MIN).toString());until.setHint("Конец диапазона UTC");form.addView(until);
        EditText lookback=new EditText(this);lookback.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);lookback.setText("60");lookback.setHint("Lookback минут");form.addView(lookback);
        EditText horizon=new EditText(this);horizon.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);horizon.setText("5");horizon.setHint("Горизонт: 1–5");form.addView(horizon);
        EditText delay=new EditText(this);delay.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);delay.setText("5000");delay.setHint("Задержка решения, мс (0–30000)");form.addView(delay);
        AlertDialog dialog=dialog().setTitle("Датасет "+id).setMessage("Любой сохранённый диапазон 1–14 суток до указанной UTC-минуты. Разделение 60/20/20 по времени, embargo = горизонт, входы и исходы не пересекают границы. Локальная доступность; старые данные могут дать 0 пригодных примеров.").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int n,l,h,ms;try{n=Integer.parseInt(days.getText().toString());l=Integer.parseInt(lookback.getText().toString());h=Integer.parseInt(horizon.getText().toString());ms=Integer.parseInt(delay.getText().toString());if(ms<0||ms>30000||n<1||n>14||l<1||l>4500||h<1||h>5||n*1440/5<l+2*h)throw new NumberFormatException();}catch(NumberFormatException e){days.setError("Проверь диапазон и длину разделов");return;}
            long end;try{end=java.time.Instant.parse(until.getText().toString().trim()).toEpochMilli();if(end%MIN!=0||end>System.currentTimeMillis()||end<=n*1440L*MIN)throw new IllegalArgumentException();}catch(RuntimeException e){until.setError("Нужна прошедшая точная UTC-минута");return;}
            long start=end-n*1440L*MIN,train=start+n*1440L*3/5*MIN,validation=start+n*1440L*4/5*MIN;
            dialog.dismiss();freezeDataset(id,start,end,train,validation,l,h,ms);
        }));dialog.show();
    }
    private void freezeDataset(String id,long start,long end,long train,long validation,int lookback,int horizon,int delay){
        final File dir=datasetDirectory();final String[] report={null};final Context app=getApplicationContext();
        boolean ok=AnalysisService.maintain(service,()->{
            try(Store store=new Store(app)){
                ResearchDataset ds=store.freezeDataset(id,start,end,train,validation,lookback,horizon,horizon,delay);
                File f=DatasetArchive.save(dir,ds);DatasetArchive.Verified v=DatasetArchive.open(dir,f.getName());
                report[0]=v.dataset.report()+"\nSHA-256: "+v.sha256;
            }
        },error->{if(!isDestroyed())dialog().setTitle(error==null?"Датасет сохранён":"Датасет не сохранён").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void browseDatasets(){
        if(service==null||service.active()||AnalysisService.maintenance()){set(maintenanceStatus,"Сначала останови анализ.");return;}
        final File dir=datasetDirectory();File[] entries=dir.listFiles((d,n)->n.matches("dataset-[0-9a-f]{64}\\.end"));
        if(entries==null||entries.length==0){dialog().setTitle("Датасеты").setMessage("Сохранённых датасетов нет.").setPositiveButton("Закрыть",null).show();return;}
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed());String[] names=new String[Math.min(entries.length,128)];for(int i=0;i<names.length;i++)names[i]=entries[i].getName();
        dialog().setTitle("Датасеты").setItems(names,(d,i)->{
            final String[] report={null};boolean ok=AnalysisService.maintain(service,()->{DatasetArchive.Verified v=DatasetArchive.open(dir,names[i]);report[0]=v.dataset.report()+"\nSHA-256: "+v.sha256;},error->{if(!isDestroyed()){
                AlertDialog.Builder dialog=dialog().setTitle(error==null?"Датасет проверен":"Ошибка датасета").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null);
                if(error==null)dialog.setNeutralButton("Replay",(x,w)->chooseDatasetFrame(names[i])).setNegativeButton("Исследования",(x,w)->chooseDatasetStudy(names[i])).setPositiveButton("Экспорт .end",(x,w)->chooseDatasetExport(names[i]));dialog.show();
            }});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).setNegativeButton("Закрыть",null).show();
    }
    private void chooseDatasetExport(String name){
        if(pendingDatasetName!=null)return;
        dialog().setTitle("Сохранить датасет").setMessage("Локальная копия неизменяемого датасета .end с проверкой SHA-256. Содержит публичные рыночные данные, включая зарезервированный TEST. Не публикуй файл: право на распространение не подтверждено. Исследования выполняются в приложении.")
            .setNegativeButton("Отмена",null).setPositiveButton("Выбрать файл",(d,w)->{
                pendingDatasetName=name;
                try{startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name),EXPORT_DATASET);}
                catch(ActivityNotFoundException e){pendingDatasetName=null;Toast.makeText(this,"Выбор файла недоступен",Toast.LENGTH_LONG).show();}
            }).show();
    }
    private void exportDataset(Uri uri,String name){
        final Context app=getApplicationContext();final File dir=datasetDirectory();
        snapshots.execute(()->{
            String result;
            try{
                String expected;
                try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Файл недоступен");expected=DatasetArchive.exportVerified(dir,name,out);
                }
                try(InputStream in=app.getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("Проверка копии недоступна");DatasetArchive.verifyExport(in,expected);
                }
                result="Копия повторно прочитана и проверена.\nSHA-256: "+expected;
            }catch(Exception ex){result="Экспорт не подтверждён: "+ex.getClass().getSimpleName()+": "+ex.getMessage()+"\nИсходный датасет сохранён. Не используй непроверенную копию.";}
            final String message=result;ui.post(()->{if(!isDestroyed())dialog().setTitle("Экспорт датасета").setMessage(message).setPositiveButton("Закрыть",null).show();});
        });
    }
    private void lifecycleDialog(){
        dialog().setTitle("L10 · "+selected).setItems(new String[]{"Обучить фиксированный Ridge · 14 суток","Зарегистрировать будущую проверку · 14 суток","Запечатать будущую проверку","Последний итог / drift","Реестр кандидатов","Допуск production","Проверить отдельное OOS-окно · 12 суток","Назначить исследовательский champion","Вернуть предыдущий исследовательский champion","Исполнить готовое переобучение","Память исследований / L06 drift","L14 · Воспроизводимость модели"},(d,i)->{
            if(i==0||i==1||i==5||i==6||i==7||i==8||i==11)dialog().setTitle("Горизонт").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(x,h)->{if(i==7||i==8)dialog().setTitle("Изменить только исследовательскую версию?").setMessage("Только после проверки сохранённых доказательств. Рабочие прогнозы и торговые операции не изменяются.").setNegativeButton("Отмена",null).setPositiveButton("Подтверждаю",(a,b)->runLifecycle(null,i,h+1)).show();else runLifecycle(null,i,h+1);}).show();else runLifecycle(null,i,1);
        }).setNegativeButton("Отмена",null).show();
    }
    private void runLifecycle(String name,int mode,int h){
        final Context app=getApplicationContext();final String market=selected;final File datasets=datasetDirectory();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            if(mode==0||mode==1||mode==2||mode==6||mode==7||mode==8||mode==9||mode==11)DeviceBudget.requireNormalResearch(app);
            try(com.enaclee.enaverse.data.ModelLifecycle life=new com.enaclee.enaverse.data.ModelLifecycle(app)){
            if(mode==11){
                report[0]=life.verifyLatestTraining(datasets,market,h);return;
            }
            life.recoverInterrupted();
            if(mode==4){report[0]=life.history(market);return;}
            if(mode==10){report[0]=com.enaclee.enaverse.data.ResearchMemoryAgent.report(app,market);return;}
            if(mode==5){report[0]=life.promotionStatus(market,h);return;}
            if(mode==3){report[0]=life.latestForward(market);return;}
            if(mode==1){report[0]=life.register(market,h);return;}
            if(mode==7||mode==8){long rev=life.champion(market,h).revision;report[0]=mode==7?life.selectResearchChampion(market,h,rev,true):life.rollbackResearchChampion(market,h,rev,true);return;}
            try(Store store=new Store(app)){
                if(mode==2){report[0]=life.seal(store);return;}
                if(mode==6){report[0]=life.qualify(store,market,h);return;}
                if(mode==9){report[0]=life.executeRetrain(store,datasets,market);return;}
                DatasetArchive.Verified v;
                if(name!=null)v=DatasetArchive.open(datasets,name);
                else{
                    long end=System.currentTimeMillis()/MIN*MIN,start=end-20160*MIN,train=start+12096*MIN,val=start+16128*MIN;
                    ResearchDataset ds=store.freezeDataset(market,start,end,train,val,6,h,h,30000);
                    File f=DatasetArchive.save(datasets,ds);v=DatasetArchive.open(datasets,f.getName());
                }
                try(com.enaclee.enaverse.data.HoldoutRegistry held=new com.enaclee.enaverse.data.HoldoutRegistry(app,com.enaclee.enaverse.data.HoldoutRegistry.NAME)){held.requireUnused(v.dataset.market,v.dataset.start,v.dataset.validationEnd);}
                report[0]=life.train(v);
            }
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("L10 · Модели").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Lifecycle",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void hypothesisDialog(){
        dialog().setTitle("L09 · Исследования · "+selected).setItems(new String[]{"Свечи и объёмы · 72ч","Связанный рынок · 72ч","Архив исполнений · 72ч","Исполнить ожидающую повторную проверку","Журнал заданий","Последний проверенный результат"},(d,i)->{
            if(i>=3)runHypothesis(null,i,1);else dialog().setTitle("Горизонт исследования").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(x,h)->runHypothesis(null,i,h+1)).show();
        }).setNegativeButton("Отмена",null).show();
    }
    private void runHypothesis(String name,int mode,int h){
        final Context app=getApplicationContext();final String market=selected;final File datasets=datasetDirectory(),multi=new File(getFilesDir(),"hypothesis-multi");final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{if(mode<4)DeviceBudget.requireNormalResearch(app);try(com.enaclee.enaverse.data.HypothesisJournal jobs=new com.enaclee.enaverse.data.HypothesisJournal(app)){
            jobs.recoverInterrupted();
            if(mode==4){report[0]=jobs.history(market);return;}
            if(mode==5){report[0]=jobs.latest(market);return;}
            if(name!=null){report[0]=com.enaclee.enaverse.data.HypothesisWorker.saved(app,jobs,DatasetArchive.open(datasets,name),mode==3);return;}
            long now=System.currentTimeMillis(),end=now/MIN*MIN;String scope=mode==1?"MULTI":mode==2?"FLOW":"SINGLE";int horizon=h;
            if(mode==3){com.enaclee.enaverse.data.HypothesisJournal.Pending p=jobs.pending(market);if(!com.enaclee.enaverse.data.HypothesisWorker.ready(p,end,now))throw new IllegalStateException("Нет готового повторного задания: проверь новое окно и cooldown");scope=p.scope;horizon=p.horizon;}
            try(Store store=new Store(app)){report[0]=com.enaclee.enaverse.data.HypothesisWorker.fresh(app,store,jobs,market,scope,horizon,end,datasets,multi,mode==3);}
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("L09 · Исследования").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Hypothesis research",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void chooseDatasetStudy(String name){
        dialog().setTitle("Исследования датасета")
            .setItems(new String[]{"Режимы рынка","Независимый валидатор · TRAIN/VALIDATION","Walk-forward · независимая проверка","Однократный исторический TEST","Реестр использованных TEST","L07 · Ridge / библиотека моделей","L07 · Forecast v2 / режимы","L07 · Регрессии / ablation","L07 · Волатильность / диапазон","L08 · Калибровка и неопределённость","L08 · Forecast v2 / интервалы","L08 · Регрессии / интервалы","L09 · Поиск закономерностей","L09 · Повторная проверка","L10 · Фиксированное обучение кандидата"},(d,i)->{
                if(i==0)studyRegimes(name);else if(i==1)validateDataset(name);else if(i==2)walkForward(name);else if(i==3)holdout(name,false);else if(i==4)holdout(name,true);else if(i==12)runHypothesis(name,0,1);else if(i==13)runHypothesis(name,3,1);else if(i==14)runLifecycle(name,0,1);else modelLibraryStudy(name,i-5);
            }).setNegativeButton("Отмена",null).show();
    }
    private void holdout(String name,boolean history){
        Runnable run=()->{
            final Context app=getApplicationContext();final File dir=datasetDirectory();final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{if(!history)DeviceBudget.requireNormalResearch(app);try(com.enaclee.enaverse.data.HoldoutRegistry registry=new com.enaclee.enaverse.data.HoldoutRegistry(app,com.enaclee.enaverse.data.HoldoutRegistry.NAME)){report[0]=history?registry.history():registry.run(DatasetArchive.open(dir,name));}},
                error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("Исторический TEST").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Holdout",report[0])));d.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        };
        if(history)run.run();else dialog().setTitle("Использовать TEST один раз?").setMessage("Это не слепой OOS: архив ранее доступен через Replay. Фиксируется один кандидат до оценки. Пересекающиеся TEST этого рынка, включая другие горизонты, блокируются. При сбое после регистрации повторный расчёт запрещён. Никаких сделок.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",(x,w)->run.run()).show();
    }
    private void modelLibraryStudy(String name,int mode){
        final File dir=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=mode==6?com.enaclee.enaverse.data.WalkForwardArchive.runRegressionCalibration(reports,v):mode==5?com.enaclee.enaverse.data.WalkForwardArchive.runRegimeCalibration(reports,v):mode==4?com.enaclee.enaverse.data.WalkForwardArchive.runCalibration(reports,v):mode==3?com.enaclee.enaverse.data.WalkForwardArchive.runVolatilityRange(reports,v):mode==2?com.enaclee.enaverse.data.WalkForwardArchive.runRegressions(reports,v):mode==1?com.enaclee.enaverse.data.WalkForwardArchive.runForecastV2(reports,v):com.enaclee.enaverse.data.WalkForwardArchive.runModels(reports,v);},
            error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle(error==null?(mode>=4?"L08 · Калибровка":mode==3?"L07 · Волатильность / диапазон":mode==2?"L07 · Регрессии":mode==1?"L07 · Forecast v2":"L07 · Ridge"):"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("L07 Ridge",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void walkForward(String name){
        final File dir=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=com.enaclee.enaverse.data.WalkForwardArchive.run(reports,v);},
            error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle(error==null?"Walk-forward":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Walk-forward",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void validateDataset(String name){
        final File dir=datasetDirectory();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            DeviceBudget.requireNormalResearch(getApplicationContext());
            DatasetArchive.Verified v=DatasetArchive.open(dir,name);
            report[0]=IndependentValidation.report(v.dataset,v.sha256);
        },error->{if(!isDestroyed())new AlertDialog.Builder(this)
            .setTitle(error==null?"Независимый валидатор":"Валидация недоступна")
            .setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void studyRegimes(String name){
        final File dir=datasetDirectory();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=RegimeStudy.report(v.dataset,v.sha256);},error->{if(!isDestroyed())dialog().setTitle(error==null?"Режимы · исследование":"Исследование недоступно").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void chooseDatasetFrame(String name){
        EditText at=new EditText(this);at.setSingleLine(true);at.setHint("2026-12-01T12:00:00Z");
        AlertDialog dialog=dialog().setTitle("Момент решения UTC").setMessage("ISO-8601, точная граница минуты, внутри разрешённого раздела. Задержка решения берётся из манифеста. Будущий исход не показывается.").setView(at).setNegativeButton("Отмена",null).setPositiveButton("Replay",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            long origin;try{origin=java.time.Instant.parse(at.getText().toString().trim()).toEpochMilli();if(origin%MIN!=0)throw new IllegalArgumentException();}catch(RuntimeException e){at.setError("Нужна точная UTC-минута");return;}
            dialog.dismiss();final File dir=datasetDirectory();final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->report[0]=DatasetArchive.open(dir,name).dataset.frameReport(origin),error->{if(!isDestroyed())dialog().setTitle(error==null?"Исторический вход":"Replay недоступен").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }));dialog.show();
    }
    private File captureDirectory(){return new File(getFilesDir(),"event-captures");}
    private void chooseCapture(){
        if(service==null||service.active()||AnalysisService.maintenance()){set(captureStatus,"Сначала останови анализ.");return;}
        File[] entries=captureDirectory().listFiles((dir,name)->name.matches("capture-[A-Za-z0-9_-]{1,80}\\.enc"));
        if(entries==null||entries.length==0){dialog().setTitle("Архив событий").setMessage("Записей пока нет.").setPositiveButton("Закрыть",null).show();return;}
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        String[] labels=new String[Math.min(entries.length,512)];
        for(int i=0;i<labels.length;i++)labels[i]=entries[i].getName()+" · "+entries[i].length()+" байт";
        dialog().setTitle("Архив событий ("+labels.length+" из "+entries.length+")").setItems(labels,(d,i)->verifyCapture(entries[i].getName())).setNegativeButton("Закрыть",null).show();
    }
    private void verifyCapture(String name){
        final EventCaptureReader.Summary[] summary={null};final File dir=captureDirectory();
        boolean ok=AnalysisService.maintain(service,()->summary[0]=EventCaptureReader.verifyFile(dir,name),error->{
            if(isDestroyed())return;
            if(error!=null){dialog().setTitle("Запись не подтверждена").setMessage(error+"\nФайл сохранён без изменений.").setPositiveButton("Закрыть",null).show();return;}
            dialog().setTitle("Запись проверена").setMessage(summary[0].report()).setNegativeButton("Закрыть",null).setNeutralButton("Replay",(d,w)->chooseReplay(name,summary[0].lastFrameSequence)).setPositiveButton("Экспорт",(d,w)->{
                pendingCaptureName=name;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name);
                try{startActivityForResult(i,EXPORT_CAPTURE);}catch(ActivityNotFoundException e){pendingCaptureName=null;set(captureStatus,"Выбор файла недоступен");}
            }).show();
        });
        if(!ok)set(captureStatus,"Останови анализ и повтори проверку.");
    }
    private void chooseReplay(String name,long lastFrame){
        if(lastFrame<=0){dialog().setTitle("Replay").setMessage("В записи нет рыночных сообщений.").setPositiveButton("Закрыть",null).show();return;}
        EditText seq=new EditText(this);seq.setSingleLine(true);seq.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);seq.setText(Long.toString(lastFrame));
        AlertDialog dialog=dialog().setTitle("Исторический префикс").setMessage("Номер сохранённого события (1–"+lastFrame+"). По умолчанию последнее рыночное сообщение. Пропущенные записи не воспроизводятся.").setView(seq).setNegativeButton("Отмена",null).setPositiveButton("Воспроизвести",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            long n;try{n=Long.parseLong(seq.getText().toString());if(n<1||n>lastFrame)throw new NumberFormatException();}catch(NumberFormatException e){seq.setError("Номер вне диапазона");return;}
            dialog.dismiss();replayCapture(name,n);
        }));dialog.show();
    }
    private void replayCapture(String name,long sequence){
        final EventReplay.Result[] result={null};final File dir=captureDirectory();
        boolean ok=AnalysisService.maintain(service,()->result[0]=EventReplay.replayFile(dir,name,sequence),error->{
            if(!isDestroyed())dialog().setTitle(error==null?"Историческое состояние":"Replay недоступен").setMessage(error==null?result[0].report():error).setPositiveButton("Закрыть",null).show();
        });
        if(!ok)set(captureStatus,"Останови анализ и повтори Replay.");
    }
    private void exportCapture(Uri uri,String name,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->exportCapture(uri,name,attempt+1),150);return;}
        if(isDestroyed())return;
        final Context app=getApplicationContext();final File dir=captureDirectory();
        boolean ok=AnalysisService.maintain(service,()->{
            File f=EventCaptureReader.resolve(dir,name);
            // Reverify after document picker; the private completed file has no writer.
            EventCaptureReader.Summary expected=EventCaptureReader.verifyFile(dir,name);
            try(InputStream in=new FileInputStream(f);OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException("Файл недоступен");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);out.flush();
            }
            try(InputStream in=app.getContentResolver().openInputStream(uri)){
                if(in==null)throw new IOException("Проверка копии недоступна");
                EventCaptureReader.Summary actual=EventCaptureReader.verify(in);
                if(!expected.sha256.equals(actual.sha256)||expected.bytes!=actual.bytes)throw new IOException("Копия не совпадает с исходной записью");
            }
        },error->{if(!isDestroyed())dialog().setTitle(error==null?"Запись экспортирована":"Ошибка экспорта").setMessage(error==null?"Копия повторно прочитана и проверена. Исходный файл сохранён.":"Экспорт не подтверждён: "+error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(captureStatus,"Останови анализ и повтори экспорт.");
    }
    private void chooseZip(){
        if(service==null||AnalysisService.maintenance()){Toast.makeText(this,"Ядро занято или ещё подключается.",Toast.LENGTH_LONG).show();return;}
        if(Build.VERSION.SDK_INT>=29){writeZip(null,selected,0);return;}
        pendingZipMarket=selected;
        Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"ENAVERSE-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+".zip");
        try{startActivityForResult(i,EXPORT_ZIP);}catch(ActivityNotFoundException ex){pendingZipMarket=null;Toast.makeText(this,"Выбор папки недоступен",Toast.LENGTH_LONG).show();}
    }
    private void writeZip(Uri uri,String market,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->writeZip(uri,market,attempt+1),150);return;}
        if(isDestroyed())return;final Context app=getApplicationContext();Engine running=engine();
        String session=running==null?"":running.sessionId();
        final String snapshot=!session.isEmpty()&&session.equals(lastSnapshotSession)&&lastMarketSnapshot.startsWith(market+"\n")?
            "Последний показ на экране. Итог сеанса в session-review.json.\nСеанс "+session+"\nВозраст при запросе ZIP, мс "+(System.currentTimeMillis()-lastSnapshotAt)+"\n"+lastMarketSnapshot:
            "В этом сеансе нет подтверждённого снимка экрана выбранного рынка.";
        final String[] report={null};boolean ok=AnalysisService.stopAndMaintain(service,()->report[0]=uri==null?com.enaclee.enaverse.data.ResearchZip.exportDownloads(app,market,snapshot,session):com.enaclee.enaverse.data.ResearchZip.export(app,uri,market,snapshot,session),error->{if(!isDestroyed()){set(exportNote,error==null?"ZIP сохранён и проверен. Анализ остановлен.":"Не удалось сохранить ZIP: "+error);if(zipButton!=null)zipButton.setEnabled(true);refreshExportSpace();dialog().setTitle(error==null?"ZIP сохранён":"Ошибка экспорта").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();render();}});
        if(!ok)Toast.makeText(this,"Ядро занято, повтори после завершения операции.",Toast.LENGTH_LONG).show();
        else{set(exportNote,"Останавливаем анализ и сохраняем ZIP…");if(zipButton!=null)zipButton.setEnabled(false);}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request==EXPORT_ZIP){String market=pendingZipMarket;pendingZipMarket=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&market!=null)writeZip(data.getData(),market,0);return;}if(request==EXPORT_DATASET){String name=pendingDatasetName;pendingDatasetName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportDataset(data.getData(),name);return;}if(request==EXPORT_HISTORY){String name=pendingHistoryFile;pendingHistoryFile=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeHistory(data.getData(),name);else if(name!=null&&name.matches("history-page-[0-9]+\\.json"))new File(getCacheDir(),name).delete();return;}if(request==EXPORT_ACTUAL_COHORT){if(result==RESULT_OK&&data!=null&&data.getData()!=null)exportActualCohort(data.getData(),0);return;}if(request==EXPORT_PROSPECTIVE){if(result==RESULT_OK&&data!=null&&data.getData()!=null)exportProspective(data.getData(),0);return;}if(request==EXPORT_CAPTURE){String name=pendingCaptureName;pendingCaptureName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportCapture(data.getData(),name,0);return;}if(request==712){if(getPackageManager().canRequestPackageInstalls())installUpdate();else updateMessage("Разрешение не предоставлено");return;}
    }
    private void startSession(){startSession(null);}
    private void startSession(String captureMarket){startSession(captureMarket,null);}
    private void startSession(String captureMarket,String archiveMarket){if(!visible||AnalysisService.maintenance()||service!=null&&service.active())return;if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},701);try{Intent i=new Intent(this,AnalysisService.class);if(captureMarket!=null)i.putExtra(AnalysisService.CAPTURE_MARKET,captureMarket);if(archiveMarket!=null)i.putExtra(AnalysisService.ARCHIVE_MARKET,archiveMarket);startForegroundService(i);set(status,"Запуск анализа…");}catch(RuntimeException e){set(status,"Не удалось запустить: "+e.getMessage());}}
    private void stopSession(){startService(new Intent(this,AnalysisService.class).setAction(AnalysisService.STOP));}
    private void requestRender(){if(!visible||!pending.compareAndSet(false,true))return;ui.postDelayed(()->{pending.set(false);if(visible)render();},250);}
    private static String f(double d){return Double.isFinite(d)?String.format(Locale.US,"%.6g",d):"—";}
    private static String pc(double d){return Double.isFinite(d)?String.format(Locale.US,"%.1f%%",100*d):"—";}
    private static String price(double d){return !Double.isFinite(d)?"—":String.format(Locale.US,d>=100?"%,.2f":d>=1?"%.4f":"%.6f",d);}
    private static String time(long t){return new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(t));}
    private static String state(String s){switch(s){
        case "BASELINE_NOT_BEATEN":return "Нет преимущества над базовым прогнозом";
        case "CURRENT_REGIME_NOT_VALIDATED":return "Текущий режим не прошёл проверку";
        case "MISSING_ALIGNED_CONTEXT":return "Не хватает синхронных данных рынков";
        case "INSUFFICIENT_HISTORY":return "Недостаточно исторических окон";
        case "INSUFFICIENT_HOLDOUT":return "Недостаточно отдельных проверочных окон";
        case "INSUFFICIENT_MATCHES":return "Недостаточное покрытие проверочной выборки";
        case "INSUFFICIENT_REGIME_TRAIN":return "Мало примеров текущего режима в обучении";
        case "NUMERIC_RANGE":return "Траектория за пределами допустимых чисел";
        case "MISSING_CONTEXT":return "Неполная последовательность последних свечей";
        case "HISTORICAL_REFERENCE_ONLY":return "Исторические аналоги — не прогноз";
        case "HISTORICAL_SCREEN_PASSED":return "Историческая проверка пройдена; запись прогноза ещё не подтверждена";
        case "NO_HISTORY":return "Нет истории";
        case "STALE_HISTORY":case "NOT_CURRENT_OR_NOT_JOURNALED":return "Данные или прогноз устарели";
        case "WAITING_FOR_PROSPECTIVE_JOURNAL":return "Ожидание записи прогноза";
        case "SHADOW_HISTORICAL_SCREEN":return "Историческая проверка пройдена";
        case "CLOSE_ABOVE_30M_HIGH":return "Закрытие выше максимума 30 мин";
        case "CLOSE_BELOW_30M_LOW":return "Закрытие ниже минимума 30 мин";
        case "UPPER_WICK_REJECTION":return "Отбой от верхней границы";
        case "LOWER_WICK_REJECTION":return "Отбой от нижней границы";
        case "INSIDE_RANGE":return "Внутри диапазона";
        case "BREAKOUT_CANDIDATE":return "Возможный пробой";
        case "ACCEPTED_BREAKOUT":return "Пробой подтверждён";
        case "RETEST_TOUCHED":return "Касание на ретесте";
        case "RETEST_HELD":return "Ретест удержан";
        case "FAILED_BREAKOUT":return "Пробой не удержан";
        case "BREAKOUT_NOT_CONFIRMED":return "Пробой не подтверждён";
        default:return s;
    }}
    private String candleDetail(Engine.View v,boolean shortOnly){
        long t=chart.selectedMinute();if(t<0)return "Коснись свечи, чтобы увидеть её цену и сделки.";
        ChartSeries.Candle chosen=null;for(ChartSeries.Candle b:v.chartCandles)if(b.t==t){chosen=b;break;}if(chosen==null)return "Свеча вне доступной истории";
        String head=time(t)+" · O "+price(chosen.o)+" / H "+price(chosen.h)+"\nL "+price(chosen.l)+" / C "+price(chosen.c)+(chosen.partial?" · неполная":"");
        if(interval==60&&scalpMode)head+=MarketPresentation.candleEvents(v,t,shortOnly?3:12);
        if(shortOnly)return head;
        if(interval!=60)return head+"\nFootprint по ценовым зонам доступен на 1м. Метки сделок на графике сохраняют исходное время.";
        com.enaclee.enaverse.data.ChartEvidence archive=lastChartEvidence!=null&&v.market.id.equals(lastChartEvidence.market)?lastChartEvidence:null;
        com.enaclee.enaverse.ui.ChartViewport.Time window=new com.enaclee.enaverse.ui.ChartViewport.Time(t,t,t,MIN,8,0,100);
        com.enaclee.enaverse.ui.FootprintModel.Frame frame=com.enaclee.enaverse.ui.FootprintModel.capturePro(v.flow,archive,v.tape,window,chart.footprintGroupTicks());
        List<com.enaclee.enaverse.ui.FootprintModel.Cell> cells=new ArrayList<>();
        for(com.enaclee.enaverse.ui.FootprintModel.Cell cell:frame.cells)if(cell.minute==t)cells.add(cell);
        if(cells.isEmpty())return head+"\nНет наблюдавшихся ценовых зон.";
        double buy=0,sell=0;for(com.enaclee.enaverse.ui.FootprintModel.Cell cell:cells){buy+=cell.buy;sell+=cell.sell;}
        boolean archived=cells.get(0).archived,partial=cells.get(0).partial;
        StringBuilder s=new StringBuilder(head).append("\n").append(archived?"Архив":"Текущая сессия").append(" · ").append(partial?"неполные зоны":"сверенные зоны").append(cells.get(0).tickBased?" · биржевые тики":" · лог-зоны").append("\nСумма зон: покупки ").append(f(buy)).append(" / продажи ").append(f(sell)).append(" price×qty\nDelta зон ").append(f(buy-sell)).append("\nЦентр зоны | Покупки | Продажи\n");
        cells.sort((x,y)->Double.compare(y.buy+y.sell,x.buy+x.sell));int total=cells.size();cells=new ArrayList<>(cells.subList(0,Math.min(12,total)));cells.sort((x,y)->Double.compare(y.center,x.center));
        if(total>cells.size())s.append("Показано ").append(cells.size()).append(" из ").append(total).append(" зон по объёму.\n");
        for(com.enaclee.enaverse.ui.FootprintModel.Cell cell:cells)s.append(price(cell.center)).append(" | ").append(f(cell.buy)).append(" | ").append(f(cell.sell)).append("\n");
        if(!archived)for(OrderFlow.Candle row:v.flow)if(row.t==t)for(OrderFlow.Marker q:row.markers)s.append(q.buy?"Покупка ":"Продажа ").append(f(q.notional)).append(" @ ").append(price(q.price)).append(" · ").append(time(q.time)).append("\n");
        return s.toString();
    }
    private static String fallback(String id){return "linear:BTCUSDT";}
    private void showSessions(){
        long now=System.currentTimeMillis();MarketSessions.State s=MarketSessions.at(now);
        StringBuilder body=new StringBuilder(s.context()).append("\n\n").append(s.nextLabel(java.time.ZoneId.systemDefault())).append("\n\nОриентировочные деловые часы по местному времени центра:\n");
        for(MarketSessions.Centre c:MarketSessions.Centre.values())body.append(c.label).append(": ").append(String.format(Locale.US,"%02d:00–%02d:00",c.open,c.close)).append(" · ").append(c.zone).append("\n");
        body.append("\nПн–пт; летнее время учитывается автоматически. Праздники и торговые перерывы биржи не учтены. Сессии не меняют расчёт прогноза.");
        dialog().setTitle(s.title()).setMessage(body.toString()).setPositiveButton("Закрыть",null).show();
    }
    private void updateSessions(){
        long now=System.currentTimeMillis();MarketSessions.State s=MarketSessions.at(now);
        if(sessionButton!=null)sessionButton.setText("Сессии · "+s.title());
        String observed="";
        if(lastView!=null&&selected.equals(lastView.market.id)&&lastView.livePressure!=null&&now>=lastView.livePressure.at&&now-lastView.livePressure.at<=2000&&lastView.quote!=null&&lastView.quote.fresh(now,android.os.SystemClock.elapsedRealtime())){
            LivePressure.Result p=lastView.livePressure;
            if(Double.isFinite(p.spreadBps))observed=String.format(Locale.US,"\nСпред %.2f б.п. · %d сделок / 5с",p.spreadBps,p.trades5);
        }
        String context=s.active.contains(MarketSessions.Centre.LONDON)&&s.active.contains(MarketSessions.Centre.NEW_YORK)?"Перекрытие Европы и США · возможен рост активности":s.active.isEmpty()?"Между сессиями · ликвидность проверяй по данным":"Деловая активность · подробнее по нажатию";
        set(sessionContext,context+observed);
    }
    private void requestChartEvidence(Engine e,String id){
        long now=System.currentTimeMillis();EvidenceSnapshot cache=evidenceSnapshot;com.enaclee.enaverse.data.ChartEvidence old=cache==null?null:cache.evidence;
        if(cache!=null&&cache.owner.equals(e.sessionId())&&old!=null&&id.equals(old.market)&&now>=old.readAt&&now-old.readAt<15000)return;
        if(!evidenceBusy.compareAndSet(false,true))return;
        long epoch=evidenceEpoch;
        snapshots.execute(()->{try{com.enaclee.enaverse.data.ChartEvidence result=e.chartEvidence(id,System.currentTimeMillis(),true);
            String owner=e.sessionId();ui.post(()->{if(visible&&epoch==evidenceEpoch&&engine()==e&&selected.equals(id))evidenceSnapshot=new EvidenceSnapshot(owner,result);});
        }catch(RuntimeException ignored){/* Archive failure does not invalidate the independent live snapshot. */}
        finally{evidenceBusy.set(false);ui.post(this::requestRender);}});
    }
    private void render(){
        updateSessions();
        if(captureStatus!=null&&service!=null)set(captureStatus,service.captureReport());
        if(archiveStatus!=null&&service!=null)set(archiveStatus,service.archiveReport());
        Engine e=engine();if(e!=listening){detach();listening=e;if(e!=null)e.listen(this::requestRender);}
        if(!full){String label=service!=null&&service.active()?"Остановить анализ":"Запустить анализ";set(run,label);run.setEnabled(service!=null&&!AnalysisService.maintenance());}
        if(zipButton!=null)zipButton.setEnabled(service!=null&&!AnalysisService.maintenance());
        if(!full&&!workspace.chart()&&!(workspace==Workspace.SETTINGS&&showDiag))return;
        if(e==null){if(pulse!=null)pulse.update(null);for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.update(null);updateLivePanels(null,null);set(pulseSummary,"Нет активных данных");lastView=null;set(status,service==null?"Подключение к ядру…":service.active()?"Загрузка истории…":service.startProblem().isEmpty()?"Анализ остановлен":service.startProblem());set(price,"—");set(quoteNote,"Анализ остановлен");set(marketFacts,"Нет активных данных");set(marketLinks,"Ожидание синхронных данных рынков");set(marketUnknown,"Запусти анализ, чтобы получить свежие наблюдения.");chart.update(null,dark);if(full)set(fullInfo,"Анализ не запущен");else for(TextView v:Arrays.asList(forecast,structure,flow,profile,deriv,frames,footprint,cross,research,diag,scalpInfo,regimeText))set(v,"Нет активных данных");return;}
        if(lastView!=null&&lastView.livePressure!=null&&System.currentTimeMillis()-lastView.livePressure.at>2000){
            set(full?fullInfo:scalpInfo,"Быстрый анализ: ожидание свежего снимка");
            chart.postInvalidateOnAnimation();if(pulse!=null)pulse.postInvalidateOnAnimation();for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.postInvalidateOnAnimation();
            if(liveFootprint!=null)liveFootprint.postInvalidateOnAnimation();if(liveHeatmap!=null)liveHeatmap.postInvalidateOnAnimation();
            set(marketLinks,"Проверка свежести межрыночных данных…");if(!full)set(quoteNote,"Проверка свежести…");
        }
        if(!visible||isDestroyed()||!snapshotBusy.compareAndSet(false,true))return;
        final String wanted=selected;final long layout=layoutRevision;final int tf=interval;final boolean mode=scalpMode,details=showDiag&&!full&&workspace==Workspace.SETTINGS,archiveLayers=full||workspace.chart(),pairArchive=archiveLayers;
        if(archiveLayers)requestChartEvidence(e,wanted);
        liveSnapshots.execute(()->{
            try{
                long now=System.currentTimeMillis();List<Market> markets=e.markets();String id=wanted;
                boolean found=false;for(Market m:markets)if(m.id.equals(id)){found=true;break;}
                if(!found)id=fallback(id);
                e.requestRegime(id);
                e.requestScalp(mode&&tf==60?id:null);
                Engine.View v=e.view(id,now,tf);String overview=e.overview(now);Quote peer=v==null?null:e.quote(v.market.peer(),now);String diagnostics=details?e.diagnostics(now):"";
                EvidenceSnapshot cache=evidenceSnapshot;com.enaclee.enaverse.data.ChartEvidence cached=cache==null?null:cache.evidence;
                final com.enaclee.enaverse.data.ChartEvidence evidence=archiveLayers&&cache!=null&&cache.owner.equals(e.sessionId())&&cached!=null&&id.equals(cached.market)&&cached.readAt<=now?cached:null;
                final String actual=id;
                ui.post(()->{snapshotBusy.set(false);if(!visible||isDestroyed()||engine()!=e)return;if(layout!=layoutRevision||!selected.equals(wanted)||interval!=tf||scalpMode!=mode){render();return;}
                    if(v==null)return;if(!wanted.equals(actual)){selected=actual;getPreferences(MODE_PRIVATE).edit().putString("market",actual).apply();chart.resetViewport();sourceKey="";Toast.makeText(this,"Источник недоступен. Выбран основной рынок.",Toast.LENGTH_SHORT).show();}
                    lastView=v;lastChartEvidence=evidence;renderSnapshot(v,now,markets,overview,peer,diagnostics,evidence);
                });
            }catch(RuntimeException ex){ui.post(()->{snapshotBusy.set(false);if(!isDestroyed()&&engine()==e)set(full?fullInfo:status,"Ошибка чтения данных: "+ex.getClass().getSimpleName());});}
        });
    }
    private String corridor(Engine.View v,long now){
        List<ChartSeries.Candle> rows=v.chartCandles;long width=interval*1000L;double hi=0,lo=Double.POSITIVE_INFINITY;long expected=now/width*width-width;int count=0;
        for(int i=rows.size()-1;i>=0&&count<10;i--){
            ChartSeries.Candle b=rows.get(i);if(b.t+width>now)continue;
            if(b.t!=expected||b.partial)break;
            hi=Math.max(hi,b.h);lo=Math.min(lo,b.l);expected-=width;count++;
        }
        if(count!=10)return "Коридор 10×"+MarketChart.label(interval)+": недостаточно непрерывных закрытых свечей";
        String out="Коридор 10×"+MarketChart.label(interval)+": "+price(lo)+" – "+price(hi)+" · середина "+price(lo+(hi-lo)/2);
        if(v.quote!=null&&v.quote.fresh(now,android.os.SystemClock.elapsedRealtime())&&hi>lo)out+=" · позиция "+String.format(Locale.US,"%.0f%%",100*(v.quote.mid()-lo)/(hi-lo))+" (0–100 внутри)";
        return out+" · исторический диапазон, не прогноз";
    }
    private String scalpSummary(Engine.View v,long now){return MarketPresentation.scenario(v,now);}
    private static String healthLabel(FeedTelemetry.Observation o){
        if(o.messageAgeMs>=0)return "сообщение "+o.messageAgeMs+" мс назад"+(o.ack==FeedTelemetry.Ack.CONFIRMED?"":" · ACK "+o.ack)+(o.appliedAgeMs<0?" · нет принятых данных":" · принято "+o.appliedAgeMs+" мс назад");
        switch(o.ack){case CONFIRMED:return "подписка подтверждена, ждём данные";case PENDING:return "ожидание подписки";case REFUSED:return "подписка отклонена";case TIMEOUT:return "нет ответа на подписку";case SEND_FAILED:return "ошибка отправки";case DISCONNECTED:return "нет соединения";default:return "подписка не запрошена";}
    }
    private static String derivativeStatus(DerivativeState.Snapshot s,DerivativeState.Field field){
        switch(s.get(field).quality){case FRESH:return "";case STALE:return " · устарело";case INVALID:return " · неверные данные";case CLOCK_SKEW:return " · часы";default:return " · нет наблюдения";}
    }
    private void renderSnapshot(Engine.View v,long now,List<Market> markets,String overview,Quote peer,String diagnostics,com.enaclee.enaverse.data.ChartEvidence evidence){
        try{
            String name=v.market.symbol+(v.market.category.equals("spot")?" · спот":" · фьючерс");
            String q=v.quote==null?(v.bars.isEmpty()?"—":price(v.bars.get(v.bars.size()-1).c)):price(v.quote.mid());
            chart.update(v,dark,evidence);chart.refreshOffscreenPanels();updateLivePanels(v,evidence);
            long elapsed=android.os.SystemClock.elapsedRealtime();Engine activeEngine=engine();if(activeEngine!=null&&(lastChartMetricsElapsed<0||elapsed-lastChartMetricsElapsed>=10000)){lastChartMetricsElapsed=elapsed;org.json.JSONObject metrics=chart.renderMetrics();if(liveFootprint!=null)metrics.put("footprint",liveFootprint.renderMetrics());if(liveHeatmap!=null)metrics.put("heatmap",liveHeatmap.renderMetrics());if(expandedMicro!=null)metrics.put("expanded_microstructure",expandedMicro.renderMetrics());activeEngine.chartPerformance(metrics);}
            long displayedAt=System.currentTimeMillis();String summary=(scalpMode?MarketPresentation.learningBrief(v,displayedAt)+"\n\n":"")+MarketPresentation.livePressure(v,displayedAt)+"\n"+corridor(v,displayedAt);
            lastSnapshotSession=activeEngine==null?"":activeEngine.sessionId();lastSnapshotAt=now;
            lastMarketSnapshot=v.market.id+"\nНаблюдение UTC: "+java.time.Instant.ofEpochMilli(now)+"\n"+MarketPresentation.quote(v.quote,now)+"\n"+MarketPresentation.movement(v,now)+"\n"+MarketPresentation.livePressure(v,now)+"\n"+MarketPresentation.autoScalp(v,displayedAt)+"\n"+MarketPresentation.scenario(v,now)+"\n"+MarketPresentation.flowSummary(v,now)+"\n"+overview;
            set(marketLinks,MarketPresentation.marketLinks(v,displayedAt));
            if(full){set(price,name+"   "+q+(v.quote==null&&!v.bars.isEmpty()?" · закрытие":v.quote!=null&&!v.quote.fresh(displayedAt,android.os.SystemClock.elapsedRealtime())?" · устарело":""));set(fullInfo,summary+(chart.selectedMinute()<0?"":"\n"+candleDetail(v,false)));return;}
            boolean quoteFresh=v.quote!=null&&v.quote.fresh(displayedAt,android.os.SystemClock.elapsedRealtime());set(status,quoteFresh?"Рынок онлайн":"Нет свежей котировки");set(price,q);set(quoteNote,quoteFresh?"Котировка · "+Math.max(0,displayedAt-v.quote.publishedAt)+" мс назад":v.quote==null?"Последнее закрытие":"Котировка устарела");
            set(marketFacts,MarketPresentation.contextBrief(v));set(marketUnknown,"");
            populateSources(markets,selected);set(scalpInfo,summary);updateSessions();
            set(pulseSummary,"");
            set(footprint,chart.selectedMinute()<0?"":candleDetail(v,true));

            if(showDiag)set(diag,diagnostics+"\n"+chart.renderReport());
        }catch(Exception ex){if(full)set(fullInfo,"Ошибка отображения: "+ex.getClass().getSimpleName());else set(status,"Ошибка отображения: "+ex.getClass().getSimpleName());}
    }
}
