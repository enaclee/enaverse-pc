package com.enaclee.enaverse;
import android.app.Activity;
import android.app.AlertDialog;
import com.enaclee.enaverse.ui.ChartKind;
import com.enaclee.enaverse.ui.ImpactChart;
import com.enaclee.enaverse.ui.MicrostructureChart;
import com.enaclee.enaverse.ui.DesignSystem;
import com.enaclee.enaverse.ui.DesignSystem.Role;
import com.enaclee.enaverse.ui.ExecutionMap;
import android.net.Uri;
import java.io.*;
import com.enaclee.enaverse.data.Store;
import com.enaclee.enaverse.data.EventCaptureReader;
import com.enaclee.enaverse.data.EventReplay;
import com.enaclee.enaverse.data.DatasetArchive;
import com.enaclee.enaverse.data.ProspectiveJournal;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import com.enaclee.enaverse.data.ActualModelCohort;
import com.enaclee.enaverse.data.BackgroundResearch;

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
import com.enaclee.enaverse.ui.AutoScalpDisplay;
import com.enaclee.enaverse.ui.MarketCards;
import com.enaclee.enaverse.ui.VenueCard;
import com.enaclee.enaverse.data.AppHealth;
import static com.enaclee.enaverse.core.Market.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private static final int EXPORT_CAPTURE=715,EXPORT_PROSPECTIVE=716,EXPORT_ACTUAL_COHORT=717;
    private long pendingCohortId;
    private String pendingCaptureName,pendingDatasetName,pendingZipMarket;private static final int EXPORT_ZIP=720;private com.enaclee.enaverse.ui.MarketPulse pulse;private final List<com.enaclee.enaverse.ui.AnalyticsPanel> analytics=new ArrayList<>();private com.enaclee.enaverse.ui.MicrostructureChart liveFootprint,liveHeatmap;private TextView pulseSummary;private String lastMarketSnapshot="",lastSnapshotSession="";private long lastSnapshotAt;private volatile long evidenceEpoch;private static final int EXPORT_DATASET=719;
    private TextView maintenanceStatus,captureStatus,archiveStatus,regimeText;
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
    private Engine.View lastView;private com.enaclee.enaverse.data.ChartEvidence lastChartEvidence;private boolean scalpMode=false;private boolean[] layers={false,false,false,false};
    private MarketCards marketCards;
    private AnalysisService service;private Engine listening;private boolean bound=false;private volatile boolean visible=false;
    private VenueCard venueCard;
    private final AppHealth health=new AppHealth();
    private boolean venuesEnabled;
    private void updateVenues(){
        boolean active=service!=null&&service.active();
        if(service!=null)service.compare(selected,venuesEnabled);
        if(venueCard!=null&&!full&&!gallery()&&workspace.chart()){
            String issue=active?service.venueIssue():"";
            if(active&&venuesEnabled&&lastView!=null&&selected.equals(lastView.market.id)
                    &&!lastView.instrument.confirmed(System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime())){
                String bybit=bybitStatus(lastView);
                issue="Параметры Bybit не подтверждены"+(bybit.startsWith("Bybit · ")?bybit.substring(5):"")
                    +(issue.isEmpty()?"":"\n"+issue);
            }
            venueCard.bind(selected,active,active?service.venueFrame(selected):null,issue);
        }
    }
    private boolean dark=true,full=false,showCross=false,showFoot=false,showResearch=false,orderFlow=true;
    private boolean boll=false,ema=false,vwap=false,range=false;private int printFilter=1,heatPreset=300;
    private String selected="linear:BTCUSDT",sourceKey="";
    private Button sessionButton;private TextView sessionContext;
    private Workspace workspace=Workspace.MARKET;
    private final EnumMap<Workspace,LinearLayout> panels=new EnumMap<>(Workspace.class);
    private final EnumMap<Workspace,Button> navigation=new EnumMap<>(Workspace.class);
    private LinearLayout chartPanel,marketHeader;private Button zipButton;private TextView exportNote,exportSpace;private ScrollView workspaceScroll;private TextView historyIntro;
    private Switch researchSwitch;
    private TextView researchStatus;
    private boolean researchSaving, researchEnabled, researchLoaded;
    private String researchProblem = "";
    private String lastResearchProgress = "";
    // Per-activity factory. Instrumentation can isolate the preference store without changing
    // process-wide settings, replacing the view, or accepting a database name from an Intent.
    java.util.function.Function<Context, BackgroundResearch> researchStore = BackgroundResearch::new;
    private int modelHorizon=5;private long layoutRevision;private boolean historyBusy;private String pendingHistoryFile;private static final int EXPORT_HISTORY=718;
    private int interval=60;private long savedAnchor=Long.MAX_VALUE,savedSelection=-1;private int savedBars=28;private double savedPriceScale=1,savedPriceCenter=Double.NaN,savedPriceExtent=Double.NaN;
    private LinearLayout root,assetRow,sourceRow;
    private Button pairButton,otherInterval;
    private void rule(LinearLayout parent){
        View line=new View(this);line.setBackgroundColor(border());
        parent.addView(line,new LinearLayout.LayoutParams(-1,Math.max(1,dp(.5f))));
    }
    private Button role(Button b,Role role){
        b.setTag(role);DesignSystem.control(b,dark,b.isSelected());return b;
    }
    private void slot(LinearLayout row,Button b){
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void compactText(TextView view,int min,int max){
        view.setMaxLines(1);view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setAutoSizeTextTypeUniformWithConfiguration(min,max,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }
    private TextView status,price,quoteNote,forecast,structure,profile,flow,deriv,frames,footprint,cross,diag,research,fullInfo;private Button run,theme,crossToggle,footToggle,researchToggle;private MarketChart chart;
    private final Map<String,Button> assets=new LinkedHashMap<>(),sources=new LinkedHashMap<>();private final Map<Integer,Button> intervals=new LinkedHashMap<>();
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder binder){service=((AnalysisService.LocalBinder)binder).service();service.resumeMarket(selected);render();}
        @Override public void onServiceDisconnected(ComponentName n){detach();service=null;render();}
    };
    private final Runnable tick=new Runnable(){@Override public void run(){if(!visible)return;render();ui.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);venuesEnabled=getPreferences(MODE_PRIVATE).getBoolean("compareVenues",true);dark=getPreferences(MODE_PRIVATE).getBoolean("dark",true);orderFlow=getPreferences(MODE_PRIVATE).getBoolean("orderFlowOverlay",true);
        boll=getPreferences(MODE_PRIVATE).getBoolean("chartBoll",false);ema=getPreferences(MODE_PRIVATE).getBoolean("chartEma",false);vwap=getPreferences(MODE_PRIVATE).getBoolean("chartVwap",false);range=getPreferences(MODE_PRIVATE).getBoolean("chartRange",false);
        printFilter=getPreferences(MODE_PRIVATE).getInt("printFilter",1);if(printFilter!=1&&printFilter!=2&&printFilter!=5)printFilter=1;
        heatPreset=getPreferences(MODE_PRIVATE).getInt("heatPreset",300);if(heatPreset!=60&&heatPreset!=180&&heatPreset!=300&&heatPreset!=600)heatPreset=300;
        savedBars=(int)com.enaclee.enaverse.ui.ChartViewport.bars(getPreferences(MODE_PRIVATE).getInt("chartBars",28));selected=getPreferences(MODE_PRIVATE).getString("market","linear:BTCUSDT");interval=getPreferences(MODE_PRIVATE).getInt("interval",60);if(!ChartSeries.valid(interval))interval=60;scalpMode=getPreferences(MODE_PRIVATE).getBoolean("cscalp",false)&&interval==60;
        layers[1]=getPreferences(MODE_PRIVATE).getBoolean("profileBelow",false);
        layers[2]=getPreferences(MODE_PRIVATE).getBoolean("confirmedLevels",true);
        focus=ChartKind.restore(getPreferences(MODE_PRIVATE).getString("primaryGraph","PRICE"));
        workspace=Workspace.restore(getPreferences(MODE_PRIVATE).getString("workspace",scalpMode?"SCALP":"MARKET"));
        if(b!=null){workspace=Workspace.restore(b.getString("workspace",workspace.name()));modelHorizon=Math.max(1,Math.min(5,b.getInt("modelHorizon",5)));historyMarket=b.getString("historyMarket","");pendingHistoryFile=b.getString("pendingHistoryFile");pendingCaptureName=b.getString("pendingCaptureName");pendingDatasetName=b.getString("pendingDatasetName");pendingZipMarket=b.getString("pendingZipMarket");pendingCohortId=b.getLong("pendingCohortId",0);selected=b.getString("market",selected);interval=b.getInt("interval",interval);full=b.getBoolean("full");scalpMode=b.getBoolean("scalp",scalpMode)&&interval==60;savedAnchor=b.getLong("anchor",Long.MAX_VALUE);savedBars=b.getInt("bars",55);savedPriceScale=b.getDouble("priceScale",1);savedPriceCenter=b.getDouble("priceCenter",Double.NaN);savedPriceExtent=b.getDouble("priceExtent",Double.NaN);savedSelection=b.getLong("selection",-1);}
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
    @Override protected void onSaveInstanceState(Bundle b){saveViewport();b.putString("market",selected);b.putString("workspace",workspace.name());b.putInt("modelHorizon",modelHorizon);b.putString("historyMarket",historyMarket);b.putString("pendingCaptureName",pendingCaptureName);b.putString("pendingDatasetName",pendingDatasetName);b.putString("pendingZipMarket",pendingZipMarket);b.putLong("pendingCohortId",pendingCohortId);b.putString("pendingHistoryFile",pendingHistoryFile);b.putInt("interval",interval);b.putBoolean("full",full);b.putBoolean("scalp",scalpMode);b.putLong("anchor",savedAnchor);b.putInt("bars",savedBars);b.putDouble("priceScale",savedPriceScale);b.putDouble("priceCenter",savedPriceCenter);b.putDouble("priceExtent",savedPriceExtent);b.putLong("selection",savedSelection);super.onSaveInstanceState(b);}
    @Override protected void onStart(){super.onStart();visible=true;getWindow().getDecorView().post(()->{if(visible&&!isDestroyed())health.start(getWindow());});bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);ui.post(tick);}
    @Override protected void onStop(){health.stop(getWindow());saveViewport();clearCards("Ждём свежие данные");visible=false;ui.removeCallbacks(tick);detach();if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){if(Build.VERSION.SDK_INT>=33)updateBackCallback(false);snapshots.shutdownNow();liveSnapshots.shutdownNow();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration c){
        super.onConfigurationChanged(c);
        if(chart==null){windowMode();return;}
        // Rotation can change both screenLayout and width on tablets. Remeasure
        // controls for the new window and carry the selected market and viewport over.
        int top=workspaceScroll==null?0:workspaceScroll.getScrollY();
        saveViewport();
        build();
        render();
        ScrollView owner=workspaceScroll;
        if(owner!=null&&top>0)owner.post(()->{if(owner==workspaceScroll)owner.scrollTo(0,top);});
    }
    private boolean handleInternalBack(){if(!full&&assetRow!=null&&assetRow.getVisibility()==View.VISIBLE){assetPicker(false);return true;}if(full){toggleFull();return true;}if(workspace!=Workspace.MARKET){selectWorkspace(workspace==Workspace.RESEARCH||workspace==Workspace.HISTORY?Workspace.EXPORT:Workspace.MARKET);return true;}return false;}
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
    private void syncBack(){if(Build.VERSION.SDK_INT>=33)updateBackCallback(full||workspace!=Workspace.MARKET||assetRow!=null&&assetRow.getVisibility()==View.VISIBLE);}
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
    private AlertDialog.Builder dialog(){return new AlertDialog.Builder(this,dark?R.style.NightDialog:R.style.DayDialog);}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);DesignSystem.typography(v,size,secondary,dark);v.setPadding(0,dp(DesignSystem.XS),0,dp(DesignSystem.XS));return v;}
    private void set(TextView v,String s){if(v!=null&&!s.contentEquals(v.getText()))v.setText(s);if(v!=null&&(v==maintenanceStatus||v==pulseSummary||v==footprint||v==quoteNote))v.setVisibility(s.isEmpty()?View.GONE:View.VISIBLE);}
    private Button btn(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);DesignSystem.typography(b,DesignSystem.CONTROL,false,dark);b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setGravity(Gravity.CENTER);b.setElevation(0);style(b,false);return b;}
    private void style(Button b,boolean active){if(b.getTag()!=null&&b.isSelected()==active)return;if(b.getTag()==null)b.setTag(Role.BUTTON);DesignSystem.control(b,dark,active);}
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
    private int returnScroll;
    private void toggleFull(){
        saveViewport();
        if(!full&&workspaceScroll!=null)returnScroll=workspaceScroll.getScrollY();
        full=!full;
        setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        build();render();
        if(!full){
            ScrollView owner=workspaceScroll;
            owner.post(()->{if(owner==workspaceScroll)owner.scrollTo(0,returnScroll);});
        }
    }
    private static boolean activeMarket(String id){for(Market m:Market.activeDefaults())if(m.id.equals(id))return true;return false;}
    private void choose(String id){if(!activeMarket(id))return;if(!selected.equals(id)){layoutRevision++;selected=id;getPreferences(MODE_PRIVATE).edit().putString("market",id).apply();lastView=null;lastChartEvidence=null;clearCards("Ждём данные выбранного рынка");chart.update(null,dark);updateLivePanels(null,null);chart.resetViewport();applyWorkspace();populateSources(Market.activeDefaults(),id);render();}}
    private void setInterval(int sec){if(!ChartSeries.valid(sec))return;interval=sec;scalpMode=sec==60;getPreferences(MODE_PRIVATE).edit().putInt("interval",sec).putBoolean("cscalp",scalpMode).apply();lastView=null;clearCards("Обновляем данные интервала");chart.update(null,dark);updateLivePanels(null,null);chart.interval(sec);syncChartMode();syncDeck();syncIntervalTools();render();}
    private void syncChartMode(){if(chart!=null){chart.mode(scalpMode);chart.layers(orderFlow,layers[1],layers[2],scalpMode);chart.footprint(false);chart.heatmap(false);chart.indicators(boll,ema,vwap,range);chart.printFilter(printFilter);syncPriceHint();}}
    private void toggleOrderFlow(){orderFlow=!orderFlow;getPreferences(MODE_PRIVATE).edit().putBoolean("orderFlowOverlay",orderFlow).apply();syncChartMode();}
    private void saveStudies(){
        getPreferences(MODE_PRIVATE).edit().putBoolean("chartBoll",boll).putBoolean("chartEma",ema).putBoolean("chartVwap",vwap).putBoolean("chartRange",range)
            .putBoolean("orderFlowOverlay",orderFlow).putBoolean("confirmedLevels",layers[2]).putBoolean("profileBelow",layers[1]).putInt("printFilter",printFilter).apply();
        syncChartMode();
    }
    private boolean studyActive(String key){
        switch(key){case "OF":return orderFlow;case "BOLL":return boll;case "EMA":return ema;case "VWAP":return vwap;case "RNG":return range;case "LVL":return layers[2];case "VP":return layers[1];default:return false;}
    }
    private void toggleStudy(String key){
        switch(key){case "OF":orderFlow=!orderFlow;break;case "BOLL":boll=!boll;break;case "EMA":ema=!ema;break;case "VWAP":vwap=!vwap;break;case "RNG":range=!range;break;case "LVL":layers[2]=!layers[2];break;case "VP":layers[1]=!layers[1];break;default:return;}
        saveStudies();
    }
    private void showPrintFilter(){
        int[] values={1,2,5};int index=printFilter==5?2:printFilter==2?1:0;
        dialog().setTitle("Порог крупных сделок · P99").setSingleChoiceItems(new String[]{"Выше P99   ·   К и К+","От 2 × P99   ·   К и К+","От 5 × P99   ·   только К+"},index,(dialog,i)->{
            printFilter=values[i];saveStudies();dialog.dismiss();
        }).setNegativeButton("Отмена",null).show();
    }
    private void showStudies(){
        String[] keys={"OF","BOLL","EMA","VWAP","RNG","LVL","VP"};
        boolean[] active=new boolean[keys.length];for(int i=0;i<keys.length;i++)active[i]=studyActive(keys[i]);
        dialog().setTitle("Слои графика").setMultiChoiceItems(new String[]{"Крупные исполнения","BOLL (20, 2)","EMA 20","VWAP ≈ HLC3 / 20м","Диапазон 10 свечей","Поддержка и сопротивление · 1м","Профиль по цене под объёмом"},active,(d,i,on)->{if(studyActive(keys[i])!=on)toggleStudy(keys[i]);})
            .setNeutralButton("Порог сделок",(d,w)->showPrintFilter()).setPositiveButton("Готово",null).show();
    }
    private final EnumMap<ChartKind,LinearLayout> charts=new EnumMap<>(ChartKind.class);
    private final EnumMap<ChartKind,View> graphs=new EnumMap<>(ChartKind.class);
    private final EnumMap<ChartKind,Integer> graphHeights=new EnumMap<>(ChartKind.class);
    private final EnumMap<ChartKind,LinearLayout> graphTitles=new EnumMap<>(ChartKind.class);
    private final EnumMap<ChartKind,TextView> graphHints=new EnumMap<>(ChartKind.class);
    private ChartKind focus=ChartKind.PRICE;
    private Button selector,previousChart,nextChart;
    private LinearLayout focusTools,priceTools,heatTools,marketReadings;
    private ImpactChart depthPlot;
    private int expandedHeight;
    private boolean gallery(){return !full&&workspace==Workspace.CHARTS;}
    private void selectChart(ChartKind next){
        focus=next;layoutRevision++;
        getPreferences(MODE_PRIVATE).edit().putString("primaryGraph",next.name()).apply();
        syncDeck();
        if(workspaceScroll!=null&&full)workspaceScroll.scrollTo(0,0);
        if(lastView!=null){
            chart.refreshOffscreenPanels();
            updateLivePanels(lastView,lastChartEvidence);
        }
        render();
    }
    private void chooseChart(){
        ChartKind[] kinds=ChartKind.values();
        String[] names=new String[kinds.length];
        for(int i=0;i<names.length;i++)names[i]=kinds[i].title;
        dialog().setTitle("Открыть график").setSingleChoiceItems(names,focus.ordinal(),(d,i)->{
            d.dismiss();selectChart(kinds[i]);
        }).setNegativeButton("Отмена",null).show();
    }
    private Button smallControl(String label){Button b=btn(label);b.setTextSize(12);return b;}
    private Button action(String title,String description,Runnable click){
        Button b=smallControl(title);b.setContentDescription(description);b.setOnClickListener(v->click.run());
        return b;
    }
    private void fixed(LinearLayout row,Button b){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(48),-2);
        role(b,Role.QUIET);b.setPadding(0,0,0,0);b.setTextSize(19);row.addView(b,lp);
    }
    private void addSelector(LinearLayout row){
        previousChart=action("‹","Предыдущий график",()->selectChart(focus.next(-1)));
        nextChart=action("›","Следующий график",()->selectChart(focus.next(1)));
        fixed(row,previousChart);
        selector=role(action("","Выбрать график",this::chooseChart),Role.QUIET);selector.setTextSize(14);
        selector.setMaxLines(1);selector.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(selector,new LinearLayout.LayoutParams(0,-2,1));
        fixed(row,nextChart);
    }
    private void addHeatTools(LinearLayout parent){
        heatTools=horizontal();
        LinearLayout row=heatTools;
        for(int seconds:new int[]{60,180,300,600}){
            Button b=role(smallControl(seconds/60+"м"),Role.TOOL);b.setContentDescription("Heatmap "+seconds/60+" минут");style(b,seconds==heatPreset);
            b.setOnClickListener(v->{
                heatPreset=seconds;getPreferences(MODE_PRIVATE).edit().putInt("heatPreset",seconds).apply();
                liveHeatmap.preferredHeatWindow(seconds);
                for(int i=0;i<4;i++)style((Button)row.getChildAt(i),row.getChildAt(i)==b);
            });addButton(row,b);
        }
        fixed(row,action("−","Отдалить Heatmap",()->liveHeatmap.zoomHeat(.75f)));
        fixed(row,action("+","Приблизить Heatmap",()->liveHeatmap.zoomHeat(1.33f)));
        fixed(row,action("↺","Сброс масштаба Heatmap",()->liveHeatmap.resetHeat()));
        horizontalScroll(parent,row);
    }
    private void intervalMenu(){
        String[] names=new String[ChartSeries.INTERVALS.length];int chosen=0;
        for(int i=0;i<names.length;i++){
            int sec=ChartSeries.INTERVALS[i];names[i]=MarketChart.label(sec);
            if(sec==interval)chosen=i;
        }
        dialog().setTitle("Интервал свечей").setSingleChoiceItems(names,chosen,(d,i)->{
            d.dismiss();setInterval(ChartSeries.INTERVALS[i]);
        }).setNegativeButton("Закрыть",null).show();
    }
    private void syncIntervalTools(){
        for(Map.Entry<Integer,Button> item:intervals.entrySet())style(item.getValue(),item.getKey()==interval);
        boolean extra=!intervals.containsKey(interval);
        set(otherInterval,(extra?MarketChart.label(interval):"Ещё")+" ▾");
        style(otherInterval,extra);
    }
    private void addTimeTools(LinearLayout parent){
        priceTools=horizontal();parent.addView(priceTools);
        intervals.clear();
        // Keep 1m and 5m directly accessible. The full list is always one tap away.
        int available=widthDp()-2*pageInset();
        int[] fast=available>=576?new int[]{1,5,15,30,60,180,300,900}:
                available>=432?new int[]{5,30,60,180,300}:
                available>=336?new int[]{5,60,300}:new int[]{60,300};
        for(int sec:fast){
            Button b=role(action(MarketChart.label(sec),"Интервал "+MarketChart.label(sec),()->setInterval(sec)),Role.TOOL);
            intervals.put(sec,b);slot(priceTools,b);
        }
        otherInterval=role(action("Ещё ▾","Все интервалы",this::intervalMenu),Role.TOOL);
        compactText(otherInterval,10,12);slot(priceTools,otherInterval);syncIntervalTools();
        Button studies=role(action("Слои","Слои графика",this::showStudies),Role.QUIET);
        compactText(studies,10,12);slot(priceTools,studies);
        fixed(priceTools,action("−","Отдалить свечи",()->chart.zoom(.75f)));
        fixed(priceTools,action("+","Приблизить свечи",()->chart.zoom(1.33f)));
        if(available<288) {
            parent.removeView(priceTools);
            HorizontalScrollView compact=scroller(priceTools);
            parent.addView(compact,new LinearLayout.LayoutParams(-1,-2));
            for(int i=0;i<priceTools.getChildCount();i++)
                priceTools.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(dp(48),-2));
        }
    }
    private void printGuide(){
        String info=ExecutionMap.KEY+"\n\nP99 — порог верхнего 1 % по сумме. Сначала нужны 128 обычных сделок. Потом порог обновляется каждые 32 сделки по выборке до 512 последних сделок. Каждую сделку сравниваем с порогом, известным до неё. Блочные сделки исключены.";
        Engine.View view=lastView;
        if(view!=null&&view.market.id.equals(selected)){
            info+="\n\n"+(positive(view.largeThreshold)?"Текущий P99 · "+f(view.largeThreshold)+" USDT":"Ждём 128 обычных сделок для порога");
            if(chart.selectedMinute()>0)info+="\n\n"+time(chart.selectedMinute())+" · "+MarketChart.label(interval)+"\n"+
                    ExecutionMap.summary(view.flow,chart.selectedMinute(),interval*1000L,System.currentTimeMillis(),printFilter,true);
        }
        dialog().setTitle("Крупные исполнения").setMessage(
            "К и К+ показывают размер исполнения. По открытой ленте нельзя определить физическое или юридическое лицо. Столбцы учитывают все полученные обычные сделки.\n\nЗелёный круг — активная покупка. Красное кольцо — активная продажа. Знак показывает сторону, × — число сделок в группе.\n\n"+
            "Коснись метки, чтобы увидеть цену, время и сумму. Приближай график, чтобы разделить близкие сделки. Если метки пересекаются, кружок может сдвинуться вдоль той же цены. Время отмечает точка. В разборе свечи учтены и скрытые метки.\n\n"+info)
            .setNeutralButton("Порог",(d,w)->showPrintFilter()).setPositiveButton("Закрыть",null).show();
    }
    private void syncPriceHint(){
        TextView hint=graphHints.get(ChartKind.PRICE);
        if(hint==null)return;
        if(!orderFlow){hint.setText(ChartKind.PRICE.hint);hint.setContentDescription(null);hint.setOnClickListener(null);hint.setClickable(false);hint.setFocusable(false);return;}
        String label="● Покупки    ○ Продажи    "+(printFilter==5?"К+":"К / К+")+"  ·  Разбор ›";
        hint.setContentDescription("Разбор крупных сделок. Круг — покупка, кольцо — продажа. Размер сделки от "+printFilter+" порогов P99");
        hint.setFocusable(true);
        android.text.SpannableString legend=new android.text.SpannableString(label);
        for(int i=0;i<2;i++){
            int start=i==0?0:label.indexOf('○');
            legend.setSpan(new android.text.style.ForegroundColorSpan(DesignSystem.execution(dark,i==0)),start,start+1,0);
        }
        hint.setText(legend);hint.setMinHeight(dp(48));hint.setGravity(Gravity.CENTER_VERTICAL);
        hint.setOnClickListener(v->printGuide());
    }
    private void addGraph(LinearLayout parent,ChartKind kind,View graph,int height){
        LinearLayout group=column();group.setTag("plot-"+kind.name());charts.put(kind,group);
        LinearLayout bar=horizontal();graphTitles.put(kind,bar);group.addView(bar);
        TextView heading=text(kind.title,DesignSystem.TITLE,false);heading.setTypeface(null,Typeface.BOLD);
        if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        String title=kind==ChartKind.HEATMAP||kind==ChartKind.FOOTPRINT?kind.label:kind.title;
        Button expand=action("Развернуть",title+" на весь экран",()->{selectChart(kind);toggleFull();});
        role(expand,Role.QUIET);bar.addView(expand);
        if(kind==ChartKind.PRICE)addTimeTools(group);
        if(kind==ChartKind.HEATMAP)addHeatTools(group);
        graphs.put(kind,graph);graphHeights.put(kind,dp(height));group.addView(graph,new LinearLayout.LayoutParams(-1,dp(height)));
        TextView hint=text(kind.hint,12,true);hint.setPadding(dp(8),dp(8),dp(8),dp(8));
        graphHints.put(kind,hint);group.addView(hint);if(kind==ChartKind.PRICE)syncPriceHint();
        parent.addView(group,new LinearLayout.LayoutParams(-1,-2));
    }
    private void buildDeck(LinearLayout parent){
        charts.clear();graphs.clear();graphHeights.clear();graphTitles.clear();graphHints.clear();
        expandedHeight=0;
        chart=new MarketChart(this);chart.setTag("market-chart");chart.onDrawn(this::recordEndpoint);chart.update(null,dark);
        chart.setContentDescription("График рынка. Коснись свечи, точки или объёма. Два пальца меняют масштаб. Двойное касание возвращает к текущей цене.");
        MarketChart nativeChart=chart;
        chart.onPrint(detail->{
            if(!visible||chart!=nativeChart||isDestroyed()||!selected.equals(nativeChart.viewportMarket()))return;
            dialog().setTitle(selected.substring(selected.indexOf(':')+1)+(selected.startsWith("spot:")?" · спот":" · фьючерс"))
                .setMessage(detail).setPositiveButton("Закрыть",null).show();
        });
        chart.expanded(full);chart.interval(interval);chart.restoreViewport(savedAnchor,savedBars,savedSelection);
        chart.restorePriceScale(savedPriceScale);chart.restoreManualPrice(savedPriceCenter,savedPriceExtent);
        syncChartMode();chart.onSelection(this::render);
        addGraph(parent,ChartKind.PRICE,chart,DesignSystem.portraitChartHeight(widthDp(),getResources().getConfiguration().screenHeightDp));
        liveFootprint=new MicrostructureChart(this,MicrostructureChart.Mode.FOOTPRINT);
        liveHeatmap=new MicrostructureChart(this,MicrostructureChart.Mode.HEATMAP);
        liveFootprint.update(null,dark,null);liveHeatmap.update(null,dark,null);liveHeatmap.preferredHeatWindow(heatPreset);
        addGraph(parent,ChartKind.FOOTPRINT,liveFootprint,DesignSystem.panelHeight(widthDp(),360,440));
        addGraph(parent,ChartKind.HEATMAP,liveHeatmap,DesignSystem.panelHeight(widthDp(),320,384));
        depthPlot=new ImpactChart(this);depthPlot.setTag("market-impact-chart");depthPlot.update(null,dark);
        addGraph(parent,ChartKind.IMPACT,depthPlot,218);
        pulse=new com.enaclee.enaverse.ui.MarketPulse(this);pulse.setTag("market-flow-panel");pulse.deltaMode(true);pulse.theme(dark);
        addGraph(parent,ChartKind.DELTA,pulse,212);
        for(com.enaclee.enaverse.ui.AnalyticsPanel.Mode mode:com.enaclee.enaverse.ui.AnalyticsPanel.Mode.values()){
            if(mode==com.enaclee.enaverse.ui.AnalyticsPanel.Mode.NONE)continue;
            com.enaclee.enaverse.ui.AnalyticsPanel panel=new com.enaclee.enaverse.ui.AnalyticsPanel(this);
            panel.setTag("market-analytics-"+mode.name());panel.mode(mode);panel.theme(dark);analytics.add(panel);
            addGraph(parent,ChartKind.valueOf(mode.name()),panel,mode==com.enaclee.enaverse.ui.AnalyticsPanel.Mode.FORECAST?164:222);
        }
        final MarketChart owner=chart;
        owner.onPanelFrame(frame->{
            if(owner!=chart)return;
            pulse.update(frame);
            for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.update(frame);
        });
    }
    private void syncDeck(){
        if(charts.isEmpty())return;
        boolean all=gallery();
        pulse.standalone(!all);
        for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.standalone(!all);
        if(focusTools!=null)focusTools.setVisibility(all?View.GONE:View.VISIBLE);
        if(marketReadings!=null)marketReadings.setVisibility(all?View.GONE:View.VISIBLE);
        if(marketCards!=null)marketCards.showMinute(scalpMode);
        set(selector,focus.label+" ▾");selector.setContentDescription("Выбрать график · "+focus.title);
        for(ChartKind kind:ChartKind.values()){
            View group=charts.get(kind),plot=graphs.get(kind);
            boolean show=all||kind==focus;
            // Keep the hidden candle viewport measured. The synchronized plots use its time axis.
            group.setVisibility(show?View.VISIBLE:kind==ChartKind.PRICE?View.INVISIBLE:View.GONE);
            graphTitles.get(kind).setVisibility(all?View.VISIBLE:View.GONE);
            graphHints.get(kind).setVisibility(show&&!full?View.VISIBLE:View.GONE);
            if(kind==ChartKind.PRICE)priceTools.setVisibility(show?View.VISIBLE:View.GONE);
            int tools=kind==ChartKind.HEATMAP||kind==ChartKind.PRICE?dp(52):0;
            int normal=graphHeights.get(kind);
            int h=!show&&kind==ChartKind.PRICE?0:full?Math.max(dp(156),expandedHeight-tools):
                all||kind==ChartKind.PRICE?normal:Math.max(normal,Math.min(dp(420),dp(widthDp())));
            ViewGroup.LayoutParams lp=plot.getLayoutParams();
            if(lp.height!=h){lp.height=h;plot.setLayoutParams(lp);}
        }
    }
    private void updateLivePanels(Engine.View view,com.enaclee.enaverse.data.ChartEvidence evidence){
        if(liveFootprint!=null&&(view==null||gallery()||focus==ChartKind.FOOTPRINT))liveFootprint.update(view,dark,evidence);
        if(liveHeatmap!=null&&(view==null||gallery()||focus==ChartKind.HEATMAP))liveHeatmap.update(view,dark,evidence);
        if(depthPlot!=null&&(view==null||gallery()||focus==ChartKind.IMPACT))depthPlot.update(view,dark);
    }
    private void chartGuide(){
        dialog().setTitle("Как читать график").setMessage(
            "‹  ›  Переключай графики. Нажми на название, чтобы выбрать любой из списка. Во вкладке «Графики» они идут подряд.\n\n"+
            "Свечи. Два пальца меняют масштаб. Перетаскивай шкалу цен для изменения высоты. Двойное касание возвращает к текущей цене. Коснись свечи или столбца для разбора.\n\n"+
            "В тёмной теме белая свеча означает рост, чёрная с белой рамкой — снижение. В светлой теме цвета обратные. Левый штрих — открытие, правый — закрытие. Под свечой черта означает неполные данные, две — конфликт.\n\n"+
            "Объём под свечой. Зелёный — покупки, красный — продажи по стороне инициатора. Столбец включает и мелкие сделки. Уровень цены задаёт последняя сделка, поэтому рост возможен при перевесе продаж. Точка под столбцом означает неполное покрытие, черта — нет наблюдений.\n\n"+
            "Точки показывают только крупные исполнения. Зелёный круг — покупка, красное кольцо — продажа. Коснись точки или суммы. «Слои» меняют порог. «Разбор» под свечами открывает подробности.\n"+ExecutionMap.KEY+"\n\n"+
            "На 1м. Уровни строятся по закрытым свечам. Пунктир показывает слабую оценку на 60 секунд от исходной цены. Ширина полосы отражает прошлые ошибки. Полоса «История M1» описывает только разброс до закрытия.\n\n"+
            "Глубина. Оценка для 10 000 USDT использует видимые объёмы L50. 1 б.п. = 0,01 %. Реальное исполнение может отличаться.")
            .setPositiveButton("Понятно",null).show();
    }
    private void toggleTheme(){
        saveViewport();
        int y=workspaceScroll==null?0:workspaceScroll.getScrollY();
        dark=!dark;
        getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();
        build();render();
        ScrollView owner=workspaceScroll;
        if(owner!=null)owner.post(()->{if(owner==workspaceScroll)owner.scrollTo(0,y);});
    }
    private void buildExpanded(){
        ScrollView scroll=new ScrollView(this);workspaceScroll=scroll;
        scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);scroll.addView(root);
        setContentView(scroll);protectInsets(root,true);
        LinearLayout toolbar=column();root.addView(toolbar);
        LinearLayout row=horizontal();toolbar.addView(row);
        price=text(selected,14,false);price.setMaxLines(2);price.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(price,new LinearLayout.LayoutParams(0,-2,1.15f));
        LinearLayout choice=horizontal();
        if(widthDp()<510||getResources().getConfiguration().fontScale>1.3f){
            toolbar.addView(choice,new LinearLayout.LayoutParams(-1,-2));
        }else row.addView(choice,new LinearLayout.LayoutParams(dp(220),-2));
        addSelector(choice);
        Button lower=action("Расчёты ↓","Показать расчёты",()->scroll.smoothScrollTo(0,fullInfo.getTop()));
        addButton(row,lower);addButton(row,action("Выйти","Выйти из полноэкранного режима",this::toggleFull));
        buildDeck(root);
        fullInfo=text("",DesignSystem.BODY,false);
        fullInfo.setPadding(dp(12),dp(10),dp(12),dp(10));fullInfo.setBackground(shape(surface(),border(),DesignSystem.CARD_RADIUS));
        section(root,fullInfo,-2);
        Button upper=action("↑ К графику","Вернуться к графику",()->scroll.smoothScrollTo(0,0));root.addView(upper);
        marketCards=new MarketCards(this,dark,true,this::showCardDetail);
        root.addView(marketCards);
        final LinearLayout owner=root;
        Runnable resize=()->{
            if(root!=owner||!full)return;
            int next=scroll.getHeight()-owner.getPaddingTop()-owner.getPaddingBottom()-toolbar.getHeight();
            if(next>0&&expandedHeight!=next){expandedHeight=next;syncDeck();}
        };
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->resize.run());
        toolbar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->resize.run());
        scroll.post(resize);syncDeck();
    }
    private void build(){
        layoutRevision++;exportSpace=null;panels.clear();navigation.clear();chartPanel=null;workspaceScroll=null;
        researchSwitch=null;researchStatus=null;
        historyIntro=sessionContext=null;marketCards=null;
        sessionButton=null;pulse=null;analytics.clear();liveFootprint=liveHeatmap=null;pulseSummary=null;footprint=null;fullInfo=null;
        venueCard=null;marketReadings=focusTools=marketHeader=assetRow=sourceRow=null;pairButton=null;status=quoteNote=null;zipButton=null;
        windowMode();sourceKey="";assets.clear();sources.clear();
        root=column();root.setBackgroundColor(bg());root.setPadding(dp(pageInset()),dp(4),dp(pageInset()),dp(16));
        if(full){buildExpanded();return;}
        LinearLayout content=root,shell=column();shell.setBackgroundColor(bg());setContentView(shell);protectInsets(shell,false);
        LinearLayout title=horizontal();title.setPadding(dp(pageInset()),0,dp(pageInset()),0);
        TextView name=text("enaverse",DesignSystem.BRAND,false);name.setTypeface(null,Typeface.BOLD);name.setMaxLines(1);
        title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        compactText(name,15,DesignSystem.BRAND);
        run=role(action("Запустить","Запустить анализ",()->{if(service!=null&&service.active())stopSession();else startSession();}),Role.PRIMARY);
        compactText(run,10,13);
        title.addView(run,new LinearLayout.LayoutParams(dp(widthDp()<360?86:100),-2));
        fixed(title,action("?","Как читать график",this::chartGuide));
        theme=action("◐",dark?"Светлая тема":"Тёмная тема",this::toggleTheme);fixed(title,theme);shell.addView(title);rule(shell);
        workspaceScroll=new ScrollView(this);workspaceScroll.setFillViewport(true);workspaceScroll.setBackgroundColor(bg());
        workspaceScroll.addView(content);shell.addView(workspaceScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=horizontal();nav.setPadding(dp(pageInset()),dp(4),dp(pageInset()),dp(4));nav.setBackgroundColor(bg());
        for(Workspace w:new Workspace[]{Workspace.MARKET,Workspace.CHARTS,Workspace.EXPORT}){
            Button button=role(action(w.label,w.label,()->selectWorkspace(w)),Role.NAV);button.setTextSize(13);button.setId(View.generateViewId());navigation.put(w,button);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);nav.addView(button,lp);
        }
        shell.addView(nav);shell.requestApplyInsets();
        marketHeader=column();content.addView(marketHeader);root=marketHeader;
        LinearLayout instrument=horizontal();root.addView(instrument);
        pairButton=role(action("","Выбрать актив",()->assetPicker(assetRow.getVisibility()!=View.VISIBLE)),Role.QUIET);
        pairButton.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        pairButton.setPadding(0,0,dp(4),0);pairButton.setTypeface(null,Typeface.BOLD);compactText(pairButton,12,17);
        instrument.addView(pairButton,new LinearLayout.LayoutParams(0,-2,.85f));
        sourceRow=horizontal();instrument.addView(sourceRow,new LinearLayout.LayoutParams(0,-2,1.15f));
        assetRow=column();root.addView(assetRow);assetRow.setVisibility(View.GONE);
        int columns=widthDp()-2*pageInset()>=288&&getResources().getConfiguration().fontScale<=1.2?6:3;
        LinearLayout choices=null;
        for(Market m:Market.activeDefaults()){
            if(!m.category.equals("linear"))continue;
            if(assets.size()%columns==0){choices=horizontal();assetRow.addView(choices);}
            Button b=role(smallControl(m.asset),Role.TOOL);
            compactText(b,10,12);assets.put(m.asset,b);
            b.setOnClickListener(v->{assetPicker(false);choose(selected.startsWith("spot:")?m.peer():m.id);});
            slot(choices,b);
        }
        chartPanel=column();chartPanel.setTag("panel-CHART");content.addView(chartPanel);root=chartPanel;
        LinearLayout quote=horizontal();quote.setMinimumHeight(dp(48));
        price=text("—",DesignSystem.PRICE,false);price.setTypeface(null,Typeface.BOLD);
        price.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);compactText(price,15,DesignSystem.PRICE);
        quote.addView(price,new LinearLayout.LayoutParams(0,dp(48),1.2f));
        LinearLayout freshness=column();freshness.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        quote.addView(freshness,new LinearLayout.LayoutParams(0,-2,1f));
        status=text("Подключение…",12,true);quoteNote=text("",12,true);
        for(TextView note:new TextView[]{status,quoteNote}){
            note.setPadding(0,0,0,0);note.setGravity(Gravity.END);
            freshness.addView(note,new LinearLayout.LayoutParams(-1,-2));
        }
        root.addView(quote);rule(root);
        focusTools=horizontal();addSelector(focusTools);
        Button screen=role(action("На весь экран","Открыть выбранный график на весь экран",this::toggleFull),Role.QUIET);
        compactText(screen,10,13);screen.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        focusTools.addView(screen,new LinearLayout.LayoutParams(dp(widthDp()<360?98:112),-2));
        root.addView(focusTools);
        buildDeck(root);
        marketReadings=column();root.addView(marketReadings);root=marketReadings;
        venueCard=new VenueCard(this,dark,venuesEnabled,on->{
            venuesEnabled=on;
            getPreferences(MODE_PRIVATE).edit().putBoolean("compareVenues",on).apply();
            updateVenues();
        });
        root.addView(venueCard);
        footprint=text("",12,true);footprint.setVisibility(View.GONE);root.addView(footprint);
        marketCards=new MarketCards(this,dark,false,this::showCardDetail);
        root.addView(marketCards);
        sessionButton=action("Сессии","Торговые сессии и ликвидность",this::showSessions);
        section(root,sessionButton,-2);sessionContext=text("",DesignSystem.CAPTION,true);root.addView(sessionContext);
        root=panel(content,Workspace.EXPORT);
        LinearLayout export=card("Экспорт для проверки");
        exportNote=text("В архив войдут история, ошибки прогнозов и диагностика всех рынков. Анализ остановится. Отправьте ZIP вручную после проверки.",13,true);export.addView(exportNote);
        exportSpace=text("Оценка размера архива…",12,true);export.addView(exportSpace);
        zipButton=btn("Сохранить ZIP");style(zipButton,true);zipButton.setContentDescription("Сохранить ZIP");zipButton.setOnClickListener(v->chooseZip());export.addView(zipButton);
        export.addView(text("ENAVERSE · "+BuildConfig.VERSION_CODE+"   /   Диагностика сохраняется автоматически",12,true));
        rule(export);
        researchSwitch = new Switch(this);
        researchSwitch.setTag("background-research-switch");
        researchSwitch.setText("Фоновые исследования");
        DesignSystem.typography(researchSwitch, 15, false, dark);
        researchSwitch.setMinHeight(dp(48));
        researchSwitch.setSwitchPadding(dp(12));
        researchSwitch.setEnabled(false);
        researchSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (researchLoaded && checked != researchEnabled) researchSetting(checked);
        });
        export.addView(researchSwitch, new LinearLayout.LayoutParams(-1, -2));
        export.addView(text("При запущенном анализе прогнозы проверяются сериями по 14 дней. Если найдены ошибки, приложение обучает кандидатов на новых данных. Это расходует заряд и память. Рабочая модель не меняется.", 12, true));
        researchStatus = text("Читаем настройку…", 13, false);
        researchStatus.setTag("background-research-status");
        export.addView(researchStatus);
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
    private void assetPicker(boolean open){
        if(assetRow==null)return;
        assetRow.setVisibility(open?View.VISIBLE:View.GONE);
        if(pairButton!=null)pairButton.setContentDescription(open?"Скрыть активы":"Выбрать актив");
        syncBack();
    }
    private void populateSources(List<Market> markets,String id){
        if(sourceRow==null||full)return;
        Market active=null;for(Market m:markets)if(m.id.equals(id)){active=m;break;}
        if(active==null)return;String asset=active.asset;StringBuilder key=new StringBuilder(asset);for(Market m:markets)if(m.asset.equals(asset))key.append("|").append(m.id);
        if(!key.toString().equals(sourceKey)){
            sourceKey=key.toString();sourceRow.removeAllViews();sources.clear();
            set(pairButton,active.symbol+" ▾");
            for(Market m:markets)if(m.asset.equals(asset)){
                boolean spot=m.category.equals("spot");
                Button b=role(btn(spot?"Спот":"Фьючерс"),Role.SWITCH);compactText(b,11,14);
                b.setContentDescription(m.symbol+" · "+(spot?"спот":"фьючерс"));
                b.setOnClickListener(v->{assetPicker(false);choose(m.id);});
                sources.put(m.id,b);slot(sourceRow,b);
            }
        }
        for(Map.Entry<String,Button> e:assets.entrySet())style(e.getValue(),e.getKey().equals(asset));for(Map.Entry<String,Button> e:sources.entrySet())style(e.getValue(),e.getKey().equals(id));
    }
    private void showModelReview(){
        Engine source=engine();String market=selected;
        if(source==null){Toast.makeText(this,"Сначала запустите анализ",Toast.LENGTH_SHORT).show();return;}
        snapshots.execute(()->{
            String result;
            try{result=MarketPresentation.modelReview(source.learningProgress(),market,System.currentTimeMillis());}
            catch(org.json.JSONException|RuntimeException ex){result="Не удалось прочитать сводку этого сеанса";}
            String report=result;
            ui.post(()->{if(visible&&!isDestroyed()&&source==engine()&&market.equals(selected))
                dialog().setTitle(market.substring(market.indexOf(':')+1)+(market.startsWith("spot:")?" · спот":" · бессрочный"))
                    .setMessage(report).setNeutralButton("Все рынки",(d,which)->showAllLearning())
                    .setPositiveButton("Закрыть",null).show();});
        });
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
    /** Read consent and commit the user's choice on the existing disk worker. */
    private void researchSetting(Boolean requested) {
        if (researchSaving || snapshots.isShutdown() || AnalysisService.maintenance()) return;
        researchSaving = true;
        researchSwitch.setEnabled(false);
        if (requested != null) set(researchStatus, "Сохраняем настройку…");
        Context app = getApplicationContext();
        java.util.function.Function<Context, BackgroundResearch> open = researchStore;
        snapshots.execute(() -> {
            boolean value = false;
            String error = "";
            String progress = "";
            try (BackgroundResearch settings = open.apply(app)) {
                if (requested != null) settings.setEnabled(requested);
                value = settings.readEnabled();
                progress = settings.lastProgress();
            } catch (RuntimeException problem) {
                error = "Не удалось подтвердить настройку. Откройте «Экспорт» ещё раз.";
            }
            final boolean saved = value;
            final String message = error;
            final String last = progress;
            ui.post(() -> {
                if (isDestroyed()) return;
                researchSaving = false;
                researchProblem = message;
                lastResearchProgress = last;
                researchLoaded = message.isEmpty();
                if (researchLoaded) researchEnabled = saved;
                renderResearch(engine());
            });
        });
    }
    private void renderResearch(Engine engine) {
        if (researchSwitch == null || workspace != Workspace.EXPORT) return;
        researchSwitch.setEnabled(researchLoaded && !researchSaving && !AnalysisService.maintenance());
        if (researchSaving) return;
        researchSwitch.setChecked(researchEnabled);
        if (!researchProblem.isEmpty()) { set(researchStatus, researchProblem); return; }
        if (!researchLoaded) { researchSetting(null); return; }
        String last = lastResearchProgress.isEmpty() ? "" : "\n" + lastResearchProgress;
        if (!researchEnabled) { set(researchStatus, "Выключено. Сохранённые серии остаются в архиве." + last); return; }
        if (engine == null) {
            set(researchStatus, service != null && service.active() ? "Загрузка анализа…" :
                    "Включено. Запустите анализ на экране «Рынок». Для сбора при сворачивании выберите «В фоне»." + last);
            return;
        }
        String report = engine.backgroundResearchStatus();
        set(researchStatus, report.isEmpty() || report.equals(BackgroundResearch.OFF) ?
                "Включено. Ожидаем следующего цикла анализа." : report);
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
            String value=result+"\n\nРабота приложения\n"+AppHealth.summary(application)+"\nОтчёт сохраняется локально. Автоотправки нет.";
            ui.post(()->{if(!isDestroyed()&&target==exportSpace)target.setText(value);});
        });
    }
    private void applyWorkspace(){
        syncBack();
        if(full)return;syncDeck();
        if (workspace == Workspace.EXPORT && !researchSaving) {
            researchProblem = "";
            researchSetting(null);
        }
        refreshExportSpace();run.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        if(marketHeader!=null)marketHeader.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        if(chartPanel!=null)chartPanel.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,LinearLayout> e:panels.entrySet())e.getValue().setVisibility(e.getKey()==workspace?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,Button> e:navigation.entrySet())style(e.getValue(),e.getKey()==workspace||e.getKey()==Workspace.EXPORT&&(workspace==Workspace.HISTORY||workspace==Workspace.RESEARCH));
        if(historyIntro!=null)set(historyIntro,archiveSelection()+"\nОпубликованные точки и наблюдаемые причины отсутствия прогноза — раздельно.");
    }
    private void selectWorkspace(Workspace w){
        assetPicker(false);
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
            s.append("\n\nСвободно на устройстве: ").append(DeviceBudget.usableBytes(app.getFilesDir())/1048576).append(" МиБ. Физический размер БД и WAL не равен логическому бюджету.");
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
        final long[] series={0};
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(ActualModelCohort j=new ActualModelCohort(app,ActualModelCohort.NAME);Store store=new Store(app)){
            ActualCohortPlan p=action==0?j.register(id):j.plan(id);
            if(action==2&&p==null)throw new IOException("Для этого рынка нет серии");
            if(p!=null)series[0]=p.id;
            report[0]=action==2?j.seal(store,series[0]):j.status(id)+"\n\n"+store.cohortCapacity(System.currentTimeMillis());
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=dialog().setTitle("Будущая проверка моделей").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null&&action==2)d.setPositiveButton("Экспорт",(x,w)->{pendingCohortId=series[0];Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"ENAVERSE-actual-cohort-"+series[0]+".env");try{startActivityForResult(i,EXPORT_ACTUAL_COHORT);}catch(ActivityNotFoundException ex){pendingCohortId=0;set(maintenanceStatus,"Выбор файла недоступен");}});d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void exportActualCohort(Uri uri,long series,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->exportActualCohort(uri,series,attempt+1),150);return;}
        if(isDestroyed())return;final Context app=getApplicationContext();
        boolean ok=AnalysisService.maintain(service,()->{
            byte[] expected;try(ActualModelCohort j=new ActualModelCohort(app,ActualModelCohort.NAME)){expected=j.exportEvidence(series);}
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
        EditText days=new EditText(this);days.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);days.setText(getString(R.string.integer_input,14));days.setHint("Дней: 1–14");form.addView(days);
        EditText until=new EditText(this);until.setSingleLine(true);until.setText(java.time.Instant.ofEpochMilli(System.currentTimeMillis()/MIN*MIN).toString());until.setHint("Конец диапазона UTC");form.addView(until);
        EditText lookback=new EditText(this);lookback.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);lookback.setText(getString(R.string.integer_input,60));lookback.setHint("Lookback минут");form.addView(lookback);
        EditText horizon=new EditText(this);horizon.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);horizon.setText("5");horizon.setHint("Горизонт: 1–5");form.addView(horizon);
        EditText delay=new EditText(this);delay.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);delay.setText(getString(R.string.integer_input,5000));delay.setHint("Задержка решения, мс (0–30000)");form.addView(delay);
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
        dialog().setTitle("L10 · "+selected).setItems(new String[]{"Обучить фиксированный Ridge · 14 суток","Зарегистрировать будущую проверку · 14 суток","Запечатать будущую проверку","Последний итог / drift","Реестр кандидатов","Допуск production","Проверить отдельное OOS-окно · 12 суток","Назначить исследовательский champion","Вернуть предыдущий исследовательский champion","Исполнить готовое переобучение","Память исследований / L06 drift","L14 · Воспроизводимость модели","Подготовить переобучение из памяти противоречий"},(d,i)->{
            if(i==0||i==1||i==5||i==6||i==7||i==8||i==11||i==12)dialog().setTitle("Горизонт").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(x,h)->{if(i==7||i==8)dialog().setTitle("Изменить только исследовательскую версию?").setMessage("Только после проверки сохранённых доказательств. Рабочие прогнозы и торговые операции не изменяются.").setNegativeButton("Отмена",null).setPositiveButton("Подтверждаю",(a,b)->runLifecycle(null,i,h+1)).show();else if(i==12)dialog().setTitle("Запланировать исследовательское обучение?")
                .setMessage("Только на будущих данных. Исходы закрытой контрольной выборки не станут учебными. Рабочие прогнозы не изменятся.")
                .setNegativeButton("Отмена",null).setPositiveButton("Подготовить",(a,b)->runLifecycle(null,i,h+1)).show();
                else runLifecycle(null,i,h+1);}).show();else runLifecycle(null,i,1);
        }).setNegativeButton("Отмена",null).show();
    }
    private void runLifecycle(String name,int mode,int h){
        final Context app=getApplicationContext();final String market=selected;final File datasets=datasetDirectory();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            if(mode==0||mode==1||mode==2||mode==6||mode==7||mode==8||mode==9||mode==11||mode==12)DeviceBudget.requireNormalResearch(app);
            try(com.enaclee.enaverse.data.ModelLifecycle life=new com.enaclee.enaverse.data.ModelLifecycle(app)){
            if(mode==12){
                try(ActualModelCohort cohort=new ActualModelCohort(app,ActualModelCohort.NAME)){
                    report[0]=life.queueContradictionStudy(cohort,market,h);
                }
                return;
            }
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
                else{report[0]=life.trainFresh(store,datasets,market,h);return;}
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
        EditText seq=new EditText(this);seq.setSingleLine(true);seq.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);seq.setText(getString(R.string.integer_input,lastFrame));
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
        super.onActivityResult(request,result,data);if(request==EXPORT_ZIP){String market=pendingZipMarket;pendingZipMarket=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&market!=null)writeZip(data.getData(),market,0);return;}if(request==EXPORT_DATASET){String name=pendingDatasetName;pendingDatasetName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportDataset(data.getData(),name);return;}if(request==EXPORT_HISTORY){String name=pendingHistoryFile;pendingHistoryFile=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeHistory(data.getData(),name);else if(name!=null&&name.matches("history-page-[0-9]+\\.json"))new File(getCacheDir(),name).delete();return;}if(request==EXPORT_ACTUAL_COHORT){long series=pendingCohortId;pendingCohortId=0;if(series>0&&result==RESULT_OK&&data!=null&&data.getData()!=null)exportActualCohort(data.getData(),series,0);return;}if(request==EXPORT_PROSPECTIVE){if(result==RESULT_OK&&data!=null&&data.getData()!=null)exportProspective(data.getData(),0);return;}if(request==EXPORT_CAPTURE){String name=pendingCaptureName;pendingCaptureName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportCapture(data.getData(),name,0);return;}
    }
    private static final int NOTICE_PERMISSION=701;
    private boolean waitingForNotice;
    private void startSession(){
        if(!visible||waitingForNotice||AnalysisService.maintenance()||service!=null&&service.active())return;
        android.os.PowerManager pm=getSystemService(android.os.PowerManager.class);
        boolean unrestricted=pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());
        String battery=unrestricted?"Для приложения отключена оптимизация батареи.":"Для долгой записи проверь режим батареи приложения. Ограничения Android могут прерывать поток.";
        dialog().setTitle("Собирать данные в фоне?")
            .setMessage("В фоне анализ продолжится при сворачивании и с выключенным экраном. Это расходует заряд и трафик. Остановить можно здесь или в уведомлении.\n\n«На экране» завершает сбор при сворачивании.\n\n"+battery)
            .setPositiveButton("В фоне",(d,w)->{
                if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                    waitingForNotice=true;
                    requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},NOTICE_PERMISSION);
                }else launchSession(true);
            })
            .setNegativeButton("На экране",(d,w)->launchSession(false))
            .setNeutralButton("Батарея",(d,w)->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
                catch(RuntimeException e){Toast.makeText(this,"Открой настройки батареи ENAVERSE в Android",Toast.LENGTH_LONG).show();}
            }).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){
        super.onRequestPermissionsResult(code,permissions,results);
        if(code!=NOTICE_PERMISSION||!waitingForNotice)return;
        waitingForNotice=false;
        if(!visible||isFinishing()||isDestroyed())return;
        if(results.length==0||results[0]!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            dialog().setTitle("Уведомления отключены")
                .setMessage("Android может скрыть кнопку остановки в уведомлении. Остановить сбор можно на экране «Рынок».")
                .setPositiveButton("Включить фон",(d,w)->launchSession(true))
                .setNegativeButton("Только на экране",(d,w)->launchSession(false)).show();
        }else launchSession(true);
    }
    private void launchSession(boolean background){
        if(!visible||AnalysisService.maintenance()||service!=null&&service.active())return;
        try{
            startForegroundService(new Intent(this,AnalysisService.class).putExtra(AnalysisService.BACKGROUND,background)
                    .putExtra(AnalysisService.PRIMARY,selected).putExtra(AnalysisService.COMPARE,venuesEnabled));
            set(status,"Запуск анализа…");
            Toast.makeText(this,background?"Выбран фоновый сбор":"Сбор до сворачивания",Toast.LENGTH_SHORT).show();
        }catch(RuntimeException e){set(status,"Не удалось запустить анализ");}
    }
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
        if(orderFlow)head+="\n"+ExecutionMap.summary(v.flow,t,interval*1000L,System.currentTimeMillis(),printFilter,!shortOnly);
        if(shortOnly)return head;
        if(interval!=60)return head+"\nFootprint по ценовым зонам доступен на 1м.";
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
    private void clearCards(String reason){
        if(marketCards!=null)marketCards.clear(reason);
    }
    private void showCardDetail(MarketCards.Section section){
        Engine.View view=lastView;
        if(view==null||engine()==null||!selected.equals(view.market.id)){
            dialog().setTitle(section.title).setMessage("Запусти анализ и дождись данных выбранного рынка.")
                .setPositiveButton("Закрыть",null).show();
            return;
        }
        long at=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        String title=view.market.symbol+(view.market.category.equals("spot")?" · спот":" · фьючерс");
        AlertDialog.Builder details=dialog().setTitle(title).setPositiveButton("Закрыть",null);
        String body;
        switch(section){
            case FLOW:
                body=MarketPresentation.flowDetail(view,at,elapsed)+"\n\n"+corridor(view,at);
                break;
            case LINKS:
                body=MarketPresentation.linksDetail(view,at);
                break;
            case DEPTH:
                body=MarketPresentation.impactBrief(view.impact,at,elapsed)
                    +"\n\nСумма расчёта 10 000 USDT. Сравниваем лучшую цену со средней по видимым заявкам на 50 уровнях. "
                    +"Если заявок не хватает, показываем доступный объём. 1 б.п. = 0,01 %. Комиссии и задержка не учтены.";
                details.setNeutralButton("Глубина за 5 минут",(d,i)->{
                    selectChart(ChartKind.IMPACT);workspaceScroll.smoothScrollTo(0,chartPanel.getTop());
                });
                break;
            case SCALP:
                body="Поток сделок и стакан · 60 секунд\n"
                    +"В ошибку на карточке входят только готовые оценки. Для сравнения берём вариант без изменения цены. "
                    +"Чем меньше средняя ошибка, тем лучше. 1 б.п. = 0,01 %.\n\n"
                    +AutoScalpDisplay.learningDetail(view,at,elapsed)+"\n\n"
                    +MarketPresentation.autoScalp(view,at);
                details.setNeutralButton("Ошибки и пропуски",(d,i)->showModelReview())
                    .setNegativeButton("Все рынки",(d,i)->showAllLearning());
                break;
            case CANDLES:
                body=MarketPresentation.candleCheck(view,at,elapsed);
                break;
            default:return;
        }
        String stamp=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(at));
        details.setMessage(section.title+" · снимок на "+stamp+"\n\n"+body).show();
    }
    private void updateSessions(){
        long now=System.currentTimeMillis();MarketSessions.State s=MarketSessions.at(now);
        if(sessionButton!=null)sessionButton.setText(getString(R.string.current_session,s.title()));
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
        updateVenues();
        updateSessions();
        if(captureStatus!=null&&service!=null)set(captureStatus,service.captureReport());
        if(archiveStatus!=null&&service!=null)set(archiveStatus,service.archiveReport());
        Engine e=engine();if(e!=listening){detach();listening=e;if(e!=null)e.listen(this::requestRender);}
        if(!full){String label=service!=null&&service.active()?"Остановить анализ":"Запустить анализ";set(run,service!=null&&service.active()?"Остановить":"Запустить");run.setContentDescription(label);run.setEnabled(service!=null&&!AnalysisService.maintenance());}
        if(zipButton!=null)zipButton.setEnabled(service!=null&&!AnalysisService.maintenance()&&!researchSaving);
        renderResearch(e);
        if(!full&&!workspace.chart())return;
        if(e==null){if(pulse!=null)pulse.update(null);for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.update(null);updateLivePanels(null,null);clearCards(service!=null&&service.active()?"Ждём данные рынка":"Анализ не запущен");lastView=null;set(status,service==null?"Подключение к ядру…":service.active()?"Загрузка истории…":service.startProblem().isEmpty()?"Анализ остановлен":service.startProblem());set(price,"—");set(quoteNote,"");chart.update(null,dark);if(full)set(fullInfo,"Анализ не запущен");else for(TextView v:Arrays.asList(forecast,structure,flow,profile,deriv,frames,footprint,cross,research,diag,regimeText))set(v,"Нет активных данных");return;}
        if(lastView!=null&&lastView.livePressure!=null&&System.currentTimeMillis()-lastView.livePressure.at>2000){
            set(fullInfo,"Быстрый анализ: ожидание свежего снимка");
            chart.postInvalidateOnAnimation();if(pulse!=null)pulse.postInvalidateOnAnimation();for(com.enaclee.enaverse.ui.AnalyticsPanel panel:analytics)panel.postInvalidateOnAnimation();
            if(liveFootprint!=null)liveFootprint.postInvalidateOnAnimation();if(liveHeatmap!=null)liveHeatmap.postInvalidateOnAnimation();
            // Each card expires on its own clock. A short gap in the order book
            // must not erase a valid closed-minute comparison.
            if(depthPlot!=null)depthPlot.postInvalidateOnAnimation();
            if(!full)set(quoteNote,"Проверка свежести…");
        }
        if(!visible||isDestroyed()||!snapshotBusy.compareAndSet(false,true))return;
        final String wanted=selected;final long layout=layoutRevision;final int tf=interval;final boolean mode=scalpMode,archiveLayers=full||workspace.chart(),pairArchive=archiveLayers;
        if(archiveLayers)requestChartEvidence(e,wanted);
        liveSnapshots.execute(()->{
            try{
                long now=System.currentTimeMillis();List<Market> markets=e.markets();String id=wanted;
                boolean found=false;for(Market m:markets)if(m.id.equals(id)){found=true;break;}
                if(!found)id=fallback(id);
                e.requestRegime(id);
                e.requestScalp(mode&&tf==60?id:null);
                Engine.View v=e.view(id,now,tf);
                // Format the diagnostic archive separately from Android layout and input handling.
                final String archiveText=v==null?"":diagnosticText(v,now,e.overview(now));
                EvidenceSnapshot cache=evidenceSnapshot;com.enaclee.enaverse.data.ChartEvidence cached=cache==null?null:cache.evidence;
                final com.enaclee.enaverse.data.ChartEvidence evidence=archiveLayers&&cache!=null&&cache.owner.equals(e.sessionId())&&cached!=null&&id.equals(cached.market)&&cached.readAt<=now?cached:null;
                final String actual=id;
                ui.post(()->{snapshotBusy.set(false);if(!visible||isDestroyed()||engine()!=e)return;if(layout!=layoutRevision||!selected.equals(wanted)||interval!=tf||scalpMode!=mode){render();return;}
                    if(v==null){lastView=null;clearCards("Нет снимка выбранного рынка");return;}if(!wanted.equals(actual)){selected=actual;getPreferences(MODE_PRIVATE).edit().putString("market",actual).apply();chart.resetViewport();sourceKey="";Toast.makeText(this,"Источник недоступен. Выбран основной рынок.",Toast.LENGTH_SHORT).show();}
                    lastView=v;lastChartEvidence=evidence;renderSnapshot(v,now,markets,archiveText,evidence);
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
    private static String bybitStatus(Engine.View v){
        String status=v.error+" "+v.rest;
        for(String code:new String[]{"451","403","429","503"})
            if(status.contains("HTTP "+code)||status.contains("HTTP_"+code))return "Bybit · HTTP "+code;
        return "Ждём данные Bybit";
    }
    private static String diagnosticText(Engine.View v,long now,String overview){
        return "\nНаблюдение UTC: "+java.time.Instant.ofEpochMilli(now)+"\n"+MarketPresentation.quote(v.quote,now)
            +"\n"+MarketPresentation.movement(v,now)+"\n"+MarketPresentation.livePressure(v,now)
            +"\n"+MarketPresentation.autoScalp(v,now)+"\n"+MarketPresentation.scenario(v,now)
            +"\n"+MarketPresentation.flowSummary(v,now)+"\n"+overview;
    }
    private void renderSnapshot(Engine.View v,long now,List<Market> markets,String archiveText,com.enaclee.enaverse.data.ChartEvidence evidence){
        try{
            String name=v.market.symbol+(v.market.category.equals("spot")?" · спот":" · фьючерс");
            String q=v.quote==null?(v.bars.isEmpty()?"—":price(v.bars.get(v.bars.size()-1).c)):price(v.quote.mid());
            chart.update(v,dark,evidence);chart.refreshOffscreenPanels();updateLivePanels(v,evidence);
            long elapsed=android.os.SystemClock.elapsedRealtime();Engine activeEngine=engine();if(activeEngine!=null&&(lastChartMetricsElapsed<0||elapsed-lastChartMetricsElapsed>=10000)){lastChartMetricsElapsed=elapsed;org.json.JSONObject metrics=chart.renderMetrics();if(liveFootprint!=null)metrics.put("footprint",liveFootprint.renderMetrics());if(liveHeatmap!=null)metrics.put("heatmap",liveHeatmap.renderMetrics());metrics.put("active_plot",gallery()?"GALLERY":focus.name());metrics.put("price_plot_visible",chart.isShown()&&chart.getHeight()>0);activeEngine.chartPerformance(metrics);}
            long displayedAt=System.currentTimeMillis();String summary=scalpMode?MarketPresentation.learningBrief(v,displayedAt):"Скальпинг доступен на интервале 1м";
            if(full)summary=focus.hint+"\n\n"+summary+"\n\nПроскальзывание · 10 000 USDT\n"+MarketPresentation.impactBrief(v.impact,displayedAt,elapsed)+"\n\n"+MarketPresentation.livePressure(v,displayedAt)+"\n"+corridor(v,displayedAt);
            lastSnapshotSession=activeEngine==null?"":activeEngine.sessionId();lastSnapshotAt=now;
            lastMarketSnapshot=v.market.id+"\n"+MarketPresentation.contextNote(v,displayedAt)+"\nЭкран · "+(gallery()?"Все графики":focus.title)+"\n"+summary+archiveText;
            if(marketCards!=null&&!gallery())marketCards.update(v,displayedAt,elapsed);
            if(full){set(price,name+"   "+q+(v.quote==null&&!v.bars.isEmpty()?" · закрытие":v.quote!=null&&!v.quote.fresh(displayedAt,android.os.SystemClock.elapsedRealtime())?" · устарело":""));set(fullInfo,summary+(chart.selectedMinute()<0?"":"\n"+candleDetail(v,false)));return;}
            long quoteClock=android.os.SystemClock.elapsedRealtime();
            boolean quoteFresh=v.quote!=null&&v.quote.fresh(displayedAt,quoteClock);
            set(status,quoteFresh?"Середина спреда Bybit":"Нет свежей котировки");
            set(price,q);
            set(quoteNote,quoteFresh?v.quote.age(displayedAt,quoteClock)+" мс назад":
                v.quote==null?(v.bars.isEmpty()?bybitStatus(v):"Последнее закрытие"):"Котировка устарела");
            populateSources(markets,selected);updateSessions();
            set(footprint,focus!=ChartKind.PRICE||chart.selectedMinute()<0?"":candleDetail(v,true));


        }catch(Exception ex){if(full)set(fullInfo,"Ошибка отображения: "+ex.getClass().getSimpleName());else set(status,"Ошибка отображения: "+ex.getClass().getSimpleName());}
    }
}
