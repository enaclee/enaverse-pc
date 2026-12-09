package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.*;
/** Optional observed indicators on the exact drawn chart frame. Research-only forecast remains withheld. */
public final class AnalyticsPanel extends View{
    public enum Mode{NONE,PRESSURE,OI,BASIS,MOMENTUM,FORECAST}
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PressureSeries pressure=new PressureSeries();
    private Mode mode=Mode.NONE;private MarketChart.PanelFrame frame;private boolean dark=true;
    public void theme(boolean dark){this.dark=dark;postInvalidateOnAnimation();}
    public AnalyticsPanel(Context c){super(c);setTag("market-analytics-panel");setContentDescription("Дополнительная аналитика рынка");}
    public void mode(Mode m){mode=Objects.requireNonNull(m);setVisibility(m==Mode.NONE?GONE:VISIBLE);postInvalidateOnAnimation();}
    public void update(MarketChart.PanelFrame f){frame=f;
        if(f==null||f.snapshot==null)pressure.clear();
        else if(mode==Mode.PRESSURE){LivePressure.Result r=f.snapshot.livePressure;long now=System.currentTimeMillis();
            pressure.add(f.snapshot.market.id,r==null?0:r.at,now,r==null||r.quoteAgeMs<0||r.quoteAgeMs>2000?Double.NaN:r.spreadBps,r==null||r.trades5<5?Double.NaN:r.delta5,r==null||r.l1AgeMs<0||r.l1AgeMs>2000?Double.NaN:r.queue);}
        if(mode!=Mode.NONE)postInvalidateOnAnimation();}
    public Mode mode(){return mode;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);c.drawText(s,x,y,p);}
    private static String num(double x){return Double.isFinite(x)?String.format(Locale.US,"%.3g",x):"—";}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(mode==Mode.NONE)return;
        MarketChart.PanelFrame f=frame;float d=getResources().getDisplayMetrics().density,w=getWidth(),h=getHeight();boolean night=f==null?dark:f.dark;int ink=DesignSystem.muted(night),blue=DesignSystem.accent(night);c.drawColor(DesignSystem.surface(night));
        if(f==null||f.snapshot==null||f.time==null||f.width<=0){text(c,"Нет данных графика",4*d,16*d,11*d,ink);return;}
        ChartViewport.Time t=f.time;float ratio=w/f.width,left=t.left*ratio,right=t.right*ratio,top=30*d,bottom=h-14*d;
        if(right<=left||bottom<=top)return;
        switch(mode){
            case PRESSURE: pressure(c,f,d,ink,blue);return;
            case OI:
                text(c,"OI · архив 1м / последнее поле биржи",left,12*d,10*d,ink);
                if(!f.snapshot.market.category.equals("linear")){text(c,"OI доступен только для деривативов",left,26*d,10*d,ink);break;}
                DerivativeState.Observation oi=f.snapshot.derivatives.get(DerivativeState.Field.OPEN_INTEREST);
                text(c,oi.quality==DerivativeState.Quality.FRESH&&System.currentTimeMillis()>=oi.publishedAt&&System.currentTimeMillis()-oi.publishedAt<=oi.ttlMs?"Последнее: "+num(oi.value)+" raw":"Нет свежего OI",left,24*d,9*d,ink);
                sampled(c,f,f.evidence==null?Collections.emptyList():f.evidence.oi,t,ratio,left,right,top,bottom,d,ink,blue,false);break;
            case BASIS:
                text(c,"Spot / perpetual · архив 1м / живой базис",left,12*d,10*d,ink);
                LiveCrossContext.Pair pair=f.snapshot.crossObserved==null?null:f.snapshot.crossObserved.pair;
                text(c,pair!=null&&pair.status==LiveCrossContext.PairStatus.AVAILABLE&&System.currentTimeMillis()>=f.snapshot.crossObserved.at&&System.currentTimeMillis()-f.snapshot.crossObserved.at<=2000?"Последнее: "+num(pair.basisBps)+" б.п.":"Нет синхронной текущей пары",left,24*d,9*d,ink);
                pairChart(c,f,t,ratio,left,right,top,bottom,d,ink,blue);break;
            case MOMENTUM:
                text(c,"Momentum 5 · RMS 5/20 · ускорение",left,12*d,10*d,ink);
                text(c,"Обновление на закрытии · M синий / RMS янтарный",left,24*d,9*d,ink);
                momentum(c,f,t,ratio,left,right,top,bottom,d,ink,blue);break;
            case FORECAST:
                AutoScalpDisplay display=AutoScalpDisplay.from(f.snapshot,System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime());
                text(c,"AutoScalp +60с · контроль ошибок",left,12*d,10*d,ink);
                text(c,display.detail,left,27*d,9*d,ink);
                AutoScalp.Frame model=f.snapshot.autoScalp;
                if(model!=null){
                    text(c,"Неперекрывающиеся исходы: "+model.recentN,left,43*d,9*d,ink);
                    if(model.recentN>0)text(c,"MAE модель / ноль: "+num(model.recentRidgeMae)+" / "+num(model.recentZeroMae)+" б.п.",left,58*d,9*d,ink);
                    text(c,"Попадания в диапазон: "+model.recentHits+" / "+model.recentIntervalN,left,73*d,9*d,ink);
                }
                text(c,"Эксперимент · прибыльность не подтверждена",left,90*d,9*d,ink);
                return;
            default:return;
        }
        if(f.selection>=t.start&&f.selection<t.end){float x=t.x(f.selection+t.width/2)*ratio;p.setColor(ink);c.drawLine(x,top,x,bottom,p);}
    }
    private void pressure(Canvas c,MarketChart.PanelFrame f,float d,int ink,int blue){
        long now=System.currentTimeMillis();java.util.List<PressureSeries.Point> rows=pressure.points();
        float left=6*d,right=getWidth()-8*d,top=43*d,bottom=getHeight()-22*d,middle=(top+bottom)/2;
        PressureSeries.Point last=rows.isEmpty()?null:rows.get(rows.size()-1);
        boolean fresh=last!=null&&now>=last.at&&now-last.at<=PressureSeries.GAP;
        text(c,"Живой поток · последние 120с",left,12*d,10*d,ink);
        text(c,fresh?"Спред "+num(last.spread)+" б.п. · возраст "+(now-last.at)+" мс":"Нет свежих наблюдений",left,26*d,9*d,ink);
        if(last==null)return;double max=.01;for(PressureSeries.Point row:rows)if(Double.isFinite(row.spread))max=Math.max(max,row.spread);
        p.setColor(DesignSystem.grid(f.dark));c.drawLine(left,(middle+bottom)/2,right,(middle+bottom)/2,p);
        text(c,"Спред / Δ5с "+num(last.delta)+" / L1 "+num(last.queue),left,39*d,9*d,ink);
        c.save();c.clipRect(left,top,right,bottom);PressureSeries.Point prev=null;
        for(PressureSeries.Point row:rows){float x=left+(row.at-(now-PressureSeries.WINDOW))/(float)PressureSeries.WINDOW*(right-left);
            if(prev!=null&&row.at-prev.at<=PressureSeries.GAP){float px=left+(prev.at-(now-PressureSeries.WINDOW))/(float)PressureSeries.WINDOW*(right-left);
                if(Double.isFinite(prev.spread)&&Double.isFinite(row.spread)){p.setColor(ink);c.drawLine(px,middle-5*d-(float)(prev.spread/max)*(middle-top-5*d),x,middle-5*d-(float)(row.spread/max)*(middle-top-5*d),p);}
                if(Double.isFinite(prev.delta)&&Double.isFinite(row.delta)){p.setColor(blue);c.drawLine(px,(middle+bottom)/2-(float)prev.delta*(bottom-middle)/2,x,(middle+bottom)/2-(float)row.delta*(bottom-middle)/2,p);}
                if(Double.isFinite(prev.queue)&&Double.isFinite(row.queue)){p.setColor(DesignSystem.amber(f.dark));c.drawLine(px,(middle+bottom)/2-(float)prev.queue*(bottom-middle)/2,x,(middle+bottom)/2-(float)row.queue*(bottom-middle)/2,p);}
            }prev=row;
        }c.restore();text(c,"Низ: Δ5с синий / L1 янтарный · −1…+1",left,getHeight()-6*d,9*d,ink);
    }
    private void pairChart(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int ink,int blue){
        PairDynamics.Result r=PairDynamics.capture(f.evidence==null?Collections.emptyList():f.evidence.basis,t.start,t.end);
        if(r.points.isEmpty()){text(c,"Нет синхронных архивных пар",left,top+12*d,9*d,ink);return;}
        double max=1e-8;for(PairDynamics.Point p:r.points)max=Math.max(max,Math.max(Math.abs(p.spotBps),Math.abs(p.perpBps)));
        float zero=(top+bottom)/2;int amber=DesignSystem.amber(f.dark);p.setColor(ink);c.drawLine(left,zero,right,zero,p);
        c.save();c.clipRect(left,top,right,bottom);
        // Real samples at timestamps; connect only adjacent near-one-minute samples.
        PairDynamics.Point prev=null,selected=null;
        for(PairDynamics.Point row:r.points){
            float x=t.x(row.at)*ratio,ys=zero-(float)(row.spotBps/max)*(bottom-top)*.48f,yp=zero-(float)(row.perpBps/max)*(bottom-top)*.48f;
            if(prev!=null&&Math.abs(row.at-prev.at-Market.MIN)<=5000){
                float px=t.x(prev.at)*ratio;p.setColor(blue);c.drawLine(px,zero-(float)(prev.spotBps/max)*(bottom-top)*.48f,x,ys,p);p.setColor(amber);c.drawLine(px,zero-(float)(prev.perpBps/max)*(bottom-top)*.48f,x,yp,p);
            }else{p.setColor(blue);c.drawCircle(x,ys,1.8f*d,p);p.setColor(amber);c.drawCircle(x,yp,1.8f*d,p);}
            if(f.selection>=0&&row.at>=f.selection&&row.at<f.selection+t.width)selected=row;prev=row;
        }c.restore();
        PairDynamics.Point last=selected==null?r.points.get(r.points.size()-1):selected;
        text(c,"Spot / Perp от первой пары · базис "+num(last.basis)+" б.п. · n="+r.points.size(),left,getHeight()-2*d,9*d,ink);
        if(Double.isFinite(r.spotLeads)&&Double.isFinite(r.perpLeads))text(c,"Lag 1м r: S→P "+num(r.spotLeads)+" / P→S "+num(r.perpLeads)+" · n="+r.lagPairs,left,top+10*d,8*d,ink);
    }
    private void sampled(Canvas c,MarketChart.PanelFrame f,List<SampledIndicators.Point> all,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int ink,int blue,boolean basis){
        double lo=basis?0:Double.POSITIVE_INFINITY,hi=basis?0:Double.NEGATIVE_INFINITY;int n=0;
        SampledIndicators.Point selected=null,previous=null,latest=null;String unit=null;boolean mixed=false;
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){lo=Math.min(lo,a.value);hi=Math.max(hi,a.value);n++;if(unit==null)unit=a.unit;else if(!unit.equals(a.unit))mixed=true;if(f.selection>=0&&a.at>=f.selection&&a.at<f.selection+t.width)selected=a;previous=latest;latest=a;}
        if(n==0){text(c,"Нет сохранённых наблюдений в окне",left,top+12*d,9*d,ink);return;}
        if(mixed&&!basis){text(c,"Спецификации неоднородны: ряд скрыт",left,top+12*d,9*d,ink);return;}
        double span=Math.max(hi-lo,Math.max(Math.abs(hi),1)*1e-6);double low=lo-(span-(hi-lo))/2;
        if(basis){float y=bottom-(float)((0-low)/span)*(bottom-top);p.setColor(ink);c.drawLine(left,y,right,y,p);}
        c.save();c.clipRect(left,top,right,bottom);
        // Actual publication timestamps only; no line implies no continuity assumption.
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){float x=t.x(a.at)*ratio,y=bottom-(float)((a.value-low)/span)*(bottom-top);p.setColor(blue);c.drawCircle(x,y,1.8f*d,p);}
        c.restore();
        String change=previous!=null&&latest!=null&&latest.at-previous.at<=120000&&previous.unit.equals(latest.unit)?" · Δ "+num(latest.value-previous.value):"";
        text(c,n+" сним. · "+num(lo)+"…"+num(hi)+(selected==null?change:" · выбрано "+num(selected.value)),left,getHeight()-2*d,9*d,ink);
    }
    private void momentum(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int ink,int blue){
        List<MomentumSeries.Point> rows=MomentumSeries.capture(f.snapshot.chartCandles,t.width,System.currentTimeMillis(),t.start,t.end);
        if(rows.isEmpty()){text(c,"Нужно 21 закрытая свеча без разрывов (M1+)",left,top+12*d,9*d,ink);return;}
        double max=1e-9;for(MomentumSeries.Point a:rows)max=Math.max(max,Math.max(Math.abs(a.momentum),Math.max(a.volatility,a.shortRms)));
        float zero=(top+bottom)/2;p.setColor(ink);c.drawLine(left,zero,right,zero,p);
        MomentumSeries.Point prev=null,selected=null;
        c.save();c.clipRect(left,top,right,bottom);
        for(MomentumSeries.Point a:rows){
            float x=t.x(a.at)*ratio,m=zero-(float)(a.momentum/max)*(bottom-top)/2,v=zero-(float)(a.volatility/max)*(bottom-top)/2;
            float shortY=zero-(float)(a.shortRms/max)*(bottom-top)/2;p.setColor(a.volatilityRatio<.7?0x704ac9ce:a.volatilityRatio>1.3?0x70d16caa:0x507d8795);c.drawLine(x,v,x,shortY,p);
            if(prev!=null&&a.at==prev.at+t.width){float px=t.x(prev.at)*ratio;p.setColor(blue);c.drawLine(px,zero-(float)(prev.momentum/max)*(bottom-top)/2,x,m,p);p.setColor(DesignSystem.amber(f.dark));c.drawLine(px,zero-(float)(prev.volatility/max)*(bottom-top)/2,x,v,p);}
            else{p.setColor(blue);c.drawCircle(x,m,1.5f*d,p);p.setColor(DesignSystem.amber(f.dark));c.drawCircle(x,v,1.5f*d,p);}
            if(f.selection>=0&&a.at==f.selection+t.width)selected=a;prev=a;
        }c.restore();
        MomentumSeries.Point last=selected!=null?selected:rows.get(rows.size()-1);
        String regime=!Double.isFinite(last.volatilityRatio)?"—":last.volatilityRatio<.7?"сжатие":last.volatilityRatio>1.3?"расширение":"нейтр.";
        text(c,"M "+num(last.momentum)+" · ΔM "+num(last.acceleration)+" · RMS "+num(last.volatility)+" · "+regime,left,getHeight()-2*d,9*d,ink);
    }
}
