package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Build;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import com.enaclee.enaverse.core.VenueMatrix;
import com.enaclee.enaverse.core.VenueMatrix.Frame;
import com.enaclee.enaverse.core.VenueMatrix.Row;
import com.enaclee.enaverse.core.VenueStudy;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A single chart adjunct with three views of the same actually observed trades. */
public final class VenueCard extends LinearLayout {
    private final boolean dark,large;
    private final TextView subtitle,headline,legend,foot;
    private final LinearLayout table,tabs;
    private final Switch toggle;
    private final Button[] modes=new Button[3];
    private final List<Line> lines=new ArrayList<>();
    private int mode=0;
    private String id="",problem="";
    private boolean running;
    private Frame shown;
    private final Runnable expire=()->{
        if(shown!=null)redraw();
    };

    public VenueCard(Context context,boolean dark,boolean enabled,Consumer<Boolean> enable){
        super(context);
        this.dark=dark;
        large=getResources().getConfiguration().screenWidthDp<340||getResources().getConfiguration().fontScale>1.18f;
        setOrientation(VERTICAL);
        setTag("venue-card");
        setBackground(DesignSystem.shape(context,DesignSystem.surface(dark),DesignSystem.border(dark),DesignSystem.CARD_RADIUS));
        setPadding(dp(13),dp(5),dp(13),dp(10));
        LayoutParams block=new LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        block.bottomMargin=dp(10);setLayoutParams(block);
        LinearLayout top=horizontal();
        TextView title=label(16,false,true);
        title.setText(com.enaclee.enaverse.R.string.venue_title);
        if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
        top.addView(title,weight(1));
        toggle=new Switch(context);toggle.setTag("venue-switch");
        DesignSystem.styleSwitch(toggle,dark);
        toggle.setChecked(enabled);toggle.setMinWidth(dp(50));toggle.setMinHeight(dp(48));
        toggle.setContentDescription("Сравнивать с другими биржами");
        toggle.setOnCheckedChangeListener((v,on)->{shown=null;redraw();enable.accept(on);});
        top.addView(toggle);
        addView(top);
        subtitle=label(13,true,false);addView(subtitle);
        tabs=horizontal();
        String[] names={"Разница","Связь","Проверка"};
        for(int i=0;i<names.length;i++){
            int index=i;
            Button b=new Button(context);
            b.setTag(DesignSystem.Role.SWITCH);b.setAllCaps(false);b.setText(names[i]);
            b.setTextSize(13);b.setSingleLine(false);
            b.setOnClickListener(v->{mode=index;redraw();});
            tabs.addView(b,weight(1));modes[i]=b;
        }
        addView(tabs);
        headline=label(14,false,true);headline.setPadding(0,dp(6),0,dp(4));addView(headline);
        legend=label(12,true,false);legend.setPadding(0,0,0,dp(5));addView(legend);
        table=new LinearLayout(context);table.setOrientation(VERTICAL);addView(table);
        foot=label(12,true,false);foot.setPadding(0,dp(7),0,0);addView(foot);
        redraw();
    }
    private int dp(float x){return DesignSystem.dp(getContext(),x);}
    private static LayoutParams weight(float w){return new LayoutParams(0,WRAP_CONTENT,w);}
    private LinearLayout horizontal(){
        LinearLayout l=new LinearLayout(getContext());l.setBaselineAligned(false);l.setGravity(Gravity.CENTER_VERTICAL);return l;
    }
    private TextView label(int size,boolean secondary,boolean medium){
        TextView t=new TextView(getContext());
        DesignSystem.typography(t,size,secondary,dark);t.setIncludeFontPadding(false);t.setLineSpacing(dp(2),1);
        if(medium)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return t;
    }
    private static void set(TextView t,String value){
        if(!value.contentEquals(t.getText()))t.setText(value);
        t.setVisibility(value.isEmpty()?GONE:VISIBLE);
    }
    private int tone(double v){
        return !Double.isFinite(v)||v==0?DesignSystem.ink(dark):
            v>0?(dark?0xff88caff:0xff125c9a):(dark?0xffffba79:0xff924400);
    }
    private static String value(double x){
        if(!Double.isFinite(x))return "—";
        return BigDecimal.valueOf(x).stripTrailingZeros().toPlainString();
    }
    static String signed(double x){
        if(!Double.isFinite(x))return "—";
        if(x==0)return "0,00";
        if(Math.abs(x)<.005)return x<0?"−<0,01":"+<0,01";
        return String.format(Locale.US,"%+.2f",x).replace('.',',');
    }
    private static String num(double x){return String.format(Locale.US,"%.2f",x).replace('.',',');}
    private static String age(long ms){return ms<1000?ms+" мс":String.format(Locale.US,"%.1f с",ms/1000d).replace('.',',');}
    private static String pair(String id){
        return id.isEmpty()?"":id.substring(id.indexOf(':')+1)+(id.startsWith("spot:")?" · спот":" · бессрочный");
    }
    public void bind(String market,boolean active,Frame raw,String issue){
        Frame frame=active&&raw!=null&&market.equals(raw.market)?raw:null;
        if(frame==shown&&id.equals(market)&&running==active&&problem.equals(issue))return;
        shown=frame;id=market;running=active;problem=issue;redraw();
    }
    @Override protected void onDetachedFromWindow(){removeCallbacks(expire);super.onDetachedFromWindow();}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();redraw();}
    private void redraw(){
        removeCallbacks(expire);
        boolean on=toggle.isChecked();
        long now=System.currentTimeMillis(),mono=SystemClock.elapsedRealtime();
        Frame f=shown;
        if(f!=null&&!f.current(now,mono))f=null;
        String suffix=problem.isEmpty()?"":"\n"+problem;
        boolean data=on&&running&&f!=null;
        tabs.setVisibility(data?VISIBLE:GONE);table.setVisibility(data?VISIBLE:GONE);
        if(!data){
            set(subtitle,!on?"Сравнение отключено":!running?"Сравнение начнётся вместе с анализом":
                pair(id)+" · ждём свежие данные"+suffix);
            set(headline,"");set(legend,"");set(foot,"");
            return;
        }
        for(int i=0;i<3;i++)if(modes[i].getBackgroundTintList()!=null||modes[i].isSelected()!=(i==mode)||!modes[i].isActivated()){
            modes[i].setActivated(true);DesignSystem.control(modes[i],dark,i==mode);
        }
        // A single quiet exchange expiring must not blank every other exchange.
        long until=1600-Math.max(now-f.at,mono-f.elapsed);
        boolean base=f.bybit!=null&&f.bybit.age(now,mono)<=VenueMatrix.TTL_MS;
        if(base)until=Math.min(until,VenueMatrix.TTL_MS-f.bybit.age(now,mono));
        set(subtitle,pair(id)+(base?" · сделка Bybit "+value(f.bybit.price):" · нет сопоставимой сделки Bybit"));
        int valid=0,index=0;
        double scale=1;
        for(Row row:f.rows)if(row.print!=null){
            long live=VenueMatrix.TTL_MS-row.print.age(now,mono);
            if(live>=0){
                until=Math.min(until,live);
                if(base&&Double.isFinite(row.gapBps)){valid++;scale=Math.max(scale,Math.abs(row.gapBps));}
            }
        }
        if(mode==0){
            String median=valid==f.count&&Double.isFinite(f.medianBps)?"  ·  медиана "+signed(f.medianBps)+" б.п.":"";
            VenueRange range=base?null:VenueRange.observed(f,now,mono);
            if(!base){
                set(headline,"Другие биржи за 2 с · "+range.count+" из "+f.rows.size());
                for(Row r:f.rows){
                    if(r.print==null)continue;
                    double gap=range.versusMedian(r.print,now,mono);
                    if(Double.isFinite(gap))scale=Math.max(scale,Math.abs(gap));
                    long remains=VenueMatrix.ALIGN_MS-r.print.age(now,mono);
                    if(remains>=0){
                        until=Math.min(until,remains);
                        if(r.print.at>now)until=Math.min(until,r.print.at-now-1);
                    }
                }
                set(legend,Double.isFinite(range.median)
                    ?"Медиана других бирж "+value(range.median)+" USDT\nОт "+value(range.low)+" до "+value(range.high)
                        +"\nНиже ← медиана → выше   ±"+value(Math.ceil(scale))+" б.п."
                    :"Для обзора нужны свежие сделки с трёх бирж.");
            }else{
                set(headline,"Сопоставимо "+valid+" из "+f.rows.size()+median);
            }
            scale=Math.ceil(scale);
            if(base)set(legend,"Дешевле   ←   Bybit   →   дороже      ±"+value(scale)+" б.п.");
            for(Row r:f.rows){
                boolean live=r.print!=null&&r.print.age(now,mono)<=VenueMatrix.TTL_MS;
                double diff=!live?Double.NaN:base?r.gapBps:range.versusMedian(r.print,now,mono);
                String note=live&&(base||Double.isFinite(diff))?value(r.print.price)+"  ·  "+age(r.print.age(now,mono)):"";
                String unavailable=!live?(r.print==null?r.reason:"Нет свежих сделок"):r.reason;
                if(live&&!base&&!Double.isFinite(diff)){
                    long ms=r.print.age(now,mono);
                    unavailable=value(r.print.price)+"  ·  "+(r.print.at>now?"часы +"+(r.print.at-now)+" мс":
                        age(ms)+(ms>VenueMatrix.ALIGN_MS?" · вне окна":""));
                }
                line(index++).bar(r.venue,note,diff/scale,Double.isFinite(diff)?signed(diff):unavailable,true);
            }
            set(foot,(base?"Последние сделки · 1 б.п. = 0,01 %. Возраст до 5 с, разница во времени до 2 с."
                :"Сравнение с Bybit приостановлено. В обзор входят сделки за 2 с по часам телефона. 1 б.п. = 0,01 %.")+suffix);
        }else if(mode==1){
            set(headline,"Как менялась цена относительно Bybit");
            set(legend,"Слева движение биржи на 5 с раньше, в центре одновременно, справа на 5 с позже.");
            for(Row r:f.rows)line(index++).link(r);
            set(foot,"До 10 минут истории. Сила совпадения от −1 до +1. Для расчёта нужны 36 пар изменений. Сдвиг во времени не доказывает влияние."+suffix);
        }else{
            VenueStudy.Score q=f.score;
            set(headline,"Помогают ли другие биржи на 5 секунд вперёд?");
            set(legend,"Средняя ошибка на следующих 5 с, в б.п. Меньше — лучше.");
            if(Double.isFinite(q.bybitMae)){
                double max=Math.max(1e-9,Math.max(q.bybitMae,Math.max(q.extendedMae,q.flatMae)));
                line(index++).bar("Цена без изменений","",q.flatMae/max,num(q.flatMae),false);
                line(index++).bar("Только Bybit","",q.bybitMae/max,num(q.bybitMae),false);
                line(index++).bar("С биржами","",q.extendedMae/max,num(q.extendedMae),false);
            }else{
                line(index++).bar("Обучение","",Math.min(q.trained,24)/24d,Math.min(q.trained,24)+" / 24",false);
                line(index++).bar("Проверено","",q.tests/36d,q.tests+" / 36",false);
            }
            if(q.comparisons>0)line(index++).bar("В разные стороны","",q.contradictions/(double)q.comparisons,q.contradictions+" / "+q.comparisons,false);
            set(foot,(q.degraded?"За последние 18 проверок добавка отстаёт от Bybit сильнее, чем в предыдущем окне.\n":"")+
                "Эксперимент текущего сеанса. Нужны 3 внешние биржи со свежими сделками. Проверок за 10 минут — "+q.tests+". На основной прогноз не влияет."+suffix);
        }
        for(int i=index;i<lines.size();i++)lines.get(i).setVisibility(GONE);
        if(isAttachedToWindow())postDelayed(expire,Math.max(1,until+1));
    }
    private Line line(int i){
        if(i==lines.size()){Line view=new Line();lines.add(view);table.addView(view);}
        Line line=lines.get(i);line.setVisibility(VISIBLE);return line;
    }
    private final class Line extends LinearLayout{
        final LinearLayout main=horizontal(),matrix=horizontal();
        final TextView name=label(13,false,true),note=label(12,true,false),number=label(13,false,true);
        final TextView[] cells=new TextView[3];
        final Meter meter=new Meter();
        Line(){
            super(VenueCard.this.getContext());
            setOrientation(VERTICAL);setPadding(0,dp(5),0,dp(5));
            main.addView(name,weight(large?1:1.15f));
            if(!large){main.addView(meter,new LayoutParams(0,dp(12),1.6f));}
            number.setGravity(Gravity.END);number.setPaddingRelative(dp(6),0,0,0);
            main.addView(number,weight(1.05f));
            for(int i=0;i<3;i++){
                TextView cell=cells[i]=label(12,false,true);cell.setGravity(Gravity.CENTER);
                cell.setPadding(0,dp(3),0,dp(3));LayoutParams p=weight(1);p.leftMargin=dp(2);matrix.addView(cell,p);
            }
            addView(main);
            if(large){
                addView(meter,MATCH_PARENT,dp(8));
                addView(matrix,MATCH_PARENT,WRAP_CONTENT);
            }else main.addView(matrix,weight(3f));
            addView(note);
        }
        void bar(String title,String detail,double fraction,String text,boolean centered){
            matrix.setVisibility(GONE);
            set(name,title);set(note,detail);
            if(!Double.isFinite(fraction)){
                meter.setVisibility(GONE);number.setTextColor(DesignSystem.muted(dark));
                ((LayoutParams)number.getLayoutParams()).weight=2.65f;
            }else{
                meter.setVisibility(VISIBLE);number.setTextColor(centered?tone(fraction):DesignSystem.ink(dark));
                ((LayoutParams)number.getLayoutParams()).weight=1.05f;
                meter.bind(fraction,centered);
            }
            set(number,text);
        }
        void link(Row r){
            set(name,r.venue);set(number,"");meter.setVisibility(GONE);
            VenueStudy.Link link=r.link;
            double[] v={link.before,link.same,link.after};
            boolean available=false;
            for(int i=0;i<3;i++){
                TextView c=cells[i];set(c,signed(v[i]));c.setTextColor(tone(v[i]));
                available|=Double.isFinite(v[i]);
                int alpha=Double.isFinite(v[i])?(int)(12+46*Math.abs(v[i])):0;
                c.setBackgroundColor((tone(v[i])&0xffffff)|(alpha<<24));
                c.setContentDescription(r.venue+", "+(i==0?"раньше ":i==1?"одновременно ":"позже ")+
                        (Double.isFinite(v[i])?c.getText():"нет данных"));
            }
            matrix.setVisibility(available?VISIBLE:GONE);
            set(note,available?link.pairs+" пар":(r.print==null?r.reason+" · ":"")+link.pairs+" / 36 пар"+(link.pairs>=36?" · мало изменений":""));
        }
    }
    private final class Meter extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private double fraction;
        private boolean centered;
        Meter(){super(VenueCard.this.getContext());setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void bind(double value,boolean split){
            if(fraction==value&&centered==split){return;}
            fraction=value;centered=split;invalidate();
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),zero=centered?w/2:0;
            float end=zero+(float)Math.max(-1,Math.min(1,fraction))*(w-zero);
            p.setColor(DesignSystem.grid(dark));c.drawRoundRect(0,h*.25f,w,h*.75f,h/4,h/4,p);
            p.setColor(centered?tone(fraction):DesignSystem.ink(dark));
            c.drawRoundRect(Math.min(zero,end),h*.2f,Math.max(zero,end),h*.8f,h/6,h/6,p);
            if(centered){p.setColor(DesignSystem.muted(dark));c.drawRect(zero-dp(.5f),0,zero+dp(.5f),h,p);}
        }
    }
}
