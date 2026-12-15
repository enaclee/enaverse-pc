package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.*;

/** Observed analytics on the candle time axis, except for the explicitly labelled live 120-second window. */
public final class AnalyticsPanel extends View {
    public enum Mode { NONE,PRESSURE,OI,BASIS,MOMENTUM,FORECAST }
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path first=new Path(),second=new Path(),third=new Path();
    private final DashPathEffect dash;
    private final PressureSeries pressure=new PressureSeries();
    private Mode mode=Mode.NONE;
    private MarketChart.PanelFrame frame;
    private boolean dark=true;
    public AnalyticsPanel(Context c){
        super(c);setTag("market-analytics-panel");
        float d=getResources().getDisplayMetrics().density;
        dash=new DashPathEffect(new float[]{4*d,3*d},0);
    }
    public static String title(Mode mode){
        switch(mode){
            case PRESSURE:return "Поток и спред";
            case OI:return "Открытый интерес";
            case BASIS:return "Спот и фьючерс";
            case MOMENTUM:return "Импульс и разброс";
            case FORECAST:return "Ошибка прогноза";
            default:return "Аналитика";
        }
    }
    private boolean standalone;
    public void standalone(boolean enabled){
        if(standalone!=enabled){standalone=enabled;postInvalidateOnAnimation();}
    }
    public void theme(boolean dark){this.dark=dark;postInvalidateOnAnimation();}
    public void mode(Mode m){
        if(mode!=m)pressure.clear();
        mode=Objects.requireNonNull(m);setContentDescription(title(m));
        setVisibility(m==Mode.NONE?GONE:VISIBLE);postInvalidateOnAnimation();
    }
    public void update(MarketChart.PanelFrame f){
        frame=f;
        if(f==null||f.snapshot==null)pressure.clear();
        else if(mode==Mode.PRESSURE){
            LivePressure.Result r=f.snapshot.livePressure;
            pressure.add(f.snapshot.market.id,r==null?0:r.at,System.currentTimeMillis(),
                r==null||r.quoteAgeMs<0||r.quoteAgeMs>2000?Double.NaN:r.spreadBps,
                r==null||r.trades5<1?Double.NaN:r.delta5,
                r==null||r.l1AgeMs<0||r.l1AgeMs>2000?Double.NaN:r.queue);
        }
        if(mode!=Mode.NONE)postInvalidateOnAnimation();
    }
    public Mode mode(){return mode;}
    private void label(Canvas c,String s,float x,float y,float size,int color){
        DesignSystem.label(c,p,s,x,y,getWidth()-4*getResources().getDisplayMetrics().density,size,color);
    }
    private static String num(double x){
        if(!Double.isFinite(x))return "—";
        double abs=Math.abs(x);
        if(abs>=1e6)return String.format(Locale.US,"%.2fM",x/1e6);
        if(abs>=1e4)return String.format(Locale.US,"%.2fk",x/1000);
        if(abs>0&&abs<.001)return String.format(Locale.US,"%.2g",x);
        return String.format(Locale.US,abs>0&&abs<.1?"%.3f":"%.2f",x);
    }
    private void trace(Canvas c,Path path,int color,float d,boolean dashed){
        p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,1.35f*d));
        p.setPathEffect(dashed?dash:null);c.drawPath(path,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);
    }
    private void point(Canvas c,Path path,float x,float y,boolean joined,int color,float d){
        if(joined)path.lineTo(x,y);
        else{path.moveTo(x,y);p.setColor(color);c.drawCircle(x,y,1.5f*d,p);}
    }
    private void signedTrace(Canvas c,Path path,float left,float right,float top,float bottom,float zero,float d,boolean night){
        c.save();c.clipRect(left,top,right,zero);trace(c,path,DesignSystem.buy(night),d,false);c.restore();
        c.save();c.clipRect(left,zero,right,bottom);trace(c,path,DesignSystem.sell(night),d,false);c.restore();
    }
    private void guide(Canvas c,float left,float right,float y,int color,float d){
        p.setColor(color);p.setStrokeWidth(Math.max(1,d));c.drawLine(left,y,right,y,p);
    }
    private void axis(Canvas c,float right,float y,String s,float d,int color){
        p.setTextSize(10*d);
        if(getWidth()-right-9*d>=p.measureText(s))label(c,s,right+5*d,y+3*d,10*d,color);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(mode==Mode.NONE)return;
        MarketChart.PanelFrame f=frame;
        float d=getResources().getDisplayMetrics().density,w=getWidth(),h=getHeight(),inset=8*d;
        boolean night=f==null?dark:f.dark;
        int ink=DesignSystem.ink(night),soft=DesignSystem.muted(night);
        c.drawColor(DesignSystem.surface(night));
        String title=title(mode);
        if(mode==Mode.PRESSURE)title+=" · 120 с";
        else if(mode==Mode.FORECAST)title+=" · б.п.";
        else if(mode==Mode.OI)title+=" · OI";
        label(c,title,inset,17*d,13*d,ink);
        if(f==null||f.snapshot==null){label(c,"Ожидание данных рынка",inset,34*d,11*d,soft);return;}
        first.rewind();second.rewind();third.rewind();
        if(mode==Mode.FORECAST){forecast(c,f,d,ink,soft);return;}
        if(mode==Mode.PRESSURE){pressure(c,f,d,soft);return;}
        if(f.time==null||(!standalone&&f.width<=0)){label(c,"Ожидание шкалы времени",inset,34*d,11*d,soft);return;}
        ChartViewport.Time t=standalone?DesignSystem.panelTime(f.time,w,d,56):f.time;
        float ratio=standalone?1:w/f.width,left=t.left*ratio,right=t.right*ratio,top=55*d,bottom=h-23*d;
        long now=System.currentTimeMillis();
        if(right<=left||bottom<=top)return;
        switch(mode){
            case OI:
                if(!"linear".equals(f.snapshot.market.category)){
                    label(c,"Доступен на фьючерсном рынке",inset,34*d,11*d,soft);return;
                }
                DerivativeState.Observation oi=f.snapshot.derivatives.get(DerivativeState.Field.OPEN_INTEREST);
                boolean current=oi.quality==DerivativeState.Quality.FRESH&&now>=oi.publishedAt&&now-oi.publishedAt<=oi.ttlMs
                    &&now>=oi.receivedAt&&now-oi.receivedAt<=oi.ttlMs;
                label(c,current?"Сейчас "+num(oi.value)+" · ед. биржи":"Нет свежего значения",inset,33*d,11*d,soft);
                label(c,"Точки · архивные снимки за минуту",inset,47*d,10*d,soft);
                sampled(c,f,t,ratio,left,right,top,bottom,d,soft);break;
            case BASIS:
                LiveCrossContext.Pair pair=f.snapshot.crossObserved==null?null:f.snapshot.crossObserved.pair;
                boolean fresh=pair!=null&&pair.status==LiveCrossContext.PairStatus.AVAILABLE&&now>=f.snapshot.crossObserved.at&&now-f.snapshot.crossObserved.at<=2000;
                label(c,fresh?"Базис сейчас "+num(pair.basisBps)+" б.п.":"Нет свежей синхронной пары",inset,33*d,11*d,soft);
                label(c,"Спот — линия, фьючерс — пунктир · б.п.",inset,47*d,10*d,soft);
                pairChart(c,f,t,ratio,left,right,top,bottom,d,soft);break;
            case MOMENTUM:
                label(c,"Линия — изменение за 5 свечей",inset,33*d,11*d,soft);
                label(c,"Пунктир — разброс за 20 свечей · б.п.",inset,47*d,10*d,soft);
                momentum(c,f,t,ratio,left,right,top,bottom,d,soft);break;
            default:return;
        }
        if(f.selection>=t.start&&f.selection<t.end){
            float x=t.x(f.selection+t.width/2)*ratio;
            if(x>=left&&x<=right){p.setColor(soft);p.setStrokeWidth(Math.max(1,d));c.drawLine(x,top,x,bottom,p);}
        }
    }
    private void forecast(Canvas c,MarketChart.PanelFrame f,float d,int ink,int soft){
        AutoScalp.Frame model=f.snapshot.autoScalp;
        float left=8*d,width=getWidth()-2*left;
        if(model==null||model.replay){label(c,"Ожидание текущего сеанса",left,35*d,11*d,soft);return;}
        if(width<=0)return;
        // The printed errors use only ready, matured, non-overlapping estimates and identical targets.
        String[] header={"Срок","Готово","Модель","Без сдвига","В зоне"};
        float[] bounds={0,.14f,.31f,.53f,.79f,1f};
        for(int col=0;col<header.length;col++)DesignSystem.label(c,p,header[col],left+width*bounds[col],35*d,left+width*bounds[col+1]-d,10*d,soft);
        for(int i=0;i<model.scores.size()&&i<AutoScalp.HORIZONS.length;i++){
            AutoScalp.Score s=model.scores.get(i);
            String[] cells={AutoScalp.HORIZONS[i]+" с",Integer.toString(s.rangeN),num(s.eligibleMae),num(s.eligibleFlatMae),
                s.rangeN>0?s.hits+"/"+s.rangeN:"—"};
            float y=(53+17*i)*d;
            guide(c,left,left+width,y-12*d,DesignSystem.grid(f.dark),d);
            for(int col=0;col<cells.length;col++)DesignSystem.label(c,p,cells[col],left+width*bounds[col],y,left+width*bounds[col+1]-d,11*d,ink);
        }
        label(c,"Меньшая ошибка лучше · только готовые",left,107*d,10*d,soft);
        AutoScalp.Score minute=model.scores.get(2);
        if(getHeight()>=135*d){
            String score=minute.rangeN==0?"Проверка в фоне · ждём исходы 60 с":
                "В фоне 60 с   "+num(minute.adaptiveMae)+" б.п.   ·   замен "+minute.adaptiveChanges+" / "+minute.rangeN;
            label(c,score,left,127*d,11*d,ink);
        }
        if(getHeight()>=154*d)label(c,"Фоновая оценка не меняет прогноз",left,145*d,10*d,soft);
    }
    private void pressure(Canvas c,MarketChart.PanelFrame f,float d,int soft){
        long now=System.currentTimeMillis();
        List<PressureSeries.Point> rows=pressure.points();
        float left=8*d,right=getWidth()-left,top=56*d,bottom=getHeight()-24*d,middle=(top+bottom)/2;
        PressureSeries.Point last=rows.isEmpty()?null:rows.get(rows.size()-1);
        boolean fresh=last!=null&&now>=last.at&&now-last.at<=PressureSeries.GAP;
        label(c,fresh?"Спред "+num(last.spread)+" б.п. · "+(now-last.at)+" мс назад":"Нет свежих наблюдений",left,33*d,11*d,soft);
        if(last==null||bottom<=top||right<=left)return;
        label(c,fresh?"Сделки 5 с "+num(last.delta)+" · стакан L1 "+num(last.queue):"Вверху спред, внизу дисбаланс",left,47*d,10*d,soft);
        double max=0;
        for(PressureSeries.Point row:rows)if(now>=row.at&&now-row.at<=PressureSeries.WINDOW&&Double.isFinite(row.spread))max=Math.max(max,row.spread);
        int delta=DesignSystem.accent(f.dark),book=DesignSystem.amber(f.dark);
        guide(c,left,right,middle-3*d,DesignSystem.grid(f.dark),d);
        guide(c,left,right,(middle+bottom)/2,DesignSystem.border(f.dark),d);
        c.save();c.clipRect(left,top,right,bottom);
        PressureSeries.Point prev=null;
        for(PressureSeries.Point row:rows){
            if(row.at>now||now-row.at>PressureSeries.WINDOW)continue;
            float x=right-(now-row.at)/(float)PressureSeries.WINDOW*(right-left);
            boolean join=prev!=null&&row.at-prev.at<=PressureSeries.GAP;
            if(Double.isFinite(row.spread)&&max>0)
                point(c,first,x,middle-6*d-(float)(row.spread/max)*(middle-top-6*d),join&&Double.isFinite(prev.spread),soft,d);
            if(Double.isFinite(row.delta))
                point(c,second,x,(middle+bottom)/2-(float)row.delta*(bottom-middle)/2,join&&Double.isFinite(prev.delta),delta,d);
            if(Double.isFinite(row.queue))
                point(c,third,x,(middle+bottom)/2-(float)row.queue*(bottom-middle)/2,join&&Double.isFinite(prev.queue),book,d);
            prev=row;
        }
        trace(c,first,soft,d,false);signedTrace(c,second,left,right,middle,bottom,(middle+bottom)/2,d,f.dark);trace(c,third,book,d,true);
        c.restore();
        label(c,"Снизу сделки — линия, L1 — пунктир · ±1",left,getHeight()-7*d,10*d,soft);
    }
    private void pairChart(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int soft){
        PairDynamics.Result r=PairDynamics.capture(f.evidence==null?Collections.emptyList():f.evidence.basis,t.start,t.end);
        if(r.points.isEmpty()){label(c,"Нет синхронных пар в этом окне",left,top+14*d,11*d,soft);return;}
        double max=0;
        for(PairDynamics.Point row:r.points)max=Math.max(max,Math.max(Math.abs(row.spotBps),Math.abs(row.perpBps)));
        int spot=DesignSystem.accent(f.dark),perp=DesignSystem.amber(f.dark);
        float zero=(top+bottom)/2,scale=(bottom-top)*.47f;
        guide(c,left,right,zero,DesignSystem.border(f.dark),d);
        axis(c,right,zero,"0",d,soft);
        if(max>0){axis(c,right,zero-scale,num(max),d,soft);axis(c,right,zero+scale,num(-max),d,soft);}
        else max=1;
        c.save();c.clipRect(left,top,right,bottom);
        PairDynamics.Point prev=null,selected=null;
        for(PairDynamics.Point row:r.points){
            float x=t.x(row.at)*ratio;
            boolean join=prev!=null&&Math.abs(row.at-prev.at-Market.MIN)<=5000;
            point(c,first,x,zero-(float)(row.spotBps/max)*scale,join,spot,d);
            point(c,second,x,zero-(float)(row.perpBps/max)*scale,join,perp,d);
            if(f.selection>=0&&row.at>=f.selection&&row.at<f.selection+t.width)selected=row;
            prev=row;
        }
        trace(c,first,spot,d,false);trace(c,second,perp,d,true);c.restore();
        String footer="От первой пары в окне · "+r.points.size()+" сним.";
        if(selected!=null)footer="Выбранный базис "+num(selected.basis)+" б.п.";
        else if(f.selection>=0)footer="Нет пары для выбранной свечи";
        else if(Double.isFinite(r.spotLeads)&&Double.isFinite(r.perpLeads))
            footer="Связь +1м · С→Ф "+num(r.spotLeads)+" · Ф→С "+num(r.perpLeads)+" · n="+r.lagPairs;
        label(c,footer,left,getHeight()-7*d,10*d,soft);
    }
    private void sampled(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int soft){
        List<SampledIndicators.Point> all=f.evidence==null?Collections.emptyList():f.evidence.oi;
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        SampledIndicators.Point selected=null,previous=null,latest=null;
        int n=0;
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){
            if(latest!=null&&!latest.unit.equals(a.unit)){label(c,"В окне разные единицы OI",left,top+14*d,11*d,soft);return;}
            lo=Math.min(lo,a.value);hi=Math.max(hi,a.value);n++;
            if(f.selection>=0&&a.at>=f.selection&&a.at<f.selection+t.width)selected=a;
            previous=latest;latest=a;
        }
        if(n==0){label(c,"В окне нет сохранённых снимков",left,top+14*d,11*d,soft);return;}
        double span=Math.max(hi-lo,Math.max(Math.abs(hi),1)*1e-6);
        double low=lo-(span-(hi-lo))/2;
        c.save();c.clipRect(left,top,right,bottom);
        p.setColor(DesignSystem.accent(f.dark));
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){
            float x=t.x(a.at)*ratio,y=bottom-3*d-(float)((a.value-low)/span)*(bottom-top-6*d);
            c.drawCircle(x,y,1.9f*d,p);
        }
        c.restore();
        if(hi>lo){axis(c,right,top+3*d,num(hi),d,soft);axis(c,right,bottom-3*d,num(lo),d,soft);}
        String change=previous!=null&&latest.at>previous.at&&latest.at-previous.at<=120000?" · Δ "+num(latest.value-previous.value):"";
        String footer=selected!=null?"Выбрано "+num(selected.value):f.selection>=0?"Для выбранной свечи нет OI":n+" сним. в окне"+change;
        label(c,footer,left,getHeight()-7*d,11*d,soft);
    }
    private void momentum(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int soft){
        if(t.width<Market.MIN){label(c,"Выберите интервал от 1 минуты",left,top+14*d,11*d,soft);return;}
        List<MomentumSeries.Point> rows=MomentumSeries.capture(f.snapshot.chartCandles,t.width,System.currentTimeMillis(),t.start,t.end);
        if(rows.isEmpty()){label(c,"Нужна 21 закрытая свеча без разрывов",left,top+14*d,11*d,soft);return;}
        double max=0;
        for(MomentumSeries.Point row:rows)max=Math.max(max,Math.max(Math.abs(row.momentum),Math.max(row.volatility,row.shortRms)));
        float zero=(top+bottom)/2,scale=(bottom-top)*.47f;
        guide(c,left,right,zero,DesignSystem.border(f.dark),d);
        axis(c,right,zero,"0",d,soft);
        if(max>0){axis(c,right,zero-scale,num(max),d,soft);axis(c,right,zero+scale,num(-max),d,soft);}
        else max=1;
        int change=DesignSystem.accent(f.dark),vol=DesignSystem.amber(f.dark);
        MomentumSeries.Point prev=null,selected=null;
        c.save();c.clipRect(left,top,right,bottom);
        for(MomentumSeries.Point a:rows){
            float x=t.x(a.at)*ratio,m=zero-(float)(a.momentum/max)*scale,v=zero-(float)(a.volatility/max)*scale;
            float shortY=zero-(float)(a.shortRms/max)*scale;
            p.setColor((soft&0xffffff)|0x55000000);p.setStrokeWidth(Math.max(d,1));c.drawLine(x,v,x,shortY,p);
            boolean join=prev!=null&&a.at==prev.at+t.width;
            point(c,first,x,m,join,change,d);point(c,second,x,v,join,vol,d);
            if(f.selection>=0&&a.at==f.selection+t.width)selected=a;
            prev=a;
        }
        signedTrace(c,first,left,right,top,bottom,zero,d,f.dark);trace(c,second,vol,d,true);c.restore();
        MomentumSeries.Point last=selected!=null?selected:rows.get(rows.size()-1);
        String regime=!Double.isFinite(last.volatilityRatio)?"—":last.volatilityRatio<.7?"сжатие":last.volatilityRatio>1.3?"расширение":"обычный";
        String footer=f.selection>=0&&selected==null?"Выбранная свеча без расчёта":
            "За 5 "+num(last.momentum)+" · Δ "+num(last.acceleration)+" · "+regime;
        label(c,footer,left,getHeight()-7*d,11*d,soft);
    }
}
