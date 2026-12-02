package com.enaclee.enaverse;
import android.app.Activity;
import android.os.*;
import android.content.*;
import android.graphics.Color;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.ui.MarketChart;
import static com.enaclee.enaverse.core.Market.*;

public final class MainActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final AtomicBoolean pending=new AtomicBoolean();
    private AnalysisService service;private Engine listening;private boolean bound=false;private volatile boolean visible=false;
    private boolean dark=true;private String selected="linear:BTCUSDT",sourceKey="";
    private LinearLayout root,assetRow,sourceRow;private TextView status,price,details,cross,diag,footprint;private Button run,theme;private MarketChart chart;
    private final ServiceConnection connection=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName n,IBinder binder){service=((AnalysisService.LocalBinder)binder).service();render();}
        @Override public void onServiceDisconnected(ComponentName n){detach();service=null;render();}
    };
    private final Runnable tick=new Runnable(){@Override public void run(){if(!visible)return;render();ui.postDelayed(this,1000);}};
    @Override public void onCreate(Bundle b){super.onCreate(b);dark=getPreferences(MODE_PRIVATE).getBoolean("dark",true);build();}
    @Override protected void onStart(){super.onStart();visible=true;bound=bindService(new Intent(this,AnalysisService.class),connection,BIND_AUTO_CREATE);ui.post(tick);}
    @Override protected void onStop(){visible=false;ui.removeCallbacks(tick);detach();if(bound){unbindService(connection);bound=false;}service=null;super.onStop();}
    private void detach(){if(listening!=null){listening.listen(null);listening=null;}}
    private Engine engine(){return service==null?null:service.engine();}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private int fg(){return dark?0xfffafafa:0xff09090b;}private int bg(){return dark?Color.BLACK:0xfffafafa;}
    private int muted(){return dark?0xffa3a3a3:0xff52525b;}
    private TextView text(String s,int size,boolean secondary){TextView v=new TextView(this);v.setText(s);v.setTextSize(size);v.setTextColor(secondary?muted():fg());v.setPadding(dp(4),dp(6),dp(4),dp(6));return v;}
    private Button btn(String s){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(13);b.setTextColor(fg());return b;}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout horizontal(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);return v;}
    private void horizontalScroll(LinearLayout parent,LinearLayout row){HorizontalScrollView scroll=new HorizontalScrollView(this);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(row);parent.addView(scroll);}
    private void build(){
        getWindow().setStatusBarColor(bg());getWindow().setNavigationBarColor(bg());
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root=column();root.setBackgroundColor(bg());scroll.setBackgroundColor(bg());scroll.addView(root);
        root.setPadding(dp(14),dp(14),dp(14),dp(14));
        root.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(dp(14)+i.getSystemWindowInsetLeft(),dp(14)+i.getSystemWindowInsetTop(),dp(14)+i.getSystemWindowInsetRight(),dp(14)+i.getSystemWindowInsetBottom());return i;});
        setContentView(scroll);
        LinearLayout title=horizontal();TextView name=text("enaverse.",25,false);name.setTypeface(null,android.graphics.Typeface.BOLD);title.addView(name,new LinearLayout.LayoutParams(0,-2,1));theme=btn(dark?"Светлая":"Тёмная");theme.setOnClickListener(v->{dark=!dark;getPreferences(MODE_PRIVATE).edit().putBoolean("dark",dark).apply();sourceKey="";build();render();});title.addView(theme);root.addView(title);
        root.addView(text("ENACORE 7 · CROSS-MARKET / ALPHA",11,true));
        run=btn("Запустить анализ");run.setOnClickListener(v->{if(service!=null&&service.active())stopSession();else startSession();});root.addView(run);
        status=text("Инициализация…",12,true);root.addView(status);
        assetRow=horizontal();horizontalScroll(root,assetRow);
        for(String a:Arrays.asList("BTC","ETH","SOL","XRP","DOGE","HYPE","GOLD")){Button b=btn(a);b.setOnClickListener(v->{selected="linear:"+(a.equals("GOLD")?"XAUUSDT":a+"USDT");sourceKey="";render();});assetRow.addView(b);}
        sourceRow=horizontal();horizontalScroll(root,sourceRow);
        price=text("—",24,false);root.addView(price);
        chart=new MarketChart(this);chart.onSelection(this::render);root.addView(chart,new LinearLayout.LayoutParams(-1,dp(300)));root.addView(text("КРУПНЫЕ СДЕЛКИ · зелёный Buy / красный Sell · нажми свечу",11,true));footprint=text("Выбери свечу для просмотра объёма по ценовым зонам",12,false);root.addView(footprint);
        details=text("Нет данных",13,false);root.addView(details);
        root.addView(text("МЕЖРЫНОЧНЫЕ СВЯЗИ · 120 МИН",12,true));
        cross=text("Ожидание совпадающих закрытых свечей",13,false);root.addView(cross);
        root.addView(text("ДИАГНОСТИКА ИСТОЧНИКОВ",12,true));
        Button copy=btn("Копировать диагностику");copy.setOnClickListener(v->{Engine e=engine();String d=e==null?status.getText().toString():e.diagnostics(System.currentTimeMillis());((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("ENACORE",d));Toast.makeText(this,"Диагностика скопирована",Toast.LENGTH_SHORT).show();});root.addView(copy);
        diag=text("",12,true);root.addView(diag);
        root.addView(text("Фоновый анализ с уведомлением, возможна остановка системой. CFD и Codex CLI не включены. Только публичные данные, без ключей и сделок.",11,true));
    }
    private void startSession(){
        if(!visible)return;
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},701);
        launchAnalysis();
    }
    private void launchAnalysis(){try{startForegroundService(new Intent(this,AnalysisService.class));status.setText("Запуск анализа…");}catch(RuntimeException e){status.setText("Не удалось запустить: "+e.getMessage());}}
    private void stopSession(){startService(new Intent(this,AnalysisService.class).setAction(AnalysisService.STOP));}
    private void requestRender(){if(!visible||!pending.compareAndSet(false,true))return;ui.postDelayed(()->{pending.set(false);if(visible)render();},350);}
    private static String f(double d){return Double.isFinite(d)?String.format(Locale.US,"%.6g",d):"—";}
    private static String pc(double d){return Double.isFinite(d)?String.format(Locale.US,"%.1f%%",100*d):"—";}
    private void renderFootprint(Engine.View v){
        long t=chart.selectedMinute();OrderFlow.Candle a=null;
        if(t<0&&!v.flow.isEmpty())a=v.flow.get(v.flow.size()-1);
        else for(OrderFlow.Candle row:v.flow)if(row.t==t){a=row;break;}
        if(a==null){footprint.setText("Нет наблюдавшихся сделок для этой свечи. История OHLC не содержит footprint.");return;}
        StringBuilder s=new StringBuilder(new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new Date(a.t)));
        s.append(" · ").append(a.partial?"неполное окно":"наблюдавшееся окно").append("\nЦена зоны | Buy USDT | Sell USDT\n");
        final OrderFlow.Candle row=a;List<Integer> ids=new ArrayList<>();for(int i=0;i<row.prices.length;i++)ids.add(i);
        ids.sort((i,j)->Double.compare(row.buys[j]+row.sells[j],row.buys[i]+row.sells[i]));
        ids=new ArrayList<>(ids.subList(0,Math.min(12,ids.size())));ids.sort((i,j)->Double.compare(row.prices[j],row.prices[i]));
        for(int i:ids)s.append(f(row.prices[i])).append(" | ").append(f(row.buys[i])).append(" | ").append(f(row.sells[i])).append("\n");
        s.append("Топ 12 зон · Δ ").append(f(row.delta())).append(" USDT\nКрупные исполнения:\n");
        for(OrderFlow.Marker q:row.markers)s.append(q.buy?"Buy ":"Sell ").append(f(q.notional)).append(" @ ").append(f(q.price)).append(" · ").append(new java.text.SimpleDateFormat("HH:mm:ss.SSS",Locale.US).format(new Date(q.time))).append("\n");
        footprint.setText(s.toString());
    }
    private void render(){
        Engine e=engine();long now=System.currentTimeMillis();
        if(e!=listening){detach();listening=e;if(e!=null)e.listen(this::requestRender);}
        run.setText(service!=null&&service.active()?"Остановить анализ":"Запустить анализ");run.setEnabled(service!=null);
        if(e==null){sourceKey="";sourceRow.removeAllViews();status.setText(service==null?"Соединение с локальной службой…":service.status());price.setText("—");details.setText("Нет активного анализа");cross.setText("—");chart.update(null,dark);footprint.setText("Нет активного потока");diag.setText("");return;}
        try{
            Engine.View v=e.view(selected,now);if(v==null)return;
            status.setText(e.overview(now));
            List<Market> markets=e.markets();StringBuilder sourceIds=new StringBuilder(v.market.asset);for(Market item:markets)if(item.asset.equals(v.market.asset))sourceIds.append("|").append(item.id);String key=sourceIds.toString();
            if(!key.equals(sourceKey)){sourceKey=key;sourceRow.removeAllViews();for(Market m:markets)if(m.asset.equals(v.market.asset)){Button b=btn(m.symbol+" / "+m.category);b.setOnClickListener(x->{selected=m.id;render();});sourceRow.addView(b);}}
            String q=v.quote==null?"— · нет свежей котировки":f(v.quote.mid())+" · "+Math.max(0,now-v.quote.event)+" мс";
            price.setText(v.market.symbol+" / "+v.market.category+"\n"+q);
            chart.update(v,dark);renderFootprint(v);
            StringBuilder d=new StringBuilder();d.append("Bid ").append(v.quote==null?"—":f(v.quote.bid)).append("  ·  Ask ").append(v.quote==null?"—":f(v.quote.ask));
            d.append("\nСтакан L50, дисбаланс ").append(v.quote==null?"—":pc(v.quote.imbalance));
            if(v.quote!=null)d.append(" · спред ").append(f((v.quote.ask-v.quote.bid)/v.quote.mid()*10000)).append(" bps");
            if(v.market.target){Engine.View peer=e.view(v.market.peer(),now);if(peer!=null&&peer.quote!=null&&v.quote!=null&&Math.abs(peer.quote.event-v.quote.event)<=1500)d.append("\nБазис к ").append(peer.market.id).append(": ").append(f(bps(v.quote.mid(),peer.quote.mid()))).append(" bps (лог.)");}
            if(v.market.category.equals("linear")&&v.derivTime>0&&now>=v.derivTime&&now-v.derivTime<=60000)d.append("\nMark ").append(f(v.mark)).append(" · Index ").append(f(v.index)).append("\nFunding ").append(pc(v.funding)).append(" · OI ").append(f(v.oi));
            d.append("\nСвечи: ").append(v.barsFresh(now)?"актуальны":"нет свежей истории").append(" · непрерывно ").append(v.bars.size());
            if(v.structure!=null&&v.barsFresh(now)){Structure.Result x=v.structure;d.append("\nПоддержка ").append(f(x.support)).append(" · сопротивление ").append(f(x.resistance)).append("\n30m high/low ").append(f(x.previousHigh)).append(" / ").append(f(x.previousLow)).append("\nСтруктура: ").append(x.state).append("\nВолатильность M1 ").append(f(x.volatility)).append(" bps · Δ5m ").append(f(x.move5)).append(" bps\nATR30 ").append(f(x.atr)).append(" · объём ×").append(f(x.relativeVolume)).append(" · наклон ").append(f(x.trendSlope));}
            if(v.profile!=null){VolumeProfile.Result x=v.profile;d.append("\nVolume Profile ").append(x.partial?"частичный":"60 мин").append(" · ").append(x.count).append(" сделок\nPOC ").append(f(x.poc)).append(" · VAL ").append(f(x.val)).append(" · VAH ").append(f(x.vah)).append("\nOrder Flow ").append(pc(x.flow));}
            if(v.liquidations!=null)d.append("\nЛиквидации 5m (по bankruptcy price, USDT): Long ").append(f(v.liquidations.longs)).append(" / Short ").append(f(v.liquidations.shorts)).append(" · ").append(v.liquidations.count).append(" событий").append(v.liquidations.partial?" · неполное окно":"");
            if(v.priceActivity!=null&&v.barsFresh(now)){PriceActivity.Result pa=v.priceActivity;d.append("\nVWAP типичной цены (M1): ").append(f(pa.vwapTypical)).append(" · ").append(pa.observations).append(" наблюдений");if(v.quote!=null){int best=0;for(int i=1;i<pa.prices.length;i++)if(Math.abs(pa.prices[i]-v.quote.mid())<Math.abs(pa.prices[best]-v.quote.mid()))best=i;d.append("\nБлижайшая ценовая зона ").append(f(pa.prices[best])).append(" · RMS ").append(f(pa.rms[best])).append(" bps · n=").append(pa.count[best]);}}
            if(v.barsFresh(now)&&!v.frames.isEmpty()){d.append("\n\nСТАРШИЕ ТАЙМФРЕЙМЫ (до 30 полных свечей)");for(MarketContext.Frame frame:v.frames)d.append("\n").append(frame.minutes).append("m · n=").append(frame.count).append(" · high/low ").append(f(frame.high)).append(" / ").append(f(frame.low)).append(" · RMS ").append(f(frame.rms)).append(" bps · Δ ").append(f(frame.change)).append(" bps");}
            if(v.barsFresh(now)&&v.retest!=null)d.append("\nРетест: ").append(v.retest.state).append(" · ").append(v.retest.direction>0?"↑":"↓").append(" · уровень ").append(f(v.retest.level)).append(" ± ").append(f(v.retest.tolerance));
            d.append("\n\nORDER FLOW · исполненные сделки (USDT)");
            d.append("\nПорог крупных сделок P99: ").append(f(v.largeThreshold)).append(" (предыдущие наблюдения)");
            if(!v.flow.isEmpty()){OrderFlow.Candle flow=v.flow.get(v.flow.size()-1);
                d.append("\nПоследняя наблюдаемая M1: Buy ").append(f(flow.buy)).append(" / Sell ").append(f(flow.sell)).append(" · Δ ").append(f(flow.delta())).append(" · n=").append(flow.count).append(flow.partial?" · неполная":"");
                d.append("\nBlock trades отдельно: ").append(f(flow.block));
                double cvd=0;int valid=0;for(OrderFlow.Candle a:v.flow)if(!a.partial){cvd+=a.delta();valid++;}
                d.append("\nСумма delta доступных полных M1: ").append(valid>0?f(cvd):"—").append(" · n=").append(valid);
                for(OrderFlow.Marker a:flow.markers)d.append("\n").append(a.buy?"Buy ":"Sell ").append(f(a.notional)).append(" @ ").append(f(a.price)).append(" · ").append(new java.text.SimpleDateFormat("HH:mm:ss.SSS",Locale.US).format(new Date(a.time)));
            }
            if(v.market.target){Engine.View pv=e.view(v.market.peer(),now);if(pv!=null)d.append("\nSpot/perp flow r: ").append(f(OrderFlow.correlation(v.flow,pv.flow,now))).append(" (совпадающие полные M1, минимум 20)");}
            if(v.bookFlow!=null)d.append("\nOFI best bid/ask 60s: ").append(f(v.bookFlow.ofi)).append(" base · mean/depth ").append(f(v.bookFlow.normalizedMean)).append(" · n=").append(v.bookFlow.count).append(v.bookFlow.partial?" · неполное окно":"");
            d.append("\nСвязь delta M1 с доходностью M1 после минутной задержки: ").append(f(v.flowNextReturn)).append(" (описательно, n≥30)");
            Forecast.Result fc=v.forecast;
            if(v.levelStudy!=null&&v.barsFresh(now))d.append("\nРеакции исторических уровней (M1): ").append(v.levelStudy.summary());
            d.append("\n\nПРОГНОЗ · 5 минут (исследование)");
            if(fc==null)d.append("\nНет модели для выбранного источника");
            else{d.append("\n").append(fc.state).append(" · train ").append(fc.train).append(" / test ").append(fc.test).append(" / matched ").append(fc.matched);
                if(fc.matched>=25&&Double.isFinite(fc.mae)&&fc.zeroMae>0)d.append("\nMAE ").append(f(fc.mae)).append(" vs zero ").append(f(fc.zeroMae)).append(" / base ").append(f(fc.baseMae)).append(" bps");
                if(fc.available()&&v.quote!=null&&v.barsFresh(now)&&now<fc.origin+Forecast.H*Market.MIN){d.append("\nЧастоты аналогов: рост ").append(pc(fc.up)).append(" / падение ").append(pc(fc.down)).append("\nКасание на минутных закрытиях: поддержка ").append(pc(fc.touchSupport)).append(" / сопротивление ").append(pc(fc.touchResistance)).append("\nP50 +5m ").append(f(fc.median[4])).append(" · P10–P90 ").append(f(fc.low[4])).append("–").append(f(fc.high[4]));}
                else d.append("\nПрогноз не публикуется без свежих и прошедших screen данных.");
            }
            d.append("\nЖурнал: ").append(v.score).append("\nЧастоты не откалиброваны. Не торговый сигнал.");
            details.setText(d);
            List<Map.Entry<String,CrossMarket.Edge>> pairs=new ArrayList<>(v.cross.entrySet());pairs.sort((a,b)->Double.compare(Math.abs(b.getValue().zero),Math.abs(a.getValue().zero)));
            StringBuilder edges=new StringBuilder();for(Map.Entry<String,CrossMarket.Edge> x:pairs){CrossMarket.Edge z=x.getValue();edges.append(x.getKey()).append("   r=").append(String.format(Locale.US,"%+.3f",z.zero)).append(" · lag ").append(z.lag).append("m / r=").append(f(z.best)).append("\n");}
                        StringBuilder flowEdges=new StringBuilder();if(v.flowAt>0&&now>=v.flowAt&&now-v.flowAt<120000){List<Map.Entry<String,Double>> fs=new ArrayList<>(v.flowLinks.entrySet());fs.sort((a,b)->Double.compare(Math.abs(b.getValue()),Math.abs(a.getValue())));for(Map.Entry<String,Double> item:fs)flowEdges.append("\n").append(item.getKey()).append(" · delta r=").append(f(item.getValue()));}
            cross.setText((edges.length()==0?"Недостаточно синхронных доходностей":edges.toString()+"Lag > 0: выбранный источник раньше; lag < 0: другой раньше. Максимум по 7 лагам — описательный поиск, не доказательство прогноза.")+"\n\nМежрыночный поток исполнений (n≥20 сверенных M1)"+(flowEdges.length()==0?"\nНедостаточно данных":flowEdges.toString()));
            diag.setText(e.diagnostics(now));
        }catch(Exception ex){status.setText("Ошибка чтения состояния: "+ex.getClass().getSimpleName()+": "+ex.getMessage());chart.update(null,dark);}
    }
}
