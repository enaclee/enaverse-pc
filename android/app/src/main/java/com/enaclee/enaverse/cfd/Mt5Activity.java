package com.enaclee.enaverse.cfd;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import com.enaclee.enaverse.ui.CfdChart;
import com.enaclee.enaverse.ui.DesignSystem;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;

/** Experimental phone bridge setup, entirely native. Optional ARM64 package lives in a separate sandbox. */
public final class Mt5Activity extends Activity {
    private static final int EXPORT_SENDER=731;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private Mt5BridgeService service;
    private boolean bound, visible, dark;
    private EditText server;
    private CheckBox demo;
    private TextView status,quote,details,studyInfo;
    private Button start,export,runtime;
    private TextView runtimeNote;
    private LinearLayout configuration;
    private Button showSettings;
    private boolean foldedForFeed;
    private Mt5Runtime.State runtimeState;
    private boolean preparing;
    private File staged;
    private CfdChart chart;
    private String pendingSource, notice="";
    private final ServiceConnection connection=new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) { service=((Mt5BridgeService.LocalBinder)binder).service(); refresh(); }
        @Override public void onServiceDisconnected(ComponentName name) { service=null; refresh(); }
    };
    private final Runnable tick=new Runnable() { @Override public void run() { if(visible){refresh();ui.postDelayed(this,250);} } };
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);dark=getSharedPreferences("MainActivity",MODE_PRIVATE).getBoolean("dark",true);
        ScrollView scroll=new ScrollView(this);LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        int pad=DesignSystem.dp(this,16);body.setPadding(pad,pad,pad,pad);body.setBackgroundColor(DesignSystem.background(dark));scroll.addView(body);setContentView(scroll);
        if(Build.VERSION.SDK_INT>=35){
            scroll.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
            });
            scroll.requestApplyInsets();
        }
        add(body,"XAUUSD.s · MT5",DesignSystem.BRAND,false);
        showSettings=button(body,"Настройки подключения");
        showSettings.setVisibility(android.view.View.GONE);
        configuration=new LinearLayout(this);
        configuration.setOrientation(LinearLayout.VERTICAL);
        body.addView(configuration);
        showSettings.setOnClickListener(v->fold(configuration.getVisibility()==android.view.View.VISIBLE));
        add(configuration,"Экспериментальное подключение на этом телефоне",DesignSystem.BODY,true);
        runtimeNote=add(configuration,"Модуль MT5 · проверка устройства",DesignSystem.BODY,true);
        runtime=button(configuration,"Подготовить MT5");runtime.setOnClickListener(v->runTerminal());
        button(configuration,"Как запустить MT5").setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Проверка на демо-счёте")
                .setMessage("1. Установи модуль из ENAVERSE и открой MT5. Подтверди загрузку установщика MetaQuotes. Оставь стандартную папку. После установки закрой терминал.\n\n2. Открой MT5 из ENAVERSE. Нужен отдельный демо-сервер MT5 с XAUUSD.s и поддержкой советников. Режим CFD Demo внутри Bybit для этого не подходит. Проверь цены. В Сервис → Настройки → Советники добавь http://127.0.0.1 в разрешённые адреса. Автоторговлю и DLL оставь выключенными. Закрой MT5.\n\n3. Здесь введи точное имя сервера, проверь режим и запусти приём. Открой MT5 с приёмником. Если график не открылся, добавь EnaverseQuotes из Навигатора на XAUUSD.s вручную.\n\n4. Вернись через список приложений или режим «Картинка в картинке». Сравни обе цены и возраст с MT5. При остановке приёма открой модуль с новой сессией.")
                .setPositiveButton("Понятно",null).show());
        ActivityManager.MemoryInfo memory=new ActivityManager.MemoryInfo();getSystemService(ActivityManager.class).getMemoryInfo(memory);
        add(configuration,Build.MANUFACTURER+" "+Build.MODEL+" · Android "+Build.VERSION.RELEASE+"\nABI: "+String.join(", ",Build.SUPPORTED_ABIS)+String.format(Locale.US," · ОЗУ %.1f ГиБ",memory.totalMem/1073741824d),DesignSystem.CAPTION,true);
        add(configuration,"Точное имя сервера из MT5",DesignSystem.BODY,false);
        server=new EditText(this);server.setSingleLine(true);server.setTextColor(DesignSystem.ink(dark));server.setHintTextColor(DesignSystem.muted(dark));server.setHint("Сервер брокера");
        server.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        server.setText(getPreferences(MODE_PRIVATE).getString("server",""));configuration.addView(server);
        demo=new CheckBox(this);demo.setText("Демо-счёт (отдельный источник)");demo.setTextColor(DesignSystem.ink(dark));demo.setChecked(getPreferences(MODE_PRIVATE).getBoolean("demo",true));configuration.addView(demo);
        start=button(body,"Запустить приём котировок");start.setOnClickListener(v->toggle());
        status=add(body,"Подключение не запущено",DesignSystem.TITLE,false);
        quote=add(body,"Bid — · Ask —",DesignSystem.PRICE,false);
        details=add(body,"",DesignSystem.CAPTION,true);
        chart=new CfdChart(this,dark);body.addView(chart,new LinearLayout.LayoutParams(-1,DesignSystem.dp(this,280)));
        studyInfo=add(body,"AutoScalp CFD · ждём свежую котировку",DesignSystem.BODY,false);
        add(body,"Зелёный — bid, красный — ask. Выборка текущей котировки примерно каждые 250–350 мс; это не полный поток тиков и не сделки. График хранит до 480 наблюдений в памяти текущей сессии, без загрузки истории. Пропуски не соединяются.",DesignSystem.CAPTION,true);
        add(body,"AutoScalp CFD · эксперимент на 15 с. Пунктир ведёт к одной оценке середины bid/ask. Вертикальная черта показывает 80-й процентиль прошлых абсолютных ошибок. Это не траектория или вероятность. Пока нет 20 исходов и преимущества над обеими базами, оценка скрыта. Разрыв сбрасывает проверочное окно.",DesignSystem.CAPTION,true);
        add(body,"Запасной способ · внешний Winlator",DesignSystem.TITLE,false);
        export=button(body,"Сохранить исходник для внешнего MT5");export.setOnClickListener(v->prepareSender());
        Button help=button(body,"Инструкция для Winlator");help.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("MT5 → ENAVERSE")
                .setMessage("1. В Winlator запусти Windows MT5 и проверь обновление XAUUSD.s на нужном сервере.\n\n2. Здесь укажи сервер и режим счёта, запусти приём и сохрани отправитель.\n\n3. Открой сохранённый .mq5 в MetaEditor, сохрани в MQL5/Experts, скомпилируй F7 и добавь к графику XAUUSD.s. Код не исполняет сделки; разрешать DLL не нужно.\n\n4. В MT5: Сервис → Настройки → Советники, разрешённые адреса — добавь http://127.0.0.1.\n\n5. Вернись сюда: сравни bid/ask с MT5 и проверь возраст котировки. Winlator должен продолжать работу в фоне.\n\nОтправитель экспериментальный: работа с живым MT5 в Winlator ещё не проверена. После остановки/перезапуска приёмника нужен новый файл: код подключения меняется. Файл содержит код этой локальной сессии — не публикуй его. Пароль брокера в ENAVERSE не вводится.")
                .setPositiveButton("Понятно",null).show());
        button(body,"Вернуться к ENAVERSE").setOnClickListener(v->finish());
    }
    private TextView add(LinearLayout body,String value,int size,boolean secondary) {
        TextView v=new TextView(this);v.setText(value);DesignSystem.typography(v,size,secondary,dark);
        int pad=DesignSystem.dp(this,6);v.setPadding(0,pad,0,pad);body.addView(v);return v;
    }
    private Button button(LinearLayout body,String value) {
        Button b=new Button(this);b.setText(value);b.setAllCaps(false);DesignSystem.control(b,dark,false);body.addView(b);return b;
    }
    private void fold(boolean hide) {
        configuration.setVisibility(hide?android.view.View.GONE:android.view.View.VISIBLE);
        showSettings.setText(hide?"Настройки подключения":"Свернуть настройки");
    }
    private void checkRuntime() {
        runtimeState=Mt5Runtime.state(this);
        boolean ready=runtimeState==Mt5Runtime.State.READY;
        runtime.setVisibility(ready||runtimeState==Mt5Runtime.State.INSTALL?android.view.View.VISIBLE:android.view.View.GONE);
        runtime.setEnabled(!preparing&&(ready||runtimeState==Mt5Runtime.State.INSTALL));
        runtime.setText(preparing?"Подготовка модуля…":ready?"Открыть MT5":"Установить модуль MT5");
        switch(runtimeState) {
            case READY: runtimeNote.setText("Модуль установлен · Wine и Box64. Открой терминал для настройки или сначала запусти приём и передай в MT5 параметры этой сессии.");break;
            case INSTALL: runtimeNote.setText("Модуль MT5 · ARM64. Android запросит установку отдельного приложения. Работа на этом телефоне и подключение к брокеру ещё не проверены.");break;
            case UNSUPPORTED: runtimeNote.setText("Модуль MT5 требует ARM64. Здесь доступен локальный приёмник.");break;
            case CONFLICT: runtimeNote.setText("Модуль MT5 другой версии или с другой подписью. Передача данных заблокирована.");break;
            default: runtimeNote.setText("Модуль MT5 отсутствует в этой сборке. Доступен внешний Winlator.");
        }
    }
    private void runTerminal() {
        checkRuntime();
        if(preparing)return;
        if(runtimeState==Mt5Runtime.State.INSTALL) {
            new AlertDialog.Builder(this).setTitle("Установка модуля MT5")
                .setMessage("Это экспериментальный модуль на основе Winlator 11.3 с отдельным хранилищем и старой целевой версией Android. Используй демо-счёт. Установку подтверждает Android. Модуль не получает доступ к истории ENAVERSE. Для установки Windows MT5 потребуется отдельная загрузка.")
                .setNegativeButton("Отмена",null).setPositiveButton("Продолжить",(dialog,id)->installRuntime()).show();
        } else if(runtimeState==Mt5Runtime.State.READY) {
            Mt5Bridge b=service==null?null:service.bridge();
            try {
                startActivityForResult(Mt5Runtime.open(this,b!=null&&b.snapshot().running?b:null),734);
            } catch(IOException|RuntimeException e){notice="Не удалось открыть модуль. Проверь версию и состояние приёмника.";refresh();}
        }
    }
    private void installRuntime() {
        if(preparing)return;
        if(!getPackageManager().canRequestPackageInstalls()){
            try {
                notice="После разрешения установки нажми кнопку модуля ещё раз.";
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,android.net.Uri.parse("package:"+getPackageName())));
            }catch(RuntimeException e){notice="Android запретил установку из этого приложения.";}
            refresh();return;
        }
        preparing=true;checkRuntime();
        io.execute(()->{
            try {
                File file=Mt5Runtime.unpack(this);
                ui.post(()->{
                    preparing=false;
                    if(!visible||isDestroyed()){file.delete();return;}
                    staged=file;checkRuntime();notice="";
                    try{startActivityForResult(Mt5Runtime.installer(this,file),733);}
                    catch(RuntimeException e){file.delete();notice="Android не открыл установщик";refresh();}
                });
            }catch(IOException|RuntimeException e){ui.post(()->{
                preparing=false;if(!isDestroyed()){checkRuntime();notice="Проверь место на телефоне и целостность APK. Установка остановлена.";refresh();}
            });}
        });
    }
    private void toggle() {
        Mt5Bridge b=service==null?null:service.bridge();
        if(b!=null&&b.snapshot().running){service.halt("Подключение остановлено");notice="";refresh();return;}
        String name=server.getText().toString().trim();
        if(!Mt5Protocol.validServer(name)){server.setError("Скопируй точное имя сервера из MT5 (латиница)");return;}
        getPreferences(MODE_PRIVATE).edit().putString("server",name).putBoolean("demo",demo.isChecked()).apply();notice="";
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},732);
        try { startForegroundService(new Intent(this,Mt5BridgeService.class).putExtra("server",name).putExtra("demo",demo.isChecked())); }
        catch(RuntimeException e){notice="Android не разрешил запуск; открой приложение и повтори";}
        refresh();
    }
    private void refresh() {
        if(status==null)return;
        Mt5Bridge b=service==null?null:service.bridge();Mt5Bridge.Snapshot s=b==null?null:b.snapshot();
        boolean active=s!=null&&s.running;start.setEnabled(service!=null);start.setText(active?"Остановить подключение":"Запустить приём котировок");
        if(!active&&foldedForFeed) {
            foldedForFeed=false;fold(false);showSettings.setVisibility(android.view.View.GONE);
        } else if(active&&s.fresh&&!foldedForFeed) {
            foldedForFeed=true;fold(true);showSettings.setVisibility(android.view.View.VISIBLE);
        }
        if(runtimeState==Mt5Runtime.State.READY) {
            runtime.setText(active?"Открыть MT5 с приёмником":"Открыть MT5 для настройки");
            runtime.setEnabled(service!=null&&(!active||s.port>0));
        }
        server.setEnabled(!active);demo.setEnabled(!active);export.setEnabled(active&&s.port>0);
        if(active){if(!server.getText().toString().equals(b.server))server.setText(b.server);demo.setChecked(b.demo);}
        status.setText((s!=null&&s.fresh?"Свежая котировка · ":s!=null&&s.quote!=null?"Нет свежей котировки · ":"")
                +(active?s.status:service==null?"Подключение к сервису…":service.failure().isEmpty()&&s!=null?s.status:service.failure())+(notice.isEmpty()?"":"\n"+notice));
        if(s!=null&&s.quote!=null) {
            CfdQuote q=s.quote;String f="%."+s.digits+"f";
            quote.setText(String.format(Locale.US,"Bid "+f+"\nAsk "+f,q.bid,q.ask));
            quote.setTextColor(s.fresh?DesignSystem.ink(dark):DesignSystem.muted(dark));
            details.setText(String.format(Locale.US,"%s · %s · XAUUSD.s\nСпред "+f+" · возраст %.2fс\nОтвет моста %d мс · изменений %d · повторов %d\nВремя брокера (не UTC): %d",b.server,b.demo?"ДЕМО":"РЕАЛЬНЫЙ",q.ask-q.bid,q.age(s.now)/1000d,s.rtt,s.accepted,s.duplicates,q.brokerMillis));
        }else {quote.setText("Bid — · Ask —");details.setText(active?"Локальный приёмник ожидает отправитель; это ещё не подключение к брокеру":"Нет активного источника CFD");}
        if(s==null)studyInfo.setText("AutoScalp CFD · ждём свежую котировку");
        else {
            CfdStudy.View v=s.study;
            String fmt="%."+s.digits+"f";
            String summary="AutoScalp CFD · 15 с\n"+v.reason;
            if(v.visible)summary+=String.format(Locale.US,"\nОценка "+fmt+" ± "+fmt,v.estimate,v.radius);
            if(s.fresh)summary+=String.format(Locale.US,"\nИзменение средней цены за окно "+fmt+" · обновлений %d",v.delta,v.changes);
            if(v.count>0)summary+=String.format(Locale.US,"\nСредняя ошибка · %d исходов\nМодель "+fmt+" · без движения "+fmt+"\nПродолжение "+fmt,v.count,v.error,v.flat,v.continuation);
            summary+="\nЗа сессию проверено "+v.resolved+" · пропущено "+v.missed;
            studyInfo.setText(summary);
        }
        chart.update(s);
    }
    private void prepareSender() {
        Mt5Bridge b=service==null?null:service.bridge();if(b==null)return;Mt5Bridge.Snapshot s=b.snapshot();if(!s.running||s.port==0)return;
        io.execute(()->{
            try(InputStream in=getAssets().open("mt5/EnaverseQuotes.mq5");ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[4096];for(int n;(n=in.read(buffer))!=-1;)bytes.write(buffer,0,n);
                String source=bytes.toString("UTF-8").replace("@TOKEN@",b.pairingToken()).replace("@PORT@",Integer.toString(s.port)).replace("@SERVER@",b.server).replace("@DEMO@",Boolean.toString(b.demo));
                ui.post(()->{if(isDestroyed()||!visible||service==null||service.bridge()!=b||!b.snapshot().running)return;
                    pendingSource=source;Intent create=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"EnaverseQuotes.mq5");
                    try{startActivityForResult(create,EXPORT_SENDER);}catch(ActivityNotFoundException e){pendingSource=null;notice="На телефоне нет приложения для сохранения файлов";refresh();}
                });
            }catch(IOException e){ui.post(()->{notice="Не удалось подготовить отправитель";refresh();});}
        });
    }
    @SuppressWarnings("deprecation")
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(request==733&&staged!=null){staged.delete();staged=null;checkRuntime();}
        if(request!=EXPORT_SENDER)return;
        String source=pendingSource;pendingSource=null;
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        if(source==null){notice="Сессия экрана изменилась; сохрани отправитель заново";return;}
        android.net.Uri uri=data.getData();io.execute(()->{
            String message;
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")) {
                if(out==null)throw new IOException();out.write(source.getBytes(StandardCharsets.UTF_8));message="Отправитель сохранён; его ещё нужно скомпилировать в MetaEditor";
            }catch(IOException|SecurityException e){message="Не удалось сохранить отправитель";}
            String text=message;ui.post(()->{notice=text;if(!isDestroyed())refresh();});
        });
    }
    @Override protected void onStart(){super.onStart();visible=true;checkRuntime();bound=bindService(new Intent(this,Mt5BridgeService.class),connection,BIND_AUTO_CREATE);ui.post(tick);}
    @Override protected void onStop(){visible=false;ui.removeCallbacks(tick);if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){io.shutdown();super.onDestroy();}
}
