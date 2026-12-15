package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.List;
import java.util.Locale;
import com.enaclee.enaverse.core.*;

/** Regular executions on the candle time axis. CVD starts anew after each incomplete interval. */
public final class MarketPulse extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private MarketChart.PanelFrame frame;
    private boolean deltaMode,dark=true;
    private boolean standalone;
    public void standalone(boolean enabled){
        if(standalone!=enabled){standalone=enabled;postInvalidateOnAnimation();}
    }
    public void theme(boolean dark){this.dark=dark;postInvalidateOnAnimation();}
    public void deltaMode(boolean enabled){
        deltaMode=enabled;
        setContentDescription(enabled?"Разница покупок и продаж за минуту и её накопленная сумма":"Исполненные покупки и продажи за минуту");
        postInvalidateOnAnimation();
    }
    public MarketPulse(Context c){super(c);setContentDescription("Наблюдавшиеся исполнения · общий диапазон со свечами");}
    public void update(MarketChart.PanelFrame f){frame=f;postInvalidateOnAnimation();}
    public ChartViewport.Time displayedTime(){return frame==null?null:frame.time;}
    public String displayedMarket(){return frame==null||frame.snapshot==null?null:frame.snapshot.market.id;}
    public long displayedSelection(){return frame==null?-1:frame.selection;}
    private void label(Canvas c,String s,float x,float y,float size,int color){
        DesignSystem.label(c,p,s,x,y,getWidth()-x,size,color);
    }
    private static String value(double n){
        if(!Double.isFinite(n))return "—";
        double a=Math.abs(n);
        return a>=1e6?String.format(Locale.US,"%+.2fM",n/1e6):
            a>=1000?String.format(Locale.US,"%+.1fk",n/1e3):a>0&&a<.01?String.format(Locale.US,"%+.2g",n):String.format(Locale.US,"%+.2f",n);
    }
    private int barColor(boolean buy,boolean partial){
        int color=buy?DesignSystem.buy(frame.dark):DesignSystem.sell(frame.dark);
        return partial?(color&0xffffff)|0x99000000:color;
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        MarketChart.PanelFrame f=frame;
        float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;
        boolean night=f==null?dark:f.dark;
        int ink=DesignSystem.ink(night),soft=DesignSystem.muted(night);
        c.drawColor(DesignSystem.surface(night));
        float inset=8*d;
        label(c,deltaMode?"Дельта и CVD · 1 мин":"Агрессивные сделки · 1 мин",inset,17*d,13*d,ink);
        if(f==null||f.snapshot==null||f.time==null||(!standalone&&f.width<=0)){
            label(c,"Ожидание данных рынка",inset,34*d,11*d,soft);return;
        }
        ChartViewport.Time t=standalone?DesignSystem.panelTime(f.time,w,d,8):f.time;
        float ratio=standalone?1:w/f.width,left=t.left*ratio,right=t.right*ratio;
        if(right<=left)return;
        // A minute total cannot be assigned to an individual second or a truncated interval.
        List<FlowSeries.Point> rows=FlowSeries.capture(f.snapshot.flow,f.evidence,t);
        if(rows.isEmpty()){
            label(c,t.span>360*Market.MIN?"Уменьшите окно до 6 часов":"В окне нет минутных сумм",inset,34*d,11*d,soft);return;
        }
        boolean tall=h>=124*d;
        float top=tall?41*d:23*d,bottom=h-(tall?23*d:6*d);
        if(bottom<=top)return;
        if(tall)label(c,deltaMode?"Δ = покупки − продажи · USDT":"Сверху покупки, снизу продажи · USDT",inset,32*d,11*d,soft);
        double high=0,cvd=0;
        int partial=0,opposing=0,barIndex=0;
        FlowSeries.Point choice=null;
        List<Market.Bar> bars=f.snapshot.bars;
        for(FlowSeries.Point row:rows){
            high=Math.max(high,deltaMode?Math.abs(row.delta):Math.max(row.buy,row.sell));
            if(Double.isFinite(row.cvd))cvd=Math.max(cvd,Math.abs(row.cvd));
            if(row.partial)partial++;
            if(f.selection==row.t&&t.width==Market.MIN)choice=row;
            // Both inputs are ordered by opening time. No per-frame map of the full price history.
            if(!deltaMode||row.partial||row.delta==0)continue;
            while(barIndex<bars.size()&&bars.get(barIndex).t<row.t)barIndex++;
            if(barIndex<bars.size()){
                Market.Bar bar=bars.get(barIndex);
                if(bar.t==row.t&&Double.compare(bar.c,bar.o)*Math.signum(row.delta)<0)opposing++;
            }
        }
        if(high==0)high=1;
        if(cvd==0)cvd=1;
        float middle=deltaMode?(top+bottom)/2:bottom;
        float zero=(top+middle)/2,cz=(middle+bottom)/2;
        p.setColor(DesignSystem.border(night));p.setStrokeWidth(Math.max(1,d));
        c.drawLine(left,zero,right,zero,p);
        if(deltaMode)c.drawLine(left,cz,right,cz,p);
        c.save();c.clipRect(left,top,right,bottom);
        float px=0,py=0;boolean prev=false;
        for(FlowSeries.Point row:rows){
            float x=t.x(row.t)*ratio,r=t.x(row.t+Market.MIN)*ratio,center=(x+r)/2;
            float pad=Math.min(d,(r-x)*.12f),scale=(middle-top)*.43f;
            if(deltaMode){
                float dy=(float)(row.delta/high)*scale;
                p.setColor(barColor(dy>=0,row.partial));
                if(dy!=0&&r-pad>x+pad)c.drawRect(x+pad,Math.min(zero,zero-dy),r-pad,Math.max(zero,zero-dy),p);
                if(Double.isFinite(row.cvd)){
                    float yy=cz-(float)(row.cvd/cvd)*(bottom-middle)*.43f;
                    p.setColor(DesignSystem.accent(night));p.setStrokeWidth(Math.max(1,1.45f*d));
                    if(prev&&!row.segmentStart)c.drawLine(px,py,center,yy,p);else c.drawCircle(center,yy,1.8f*d,p);
                    px=center;py=yy;prev=true;
                }else prev=false;
            }else{
                p.setColor(barColor(true,row.partial));
                c.drawRect(x+pad,zero-(float)(row.buy/high)*scale,r-pad,zero,p);
                p.setColor(barColor(false,row.partial));
                c.drawRect(x+pad,zero,r-pad,zero+(float)(row.sell/high)*scale,p);
            }
        }
        if(f.selection>=t.start&&f.selection<t.end){
            float x=t.x(f.selection+t.width/2)*ratio;
            p.setColor(soft);p.setStrokeWidth(Math.max(1,d));c.drawLine(x,top,x,bottom,p);
        }
        c.restore();
        if(!tall)return;
        String note;
        if(deltaMode&&choice!=null)note="Δ "+value(choice.delta)+(choice.partial?" · неполная минута":" · CVD "+value(choice.cvd));
        else if(deltaMode&&f.selection>=0&&t.width==Market.MIN)note="Для выбранной минуты нет сделок в записи";
        else if(deltaMode)note="Неполных "+partial+" · Δ против цены "+opposing;
        else note="Записано минут "+rows.size()+" · неполных "+partial;
        label(c,note,inset,h-7*d,11*d,soft);
    }
}
