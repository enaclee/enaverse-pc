package com.enaclee.enaverse.cfd;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.*;
import java.net.URI;
import java.util.Locale;
import java.util.Map;

/** Read-only CFD receiving panel. No price generator, publisher or trading functionality. */
public final class FirebaseCfdPanel extends LinearLayout {
    private static final String APP="enaverse-cfd";
    private final SharedPreferences prefs;
    private final boolean dark;
    private final TextView liveStatus,livePrice,liveTime,sessionStatus;
    private final com.enaclee.enaverse.ui.CfdLiveChart liveChart;
    private CfdLiveState live=new CfdLiveState();
    private DatabaseReference liveRef;
    private ValueEventListener liveListener;
    private Map<?,?> pendingLive;
    private boolean liveDenied,liveMissing=true;
    private long lastCache;
    private String cacheKey="";
    private FirebaseApp app;
    private FirebaseAuth auth;
    private FirebaseDatabase db;
    private DatabaseReference connected,offset;
    private ValueEventListener connectionListener,offsetListener;
    private boolean active,ready,online;
    private long serverOffset,generation;
    private String error="";
    public FirebaseCfdPanel(Context c,boolean dark){
        super(c);this.dark=dark;setOrientation(VERTICAL);
        prefs=c.getSharedPreferences("cfd_firebase_config",Context.MODE_PRIVATE);
        addView(label("XAUUSD.s · CFD",20));
        sessionStatus=label("",13);addView(sessionStatus);
        liveStatus=label("Источник Bybit не подключён",14);addView(liveStatus);
        livePrice=label("Bid — · Ask — · Спред —",16);addView(livePrice);
        liveTime=label("",13);addView(liveTime);
        liveChart=new com.enaclee.enaverse.ui.CfdLiveChart(c,dark);addView(liveChart,new LayoutParams(-1,(int)(300*getResources().getDisplayMetrics().density)));
        addView(label("Только данные выделенного канала CFD. Источник пока не подтверждён; прогноз и торговые сигналы выключены.",13));
        Button setup=new Button(c);setup.setText("Настроить Firebase");com.enaclee.enaverse.ui.DesignSystem.control(setup,dark,true);setup.setOnClickListener(v->configure());addView(setup);
        cacheKey=prefs.getString("url","");if(cacheKey.equals(prefs.getString("liveCacheUrl",""))&&!cacheKey.isEmpty())live.restore(prefs.getString("liveCache","[]"),System.currentTimeMillis());
        refresh();
    }
    private TextView label(String t,int size){TextView v=new TextView(getContext());v.setText(t);com.enaclee.enaverse.ui.DesignSystem.typography(v,size,false,dark);return v;}
    private EditText field(LinearLayout box,String hint,String value,boolean password){
        EditText e=new EditText(getContext());e.setSingleLine(true);e.setHint(hint);e.setText(value);
        if(password)e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        box.addView(e);return e;
    }
    private void configure(){
        LinearLayout box=new LinearLayout(getContext());box.setOrientation(VERTICAL);
        EditText project=field(box,"Project ID",prefs.getString("project",""),false);
        EditText appId=field(box,"Firebase App ID",prefs.getString("appId",""),false);
        EditText key=field(box,"Web API key (Firebase)",prefs.getString("key",""),false);
        EditText url=field(box,"Realtime Database HTTPS URL",prefs.getString("url",""),false);
        EditText email=field(box,"Email отдельного читателя","",false);
        EditText password=field(box,"Пароль читателя","",true);
        ScrollView scroll=new ScrollView(getContext());scroll.addView(box);
        AlertDialog d=new AlertDialog.Builder(getContext()).setTitle("Firebase · только чтение").setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Подключить",null).create();
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String p=project.getText().toString().trim(),a=appId.getText().toString().trim(),k=key.getText().toString().trim(),u=url.getText().toString().trim();
            String em=email.getText().toString().trim(),pw=password.getText().toString();
            if(p.isEmpty()||a.isEmpty()||k.isEmpty()||!validUrl(u)||em.isEmpty()||pw.isEmpty()){email.setError("Проверь все поля и HTTPS URL");return;}
            stop();releaseApp(true);
            if(!u.equals(cacheKey)||!p.equals(prefs.getString("project",""))){live=new CfdLiveState();cacheKey=u;prefs.edit().remove("liveCache").remove("liveCacheUrl").apply();}liveDenied=false;liveMissing=true;
            prefs.edit().putString("project",p).putString("appId",a).putString("key",k).putString("url",u).apply();
            error="";d.dismiss();
            try{
                init();long g=generation;
                auth.signInWithEmailAndPassword(em,pw).addOnCompleteListener(t->{if(g!=generation)return;if(!t.isSuccessful()){error="Авторизация Firebase не удалась";refresh();return;}if(active)subscribe();});
            }catch(RuntimeException ex){error="Не удалось настроить Firebase";refresh();}
        }));d.show();
    }
    static boolean validUrl(String s){
        try{URI u=URI.create(s);String h=u.getHost();return "https".equals(u.getScheme())&&h!=null&&(h.endsWith(".firebaseio.com")||h.endsWith(".firebasedatabase.app"))&&u.getUserInfo()==null&&u.getPort()==-1&&u.getQuery()==null&&u.getFragment()==null&&(u.getPath().isEmpty()||"/".equals(u.getPath()));}catch(RuntimeException ex){return false;}
    }
    private void init(){
        if(app!=null)return;
        try{app=FirebaseApp.getInstance(APP);}catch(IllegalStateException absent){
            app=FirebaseApp.initializeApp(getContext().getApplicationContext(),new FirebaseOptions.Builder().setProjectId(prefs.getString("project","")).setApplicationId(prefs.getString("appId","")).setApiKey(prefs.getString("key","")).setDatabaseUrl(prefs.getString("url","")).build(),APP);
        }
        auth=FirebaseAuth.getInstance(app);db=FirebaseDatabase.getInstance(app);
    }
    public void setActive(boolean on){
        if(active==on)return;active=on;
        if(!on){stop();return;}
        if(!validUrl(prefs.getString("url",""))){error="Нет настройки Firebase";refresh();return;}
        try{init();if(auth.getCurrentUser()!=null)subscribe();else{error="Войди через Настроить Firebase";refresh();}}catch(RuntimeException ex){error="Настройки Firebase недействительны";refresh();}
    }
    private abstract class Listener implements ValueEventListener{
        final long g=generation;
        boolean current(){return active&&generation==g;}
        public void onCancelled(DatabaseError e){if(current()){error="Firebase отклонил чтение";live.connection(false);refresh();}}
    }
    private void subscribe(){
        if(liveRef!=null||!active)return;
        error="";ready=false;online=false;liveDenied=false;liveMissing=true;pendingLive=null;db.goOnline();
        offset=db.getReference(".info/serverTimeOffset");connected=db.getReference(".info/connected");liveRef=db.getReference(CfdLiveState.PATH);
        offsetListener=new Listener(){public void onDataChange(DataSnapshot s){if(!current())return;Object v=s.getValue();ready=v instanceof Number;if(ready)serverOffset=((Number)v).longValue();syncLive();refresh();}};
        connectionListener=new Listener(){public void onDataChange(DataSnapshot s){if(!current())return;online=Boolean.TRUE.equals(s.getValue(Boolean.class));syncLive();refresh();}};
        liveListener=new Listener(){public void onDataChange(DataSnapshot s){if(!current())return;Object v=s.getValue();liveMissing=v==null;pendingLive=v instanceof Map?(Map<?,?>)v:null;if(v!=null&&pendingLive==null){live.connection(false);liveDenied=true;}syncLive();refresh();}
            @Override public void onCancelled(DatabaseError e){if(current()){liveDenied=true;pendingLive=null;live.connection(false);refresh();}}};
        offset.addValueEventListener(offsetListener);connected.addValueEventListener(connectionListener);liveRef.addValueEventListener(liveListener);
    }
    private void syncLive(){
        live.connection(online&&ready&&!liveDenied&&!liveMissing);
        if(online&&ready&&!liveDenied&&pendingLive!=null){if(live.accept(pendingLive,System.currentTimeMillis()+serverOffset,SystemClock.elapsedRealtime()))saveLive(false);pendingLive=null;}
    }
    private void saveLive(boolean force){long now=SystemClock.elapsedRealtime();if(live.last()==null||cacheKey.isEmpty()||(!force&&now-lastCache<30000))return;lastCache=now;prefs.edit().putString("liveCacheUrl",cacheKey).putString("liveCache",live.cache()).apply();}
    private void stop(){
        saveLive(true);live.connection(false);pendingLive=null;
        if(liveRef!=null&&liveListener!=null)liveRef.removeEventListener(liveListener);liveRef=null;liveListener=null;
        generation++;
        if(connected!=null)connected.removeEventListener(connectionListener);
        if(offset!=null)offset.removeEventListener(offsetListener);
        connected=offset=null;connectionListener=offsetListener=null;
        if(db!=null)db.goOffline();online=ready=false;refresh();
    }
    private void releaseApp(boolean signOut){if(app!=null){if(signOut&&auth!=null)auth.signOut();app.delete();}app=null;auth=null;db=null;}
    public void dispose(){active=false;stop();releaseApp(false);}
    public void refresh(){
        long utc=System.currentTimeMillis()+(ready?serverOffset:0),elapsed=SystemClock.elapsedRealtime();
        java.time.ZonedDateTime z=java.time.Instant.ofEpochMilli(utc).atZone(java.time.ZoneOffset.UTC);
        boolean weekend=z.getDayOfWeek()==java.time.DayOfWeek.SATURDAY||(z.getDayOfWeek()==java.time.DayOfWeek.SUNDAY&&z.getHour()<20);
        sessionStatus.setText(weekend?"Выходные · CFD обычно закрыт · точное открытие не подтверждено":"Статус торговой сессии не подтверждён брокером");
        boolean fresh=live.fresh(utc,elapsed);CfdLiveState.Tick last=live.last();
        String conn=online&&ready?"Firebase: подключён":"Firebase: нет подтверждённой связи";
        String market=liveDenied?" · канал CFD недоступен (проверь правила)":liveMissing?" · источник XAUUSD.s не передаёт данные":fresh?" · свежий пакет CFD, происхождение не проверено":" · нет свежих котировок";
        liveStatus.setText(error.isEmpty()?conn+market:error);
        livePrice.setText(last==null?"Bid — · Ask — · Спред —":String.format(Locale.US,"%sBid %.2f · Ask %.2f · Спред %.2f",fresh?"":"Архив · ",last.bid,last.ask,last.ask-last.bid));
        liveTime.setText(last==null?"Реальные наблюдения отсутствуют":java.time.Instant.ofEpochMilli(last.event).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"))+" · возраст "+Math.max(0,(utc-last.event)/1000)+" с · отклонено "+live.rejected());
        liveChart.update(live,fresh);
    }
}
