package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.*;
/** Optional observed indicators on the exact drawn chart frame. Research-only forecast remains withheld. */
public final class AnalyticsPanel extends View{
    public enum Mode{NONE,OI,BASIS,MOMENTUM,FORECAST}
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Mode mode=Mode.NONE;private MarketChart.PanelFrame frame;
    public AnalyticsPanel(Context c){super(c);setTag("market-analytics-panel");setContentDescription("Дополнительная аналитика рынка");}
    public void mode(Mode m){mode=Objects.requireNonNull(m);setVisibility(m==Mode.NONE?GONE:VISIBLE);postInvalidateOnAnimation();}
    public void update(MarketChart.PanelFrame f){frame=f;if(mode!=Mode.NONE)postInvalidateOnAnimation();}
    public Mode mode(){return mode;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);c.drawText(s,x,y,p);}
    private static String num(double x){return String.format(Locale.US,"%.3g",x);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(mode==Mode.NONE)return;
        MarketChart.PanelFrame f=frame;float d=getResources().getDisplayMetrics().density,w=getWidth(),h=getHeight();int ink=f!=null&&!f.dark?0xff555555:0xffbbbbbb,blue=f!=null&&!f.dark?0xff3261ac:0xff9bbfee;
        if(f==null||f.snapshot==null||f.time==null||f.width<=0){text(c,"Нет данных графика",4*d,16*d,11*d,ink);return;}
        ChartViewport.Time t=f.time;float ratio=w/f.width,left=t.left*ratio,right=t.right*ratio,top=30*d,bottom=h-14*d;
        if(right<=left||bottom<=top)return;
        switch(mode){
            case OI:
                text(c,"Open Interest · поле биржи, без конвертации",left,12*d,10*d,ink);
                if(!f.snapshot.market.category.equals("linear")){text(c,"OI доступен только для деривативов",left,26*d,10*d,ink);break;}
                DerivativeState.Observation oi=f.snapshot.derivatives.get(DerivativeState.Field.OPEN_INTEREST);
                text(c,oi.quality==DerivativeState.Quality.FRESH?"Последнее: "+num(oi.value)+" raw":"Последнее: "+oi.quality.name(),left,24*d,9*d,ink);
                sampled(c,f,f.evidence==null?Collections.emptyList():f.evidence.oi,t,ratio,left,right,top,bottom,d,ink,blue,false);break;
            case BASIS:
                text(c,"Spot / perpetual · базис mid, б.п.",left,12*d,10*d,ink);
                LiveCrossContext.Pair pair=f.snapshot.crossObserved==null?null:f.snapshot.crossObserved.pair;
                text(c,pair!=null&&pair.status==LiveCrossContext.PairStatus.AVAILABLE?"Последнее: "+num(pair.basisBps)+" б.п.":"Нет синхронной текущей пары",left,24*d,9*d,ink);
                sampled(c,f,f.evidence==null?Collections.emptyList():f.evidence.basis,t,ratio,left,right,top,bottom,d,ink,blue,true);break;
            case MOMENTUM:
                text(c,"Momentum 5 / RMS 20 · б.п. за интервал",left,12*d,10*d,ink);
                text(c,"Только закрытые непрерывные свечи",left,24*d,9*d,ink);
                momentum(c,f,t,ratio,left,right,top,bottom,d,ink,blue);break;
            case FORECAST:
                text(c,"Распределение прогноза",left,12*d,10*d,ink);
                text(c,"Нет допущенной к публикации модели",left,26*d,10*d,ink);
                text(c,"Исторические аналоги ≠ вероятности",left,40*d,10*d,ink);
                return;
            default:return;
        }
        if(f.selection>=t.start&&f.selection<t.end){float x=t.x(f.selection+t.width/2)*ratio;p.setColor(ink);c.drawLine(x,top,x,bottom,p);}
    }
    private void sampled(Canvas c,MarketChart.PanelFrame f,List<SampledIndicators.Point> all,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int ink,int blue,boolean basis){
        double lo=basis?0:Double.POSITIVE_INFINITY,hi=basis?0:Double.NEGATIVE_INFINITY;int n=0;
        SampledIndicators.Point selected=null;String unit=null;boolean mixed=false;
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){lo=Math.min(lo,a.value);hi=Math.max(hi,a.value);n++;if(unit==null)unit=a.unit;else if(!unit.equals(a.unit))mixed=true;if(f.selection>=0&&a.at>=f.selection&&a.at<f.selection+t.width)selected=a;}
        if(n==0){text(c,"Нет сохранённых наблюдений в окне",left,top+12*d,9*d,ink);return;}
        if(mixed&&!basis){text(c,"Спецификации неоднородны: ряд скрыт",left,top+12*d,9*d,ink);return;}
        double span=Math.max(hi-lo,Math.max(Math.abs(hi),1)*1e-6);double low=lo-(span-(hi-lo))/2;
        if(basis){float y=bottom-(float)((0-low)/span)*(bottom-top);p.setColor(ink);c.drawLine(left,y,right,y,p);}
        c.save();c.clipRect(left,top,right,bottom);
        // Actual publication timestamps only; no line implies no continuity assumption.
        for(SampledIndicators.Point a:all)if(a.at>=t.start&&a.at<t.end){float x=t.x(a.at)*ratio,y=bottom-(float)((a.value-low)/span)*(bottom-top);p.setColor(blue);c.drawCircle(x,y,1.8f*d,p);}
        c.restore();
        text(c,n+" сним. · "+num(lo)+"…"+num(hi)+(selected==null?"":" · выбрано "+num(selected.value)),left,getHeight()-2*d,9*d,ink);
    }
    private void momentum(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time t,float ratio,float left,float right,float top,float bottom,float d,int ink,int blue){
        List<MomentumSeries.Point> rows=MomentumSeries.capture(f.snapshot.chartCandles,t.width,System.currentTimeMillis(),t.start,t.end);
        if(rows.isEmpty()){text(c,"Нужно 21 закрытая свеча без разрывов (M1+)",left,top+12*d,9*d,ink);return;}
        double max=1e-9;for(MomentumSeries.Point a:rows)max=Math.max(max,Math.max(Math.abs(a.momentum),a.volatility));
        float zero=(top+bottom)/2;p.setColor(ink);c.drawLine(left,zero,right,zero,p);
        MomentumSeries.Point prev=null,selected=null;
        c.save();c.clipRect(left,top,right,bottom);
        for(MomentumSeries.Point a:rows){
            float x=t.x(a.at)*ratio,m=zero-(float)(a.momentum/max)*(bottom-top)/2,v=zero-(float)(a.volatility/max)*(bottom-top)/2;
            if(prev!=null&&a.at==prev.at+t.width){float px=t.x(prev.at)*ratio;p.setColor(blue);c.drawLine(px,zero-(float)(prev.momentum/max)*(bottom-top)/2,x,m,p);p.setColor(0xffd5a35b);c.drawLine(px,zero-(float)(prev.volatility/max)*(bottom-top)/2,x,v,p);}
            else{p.setColor(blue);c.drawCircle(x,m,1.5f*d,p);p.setColor(0xffd5a35b);c.drawCircle(x,v,1.5f*d,p);}
            if(f.selection>=0&&a.at==f.selection+t.width)selected=a;prev=a;
        }c.restore();
        MomentumSeries.Point last=selected!=null?selected:rows.get(rows.size()-1);
        text(c,"Momentum "+num(last.momentum)+" · RMS "+num(last.volatility)+" · n="+rows.size(),left,getHeight()-2*d,9*d,ink);
    }
}
