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
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
/** Local assistant workspace and explicit external handoff; no fabricated model responses. */
public final class AssistantActivity extends Activity {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private volatile AnalysisService service;
    private AssistantMemory memory;private boolean bound=false,busy=false,dark=true;
    private String market="linear:BTCUSDT",prepared="",preparedQuestion="";
    private EditText question;private TextView status,preview,history;private Button refresh,copy,open,saveReply,remember,importNote;
    private CheckBox includeMemory,includeSnapshot,includeHistory;
    private static final int IMPORT=913;
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder b){service=((AnalysisService.LocalBinder)b).service();}
        @Override public void onServiceDisconnected(ComponentName n){service=null;}
    };
    @Override public void onCreate(Bundle b){super.onCreate(b);dark=getIntent().getBooleanExtra("dark",true);String id=getIntent().getStringExtra("market");if(id!=null)market=id;memory=new AssistantMemory(getApplicationContext());build();loadHistory();}
    @Override protected void onStart(){super.onStart();bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);}
    @Override protected void onStop(){if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    @Override protected void onDestroy(){worker.shutdownNow();synchronized(memory){memory.close();}super.onDestroy();}
    private int dp(int x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private int fg(){return dark?0xfffafafa:0xff09090b;}private int bg(){return dark?Color.BLACK:0xfffafafa;}private int muted(){return dark?0xffa3a3a3:0xff52525b;}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);v.setTextColor(secondary?muted():fg());v.setTextSize(size);v.setPadding(0,dp(5),0,dp(5));return v;}
    private Button button(String s,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setTextColor(fg());GradientDrawable d=new GradientDrawable();d.setColor(dark?0xff151515:Color.WHITE);d.setStroke(dp(1),dark?0xff303030:0xffd4d4d8);d.setCornerRadius(dp(7));b.setBackground(d);b.setOnClickListener(v->action.run());return b;}
    private CheckBox check(String s,boolean checked){CheckBox b=new CheckBox(this);b.setText(s);b.setTextColor(fg());b.setChecked(checked);b.setOnCheckedChangeListener((v,x)->invalidate());return b;}
    private void build(){getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        ScrollView scroll=new ScrollView(this);LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(16),dp(12),dp(16),dp(20));root.setBackgroundColor(bg());scroll.addView(root);setContentView(scroll);
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(16)+i.getSystemWindowInsetLeft(),dp(12)+i.getSystemWindowInsetTop(),dp(16)+i.getSystemWindowInsetRight(),dp(20)+i.getSystemWindowInsetBottom());return i;});
        root.addView(button("Назад",this::finish));TextView h=text("Ассистент",24,false);h.setTypeface(null,Typeface.BOLD);root.addView(h);
        root.addView(text(market+" · локальная память проекта",13,true));status=text("Режим: локальная подготовка контекста / внешний ChatGPT. Прямое подключение модели ещё не активировано.",13,true);root.addView(status);
        question=new EditText(this);question.setTextColor(fg());question.setHintTextColor(muted());question.setHint("Задай вопрос о расчётах или проекте");question.setMinLines(2);question.setMaxLines(5);root.addView(question);
        question.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){invalidate();}public void afterTextChanged(android.text.Editable s){}});
        includeSnapshot=check("Текущие расчёты ENACORE",true);includeMemory=check("Выбранная память проекта",true);includeHistory=check("Предыдущие локальные диалоги",true);root.addView(includeSnapshot);root.addView(includeMemory);root.addView(includeHistory);
        refresh=button("Подготовить и просмотреть контекст",this::prepare);root.addView(refresh);preview=text("Контекст ещё не подготовлен",12,true);preview.setTextIsSelectable(true);root.addView(preview);
        copy=button("Копировать весь запрос",this::copyPrompt);open=button("Открыть ChatGPT в браузере",()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://chatgpt.com/")));}catch(ActivityNotFoundException e){status.setText("Браузер недоступен");}});root.addView(copy);root.addView(open);
        saveReply=button("Сохранить ответ из ChatGPT",this::replyDialog);root.addView(saveReply);
        root.addView(text("Память",19,false));remember=button("Добавить решение / переписку",()->noteDialog(""));importNote=button("Импорт выбранного текстового файла",this::chooseImport);root.addView(remember);root.addView(importNote);
        root.addView(button("Просмотреть заметки",()->execute(()->{String n=memory.notes();ui.post(()->{if(!isDestroyed())new AlertDialog.Builder(this).setTitle("Память проекта").setMessage(n.isEmpty()?"Нет заметок":n).setPositiveButton("Закрыть",null).show();});})));
        root.addView(button("Очистить только память ассистента",this::clearDialog));history=text("",13,false);history.setTextIsSelectable(true);root.addView(history);invalidate();
    }
    private void invalidate(){prepared="";preparedQuestion="";if(preview!=null)preview.setText("Подготовь свежий контекст");if(copy!=null)copy.setEnabled(false);if(saveReply!=null)saveReply.setEnabled(false);}
    private interface Job{void run()throws Exception;}
    private void execute(Job job){if(busy)return;busy=true;refresh.setEnabled(false);worker.execute(()->{try{job.run();}catch(Exception e){ui.post(()->{if(!isDestroyed())status.setText("Операция не завершена: "+e.getClass().getSimpleName());});}finally{ui.post(()->{if(!isDestroyed()){busy=false;refresh.setEnabled(true);}});}});}
    private void prepare(){final String q=question.getText().toString().trim();final boolean snap=includeSnapshot.isChecked(),notes=includeMemory.isChecked(),past=includeHistory.isChecked();if(q.isEmpty()||q.length()>6000){status.setText("Введите вопрос до 6000 символов");return;}invalidate();execute(()->{AnalysisService s=service;Engine e=s==null?null:s.engine();String ctx=snap?AssistantContext.capture(e,market,System.currentTimeMillis()):"";String prompt=AssistantPrompt.build(q,ctx,notes?memory.notes():"",past?memory.history("external-chatgpt"):"",past?memory.relevant("external-chatgpt",q):"");ui.post(()->{if(isDestroyed()||!q.equals(question.getText().toString().trim())||snap!=includeSnapshot.isChecked()||notes!=includeMemory.isChecked()||past!=includeHistory.isChecked())return;prepared=prompt;preparedQuestion=q;preview.setText(prompt);copy.setEnabled(true);saveReply.setEnabled(true);status.setText("Контекст подготовлен · "+prompt.length()+" символов. Ничего не отправлено автоматически.");});});}
    private void copyPrompt(){if(prepared.isEmpty())return;((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENACORE context",prepared));status.setText("Скопировано. Вставь запрос в выбранный чат ChatGPT.");}
    private void noteDialog(String initial){EditText input=new EditText(this);input.setText(initial);input.setMinLines(5);input.setHint("Вставь нужную переписку или решение проекта (до 32000 символов)");new AlertDialog.Builder(this).setTitle("Сохранить в локальную память").setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{String note=input.getText().toString().trim();if(note.isEmpty()||note.length()>AssistantMemory.MAX_NOTE){status.setText("Недопустимый размер заметки");return;}execute(()->{memory.addNote("Импорт / решение проекта",note);updateHistory();});invalidate();}).show();}
    private void replyDialog(){if(preparedQuestion.isEmpty())return;String q=preparedQuestion;EditText input=new EditText(this);input.setHint("Вставь настоящий ответ ChatGPT");input.setMinLines(4);new AlertDialog.Builder(this).setTitle("Сохранить ответ в историю").setView(input).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(d,w)->{String answer=input.getText().toString().trim();if(answer.isEmpty()||answer.length()>AssistantMemory.MAX_MESSAGE){status.setText("Недопустимый размер ответа");return;}execute(()->{memory.addTurn("external-chatgpt",q,answer);updateHistory();});invalidate();}).show();}
    private void chooseImport(){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("text/*").addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,IMPORT);}catch(ActivityNotFoundException e){status.setText("Выбор файлов недоступен");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=IMPORT||result!=RESULT_OK||data==null||data.getData()==null)return;Uri uri=data.getData();execute(()->{try(InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n;while((n=in.read(buf))!=-1){if(out.size()+n>128000)throw new IOException("size");out.write(buf,0,n);}String note=new String(out.toByteArray(),StandardCharsets.UTF_8);if(note.length()>AssistantMemory.MAX_NOTE)throw new IOException("size");ui.post(()->{if(!isDestroyed())noteDialog(note);});}});}
    private void clearDialog(){new AlertDialog.Builder(this).setTitle("Удалить локальную память ассистента?").setMessage("Рыночная история SQLite и чаты в ChatGPT останутся без изменений.").setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{execute(()->{memory.clearNotes();memory.clearHistory("external-chatgpt");updateHistory();});invalidate();}).show();}
    private void updateHistory(){String h=memory.history("external-chatgpt");int n=memory.noteCount();ui.post(()->{if(!isDestroyed()){history.setText("Сохранённых заметок: "+n+"\n\n"+(h.isEmpty()?"История диалогов пока пуста":h));status.setText("Локальная память обновлена.");}});}
    private void loadHistory(){execute(this::updateHistory);}
}
