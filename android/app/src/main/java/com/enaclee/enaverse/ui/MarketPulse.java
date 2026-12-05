package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.enaclee.enaverse.core.*;
/** Actual observed regular trade price*size. Shared UTC viewport with main price chart.
 * Unobserved minute gaps remain blank; partial totals translucent. No extrapolation. */
public final class MarketPulse extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private MarketChart.PanelFrame frame;
    public MarketPulse(Context c){super(c);setContentDescription("Наблюдавшиеся исполнения · общий диапазон со свечами");}
    public void update(MarketChart.PanelFrame f){frame=f;postInvalidateOnAnimation();}
    public ChartViewport.Time displayedTime(){return frame==null?null:frame.time;}
    public String displayedMarket(){return frame==null||frame.snapshot==null?null:frame.snapshot.market.id;}
    public long displayedSelection(){return frame==null?-1:frame.selection;}
    private void text(Canvas c,String label,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);c.drawText(label,x,y,p);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        MarketChart.PanelFrame f=frame;float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;
        int ink=f!=null&&!f.dark?0xff656565:0xffaaaaaa;
        if(f==null||f.snapshot==null||f.time==null||f.width<=0){text(c,"Ожидание общего графика",4*d,16*d,11*d,ink);return;}
        ChartViewport.Time tv=f.time;float ratio=w/f.width,left=tv.left*ratio,right=tv.right*ratio;
        float top=24*d,bottom=h-10*d,zero=(top+bottom)/2;
        if(right<=left||bottom<=top)return;
        text(c,"Исполнения M1 · наблюдения",left,14*d,10*d,ink);
        // Minute aggregates must not be assigned to an individual second or clipped into a false partial minute.
        double max=0;int observed=0,partial=0;
        for(OrderFlow.Candle row:f.snapshot.flow){
            if(row.t<tv.start||row.t+Market.MIN>tv.end||!valid(row))continue;
            observed++;if(row.aggregatePartial)partial++;max=Math.max(max,Math.max(row.buy,row.sell));
        }
        p.setColor(ink);c.drawLine(left,zero,right,zero,p);
        if(observed==0||max<=0){text(c,"Нет полных минут с наблюдениями в окне",left,top+14*d,10*d,ink);return;}
        c.save();c.clipRect(left,top,right,bottom);
        for(OrderFlow.Candle row:f.snapshot.flow){
            if(row.t<tv.start||row.t+Market.MIN>tv.end||!valid(row))continue;
            float x=tv.x(row.t)*ratio,r=tv.x(row.t+Market.MIN)*ratio;
            float padding=Math.min(d,(r-x)*.12f);x+=padding;r-=padding;
            if(r<=x)continue;
            p.setColor(row.aggregatePartial?0x7722a06b:0xff22a06b);c.drawRect(x,zero-(float)(row.buy/max)*(zero-top),r,zero,p);
            p.setColor(row.aggregatePartial?0x77d45e5e:0xffd45e5e);c.drawRect(x,zero,r,zero+(float)(row.sell/max)*(bottom-zero),p);
        }
        if(f.selection>=tv.start&&f.selection<tv.end){float x=tv.x(f.selection+tv.width/2)*ratio;p.setColor(ink);c.drawLine(x,top,x,bottom,p);}
        c.restore();
        text(c,observed+" мин. с наблюдениями · "+partial+" неполных",left,h-1*d,9*d,ink);
    }
    private static boolean valid(OrderFlow.Candle row){return Double.isFinite(row.buy)&&Double.isFinite(row.sell)&&row.buy>=0&&row.sell>=0&&(row.buy>0||row.sell>0);}
}
