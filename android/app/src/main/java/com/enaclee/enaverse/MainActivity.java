package com.enaclee.enaverse;
import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import java.io.*;
import com.enaclee.enaverse.data.Store;
import com.enaclee.enaverse.data.ResearchBackup;
import com.enaclee.enaverse.data.ResearchLedger;
import com.enaclee.enaverse.data.EvidenceBackup;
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
    private static final int EXPORT_BACKUP=710,IMPORT_BACKUP=711,EXPORT_EVIDENCE=713,IMPORT_EVIDENCE=714,EXPORT_CAPTURE=715,EXPORT_PROSPECTIVE=716,EXPORT_ACTUAL_COHORT=717;
    private String pendingCaptureName,pendingDatasetName;private static final int EXPORT_DATASET=719;
    private TextView maintenanceStatus,updateStatus,captureStatus,archiveStatus,regimeText;private Button updateButton;private volatile boolean updating=false;private File pendingApk;private AppUpdater.Release pendingRelease;
    private final AtomicBoolean pending=new AtomicBoolean(),snapshotBusy=new AtomicBoolean();
    private final java.util.concurrent.ExecutorService snapshots=java.util.concurrent.Executors.newSingleThreadExecutor();
    private Engine.View lastView;private boolean scalpMode=false;private boolean[] layers={true,true,true,true};private Button scalpButton;private TextView scalpInfo;private LinearLayout scalpCard;
    private AnalysisService service;private Engine listening;private boolean bound=false;private volatile boolean visible=false;
    private boolean dark=true,full=false,showDiag=false,showCross=false,showFoot=false,showResearch=false;
    private String selected="linear:BTCUSDT",sourceKey="";
    private Workspace workspace=Workspace.MARKET;
    private final EnumMap<Workspace,LinearLayout> panels=new EnumMap<>(Workspace.class);
    private final EnumMap<Workspace,Button> navigation=new EnumMap<>(Workspace.class);
    private LinearLayout chartPanel;private ScrollView workspaceScroll;private TextView workspaceTitle,marketFacts,marketUnknown,historyIntro;
    private int modelHorizon=5;private long layoutRevision;private boolean historyBusy;private String pendingHistoryFile;private static final int EXPORT_HISTORY=718;
    private int interval=60;private long savedAnchor=Long.MAX_VALUE,savedSelection=-1;private int savedBars=55;private double savedPriceScale=1;
    private LinearLayout root,assetRow,sourceRow,intervalRow;private TextView status,price,quoteNote,forecast,structure,profile,flow,deriv,frames,footprint,cross,diag,research,fullInfo;private Button run,theme,diagToggle,crossToggle,footToggle,researchToggle;private MarketChart chart;
    private final Map<String,Button> assets=new LinkedHashMap<>(),sources=new LinkedHashMap<>();private final Map<Integer,Button> intervals=new LinkedHashMap<>();
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder binder){service=((AnalysisService.LocalBinder)binder).service();render();}
        @Override public void onServiceDisconnected(ComponentName n){detach();service=null;render();}
    };
    private final Runnable tick=new Runnable(){@Override public void run(){if(!visible)return;render();ui.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);dark=getPreferences(MODE_PRIVATE).getBoolean("dark",true);selected=getPreferences(MODE_PRIVATE).getString("market","linear:BTCUSDT");interval=getPreferences(MODE_PRIVATE).getInt("interval",60);if(!ChartSeries.valid(interval))interval=60;scalpMode=getPreferences(MODE_PRIVATE).getBoolean("cscalp",false)&&interval==60;
        workspace=Workspace.restore(getPreferences(MODE_PRIVATE).getString("workspace",scalpMode?"SCALP":"MARKET"));
        if(b!=null){workspace=Workspace.restore(b.getString("workspace",workspace.name()));modelHorizon=Math.max(1,Math.min(5,b.getInt("modelHorizon",5)));historyMarket=b.getString("historyMarket","");pendingHistoryFile=b.getString("pendingHistoryFile");pendingCaptureName=b.getString("pendingCaptureName");pendingDatasetName=b.getString("pendingDatasetName");selected=b.getString("market",selected);interval=b.getInt("interval",interval);full=b.getBoolean("full");scalpMode=b.getBoolean("scalp",scalpMode)&&interval==60;savedAnchor=b.getLong("anchor",Long.MAX_VALUE);savedBars=b.getInt("bars",55);savedPriceScale=b.getDouble("priceScale",1);savedSelection=b.getLong("selection",-1);}
        final Context app=getApplicationContext();snapshots.execute(()->retireLegacyLogin(app));
        if(!ChartSeries.valid(interval))interval=60;if(!full){scalpMode=workspace==Workspace.SCALP;if(scalpMode)interval=60;}build();setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
    }
    /** Narrow upgrade cleanup of retired login material; never opens or deletes a database. */
    private static void retireLegacyLogin(Context app){
        android.content.SharedPreferences marker=app.getSharedPreferences("MainActivity",Context.MODE_PRIVATE);
        if(marker.getBoolean("retired_chat_login_v1",false))return;
        try{
            java.security.KeyStore ks=java.security.KeyStore.getInstance("AndroidKeyStore");ks.load(null);
            if(ks.containsAlias("enaverse-assistant-oauth-v1"))ks.deleteEntry("enaverse-assistant-oauth-v1");
            if(app.deleteSharedPreferences("assistant-auth-v1")&&app.deleteSharedPreferences("AssistantActivity"))
                marker.edit().putBoolean("retired_chat_login_v1",true).commit();
        }catch(Exception e){android.util.Log.w("ENAVERSE","Legacy login cleanup will retry on next launch");}
    }
    @Override protected void onSaveInstanceState(Bundle b){saveViewport();b.putString("market",selected);b.putString("workspace",workspace.name());b.putInt("modelHorizon",modelHorizon);b.putString("historyMarket",historyMarket);b.putString("pendingCaptureName",pendingCaptureName);b.putString("pendingDatasetName",pendingDatasetName);b.putString("pendingHistoryFile",pendingHistoryFile);b.putInt("interval",interval);b.putBoolean("full",full);b.putBoolean("scalp",scalpMode);b.putLong("anchor",savedAnchor);b.putInt("bars",savedBars);b.putDouble("priceScale",savedPriceScale);b.putLong("selection",savedSelection);super.onSaveInstanceState(b);}
    @Override protected void onStart(){super.onStart();visible=true;bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);ui.post(tick);}
    @Override protected void onStop(){visible=false;ui.removeCallbacks(tick);detach();if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){if(Build.VERSION.SDK_INT>=33)updateBackCallback(false);snapshots.shutdownNow();super.onDestroy();}
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);windowMode();}
    private boolean handleInternalBack(){if(full){toggleFull();return true;}if(workspace!=Workspace.MARKET){selectWorkspace(Workspace.MARKET);return true;}return false;}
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
    private void detach(){if(listening!=null){listening.listen(null);listening=null;}}
    private Engine engine(){return service==null?null:service.engine();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private int fg(){return dark?0xfffafafa:0xff09090b;}private int bg(){return dark?Color.BLACK:0xfffafafa;}
    private int surface(){return dark?0xff101010:Color.WHITE;}private int muted(){return dark?0xffa3a3a3:0xff52525b;}
    private int border(){return dark?0xff303030:0xffe4e4e7;}
    private GradientDrawable shape(int color,int edge,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));d.setStroke(dp(1),edge);return d;}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(secondary?muted():fg());v.setLineSpacing(dp(3),1f);v.setPadding(0,dp(3),0,dp(3));return v;}
    private void set(TextView v,String s){if(v!=null&&!s.contentEquals(v.getText()))v.setText(s);}
    private Button btn(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(13);b.setMinHeight(dp(48));b.setMinimumHeight(dp(48));b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(10),dp(5),dp(10),dp(5));b.setElevation(0);style(b,false);return b;}
    private void style(Button b,boolean active){if(b.getTag() instanceof Boolean&&((Boolean)b.getTag())==active)return;b.setTag(active);b.setTextColor(active?bg():fg());b.setBackground(shape(active?fg():surface(),active?fg():border(),6));b.setBackgroundTintList(null);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private void addButton(LinearLayout row,Button b){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.setMargins(0,0,dp(6),0);row.addView(b,lp);}
    private void horizontalScroll(LinearLayout parent,LinearLayout row){HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(row);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);parent.addView(scroll,lp);}
    private LinearLayout card(String title){LinearLayout box=column();box.setPadding(dp(13),dp(10),dp(13),dp(10));box.setBackground(shape(surface(),border(),10));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);root.addView(box,lp);TextView header=text(title,15,false);header.setTypeface(null,Typeface.BOLD);box.addView(header);return box;}
    private TextView cardBody(String title){LinearLayout box=card(title);TextView body=text("—",14,false);box.addView(body);return body;}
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
            int side=immersive?dp(8):0,vertical=immersive?dp(3):0;
            v.setPadding(side+safe.left,vertical+safe.top,side+safe.right,vertical+safe.bottom);return i;
        });
        ViewCompat.requestApplyInsets(target);
    }
    private void saveViewport(){if(chart!=null){savedAnchor=chart.anchor();savedBars=chart.visibleBars();savedPriceScale=chart.priceScale();savedSelection=chart.selectedMinute();}}
    private void toggleFull(){saveViewport();full=!full;if(!full){workspace=scalpMode?Workspace.SCALP:Workspace.MARKET;getPreferences(MODE_PRIVATE).edit().putString("workspace",workspace.name()).apply();}if(full&&savedAnchor==Long.MAX_VALUE)savedBars=Math.max(savedBars,100);setRequestedOrientation(full?ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE:ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);build();render();}
    private void choose(String id){if(!selected.equals(id)){selected=id;getPreferences(MODE_PRIVATE).edit().putString("market",id).apply();lastView=null;chart.update(null,dark);chart.resetViewport();applyWorkspace();if(engine()==null)populateSources(Market.defaults(),id);render();}}
    private void setInterval(int sec){interval=sec;if(sec!=60){scalpMode=false;if(!full&&workspace==Workspace.SCALP){workspace=Workspace.MARKET;getPreferences(MODE_PRIVATE).edit().putString("workspace",workspace.name()).apply();applyWorkspace();}}getPreferences(MODE_PRIVATE).edit().putInt("interval",sec).putBoolean("cscalp",scalpMode).apply();lastView=null;chart.update(null,dark);chart.interval(sec);syncChartMode();for(Map.Entry<Integer,Button> item:intervals.entrySet())style(item.getValue(),item.getKey()==sec);render();}
    private void syncChartMode(){if(chart!=null){chart.mode(scalpMode);chart.layers(layers[0],layers[1],layers[2],layers[3]);}if(scalpButton!=null)style(scalpButton,scalpMode);if(scalpCard!=null)scalpCard.setVisibility(scalpMode?View.VISIBLE:View.GONE);}
    private void toggleScalp(){
        if(!full){selectWorkspace(workspace==Workspace.SCALP?Workspace.MARKET:Workspace.SCALP);return;}
        scalpMode=!scalpMode;if(scalpMode&&interval!=60){interval=60;lastView=null;chart.update(null,dark);chart.interval(60);for(Map.Entry<Integer,Button> a:intervals.entrySet())style(a.getValue(),a.getKey()==60);}
        getPreferences(MODE_PRIVATE).edit().putBoolean("cscalp",scalpMode).putInt("interval",interval).apply();syncChartMode();
        if(scalpMode&&service!=null&&!service.active())startSession();render();
    }
    private void layerDialog(){
        boolean[] chosen=layers.clone();new AlertDialog.Builder(this).setTitle("Слои графика").setMultiChoiceItems(new String[]{"Крупные исполнения","Профиль объёма","Структура и уровни","Правая зона сценариев"},chosen,(d,i,on)->chosen[i]=on).setNegativeButton("Отмена",null).setPositiveButton("Применить",(d,w)->{layers=chosen;syncChartMode();}).show();
    }
    private void toolbar(LinearLayout parent){
        intervalRow=horizontal();intervals.clear();for(int sec:ChartSeries.INTERVALS){Button b=btn(MarketChart.label(sec));intervals.put(sec,b);style(b,sec==interval);b.setOnClickListener(v->setInterval(sec));addButton(intervalRow,b);}horizontalScroll(parent,intervalRow);
        LinearLayout row=horizontal();scalpButton=btn("CScalp");style(scalpButton,scalpMode);scalpButton.setOnClickListener(v->toggleScalp());Button layer=btn("Слои"),minus=btn("−"),plus=btn("+"),live=btn("LIVE"),screen=btn(full?"Выйти":"На весь экран");
        layer.setOnClickListener(v->layerDialog());minus.setOnClickListener(v->chart.zoom(.75f));plus.setOnClickListener(v->chart.zoom(1.33f));live.setOnClickListener(v->chart.live());screen.setOnClickListener(v->toggleFull());
        addButton(row,scalpButton);addButton(row,layer);addButton(row,minus);addButton(row,plus);addButton(row,live);addButton(row,screen);horizontalScroll(parent,row);
    }
    private void build(){
        layoutRevision++;panels.clear();navigation.clear();chartPanel=null;workspaceScroll=null;marketFacts=marketUnknown=historyIntro=null;
        windowMode();sourceKey="";assets.clear();sources.clear();scalpCard=null;scalpInfo=null;
        root=column();root.setBackgroundColor(bg());root.setPadding(dp(12),dp(10),dp(12),dp(10));
        if(full){setContentView(root);protectInsets(root,true);
            price=text(selected,18,false);root.addView(price);toolbar(root);
            chart=new MarketChart(this);chart.setTag("market-chart");chart.interval(interval);chart.restoreViewport(savedAnchor,savedBars,savedSelection);chart.restorePriceScale(savedPriceScale);syncChartMode();chart.onSelection(this::render);root.addView(chart,new LinearLayout.LayoutParams(-1,0,1));
            fullInfo=text("",12,true);fullInfo.setMaxLines(2);root.addView(fullInfo);return;}
        LinearLayout content=root,shell=column();shell.setBackgroundColor(bg());setContentView(shell);
        protectInsets(shell,false);
        LinearLayout title=horizontal();title.setPadding(dp(12),dp(4),dp(12),dp(2));TextView name=text("enaverse",25,false);name.setTypeface(null,Typeface.BOLD);title.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        workspaceTitle=text(workspace.label,14,true);title.addView(workspaceTitle);Button menu=btn("⋯");menu.setContentDescription("Настройки и резервные копии");menu.setOnClickListener(v->selectWorkspace(Workspace.SETTINGS));title.addView(menu);shell.addView(title);
        workspaceScroll=new ScrollView(this);workspaceScroll.setFillViewport(true);workspaceScroll.setBackgroundColor(bg());workspaceScroll.addView(content);shell.addView(workspaceScroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout nav=horizontal();nav.setPadding(dp(6),dp(4),dp(6),dp(4));
        for(Workspace w:new Workspace[]{Workspace.MARKET,Workspace.SCALP,Workspace.RESEARCH,Workspace.HISTORY}){
            Button button=btn(w==Workspace.RESEARCH?"Исслед.":w.label);button.setTextSize(11);button.setPadding(dp(2),dp(4),dp(2),dp(4));button.setContentDescription(w.label);button.setId(View.generateViewId());navigation.put(w,button);
            button.setOnClickListener(v->selectWorkspace(w));nav.addView(button,new LinearLayout.LayoutParams(0,-2,1));
        }shell.addView(nav);
        shell.requestApplyInsets();
        root=content;
        LinearLayout state=card("Состояние ядра");status=text("Подключение…",13,true);state.addView(status);
        run=btn("Запустить анализ");run.setOnClickListener(v->{if(service!=null&&service.active())stopSession();else startSession();});state.addView(run);
        assetRow=horizontal();for(String a:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE","GOLD")){Button b=btn(a);assets.put(a,b);b.setOnClickListener(v->choose("linear:"+(a.equals("GOLD")?"XAUUSDT":a+"USDT")));addButton(assetRow,b);}horizontalScroll(root,assetRow);
        sourceRow=horizontal();horizontalScroll(root,sourceRow);
        chartPanel=column();chartPanel.setTag("panel-CHART");content.addView(chartPanel);root=chartPanel;
        LinearLayout quote=card("Рынок");price=text("—",26,false);price.setTypeface(null,Typeface.BOLD);quote.addView(price);quoteNote=text("Нет свежей котировки",13,true);quote.addView(quoteNote);
        marketFacts=text("Ожидание данных",14,false);quote.addView(marketFacts);marketUnknown=text("",12,true);quote.addView(marketUnknown);
        LinearLayout tools=horizontal();Button compare=btn("Сравнить рынки"),note=btn("Заметка");compare.setOnClickListener(v->compareMarkets());note.setOnClickListener(v->captureObservation());addButton(tools,compare);addButton(tools,note);horizontalScroll(quote,tools);
        toolbar(root);
        chart=new MarketChart(this);chart.setTag("market-chart");chart.interval(interval);chart.restoreViewport(savedAnchor,savedBars,savedSelection);chart.restorePriceScale(savedPriceScale);syncChartMode();chart.onSelection(()->{if(!showFoot&&chart.selectedMinute()>=0){showFoot=true;footprint.setVisibility(View.VISIBLE);if(footToggle!=null)footToggle.setText("Свернуть");}render();});root.addView(chart,new LinearLayout.LayoutParams(-1,dp(350)));
        root.addView(text("Два пальца — масштаб времени. Потяни шкалу цены справа — вертикальный масштаб. Двойное касание — сброс. CScalp — анализ M1.",12,true));
        footprint=collapsible("Выбранная свеча / крупные сделки","Коснись свечи",showFoot,()->showFoot=!showFoot);
        scalpCard=card("CScalp · сценарий");
        LinearLayout horizonRow=horizontal();Button horizonButton=btn("Горизонт +"+modelHorizon+"м");horizonButton.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Горизонт модели, не таймфрейм графика").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(d,h)->{modelHorizon=h+1;horizonButton.setText("Горизонт +"+modelHorizon+"м");if(lastView!=null)set(scalpInfo,scalpSummary(lastView,System.currentTimeMillis()));}).show());horizonRow.addView(horizonButton);scalpCard.addView(horizonRow);scalpCard.addView(text("Горизонт меняет карточку сценария; график показывает весь путь +1…+5м.",12,true));
        scalpInfo=text("Ожидание расчёта по закрытым минутам",14,false);scalpCard.addView(scalpInfo);scalpCard.setVisibility(scalpMode?View.VISIBLE:View.GONE);
        forecast=cardBody("Экспериментальный прогноз · +5м");
        structure=cardBody("Структура рынка");
        flow=cardBody("Поток сделок / Order Flow");
        profile=cardBody("Объём по ценам / Volume Profile");
        deriv=cardBody("Деривативы и ликвидации");
        frames=cardBody("Контекст таймфреймов");
        cross=collapsible("Связи рынков","Ожидание синхронных данных",showCross,()->showCross=!showCross);
        research=collapsible("Проверка расчётов","Нет данных",showResearch,()->showResearch=!showResearch);
        LinearLayout regimeCard=card("Рыночные режимы · OBSERVED_STATE");
        regimeText=text("Ожидание наблюдения M1/M15/H1",13,false);regimeCard.addView(regimeText);
        Button regimeDetails=btn("Почему выбран режим");regimeDetails.setOnClickListener(v->{Engine.View current=lastView;new AlertDialog.Builder(this).setTitle("Режимы рынка").setMessage(current==null||current.regime==null?"Подтверждённого наблюдения пока нет.":current.regime.report()).setPositiveButton("Закрыть",null).show();});regimeCard.addView(regimeDetails);
        root=panel(content,Workspace.SETTINGS);
        theme=btn(dark?"Светлая тема":"Тёмная тема");theme.setOnClickListener(v->{saveViewport();dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();build();render();});root.addView(theme);
        LinearLayout updates=card("Обновление приложения");
        updateStatus=text("Установлено: "+AppUpdater.installedName(this),13,true);updates.addView(updateStatus);
        updateButton=btn("Проверить обновления");updateButton.setOnClickListener(v->checkUpdate());updates.addView(updateButton);
        LinearLayout maintenance=card("История и резервная копия");
        maintenanceStatus=text("Сохраняются свечи, прогнозы, результаты проверки и архив минутных объёмов.",12,true);maintenance.addView(maintenanceStatus);
        Button backup=btn("Сохранить резервную копию");backup.setOnClickListener(v->chooseBackup(false));maintenance.addView(backup);
        Button restore=btn("Восстановить резервную копию");restore.setOnClickListener(v->chooseBackup(true));maintenance.addView(restore);
        maintenance.addView(text("Архив состояний гипотез хранится отдельно от рыночных данных.",12,true));
        Button exportEvidence=btn("Сохранить архив гипотез");exportEvidence.setOnClickListener(v->chooseBackup(false,true));maintenance.addView(exportEvidence);
        Button importEvidence=btn("Восстановить архив гипотез");importEvidence.setOnClickListener(v->chooseBackup(true,true));maintenance.addView(importEvidence);
        root=panel(content,Workspace.HISTORY);
        LinearLayout historyCard=card("Журнал прогнозов");historyIntro=text("Выбери рынок и открой журнал. Исторический экран и будущие проверки не смешиваются.",13,true);historyCard.addView(historyIntro);
        Button historyOpen=btn("Открыть журнал · фильтры");historyOpen.setOnClickListener(v->historyDialog());historyCard.addView(historyOpen);
        Button statusHistory=btn("Причины отсутствия прогноза");statusHistory.setOnClickListener(v->attemptHistoryDialog());historyCard.addView(statusHistory);
        Button archiveMarket=btn("Рынок из локального архива");archiveMarket.setOnClickListener(v->archiveMarkets(""));historyCard.addView(archiveMarket);
        Button notes=btn("Сохранённые наблюдения");notes.setOnClickListener(v->showObservations());historyCard.addView(notes);
        Button gap=btn("Качество истории · 7 суток");gap.setOnClickListener(v->historyQuality());historyCard.addView(gap);
        Button historyAudit=btn("Проверка исходов и baseline · live-выбор");historyAudit.setOnClickListener(v->journalAudit());historyCard.addView(historyAudit);
        Button historyForward=btn("Будущие проверки · live-выбор");historyForward.setOnClickListener(v->actualCohortDialog());historyCard.addView(historyForward);
        LinearLayout captureCard=card("Запись рыночных событий");
        captureStatus=text("Запись выключена. Выбери рынок и останови анализ перед запуском записи.",12,true);captureCard.addView(captureStatus);
        Button captureButton=btn("Запустить анализ с записью выбранного рынка");captureButton.setOnClickListener(v->{
            if(service==null||service.active()||AnalysisService.maintenance()){set(captureStatus,"Сначала останови анализ.");return;}
            final String id=selected;new AlertDialog.Builder(this).setTitle("Запись "+id).setMessage("Только публичные WebSocket-события этого рынка. До 32 МиБ за сессию, до 128 МиБ суммарно. При заполнении запись остановится, анализ продолжится. Старые файлы не удаляются. Проверка и экспорт доступны в архиве событий после остановки анализа.").setNegativeButton("Отмена",null).setPositiveButton("Запустить",(d,w)->startSession(id)).show();
        });captureCard.addView(captureButton);
        Button captureArchive=btn("Архив событий · проверка и экспорт");captureArchive.setOnClickListener(v->chooseCapture());captureCard.addView(captureArchive);
        root=panel(content,Workspace.RESEARCH);
        LinearLayout index=card("Исследовательская память");index.addView(text("Проверенные результаты, причины отказа, кандидаты и следующие проверки. Не торговые сигналы.",13,true));
        Button results=btn("Журнал гипотез и моделей");results.setOnClickListener(v->researchIndex());index.addView(results);
        Button latest=btn("Последнее исследование · доказательства");latest.setOnClickListener(v->runHypothesis(null,5,1));index.addView(latest);
        LinearLayout datasets=card("Датасеты и методы проверки");
        datasets.addView(text("Фиксированные M1-выборки текущего рынка. Строгая доступность, без обучения и без подмены пропусков.",12,true));
        archiveStatus=text("Расширенная история не активна",12,true);datasets.addView(archiveStatus);
        Button archive=btn("Загрузить / продолжить 90 суток M1");archive.setOnClickListener(v->{
            if(service==null||service.active()||AnalysisService.maintenance()){set(archiveStatus,"Сначала останови анализ.");return;}
            String id=selected;new AlertDialog.Builder(this).setTitle("История "+id).setMessage("Один выбранный рынок, фиксированный диапазон до 90 суток. До шести страниц за REST цикл (15 минут). Курсор сохраняется после записи; при остановке можно продолжить. Пропуски не заполняются, доступность данных задним числом не меняется.").setNegativeButton("Отмена",null).setPositiveButton("Запустить",(d,w)->startSession(null,id)).show();
        });datasets.addView(archive);
        Button freeze=btn("Зафиксировать датасет");freeze.setOnClickListener(v->chooseDataset());datasets.addView(freeze);
        Button prospective=btn("Будущая проверка · 24 часа");prospective.setOnClickListener(v->prospectiveDialog());datasets.addView(prospective);
        Button prospectiveResult=btn("Зафиксировать итог / экспорт");prospectiveResult.setOnClickListener(v->prospectiveResult());datasets.addView(prospectiveResult);
        Button actual=btn("Forecast / CScalp · будущая проверка");actual.setOnClickListener(v->actualCohortDialog());datasets.addView(actual);
        Button journalAudit=btn("Проверить Forecast / CScalp · 7 суток");journalAudit.setOnClickListener(v->journalAudit());datasets.addView(journalAudit);
        Button multi=btn("Многорыночная проверка · 3 суток");multi.setOnClickListener(v->multiMarketDialog(0));datasets.addView(multi);
        Button scalpV2=btn("L07 · CScalp v2 / Own и Peer");scalpV2.setOnClickListener(v->multiMarketDialog(1));datasets.addView(scalpV2);
        Button scalpCal=btn("L08 · CScalp / проверка интервалов");scalpCal.setOnClickListener(v->multiMarketDialog(2));datasets.addView(scalpCal);
        Button flowStudy=btn("L07 · Поток исполнений / ablation");flowStudy.setOnClickListener(v->flowAblationDialog());datasets.addView(flowStudy);
        Button modelCatalog=btn("L07 · Реестр моделей и ограничения");modelCatalog.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Реестр моделей").setMessage(com.enaclee.enaverse.core.ResearchStudyRegistry.report()).setPositiveButton("Закрыть",null).show());datasets.addView(modelCatalog);
        Button hypotheses=btn("L09 · Поиск закономерностей");hypotheses.setOnClickListener(v->hypothesisDialog());datasets.addView(hypotheses);
        Button lifecycle=btn("L10 · Жизненный цикл моделей");lifecycle.setOnClickListener(v->lifecycleDialog());datasets.addView(lifecycle);
        Button attempts=btn("Происхождение прогнозов · 7 суток");attempts.setOnClickListener(v->attemptReport());datasets.addView(attempts);
        Button integrity=btn("Целостность исследований / лимиты");integrity.setOnClickListener(v->researchIntegrity());datasets.addView(integrity);
        Button browse=btn("Проверить сохранённый датасет");browse.setOnClickListener(v->browseDatasets());datasets.addView(browse);
        // Keep every existing action, but hide the advanced methods until requested.
        LinearLayout methods=column();while(datasets.getChildCount()>2){View child=datasets.getChildAt(2);datasets.removeViewAt(2);methods.addView(child);}methods.setVisibility(View.GONE);Button methodsToggle=btn("Методы и запуск исследований");methodsToggle.setOnClickListener(v->{boolean open=methods.getVisibility()!=View.VISIBLE;methods.setVisibility(open?View.VISIBLE:View.GONE);methodsToggle.setText(open?"Свернуть методы":"Методы и запуск исследований");});datasets.addView(methodsToggle);datasets.addView(methods);
        LinearLayout featureCard=card("Общие признаки · L04");
        featureCard.addView(text("Исследовательские значения с формулами, источниками и временем доступности. Не торговый сигнал.",12,true));
        Button featureButton=btn("Рассчитать признаки выбранного рынка");featureButton.setOnClickListener(v->showFeatures(featureButton));featureCard.addView(featureButton);
        root=panels.get(Workspace.SETTINGS);
        LinearLayout diagnostics=card("Диагностика");diagToggle=btn(showDiag?"Свернуть":"Показать технические данные");diagnostics.addView(diagToggle);
        Button about=btn("О приложении");about.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("О приложении").setMessage(BuildIdentity.report()).setPositiveButton("Закрыть",null).show());diagnostics.addView(about);
        Button copy=btn("Копировать диагностику");copy.setOnClickListener(v->{Engine e=engine();String d=e==null?BuildIdentity.report()+"\nАнализ остановлен":e.diagnostics(System.currentTimeMillis());((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENACORE",d));Toast.makeText(this,"Диагностика скопирована",Toast.LENGTH_SHORT).show();});diagnostics.addView(copy);
        diag=text("",12,true);diag.setVisibility(showDiag?View.VISIBLE:View.GONE);diagnostics.addView(diag);diagToggle.setOnClickListener(v->{showDiag=!showDiag;diag.setVisibility(showDiag?View.VISIBLE:View.GONE);diagToggle.setText(showDiag?"Свернуть":"Показать технические данные");render();});
        root=content;applyWorkspace();populateSources(Market.defaults(),selected);
    }
    private void compareMarkets(){
        Engine e=engine();if(e==null){Toast.makeText(this,"Запусти анализ для синхронного сравнения.",Toast.LENGTH_LONG).show();return;}
        final String first=selected;List<String> ids=new ArrayList<>();for(Market m:e.markets())if(!first.equals(m.id))ids.add(m.id);
        new AlertDialog.Builder(this).setTitle("Сравнить с "+first).setItems(ids.toArray(new String[0]),(d,n)->{
            final String second=ids.get(n);snapshots.execute(()->{try{List<Engine.QuoteObservation> pair=e.observeQuotes(first,second);String report=MarketPresentation.comparison(pair.get(0),pair.get(1));ui.post(()->{if(!isDestroyed()&&visible)new AlertDialog.Builder(this).setTitle("Синхронное наблюдение").setMessage(report).setPositiveButton("Закрыть",null).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
        }).setNegativeButton("Отмена",null).show();
    }
    private void captureObservation(){
        Engine e=engine();if(e==null){Toast.makeText(this,"Запусти анализ, чтобы сохранить наблюдение.",Toast.LENGTH_LONG).show();return;}
        final String id=selected;snapshots.execute(()->{try{org.json.JSONObject observed=MarketPresentation.observation(e.observeQuotes(id,null).get(0));ui.post(()->{if(isDestroyed()||!visible)return;EditText note=new EditText(this);note.setHint("Что заметил на рынке?");note.setMaxLines(5);note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(com.enaclee.enaverse.data.ObservationNotes.MAX_NOTE)});
            new AlertDialog.Builder(this).setTitle("Заметка · "+id).setMessage("Снимок "+java.time.Instant.ofEpochMilli(observed.optLong("captured"))+"\n"+observed.optString("state")+"\nЭто личное наблюдение, не доказательство модели.").setView(note).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{
                final String value=note.getText().toString();Context app=getApplicationContext();snapshots.execute(()->{String error=null;try{com.enaclee.enaverse.data.ObservationNotes.save(app,observed,value);}catch(Exception ex){error=ex.getMessage();}final String result=error;ui.post(()->{if(!isDestroyed())Toast.makeText(this,result==null?"Наблюдение сохранено":result,Toast.LENGTH_LONG).show();});});
            }).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
    }
    private void showObservations(){
        try{org.json.JSONArray a=com.enaclee.enaverse.data.ObservationNotes.read(this);ScrollView scroll=new ScrollView(this);LinearLayout list=column();list.setPadding(dp(16),dp(10),dp(16),dp(10));list.setBackgroundColor(bg());scroll.addView(list);
            list.addView(text("Локальные личные наблюдения · "+a.length()+"/"+com.enaclee.enaverse.data.ObservationNotes.MAX+"\nНе входят в обучение или резервную копию рынка. Экспортируются отдельно.",13,true));
            for(int i=a.length()-1;i>=0;i--){org.json.JSONObject r=a.getJSONObject(i),o=r.getJSONObject("observation");list.addView(text(o.getString("market")+" · "+java.time.Instant.ofEpochMilli(o.getLong("captured")),14,false));list.addView(text(r.getString("note"),14,false));Button details=btn("Снимок источника");details.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Наблюдение").setMessage(o.toString()).setPositiveButton("Закрыть",null).show());list.addView(details);}
            org.json.JSONObject export=new org.json.JSONObject().put("kind","user-observations-v1").put("rows",a);new AlertDialog.Builder(this).setTitle("Наблюдения").setView(scroll).setNeutralButton("Экспорт JSON",(d,w)->exportHistoryPage(export)).setPositiveButton("Закрыть",null).show();
        }catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private LinearLayout panel(LinearLayout parent,Workspace w){LinearLayout l=column();l.setTag("panel-"+w.name());parent.addView(l);panels.put(w,l);return l;}
    private void populateSources(List<Market> markets,String id){
        if(sourceRow==null||full)return;Market active=null;for(Market m:markets)if(m.id.equals(id)){active=m;break;}
        if(active==null)return;String asset=active.asset;StringBuilder key=new StringBuilder(asset);for(Market m:markets)if(m.asset.equals(asset))key.append("|").append(m.id);
        if(!key.toString().equals(sourceKey)){sourceKey=key.toString();sourceRow.removeAllViews();sources.clear();for(Market m:markets)if(m.asset.equals(asset)){Button b=btn(m.symbol+" · "+(m.category.equals("spot")?"спот":"фьючерс"));b.setOnClickListener(v->choose(m.id));sources.put(m.id,b);addButton(sourceRow,b);}}
        for(Map.Entry<String,Button> e:assets.entrySet())style(e.getValue(),e.getKey().equals(asset));for(Map.Entry<String,Button> e:sources.entrySet())style(e.getValue(),e.getKey().equals(id));
    }
    private void applyWorkspace(){
        syncBack();
        if(full)return;workspaceTitle.setText(workspace.label);
        if(chartPanel!=null)chartPanel.setVisibility(workspace.chart()?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,LinearLayout> e:panels.entrySet())e.getValue().setVisibility(e.getKey()==workspace?View.VISIBLE:View.GONE);
        for(Map.Entry<Workspace,Button> e:navigation.entrySet())style(e.getValue(),e.getKey()==workspace);
        if(historyIntro!=null)set(historyIntro,archiveSelection()+"\nОпубликованные точки и наблюдаемые причины отсутствия прогноза — раздельно.");
    }
    private void selectWorkspace(Workspace w){
        workspace=w;layoutRevision++;
        if(w==Workspace.SCALP){scalpMode=true;if(interval!=60)setInterval(60);scalpMode=true;if(service!=null&&!service.active())startSession();}
        else scalpMode=false;
        getPreferences(MODE_PRIVATE).edit().putString("workspace",w.name()).putBoolean("cscalp",scalpMode).apply();syncChartMode();applyWorkspace();if(workspaceScroll!=null)workspaceScroll.scrollTo(0,0);render();
    }
    private String historyMarket="";
    private String archiveSelection(){return historyMarket.isEmpty()?selected:historyMarket;}
    private void archiveMarkets(String after){
        final Context app=getApplicationContext();Engine e=engine();snapshots.execute(()->{try{org.json.JSONObject r;if(e!=null)r=e.archivedMarkets(after,50);else try(Store store=new Store(app)){r=store.archivedMarkets(after,50);}org.json.JSONArray rows=r.getJSONArray("markets");List<String> names=new ArrayList<>();for(int i=0;i<rows.length();i++)names.add(rows.getString(i));if(r.getBoolean("has_more"))names.add("Следующая страница");ui.post(()->{if(isDestroyed()||!visible)return;new AlertDialog.Builder(this).setTitle("Архивные рынки").setItems(names.toArray(new String[0]),(d,n)->{if(n==rows.length()){archiveMarkets(r.optString("next_after"));return;}historyMarket=names.get(n);set(historyIntro,"Архив: "+historyMarket+" · отдельно от live");}).setNeutralButton("Текущий рынок",(d,n)->{historyMarket="";applyWorkspace();}).setNegativeButton("Закрыть",null).show();});}catch(Exception ex){ui.post(()->{if(!isDestroyed())Toast.makeText(this,ex.getMessage(),Toast.LENGTH_LONG).show();});}});
    }
    private void historyQuality(){final String id=archiveSelection();final Context app=getApplicationContext();boolean ok=AnalysisService.maintain(service,()->{long end=System.currentTimeMillis()/MIN*MIN;try(Store store=new Store(app)){String r=store.historyCoverage(id,end-7*1440*MIN,end);ui.post(()->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle("Качество M1 · "+id).setMessage(r).setPositiveButton("Закрыть",null).show();});}},error->{if(error!=null&&!isDestroyed())Toast.makeText(this,error,Toast.LENGTH_LONG).show();});if(!ok)Toast.makeText(this,"Останови анализ для проверки архива.",Toast.LENGTH_LONG).show();}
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
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Статусы · "+id).setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Открыть",null).create();dialog.show();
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
            ui.post(()->{historyBusy=false;if(isDestroyed()||!visible||workspace!=Workspace.HISTORY)return;if(failure!=null){new AlertDialog.Builder(this).setMessage(failure).setPositiveButton("Закрыть",null).show();return;}showAttemptHistory(page);});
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
        for(int i=0;i<rows.length();i++){org.json.JSONObject r=rows.optJSONObject(i);Button item=btn(java.time.Instant.ofEpochMilli(r.optLong("observed"))+"\n"+r.optString("family")+" · "+attemptLabel(r.optString("status")));item.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Запись статуса · UTC").setMessage(r.toString()).setPositiveButton("Закрыть",null).show());list.addView(item);}
        new AlertDialog.Builder(this).setTitle("Причины и статусы").setView(scroll).setNeutralButton("Экспорт JSON",(d,w)->exportHistoryPage(p)).setPositiveButton("Закрыть",null).show();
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
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("История · "+requestedMarket).setView(filters).setNegativeButton("Отмена",null).setPositiveButton("Открыть",null).create();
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
            ui.post(()->{historyBusy=false;if(isDestroyed()||!visible)return;if(failure!=null){new AlertDialog.Builder(this).setMessage(failure).setPositiveButton("Закрыть",null).show();return;}showHistory(page,id,model,h,days,build,asOf);});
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
            Button details=btn("Данные и доказательства");details.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Запись · UTC").setMessage(r.toString()).setPositiveButton("Закрыть",null).show());item.addView(details);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);list.addView(item,lp);
        }
        AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("Опубликованные прогнозы").setView(scroll).setNegativeButton("Закрыть",null).setNeutralButton("Экспорт JSON",(x,w)->exportHistoryPage(p));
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
        boolean ok=AnalysisService.maintain(service,()->{try(com.enaclee.enaverse.data.HypothesisJournal j=new com.enaclee.enaverse.data.HypothesisJournal(app);com.enaclee.enaverse.data.ModelLifecycle life=new com.enaclee.enaverse.data.ModelLifecycle(app)){org.json.JSONArray a=j.workspaceRows(id),b=life.workspaceRows(id);for(int i=0;i<b.length();i++)a.put(b.getJSONObject(i));report[0]=a;}},error->{if(!isDestroyed()){if(error==null)showResearchRows(id,report[0]);else new AlertDialog.Builder(this).setTitle("Исследования · "+id).setMessage(error).setPositiveButton("Закрыть",null).show();}});
        if(!ok)new AlertDialog.Builder(this).setMessage("Для чтения полного сохранённого реестра останови анализ. Рыночные данные сохраняются.").setPositiveButton("Закрыть",null).show();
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
                Button detail=btn("Методика и доказательства");detail.setOnClickListener(v->{String detailText;try{detailText=r.toString(2);}catch(Exception ex){detailText=r.toString();}new AlertDialog.Builder(this).setTitle("Проверенная запись").setMessage(detailText).setPositiveButton("Закрыть",null).show();});item.addView(detail);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(8);list.addView(item,lp);
            }if(list.getChildCount()==0)list.addView(text("Нет результатов по запросу.",14,true));};
        search.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){refresh.run();}public void afterTextChanged(android.text.Editable e){}});refresh.run();
        new AlertDialog.Builder(this).setTitle("Исследования · "+id).setView(view).setPositiveButton("Закрыть",null).show();
    }
    private void updateMessage(String message){if(!isDestroyed()){set(updateStatus,message);if(updateButton!=null)updateButton.setEnabled(!updating);}}
    private void checkUpdate(){
        if(updating)return;updating=true;updateMessage("Проверка GitHub Releases…");
        new Thread(()->{
            try{AppUpdater.Release release=AppUpdater.check(getApplicationContext());ui.post(()->{updating=false;if(isDestroyed())return;
                if(release==null){updateMessage("Нет опубликованной более новой подписанной версии.");return;}
                updateMessage("Доступна версия "+release.version);
                new AlertDialog.Builder(this).setTitle("Обновление ENAVERSE").setMessage("Скачать проверяемый APK напрямую? Рекомендуется заранее сохранить резервную копию. Android запросит подтверждение установки.").setNegativeButton("Отмена",null).setPositiveButton("Скачать",(d,w)->downloadUpdate(release)).show();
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
            new AlertDialog.Builder(this).setTitle("Разрешение установки").setMessage("Разреши ENAVERSE устанавливать обновления. Установка всегда требует твоего подтверждения.").setNegativeButton("Отмена",null).setPositiveButton("Открыть настройки",(d,w)->startActivityForResult(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())),712)).show();return;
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
        Engine e=engine();if(e==null){new AlertDialog.Builder(this).setTitle("Признаки").setMessage("Запусти анализ или используй Replay сохранённого датасета.").setPositiveButton("Закрыть",null).show();return;}
        String id=selected;button.setEnabled(false);
        snapshots.execute(()->{
            String report;boolean ok;try{report=e.features(id).report();ok=true;}catch(RuntimeException ex){report="Расчёт недоступен: "+ex.getClass().getSimpleName();ok=false;}
            final String result=report;final boolean success=ok;ui.post(()->{if(isDestroyed())return;button.setEnabled(true);if(engine()!=e||!selected.equals(id))return;new AlertDialog.Builder(this).setTitle(success?"Признаки · "+id:"Ошибка признаков").setMessage(result).setPositiveButton("Закрыть",null).show();});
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
        },error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("Целостность исследований").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Research integrity",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void attemptReport(){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(ModelAttemptJournal j=new ModelAttemptJournal(app,ModelAttemptJournal.NAME)){report[0]=j.report(id,System.currentTimeMillis());}},
            error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("Происхождение прогнозов").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENAVERSE input audit",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void flowAblationDialog(){
        final String id=selected;final Context app=getApplicationContext();
        new AlertDialog.Builder(this).setTitle("Поток исполнений · "+id+" · горизонт").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(d,i)->{
            final int h=i+1;final long end=System.currentTimeMillis()/MIN*MIN,start=end-4320*MIN;final File datasets=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(app);try(Store store=new Store(app)){report[0]=store.freezeFlowStudy(id,start,end,h,datasets,reports);}},
                error->{if(!isDestroyed()){AlertDialog.Builder a=new AlertDialog.Builder(this).setTitle(error==null?"L07 · Trade imbalance":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)a.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Flow ablation",report[0])));a.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).setNegativeButton("Отмена",null).show();
    }
    private void multiMarketDialog(int mode){
        final String id=selected;final Context app=getApplicationContext();
        new AlertDialog.Builder(this).setTitle((mode==2?"Калибровка CScalp · ":mode==1?"CScalp v2 · ":"Многорыночный replay · ")+id).setMessage("Последние 72 часа фиксированного каталога. До 32 внешних окон, без TEST, без публикации прогнозов. Только локальные фактические данные; отсутствующие источники не заполняются. Останови анализ перед запуском.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать и проверить",(x,y)->{
            final long end=System.currentTimeMillis()/MIN*MIN,start=end-4320*MIN;final File dir=new File(getFilesDir(),"multi-market-research");final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(app);try(Store store=new Store(app)){com.enaclee.enaverse.core.MultiMarketStudy.Dataset ds=store.freezeMultiMarket(id,start,end);report[0]=mode==2?com.enaclee.enaverse.data.MultiMarketArchive.runScalpCalibration(dir,ds):mode==1?com.enaclee.enaverse.data.MultiMarketArchive.runScalpV2(dir,ds):com.enaclee.enaverse.data.MultiMarketArchive.run(dir,ds);}},
                error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(error==null?"Многорыночный replay":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)d.setPositiveButton("Копировать",(a,b)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Multi-market replay",report[0])));d.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).show();
    }
    private void journalAudit(){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(Store store=new Store(app)){report[0]=store.journalValidation(id,System.currentTimeMillis());}},
            error->{if(!isDestroyed()){
                AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(error==null?"Проверка моделей · "+id:"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENAVERSE journal audit",report[0])));
                d.show();
            }});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void actualCohortDialog(){
        new AlertDialog.Builder(this).setTitle("Будущая проверка моделей")
            .setItems(new String[]{"Зарегистрировать","Статус","Зафиксировать итог / экспорт"},(d,i)->{
                if(i==0)new AlertDialog.Builder(this).setTitle("Когорта · "+selected).setMessage("Один неизменяемый локальный эксперимент: 14 суток, 672 окна с шагом 30 минут, горизонты 1–5 минут. Это длительный сбор, не гарантия достаточности данных. Старые зарегистрированные когорты не меняются. Останови анализ, зарегистрируй, затем запусти снова. CScalp должен оставаться выбран на этом рынке. Не обновляй сборку до окончания. Никаких сделок.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",(x,y)->actualCohortAction(0)).show();
                else actualCohortAction(i);
            }).setNegativeButton("Отмена",null).show();
    }
    private void actualCohortAction(int action){
        final Context app=getApplicationContext();final String id=selected;final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{try(ActualModelCohort j=new ActualModelCohort(app,ActualModelCohort.NAME);Store store=new Store(app)){
            if(action==0)j.register(id);report[0]=action==2?j.seal(store):j.status()+"\n\n"+store.cohortCapacity(System.currentTimeMillis());
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("Будущая проверка моделей").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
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
        new AlertDialog.Builder(this).setTitle("Будущая проверка")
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
        },error->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Будущая проверка":"Проверка недоступна").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void prospectiveResult(){
        final Context app=getApplicationContext();final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{
            try(Store store=new Store(app);ProspectiveJournal journal=new ProspectiveJournal(app,ProspectiveJournal.NAME)){report[0]=journal.seal(store);}
        },error->{if(!isDestroyed()){
            AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(error==null?"Итог будущей проверки":"Итог недоступен").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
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
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Датасет "+id).setMessage("Любой сохранённый диапазон 1–14 суток до указанной UTC-минуты. Разделение 60/20/20 по времени, embargo = горизонт, входы и исходы не пересекают границы. Локальная доступность; старые данные могут дать 0 пригодных примеров.").setView(form).setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",null).create();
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
        },error->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Датасет сохранён":"Датасет не сохранён").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void browseDatasets(){
        if(service==null||service.active()||AnalysisService.maintenance()){set(maintenanceStatus,"Сначала останови анализ.");return;}
        final File dir=datasetDirectory();File[] entries=dir.listFiles((d,n)->n.matches("dataset-[0-9a-f]{64}\\.end"));
        if(entries==null||entries.length==0){new AlertDialog.Builder(this).setTitle("Датасеты").setMessage("Сохранённых датасетов нет.").setPositiveButton("Закрыть",null).show();return;}
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed());String[] names=new String[Math.min(entries.length,128)];for(int i=0;i<names.length;i++)names[i]=entries[i].getName();
        new AlertDialog.Builder(this).setTitle("Датасеты").setItems(names,(d,i)->{
            final String[] report={null};boolean ok=AnalysisService.maintain(service,()->{DatasetArchive.Verified v=DatasetArchive.open(dir,names[i]);report[0]=v.dataset.report()+"\nSHA-256: "+v.sha256;},error->{if(!isDestroyed()){
                AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(error==null?"Датасет проверен":"Ошибка датасета").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null);
                if(error==null)dialog.setNeutralButton("Replay",(x,w)->chooseDatasetFrame(names[i])).setNegativeButton("Исследования",(x,w)->chooseDatasetStudy(names[i])).setPositiveButton("Экспорт .end",(x,w)->chooseDatasetExport(names[i]));dialog.show();
            }});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }).setNegativeButton("Закрыть",null).show();
    }
    private void chooseDatasetExport(String name){
        if(pendingDatasetName!=null)return;
        new AlertDialog.Builder(this).setTitle("Сохранить датасет").setMessage("Локальная копия неизменяемого датасета .end с проверкой SHA-256. Содержит публичные рыночные данные, включая зарезервированный TEST. Не публикуй файл: право на распространение не подтверждено. Исследования выполняются в приложении.")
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
            final String message=result;ui.post(()->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle("Экспорт датасета").setMessage(message).setPositiveButton("Закрыть",null).show();});
        });
    }
    private void lifecycleDialog(){
        new AlertDialog.Builder(this).setTitle("L10 · "+selected).setItems(new String[]{"Обучить фиксированный Ridge · 14 суток","Зарегистрировать будущую проверку · 14 суток","Запечатать будущую проверку","Последний итог / drift","Реестр кандидатов","Допуск production","Проверить отдельное OOS-окно · 12 суток","Назначить исследовательский champion","Вернуть предыдущий исследовательский champion","Исполнить готовое переобучение","Память исследований / L06 drift","L14 · Воспроизводимость модели"},(d,i)->{
            if(i==0||i==1||i==5||i==6||i==7||i==8||i==11)new AlertDialog.Builder(this).setTitle("Горизонт").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(x,h)->{if(i==7||i==8)new AlertDialog.Builder(this).setTitle("Изменить только исследовательскую версию?").setMessage("Только после проверки сохранённых доказательств. Рабочие прогнозы и торговые операции не изменяются.").setNegativeButton("Отмена",null).setPositiveButton("Подтверждаю",(a,b)->runLifecycle(null,i,h+1)).show();else runLifecycle(null,i,h+1);}).show();else runLifecycle(null,i,1);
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
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("L10 · Модели").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Lifecycle",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void hypothesisDialog(){
        new AlertDialog.Builder(this).setTitle("L09 · Исследования · "+selected).setItems(new String[]{"Свечи и объёмы · 72ч","Связанный рынок · 72ч","Архив исполнений · 72ч","Исполнить ожидающую повторную проверку","Журнал заданий","Последний проверенный результат"},(d,i)->{
            if(i>=3)runHypothesis(null,i,1);else new AlertDialog.Builder(this).setTitle("Горизонт исследования").setItems(new String[]{"+1м","+2м","+3м","+4м","+5м"},(x,h)->runHypothesis(null,i,h+1)).show();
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
        }},error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("L09 · Исследования").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
            if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Hypothesis research",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void chooseDatasetStudy(String name){
        new AlertDialog.Builder(this).setTitle("Исследования датасета")
            .setItems(new String[]{"Режимы рынка","Независимый валидатор · TRAIN/VALIDATION","Walk-forward · независимая проверка","Однократный исторический TEST","Реестр использованных TEST","L07 · Ridge / библиотека моделей","L07 · Forecast v2 / режимы","L07 · Регрессии / ablation","L07 · Волатильность / диапазон","L08 · Калибровка и неопределённость","L08 · Forecast v2 / интервалы","L08 · Регрессии / интервалы","L09 · Поиск закономерностей","L09 · Повторная проверка","L10 · Фиксированное обучение кандидата"},(d,i)->{
                if(i==0)studyRegimes(name);else if(i==1)validateDataset(name);else if(i==2)walkForward(name);else if(i==3)holdout(name,false);else if(i==4)holdout(name,true);else if(i==12)runHypothesis(name,0,1);else if(i==13)runHypothesis(name,3,1);else if(i==14)runLifecycle(name,0,1);else modelLibraryStudy(name,i-5);
            }).setNegativeButton("Отмена",null).show();
    }
    private void holdout(String name,boolean history){
        Runnable run=()->{
            final Context app=getApplicationContext();final File dir=datasetDirectory();final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->{if(!history)DeviceBudget.requireNormalResearch(app);try(com.enaclee.enaverse.data.HoldoutRegistry registry=new com.enaclee.enaverse.data.HoldoutRegistry(app,com.enaclee.enaverse.data.HoldoutRegistry.NAME)){report[0]=history?registry.history():registry.run(DatasetArchive.open(dir,name));}},
                error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("Исторический TEST").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                    if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Holdout",report[0])));d.show();}});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        };
        if(history)run.run();else new AlertDialog.Builder(this).setTitle("Использовать TEST один раз?").setMessage("Это не слепой OOS: архив ранее доступен через Replay. Фиксируется один кандидат до оценки. Пересекающиеся TEST этого рынка, включая другие горизонты, блокируются. При сбое после регистрации повторный расчёт запрещён. Никаких сделок.").setNegativeButton("Отмена",null).setPositiveButton("Зафиксировать",(x,w)->run.run()).show();
    }
    private void modelLibraryStudy(String name,int mode){
        final File dir=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=mode==6?com.enaclee.enaverse.data.WalkForwardArchive.runRegressionCalibration(reports,v):mode==5?com.enaclee.enaverse.data.WalkForwardArchive.runRegimeCalibration(reports,v):mode==4?com.enaclee.enaverse.data.WalkForwardArchive.runCalibration(reports,v):mode==3?com.enaclee.enaverse.data.WalkForwardArchive.runVolatilityRange(reports,v):mode==2?com.enaclee.enaverse.data.WalkForwardArchive.runRegressions(reports,v):mode==1?com.enaclee.enaverse.data.WalkForwardArchive.runForecastV2(reports,v):com.enaclee.enaverse.data.WalkForwardArchive.runModels(reports,v);},
            error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(error==null?(mode>=4?"L08 · Калибровка":mode==3?"L07 · Волатильность / диапазон":mode==2?"L07 · Регрессии":mode==1?"L07 · Forecast v2":"L07 · Ridge"):"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
                if(error==null)d.setPositiveButton("Копировать",(x,w)->((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("L07 Ridge",report[0])));d.show();}});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void walkForward(String name){
        final File dir=datasetDirectory(),reports=new File(getFilesDir(),"walk-forward");final String[] report={null};
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=com.enaclee.enaverse.data.WalkForwardArchive.run(reports,v);},
            error->{if(!isDestroyed()){AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle(error==null?"Walk-forward":"Проверка недоступна").setMessage(error==null?report[0]:error).setNegativeButton("Закрыть",null);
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
        boolean ok=AnalysisService.maintain(service,()->{DeviceBudget.requireNormalResearch(getApplicationContext());DatasetArchive.Verified v=DatasetArchive.open(dir,name);report[0]=RegimeStudy.report(v.dataset,v.sha256);},error->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Режимы · исследование":"Исследование недоступно").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
    }
    private void chooseDatasetFrame(String name){
        EditText at=new EditText(this);at.setSingleLine(true);at.setHint("2026-12-01T12:00:00Z");
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Момент решения UTC").setMessage("ISO-8601, точная граница минуты, внутри разрешённого раздела. Задержка решения берётся из манифеста. Будущий исход не показывается.").setView(at).setNegativeButton("Отмена",null).setPositiveButton("Replay",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            long origin;try{origin=java.time.Instant.parse(at.getText().toString().trim()).toEpochMilli();if(origin%MIN!=0)throw new IllegalArgumentException();}catch(RuntimeException e){at.setError("Нужна точная UTC-минута");return;}
            dialog.dismiss();final File dir=datasetDirectory();final String[] report={null};
            boolean ok=AnalysisService.maintain(service,()->report[0]=DatasetArchive.open(dir,name).dataset.frameReport(origin),error->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Исторический вход":"Replay недоступен").setMessage(error==null?report[0]:error).setPositiveButton("Закрыть",null).show();});
            if(!ok)set(maintenanceStatus,"Останови анализ и повтори.");
        }));dialog.show();
    }
    private File captureDirectory(){return new File(getFilesDir(),"event-captures");}
    private void chooseCapture(){
        if(service==null||service.active()||AnalysisService.maintenance()){set(captureStatus,"Сначала останови анализ.");return;}
        File[] entries=captureDirectory().listFiles((dir,name)->name.matches("capture-[A-Za-z0-9_-]{1,80}\\.enc"));
        if(entries==null||entries.length==0){new AlertDialog.Builder(this).setTitle("Архив событий").setMessage("Записей пока нет.").setPositiveButton("Закрыть",null).show();return;}
        Arrays.sort(entries,Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
        String[] labels=new String[Math.min(entries.length,512)];
        for(int i=0;i<labels.length;i++)labels[i]=entries[i].getName()+" · "+entries[i].length()+" байт";
        new AlertDialog.Builder(this).setTitle("Архив событий ("+labels.length+" из "+entries.length+")").setItems(labels,(d,i)->verifyCapture(entries[i].getName())).setNegativeButton("Закрыть",null).show();
    }
    private void verifyCapture(String name){
        final EventCaptureReader.Summary[] summary={null};final File dir=captureDirectory();
        boolean ok=AnalysisService.maintain(service,()->summary[0]=EventCaptureReader.verifyFile(dir,name),error->{
            if(isDestroyed())return;
            if(error!=null){new AlertDialog.Builder(this).setTitle("Запись не подтверждена").setMessage(error+"\nФайл сохранён без изменений.").setPositiveButton("Закрыть",null).show();return;}
            new AlertDialog.Builder(this).setTitle("Запись проверена").setMessage(summary[0].report()).setNegativeButton("Закрыть",null).setNeutralButton("Replay",(d,w)->chooseReplay(name,summary[0].lastFrameSequence)).setPositiveButton("Экспорт",(d,w)->{
                pendingCaptureName=name;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,name);
                try{startActivityForResult(i,EXPORT_CAPTURE);}catch(ActivityNotFoundException e){pendingCaptureName=null;set(captureStatus,"Выбор файла недоступен");}
            }).show();
        });
        if(!ok)set(captureStatus,"Останови анализ и повтори проверку.");
    }
    private void chooseReplay(String name,long lastFrame){
        if(lastFrame<=0){new AlertDialog.Builder(this).setTitle("Replay").setMessage("В записи нет рыночных сообщений.").setPositiveButton("Закрыть",null).show();return;}
        EditText seq=new EditText(this);seq.setSingleLine(true);seq.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);seq.setText(Long.toString(lastFrame));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Исторический префикс").setMessage("Номер сохранённого события (1–"+lastFrame+"). По умолчанию последнее рыночное сообщение. Пропущенные записи не воспроизводятся.").setView(seq).setNegativeButton("Отмена",null).setPositiveButton("Воспроизвести",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            long n;try{n=Long.parseLong(seq.getText().toString());if(n<1||n>lastFrame)throw new NumberFormatException();}catch(NumberFormatException e){seq.setError("Номер вне диапазона");return;}
            dialog.dismiss();replayCapture(name,n);
        }));dialog.show();
    }
    private void replayCapture(String name,long sequence){
        final EventReplay.Result[] result={null};final File dir=captureDirectory();
        boolean ok=AnalysisService.maintain(service,()->result[0]=EventReplay.replayFile(dir,name,sequence),error->{
            if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Историческое состояние":"Replay недоступен").setMessage(error==null?result[0].report():error).setPositiveButton("Закрыть",null).show();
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
        },error->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle(error==null?"Запись экспортирована":"Ошибка экспорта").setMessage(error==null?"Копия повторно прочитана и проверена. Исходный файл сохранён.":"Экспорт не подтверждён: "+error).setPositiveButton("Закрыть",null).show();});
        if(!ok)set(captureStatus,"Останови анализ и повтори экспорт.");
    }
    private void chooseBackup(boolean restore){chooseBackup(restore,false);}
    private void chooseBackup(boolean restore,boolean evidence){
        if(service==null||service.active()||AnalysisService.maintenance()){set(maintenanceStatus,"Сначала останови анализ.");return;}
        Runnable open=()->{Intent i=new Intent(restore?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(restore?"*/*":"application/octet-stream");if(!restore)i.putExtra(Intent.EXTRA_TITLE,(evidence?"ENACORE-EVIDENCE-":"ENACORE-")+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+(evidence?".ene":".ena"));startActivityForResult(i,evidence?(restore?IMPORT_EVIDENCE:EXPORT_EVIDENCE):(restore?IMPORT_BACKUP:EXPORT_BACKUP));};
        if(restore)new AlertDialog.Builder(this).setTitle(evidence?"Восстановление архива гипотез":"Восстановление истории").setMessage("Только в пустую соответствующую базу. Существующие записи не перезаписываются. После восстановления можно запустить анализ.").setNegativeButton("Отмена",null).setPositiveButton("Выбрать файл",(d,w)->open.run()).show();else open.run();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(request==EXPORT_DATASET){String name=pendingDatasetName;pendingDatasetName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportDataset(data.getData(),name);return;}if(request==EXPORT_HISTORY){String name=pendingHistoryFile;pendingHistoryFile=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null)writeHistory(data.getData(),name);else if(name!=null&&name.matches("history-page-[0-9]+\\.json"))new File(getCacheDir(),name).delete();return;}if(request==EXPORT_ACTUAL_COHORT){if(result==RESULT_OK&&data!=null&&data.getData()!=null)exportActualCohort(data.getData(),0);return;}if(request==EXPORT_PROSPECTIVE){if(result==RESULT_OK&&data!=null&&data.getData()!=null)exportProspective(data.getData(),0);return;}if(request==EXPORT_CAPTURE){String name=pendingCaptureName;pendingCaptureName=null;if(result==RESULT_OK&&data!=null&&data.getData()!=null&&name!=null)exportCapture(data.getData(),name,0);return;}if(request==712){if(getPackageManager().canRequestPackageInstalls())installUpdate();else updateMessage("Разрешение не предоставлено");return;}if(result!=RESULT_OK||data==null||data.getData()==null||(request!=EXPORT_BACKUP&&request!=IMPORT_BACKUP&&request!=EXPORT_EVIDENCE&&request!=IMPORT_EVIDENCE))return;
        Uri uri=data.getData();boolean restore=request==IMPORT_BACKUP||request==IMPORT_EVIDENCE,evidence=request==EXPORT_EVIDENCE||request==IMPORT_EVIDENCE;
        // The document picker may pause binding. Schedule once after the service connection resumes.
        ui.post(()->performBackup(uri,restore,evidence,0));
    }
    private void performBackup(Uri uri,boolean restore,boolean evidence,int attempt){
        if(service==null&&attempt<20&&!isDestroyed()){ui.postDelayed(()->performBackup(uri,restore,evidence,attempt+1),150);return;}
        if(isDestroyed())return;
        final long[] rows={0};final Context app=getApplicationContext();
        boolean ok=AnalysisService.maintain(service,()->{
            try(android.database.sqlite.SQLiteOpenHelper store=evidence?new ResearchLedger(app):new Store(app)){
                if(restore){try(InputStream in=app.getContentResolver().openInputStream(uri)){if(in==null)throw new IOException("Файл недоступен");rows[0]=evidence?EvidenceBackup.restoreFrom(store.getWritableDatabase(),in):ResearchBackup.restoreFrom(store.getWritableDatabase(),in);}}
                else{
                    File tmp=File.createTempFile("research-",".ena",app.getCacheDir());
                    try{
                        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){rows[0]=evidence?EvidenceBackup.exportTo(store.getWritableDatabase(),out):ResearchBackup.exportTo(store.getWritableDatabase(),out);}
                        try(InputStream in=new FileInputStream(tmp);OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Файл недоступен");byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);out.flush();}
                    }finally{tmp.delete();}
                }
            }
        },error->{if(!isDestroyed()){String msg=error==null?(restore?"Восстановлено":"Сохранено")+" записей: "+rows[0]:"Ошибка: "+error;set(maintenanceStatus,msg);Toast.makeText(this,msg,Toast.LENGTH_LONG).show();render();}});
        set(maintenanceStatus,ok?"Обработка базы…":"Останови анализ и повтори операцию.");
    }
    private void startSession(){startSession(null);}
    private void startSession(String captureMarket){startSession(captureMarket,null);}
    private void startSession(String captureMarket,String archiveMarket){if(!visible||AnalysisService.maintenance()||service!=null&&service.active())return;if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},701);try{Intent i=new Intent(this,AnalysisService.class);if(captureMarket!=null)i.putExtra(AnalysisService.CAPTURE_MARKET,captureMarket);if(archiveMarket!=null)i.putExtra(AnalysisService.ARCHIVE_MARKET,archiveMarket);startForegroundService(i);set(status,"Запуск анализа…");}catch(RuntimeException e){set(status,"Не удалось запустить: "+e.getMessage());}}
    private void stopSession(){startService(new Intent(this,AnalysisService.class).setAction(AnalysisService.STOP));}
    private void requestRender(){if(!visible||!pending.compareAndSet(false,true))return;ui.postDelayed(()->{pending.set(false);if(visible)render();},350);}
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
        if(shortOnly)return head;
        if(interval!=60)return head+"\nFootprint по ценовым зонам доступен на 1м. Метки сделок на графике сохраняют исходное время.";
        OrderFlow.Candle row=null;for(OrderFlow.Candle a:v.flow)if(a.t==t){row=a;break;}
        if(row==null)return head+"\nНет наблюдавшихся сделок в этой минуте.";
        final OrderFlow.Candle a=row;StringBuilder s=new StringBuilder(head).append("\nПокупки ").append(f(a.buy)).append(" / продажи ").append(f(a.sell)).append(" price×qty\nРазница ").append(f(a.delta())).append(a.partial?" · неполные данные":" · сверенный объём").append("\nЦена | Покупки | Продажи\n");
        List<Integer> ids=new ArrayList<>();for(int i=0;i<a.prices.length;i++)ids.add(i);ids.sort((i,j)->Double.compare(a.buys[j]+a.sells[j],a.buys[i]+a.sells[i]));ids=new ArrayList<>(ids.subList(0,Math.min(12,ids.size())));ids.sort((i,j)->Double.compare(a.prices[j],a.prices[i]));
        for(int i:ids)s.append(price(a.prices[i])).append(" | ").append(f(a.buys[i])).append(" | ").append(f(a.sells[i])).append("\n");
        for(OrderFlow.Marker q:a.markers)s.append(q.buy?"Покупка ":"Продажа ").append(f(q.notional)).append(" @ ").append(price(q.price)).append(" · ").append(time(q.time)).append("\n");return s.toString();
    }
    private static String fallback(String id){return id.contains("XAUT")||id.contains("PAXG")||id.contains("XAUUSDT")?"linear:XAUUSDT":"linear:BTCUSDT";}
    private void render(){
        if(captureStatus!=null&&service!=null)set(captureStatus,service.captureReport());
        if(archiveStatus!=null&&service!=null)set(archiveStatus,service.archiveReport());
        Engine e=engine();if(e!=listening){detach();listening=e;if(e!=null)e.listen(this::requestRender);}
        if(!full){String label=service!=null&&service.active()?"Остановить анализ":"Запустить анализ";set(run,label);run.setEnabled(service!=null&&!AnalysisService.maintenance());}
        if(e==null){lastView=null;set(status,service==null?"Подключение к ядру…":service.status());set(price,"—");set(quoteNote,"Анализ остановлен");set(marketFacts,"Нет активных данных");set(marketUnknown,"Запусти анализ, чтобы получить свежие наблюдения.");chart.update(null,dark);if(full)set(fullInfo,"Анализ не запущен");else for(TextView v:Arrays.asList(forecast,structure,flow,profile,deriv,frames,footprint,cross,research,diag,scalpInfo,regimeText))set(v,"Нет активных данных");return;}
        if(!visible||isDestroyed()||chart.interacting()||!snapshotBusy.compareAndSet(false,true))return;
        final String wanted=selected;final long layout=layoutRevision;final int tf=interval;final boolean mode=scalpMode,details=showDiag&&!full;
        snapshots.execute(()->{
            try{
                long now=System.currentTimeMillis();List<Market> markets=e.markets();String id=wanted;
                boolean found=false;for(Market m:markets)if(m.id.equals(id)){found=true;break;}
                if(!found)id=fallback(id);
                e.requestRegime(id);
                e.requestScalp(mode&&tf==60?id:null);
                Engine.View v=e.view(id,now,tf);String overview=e.overview(now);Quote peer=v==null?null:e.quote(v.market.peer(),now);String diagnostics=details?e.diagnostics(now):"";
                final String actual=id;
                ui.post(()->{snapshotBusy.set(false);if(!visible||isDestroyed()||engine()!=e)return;if(layout!=layoutRevision||!selected.equals(wanted)||interval!=tf||scalpMode!=mode){render();return;}
                    if(v==null)return;if(!wanted.equals(actual)){selected=actual;getPreferences(MODE_PRIVATE).edit().putString("market",actual).apply();chart.resetViewport();sourceKey="";Toast.makeText(this,"Источник недоступен. Выбран основной рынок.",Toast.LENGTH_SHORT).show();}
                    lastView=v;renderSnapshot(v,now,markets,overview,peer,diagnostics);
                });
            }catch(RuntimeException ex){ui.post(()->{snapshotBusy.set(false);if(!isDestroyed()&&engine()==e)set(full?fullInfo:status,"Ошибка чтения данных: "+ex.getClass().getSimpleName());});}
        });
    }
    private String scalpSummary(Engine.View v,long now){
        ScalpStudy.Result r=v.scalp;
        if(!v.barsFresh(now)||v.quote==null)return "Ожидание свежих свечей и котировки. Сценарий не публикуется.";
        if(r==null)return "Ядро ищет исторические аналоги текущего рынка…";
        StringBuilder s=new StringBuilder(v.scalpJournaled?"Экспериментальный прогноз записан в журнал":state(r.state));
        if(Double.isFinite(v.breadth))s.append("\nШирина рынка (3м): ").append(pc(v.breadth)).append(" · баланс направлений активов");
        if(v.bookFlow!=null)s.append("\nOFI стакана: ").append(f(v.bookFlow.normalizedMean)).append(v.bookFlow.partial?" · неполное окно":"");
        if(!v.flow.isEmpty()){OrderFlow.Candle row=v.flow.get(v.flow.size()-1);s.append("\nДельта исполнений M1: ").append(f(row.delta())).append(" price×qty").append(row.partial?" · неполное окно":"");}
        if(v.micro!=null){FlowResearch.Result micro=v.micro;s.append("\nИсследование архивной дельты: ").append(micro.train).append(" / ").append(micro.test).append(" окон");if(Double.isFinite(micro.mae))s.append("\nMAE ").append(f(micro.mae)).append(" / базовая ").append(f(micro.zeroMae)).append(" б.п. · ").append(micro.passed?"исторический фильтр пройден":"преимущество не подтверждено");else s.append(" · недостаточно данных");}
        if(r.structure.balance())s.append("\nБаланс: ").append(price(r.structure.low)).append(" – ").append(price(r.structure.high));
        if(!r.structure.events.isEmpty()){ScalpStructure.Event ev=r.structure.events.get(r.structure.events.size()-1);s.append("\n").append(ev.label).append(" · ").append(price(ev.price)).append(" · ").append(time(ev.at));}
        if(!r.available())return s.append("\nИстория: ").append(r.train).append(" окон").toString();
        s.append("\n").append(r.neighbors).append(" похожих траекторий · ").append(r.peer?"цена, объём, волатильность и связанный рынок":"цена, объём, волатильность");
        int h=modelHorizon-1;s.append("\n").append(MarketPresentation.evidence(r.available(),v.scalpJournaled)).append("\nЯкорь: ").append(price(r.anchor)).append(" · origin ").append(time(r.origin)).append(" · +").append(modelHorizon).append("м до ").append(time(r.origin+modelHorizon*MIN)).append("\nЗакрытие +").append(modelHorizon).append("м: ").append(price(r.median[h])).append("\nЭмпирические P10–P90 (не калиброваны): ").append(price(r.low[h])).append(" – ").append(price(r.high[h]));
        s.append("\nРост в аналогах: ").append(pc(r.up)).append(" · снижение: ").append(pc(r.down));
        s.append("\nMAE: ").append(f(r.mae)).append(" / без движения ").append(f(r.zeroMae)).append(" б.п. · n=").append(r.test);
        s.append("\nПокрытие интервала (история): ").append(pc(r.coverage)).append("\n").append(v.scalpJournaled?"Экспериментальная кривая, результат будет проверен.":"Веер — историческое исследование, не прогноз.").append("\n\nЖурнал CScalp +5м:\n").append(v.scalpScore);
        return s.toString();
    }
    private static String healthLabel(FeedTelemetry.Observation o){
        if(o.messageAgeMs>=0)return "сообщение "+o.messageAgeMs+" мс назад"+(o.ack==FeedTelemetry.Ack.CONFIRMED?"":" · ACK "+o.ack)+(o.appliedAgeMs<0?" · нет принятых данных":" · принято "+o.appliedAgeMs+" мс назад");
        switch(o.ack){case CONFIRMED:return "подписка подтверждена, ждём данные";case PENDING:return "ожидание подписки";case REFUSED:return "подписка отклонена";case TIMEOUT:return "нет ответа на подписку";case SEND_FAILED:return "ошибка отправки";case DISCONNECTED:return "нет соединения";default:return "подписка не запрошена";}
    }
    private static String derivativeStatus(DerivativeState.Snapshot s,DerivativeState.Field field){
        switch(s.get(field).quality){case FRESH:return "";case STALE:return " · устарело";case INVALID:return " · неверные данные";case CLOCK_SKEW:return " · часы";default:return " · нет наблюдения";}
    }
    private void renderSnapshot(Engine.View v,long now,List<Market> markets,String overview,Quote peer,String diagnostics){
        try{
            String name=v.market.symbol+(v.market.category.equals("spot")?" · спот":" · фьючерс");
            String q=v.quote==null?(v.bars.isEmpty()?"—":price(v.bars.get(v.bars.size()-1).c)):price(v.quote.mid());
            chart.update(v,dark);if(chart.interacting())return;
            set(regimeText,v.regime==null?v.regimeStatus:v.regime.compact(now));
            if(full){set(price,name+"   "+q+(v.quote==null?" · последнее закрытие":""));set(fullInfo,scalpMode&&chart.selectedMinute()<0?(v.scalp==null?"CScalp: расчёт":state(v.scalp.state)):candleDetail(v,true));return;}
            set(status,overview);set(price,q);set(marketFacts,MarketPresentation.freshness(v.quote!=null,!v.bars.isEmpty(),v.barsFresh(now))+"\n"+MarketPresentation.quote(v.quote,now));set(marketUnknown,(v.quote==null?"Неизвестна текущая цена. ":"")+(v.barsFresh(now)?"":"Недостаточно свежих закрытых M1. ")+(v.regime==null?"Режим пока не подтверждён. ":"")+(v.forecast==null||!v.forecast.available()?"Нет опубликованного прогноза.":""));StringBuilder sourceHealth=new StringBuilder();for(FeedTelemetry.Observation o:v.feedHealth)if(o.topic==FeedTelemetry.Topic.L1||o.topic==FeedTelemetry.Topic.L50)sourceHealth.append("\n").append(o.topic).append(": ").append(healthLabel(o));
            set(quoteNote,name+(v.quote==null?" · последнее закрытие, не live-котировка":" · L"+v.quote.depth+" · возраст "+Math.max(0,now-v.quote.event)+" мс")+ "\n"+v.instrument.label(now,android.os.SystemClock.elapsedRealtime())+sourceHealth);
            populateSources(markets,selected);
            if(showFoot)set(footprint,candleDetail(v,false));
            if(scalpMode)set(scalpInfo,scalpSummary(v,now));
            Forecast.Result fc=v.forecast;StringBuilder pred=new StringBuilder();
            if(fc==null)pred.append("Прогноз пока недоступен для этого рынка.");
            else if(!fc.available())pred.append(state(fc.state)).append("\nДля исследовательских аналогов включи CScalp.");
            else pred.append("Экспериментальный прогноз в журнале · независимая проверка не подтверждена\nOrigin ").append(time(fc.origin)).append(" · до ").append(time(fc.origin+5*MIN)).append("\nОриентир через 5 мин: ").append(price(fc.median[4])).append("\nДиапазон исторических аналогов: ").append(price(fc.low[4])).append(" – ").append(price(fc.high[4])).append("\nРост ").append(pc(fc.up)).append(" · снижение ").append(pc(fc.down)).append("\nЧастоты аналогов, не гарантии. Кривая в CScalp на 1м.");
            set(forecast,pred.toString());
            StringBuilder st=new StringBuilder();if(v.structure!=null&&v.barsFresh(now)){Structure.Result x=v.structure;st.append(state(x.state)).append("\nПоддержка: ").append(price(x.support)).append("\nСопротивление: ").append(price(x.resistance)).append("\nДиапазон 30 мин: ").append(price(x.previousLow)).append(" – ").append(price(x.previousHigh)).append("\nВолатильность M1: ").append(f(x.volatility)).append(" б.п.\nИзменение 5 мин: ").append(f(x.move5)).append(" б.п.\nОбъём к обычному: ×").append(f(x.relativeVolume));if(v.retest!=null)st.append("\n").append(state(v.retest.state)).append(" · ").append(price(v.retest.level));}else st.append("Ожидание непрерывной истории.");
            set(structure,st.toString());
            StringBuilder fl=new StringBuilder();if(v.quote!=null)fl.append("Покупка / продажа в стакане: ").append(price(v.quote.bid)).append(" / ").append(price(v.quote.ask)).append("\nДисбаланс L").append(v.quote.depth).append(": ").append(pc(v.quote.imbalance)).append("\nСпред: ").append(f((v.quote.ask-v.quote.bid)/v.quote.mid()*10000)).append(" б.п.\n");
            if(!v.flow.isEmpty()){OrderFlow.Candle a=v.flow.get(v.flow.size()-1);fl.append("Последняя минута (").append(a.partial?"неполная":"сверенная").append(")\nПокупки: ").append(f(a.buy)).append(" price×qty\nПродажи: ").append(f(a.sell)).append(" price×qty\nРазница: ").append(f(a.delta())).append(" price×qty\nКрупные сделки от: ").append(f(v.largeThreshold)).append(" price×qty");}else fl.append("Ожидание исполненных сделок.");
            double cumulative=0;int complete=0;for(OrderFlow.Candle row:v.flow)if(!row.partial){cumulative+=row.delta();complete++;}if(complete>0)fl.append("\nСуммарная дельта: ").append(f(cumulative)).append(" price×qty · ").append(complete).append(" сверенных минут");
            if(!v.flow.isEmpty())fl.append("\nБлок-сделки отдельно: ").append(f(v.flow.get(v.flow.size()-1).block)).append(" price×qty");
            if(v.bookFlow!=null)fl.append("\nOFI: ").append(f(v.bookFlow.ofi)).append(" · изменение лучших заявок").append(v.bookFlow.partial?" (неполное окно)":"").append("\nНормированный OFI: ").append(f(v.bookFlow.normalizedMean));
            set(flow,fl.toString());
            StringBuilder vol=new StringBuilder();if(v.profile!=null){VolumeProfile.Result x=v.profile;vol.append(x.partial?"Неполное окно наблюдений":"Окно 60 мин").append(" · ").append(x.count).append(" сделок\nМаксимум объёма (POC): ").append(price(x.poc)).append("\nЗона объёма: ").append(price(x.val)).append(" – ").append(price(x.vah)).append("\nДисбаланс объёма: ").append(pc(x.flow));}else vol.append("Ожидание сделок.");
            if(v.priceActivity!=null&&v.barsFresh(now))vol.append("\nVWAP (по свечам): ").append(price(v.priceActivity.vwapTypical));
            set(profile,vol.toString());
            StringBuilder de=new StringBuilder();if(v.market.category.equals("linear")){de.append("Mark: ").append(price(v.mark)).append(derivativeStatus(v.derivatives,DerivativeState.Field.MARK)).append("\nIndex: ").append(price(v.index)).append(derivativeStatus(v.derivatives,DerivativeState.Field.INDEX)).append("\nFunding: ") .append(Double.isFinite(v.funding)?String.format(Locale.US,"%.5f%%",100*v.funding):"—").append(derivativeStatus(v.derivatives,DerivativeState.Field.FUNDING)).append("\nОткрытый интерес: ").append(f(v.oi)).append(derivativeStatus(v.derivatives,DerivativeState.Field.OPEN_INTEREST));if(peer!=null&&v.quote!=null&&Math.abs(peer.event-v.quote.event)<=1500)de.append("\nСравнение с настроенным спот-источником (не подтверждённый базис): ").append(f(bps(v.quote.mid(),peer.mid()))).append(" б.п.");if(v.liquidations!=null)de.append("\nЛиквидации 5 мин").append(v.liquidations.partial?" (неполное окно)":"").append("\nLong: ").append(f(v.liquidations.longs)).append(" / Short: ").append(f(v.liquidations.shorts)).append(" price×qty · ").append(v.liquidations.count).append(" событий");}else de.append("Выбран спотовый рынок.");set(deriv,de.toString());
            StringBuilder tf=new StringBuilder();if(v.barsFresh(now))for(MarketContext.Frame frame:v.frames)tf.append(MarketChart.label(frame.minutes*60)).append(" · ").append(f(frame.change)).append(" б.п. · ").append(frame.count).append(" свечей\nВолатильность: ").append(f(frame.rms)).append(" б.п.\n").append(price(frame.low)).append(" – ").append(price(frame.high)).append("\n");set(frames,tf.length()==0?"Недостаточно полных свечей":tf.toString().trim());
            if(showCross){List<Map.Entry<String,CrossMarket.Edge>> pairs=new ArrayList<>(v.cross.entrySet());pairs.sort((a,b)->Double.compare(Math.abs(b.getValue().zero),Math.abs(a.getValue().zero)));StringBuilder ce=new StringBuilder("Корреляции доходностей · 120 мин\n");for(Map.Entry<String,CrossMarket.Edge> x:pairs)ce.append(x.getKey()).append(" · ").append(f(x.getValue().zero)).append(" · лаг ").append(x.getValue().lag).append("м (r=").append(f(x.getValue().best)).append(")\n");ce.append("\nСвязи исполненных сделок\n");if(v.flowLinks.isEmpty())ce.append("Недостаточно сверенных минут.\n");if(v.flowAt>0&&now>=v.flowAt&&now-v.flowAt<120000)for(Map.Entry<String,Double> x:v.flowLinks.entrySet())ce.append(x.getKey()).append(" · ").append(f(x.getValue())).append("\n");ce.append("Положительный лаг: выбранный источник опережает другой. Отрицательный: наоборот. Корреляция не доказывает причинность.");set(cross,ce.toString());}
            if(showResearch){StringBuilder r=new StringBuilder();if(fc!=null)r.append(state(fc.state)).append("\nОбучение: ").append(fc.train).append(" · проверка: ").append(fc.test).append(" · совпадения: ").append(fc.matched).append("\nТекущий режим: ").append(fc.regimeTrain<0?"—":Integer.toString(fc.regimeTrain)).append(" / ").append(fc.regimeTest<0?"—":Integer.toString(fc.regimeTest)).append(" (обучение / проверка, минимум 12 каждого)").append("\nОшибка MAE: ").append(f(fc.mae)).append(" / базовая ").append(f(fc.zeroMae)).append(" / безусловная ").append(f(fc.baseMae)).append(" б.п.\n");if(v.structure!=null&&v.barsFresh(now))r.append("\nATR30: ").append(f(v.structure.atr)).append(" · наклон: ").append(f(v.structure.trendSlope));if(fc!=null&&fc.available())r.append("\nКасание на закрытиях: поддержка ").append(pc(fc.touchSupport)).append(" / сопротивление ").append(pc(fc.touchResistance));r.append("\n").append(v.score);if(v.levelStudy!=null&&v.barsFresh(now))r.append("\n").append(v.levelStudy.summary());r.append("\nСвязь delta и отложенной доходности: ").append(f(v.flowNextReturn));if(v.priceActivity!=null&&v.quote!=null&&v.barsFresh(now)){PriceActivity.Result pa=v.priceActivity;int best=0;for(int i=1;i<pa.prices.length;i++)if(Math.abs(pa.prices[i]-v.quote.mid())<Math.abs(pa.prices[best]-v.quote.mid()))best=i;r.append("\nЦеновая зона: ").append(price(pa.prices[best])).append(" · RMS ").append(f(pa.rms[best])).append(" б.п. · n=").append(pa.count[best]);}set(research,r.toString());}
            if(showDiag)set(diag,diagnostics);
        }catch(Exception ex){if(full)set(fullInfo,"Ошибка отображения: "+ex.getClass().getSimpleName());else set(status,"Ошибка отображения: "+ex.getClass().getSimpleName()+": "+ex.getMessage());}
    }
}
