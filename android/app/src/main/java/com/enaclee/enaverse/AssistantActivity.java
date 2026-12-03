package com.enaclee.enaverse;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.AssistantMemory;
import com.enaclee.enaverse.data.AssistantOpenAI;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
/** Dedicated read-only assistant. Network inference is user initiated, never part of market ingestion. */
public final class AssistantActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private volatile AnalysisService service;
    private AssistantMemory memory;private AssistantOpenAI client;
    private boolean bound=false,busy=false,dark=true,connected=false;
    private String market="linear:BTCUSDT",prepared="",preparedQuestion="",preparedProfile="",profile="external-chatgpt";
    private EditText question;private TextView status,account,preview,history,answer;
    private Button refresh,copy,open,saveReply,remember,importNote,login,logout,modelsButton,send;
    private Spinner models;
    private CheckBox includeMemory,includeSnapshot,includeHistory;
    private static final int IMPORT=913;
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder b){service=((AnalysisService.LocalBinder)b).service();}
        @Override public void onServiceDisconnected(ComponentName n){service=null;}
    };
    @Override public void onCreate(Bundle b){super.onCreate(b);dark=getIntent().getBooleanExtra("dark",true);String id=getIntent().getStringExtra("market");if(id!=null)market=id;memory=new AssistantMemory(getApplicationContext());client=new AssistantOpenAI(getApplicationContext());build();execute(()->{try{client.restore();}finally{syncAccount();updateHistory();}});}
    @Override protected void onStart(){super.onStart();bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);}
    @Override protected void onStop(){if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){client.close();worker.execute(()->memory.close());worker.shutdown();super.onDestroy();}
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private int fg(){return dark?0xfffafafa:0xff09090b;}private int bg(){return dark?Color.BLACK:0xfffafafa;}private int muted(){return dark?0xffa3a3a3:0xff52525b;}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);v.setTextColor(secondary?muted():fg());v.setTextSize(size);v.setPadding(0,dp(5),0,dp(5));return v;}
    private Button button(String s,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextColor(fg());GradientDrawable d=new GradientDrawable();d.setColor(dark?0xff151515:Color.WHITE);d.setStroke(dp(1),dark?0xff303030:0xffd4d4d8);d.setCornerRadius(dp(7));b.setBackground(d);b.setOnClickListener(v->action.run());return b;}
    private CheckBox check(String s,boolean checked){CheckBox b=new CheckBox(this);b.setText(s);b.setTextColor(fg());b.setChecked(checked);b.setOnCheckedChangeListener((v,x)->invalidate());return b;}
    private void build(){getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(20));root.setBackgroundColor(bg());scroll.addView(root);setContentView(scroll);
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),dp(12)+i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),dp(20)+i.getSystemWindowInsetBottom());return i;});
        root.addView(button("Назад",this::finish));TextView h=text("Ассистент",24,false);h.setTypeface(null,Typeface.BOLD);root.addView(h);
        root.addView(text(market+" · независимая локальная память",13,true));account=text("Аккаунт: проверка сохранённого подключения",13,true);root.addView(account);
        login=button("Continue with ChatGPT",this::signIn);root.addView(login);
        logout=button("Отключить аккаунт",this::signOut);root.addView(logout);
        root.addView(text("План ChatGPT расходует доступные лимиты аккаунта. Модель работает через интернет. Вход экспериментальный до проверки реальным аккаунтом.",12,true));
        models=new Spinner(this);models.setContentDescription("Модель из списка аккаунта");root.addView(models);
        models.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){updateButtons();}public void onNothingSelected(AdapterView<?> p){updateButtons();}});
        modelsButton=button("Обновить список моделей",this::refreshModels);root.addView(modelsButton);
        status=text("Готово к подготовке контекста",13,true);root.addView(status);
        question=new EditText(this);question.setTextColor(fg());question.setHintTextColor(muted());question.setHint("Задай вопрос о расчётах или проекте");question.setMinLines(2);question.setMaxLines(5);root.addView(question);
        question.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){invalidate();}public void afterTextChanged(android.text.Editable s){}});
        includeSnapshot=check("Текущие расчёты ENACORE",true);includeMemory=check("Выбранная память проекта",true);includeHistory=check("Предыдущие локальные диалоги этого аккаунта",true);root.addView(includeSnapshot);root.addView(includeMemory);root.addView(includeHistory);
        refresh=button("Подготовить контекст",this::prepare);root.addView(refresh);preview=text("Контекст ещё не подготовлен",12,true);preview.setTextIsSelectable(true);preview.setVisibility(View.GONE);
        Button show=button("Показать / скрыть точный запрос",()->preview.setVisibility(preview.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));root.addView(show);root.addView(preview);
        send=button("Отправить в ChatGPT",this::sendQuestion);root.addView(send);
        answer=text("",15,false);answer.setTextIsSelectable(true);root.addView(answer);
        root.addView(text("Резервный режим · внешний ChatGPT",13,true));
        copy=button("Копировать весь запрос",this::copyPrompt);open=button("Открыть ChatGPT в браузере",()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/")));}catch(ActivityNotFoundException e){status.setText("Браузер недоступен");}});root.addView(copy);root.addView(open);
        saveReply=button("Сохранить ответ из браузера вручную",this::replyDialog);root.addView(saveReply);
        root.addView(text("Память",19,false));remember=button("Добавить решение / переписку",()->noteDialog("","Импорт / решение проекта"));importNote=button("Импорт выбранного TXT / JSON",this::chooseImport);root.addView(remember);root.addView(importNote);
        root.addView(text("Импортируй нужные старые чаты из экспорта ChatGPT. Заметки хранятся на устройстве, общие для выбранной локальной памяти проекта; история ответов разделена по аккаунтам. Передача происходит только после твоего действия.",12,true));
        root.addView(button("Просмотреть заметки",()->execute(()->{String n=memory.notes();ui.post(()->{if(alive())new AlertDialog.Builder(this).setTitle("Последние заметки (до 64 тыс. символов)").setMessage(n.isEmpty()?"Нет заметок":n).setPositiveButton("Закрыть",null).show();});})));
        root.addView(button("Очистить только память ассистента",this::clearDialog));history=text("",13,false);history.setTextIsSelectable(true);root.addView(history);invalidate();
    }
    private boolean alive(){return !isDestroyed()&&!isFinishing();}
    private void invalidate(){prepared="";preparedQuestion="";preparedProfile="";if(preview!=null)preview.setText("Подготовь свежий контекст");updateButtons();}
    private void updateButtons(){if(send==null||refresh==null)return;boolean ready=!prepared.isEmpty()&&preparedProfile.equals(profile);refresh.setEnabled(!busy);send.setEnabled(!busy&&connected&&ready&&models.getSelectedItem() instanceof AssistantOpenAI.Model);copy.setEnabled(!busy&&ready);saveReply.setEnabled(!busy&&ready&&!connected);login.setEnabled(!busy);logout.setEnabled(!busy&&connected);modelsButton.setEnabled(!busy&&connected);remember.setEnabled(!busy);importNote.setEnabled(!busy);question.setEnabled(!busy);includeMemory.setEnabled(!busy);includeHistory.setEnabled(!busy);includeSnapshot.setEnabled(!busy);}
    private interface Job{void run()throws Exception;}
    private void execute(Job job){if(busy||!alive())return;busy=true;updateButtons();worker.execute(()->{try{job.run();}catch(Exception e){String msg=e.getMessage();String safe=msg!=null&&msg.matches("OpenAI HTTP [0-9]{3}")?msg:e instanceof SecurityException?"Проверь вход и разрешение плана ChatGPT":e instanceof java.net.SocketTimeoutException?"Истекло время соединения":e.getClass().getSimpleName();ui.post(()->{if(alive())status.setText("Операция не завершена: "+safe);});}finally{ui.post(()->{if(alive()){busy=false;updateButtons();}});}});}
    private void syncAccount()throws Exception{boolean ok=client.connected();String who=client.label(),id=ok?client.profile():"external-chatgpt";ui.post(()->{if(alive()){if(!profile.equals(id))invalidate();profile=id;connected=ok;account.setText("Аккаунт: "+who);login.setText(ok?"Повторный вход в ChatGPT":"Continue with ChatGPT");if(!ok)models.setAdapter(null);updateButtons();}});}
    private void applyModels(List<AssistantOpenAI.Model> list){ui.post(()->{if(!alive())return;ArrayAdapter<AssistantOpenAI.Model> a=new ArrayAdapter<AssistantOpenAI.Model>(this,android.R.layout.simple_spinner_item,list){@Override public View getView(int p,View v,android.view.ViewGroup g){View row=super.getView(p,v,g);if(row instanceof TextView)((TextView)row).setTextColor(fg());return row;}};a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);models.setAdapter(a);status.setText(list.isEmpty()?"Нет доступных моделей":"Доступно моделей: "+list.size());updateButtons();});}
    private void signIn(){invalidate();status.setText("Откроется системный браузер для подтверждения доступа.");execute(()->{try{client.signIn(url->ui.post(()->{if(alive())try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(ActivityNotFoundException e){status.setText("Браузер недоступен");}}));}finally{syncAccount();updateHistory();}if(client.connected())applyModels(client.models());else ui.post(()->{if(alive())status.setText("Аккаунт подтверждён, но разрешение плана не предоставлено.");});});}
    private void refreshModels(){status.setText("Загрузка моделей аккаунта…");execute(()->applyModels(client.models()));}
    private void signOut(){new AlertDialog.Builder(this).setTitle("Отключить ChatGPT?").setMessage("Локальная история и рыночные данные сохранятся. Для повторного входа потребуется подтверждение.").setNegativeButton("Отмена",null).setPositiveButton("Отключить",(d,w)->{invalidate();execute(()->{boolean remote=client.signOut();syncAccount();updateHistory();ui.post(()->{if(alive())status.setText(remote?"Сессия отключена":"Локальный доступ отключён. Удалённое отключение не подтверждено; проверь настройки ChatGPT.");});});}).show();}
    private void prepare(){final String q=question.getText().toString().trim(),accountProfile=profile;final boolean snap=includeSnapshot.isChecked(),notes=includeMemory.isChecked(),past=includeHistory.isChecked();if(q.isEmpty()||q.length()>6000){status.setText("Введите вопрос до 6000 символов");return;}invalidate();execute(()->{AnalysisService s=service;Engine e=s==null?null:s.engine();String ctx=snap?AssistantContext.capture(e,market,System.currentTimeMillis()):"";String prompt=AssistantPrompt.build(q,ctx,notes?memory.notesFor(q):"",past?memory.history(accountProfile):"",past?memory.relevant(accountProfile,q):"");ui.post(()->{if(!alive()||!q.equals(question.getText().toString().trim())||!profile.equals(accountProfile)||snap!=includeSnapshot.isChecked()||notes!=includeMemory.isChecked()||past!=includeHistory.isChecked())return;prepared=prompt;preparedQuestion=q;preparedProfile=accountProfile;preview.setText(prompt);preview.setVisibility(View.VISIBLE);status.setText("Контекст: "+prompt.length()+" символов. Проверь перед отправкой.");updateButtons();});});}
    private void sendQuestion(){if(!connected||prepared.isEmpty()||!profile.equals(preparedProfile)||!(models.getSelectedItem() instanceof AssistantOpenAI.Model))return;String model=((AssistantOpenAI.Model)models.getSelectedItem()).id,prompt=prepared,q=preparedQuestion,p=preparedProfile;status.setText("Запрос к выбранной модели ChatGPT…");answer.setText("");execute(()->{if(!client.connected()||!p.equals(client.profile()))throw new SecurityException("Profile changed");String result=client.answer(model,prompt);boolean saved=true;try{memory.addTurn(p,q,result);}catch(RuntimeException ex){saved=false;}final boolean persisted=saved;ui.post(()->{if(alive()){answer.setText(result);invalidate();status.setText(persisted?"Ответ получен и сохранён локально":"Ответ получен, но сохранение истории не удалось");}});if(saved)updateHistory();});}
    private void copyPrompt(){if(prepared.isEmpty())return;((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENACORE context",prepared));status.setText("Скопировано. Вставь запрос в выбранный чат ChatGPT.");}
    private void noteDialog(String initial,String title){EditText input=new EditText(this);input.setText(initial);input.setMinLines(5);input.setHint("Вставь нужную переписку или решение проекта (до 32000 символов)");new AlertDialog.Builder(this).setTitle(title).setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{String note=input.getText().toString().trim();if(note.isEmpty()||note.length()>AssistantMemory.MAX_NOTE){status.setText("Недопустимый размер заметки");return;}execute(()->{memory.addNote(title.length()>200?title.substring(0,200):title,note);updateHistory();});invalidate();}).show();}
    private void replyDialog(){if(preparedQuestion.isEmpty()||connected)return;String q=preparedQuestion;EditText input=new EditText(this);input.setHint("Вставь настоящий ответ ChatGPT");input.setMinLines(4);new AlertDialog.Builder(this).setTitle("Сохранить ответ в историю браузера").setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{String reply=input.getText().toString().trim();if(reply.isEmpty()||reply.length()>AssistantMemory.MAX_MESSAGE){status.setText("Недопустимый размер ответа");return;}execute(()->{memory.addTurn("external-chatgpt",q,reply);updateHistory();});invalidate();}).show();}
    private void chooseImport(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/plain","application/json","text/json"}).addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,IMPORT);}catch(ActivityNotFoundException e){status.setText("Выбор файлов недоступен");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=IMPORT||result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();execute(()->{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>4000000)throw new IOException("size");out.write(buf,0,n);}String note=new String(out.toByteArray(),StandardCharsets.UTF_8).trim();if(note.startsWith("[")||note.startsWith("{")){List<ChatExport.Entry> entries=ChatExport.parse(note);ui.post(()->{if(alive())pickChat(entries);});}else{if(note.length()>AssistantMemory.MAX_NOTE)throw new IOException("size");ui.post(()->{if(alive())noteDialog(note,"Импорт текстовой переписки");});}}});}
    private void pickChat(List<ChatExport.Entry> entries){if(entries.isEmpty()){status.setText("Поддерживаемых переписок не найдено. Вставь выбранный текст вручную.");return;}String[] labels=new String[entries.size()];for(int i=0;i<labels.length;i++)labels[i]=entries.get(i).toString();new AlertDialog.Builder(this).setTitle("Выбрать переписку (до 200)").setItems(labels,(d,i)->{ChatExport.Entry e=entries.get(i);noteDialog(e.text,"Импорт: "+e.title+(e.excerpt?" · выдержка":""));}).setNegativeButton("Отмена",null).show();}
    private void clearDialog(){String p=profile;new AlertDialog.Builder(this).setTitle("Удалить локальную память ассистента?").setMessage("Удалятся заметки проекта и история текущего профиля. Рыночная история SQLite и чаты в ChatGPT останутся без изменений.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{execute(()->{memory.clearNotes();memory.clearHistory(p);updateHistory();});invalidate();}).show();}
    private void updateHistory()throws Exception{String p=client.connected()?client.profile():"external-chatgpt";String h=memory.history(p);int n=memory.noteCount();ui.post(()->{if(alive())history.setText("Сохранённых заметок: "+n+"\n\n"+(h.isEmpty()?"История этого профиля пока пуста":h));});}
}
