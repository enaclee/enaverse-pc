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
    private boolean deltaMode,dark=true;
    public void theme(boolean dark){this.dark=dark;postInvalidateOnAnimation();}
    public void deltaMode(boolean enabled){deltaMode=enabled;postInvalidateOnAnimation();}
    public MarketPulse(Context c){super(c);setContentDescription("Наблюдавшиеся исполнения · общий диапазон со свечами");}
    public void update(MarketChart.PanelFrame f){frame=f;postInvalidateOnAnimation();}
    public ChartViewport.Time displayedTime(){return frame==null?null:frame.time;}
    public String displayedMarket(){return frame==null||frame.snapshot==null?null:frame.snapshot.market.id;}
    public long displayedSelection(){return frame==null?-1:frame.selection;}
    private void text(Canvas c,String label,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);c.drawText(label,x,y,p);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        MarketChart.PanelFrame f=frame;float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;
        boolean night=f==null?dark:f.dark;int ink=DesignSystem.muted(night);c.drawColor(DesignSystem.surface(night));
        if(f==null||f.snapshot==null||f.time==null||f.width<=0){text(c,"Ожидание общего графика",4*d,16*d,11*d,ink);return;}
        ChartViewport.Time tv=f.time;float ratio=w/f.width,left=tv.left*ratio,right=tv.right*ratio;
        float top=24*d,bottom=h-10*d,zero=(top+bottom)/2;
        if(right<=left||bottom<=top)return;
        if(deltaMode){drawDelta(c,f,tv,ratio,left,right,top,bottom,d,ink);return;}
        text(c,"Исполнения M1 · наблюдения",left,14*d,10*d,ink);
        java.util.List<FlowSeries.Point> rows=FlowSeries.capture(f.snapshot.flow,f.evidence,tv);
        // Minute aggregates must not be assigned to an individual second or clipped into a false partial minute.
        double max=0;int observed=0,partial=0;
        for(FlowSeries.Point row:rows){
            if(row.t<tv.start||row.t+Market.MIN>tv.end)continue;
            observed++;if(row.partial)partial++;max=Math.max(max,Math.max(row.buy,row.sell));
        }
        p.setColor(ink);c.drawLine(left,zero,right,zero,p);
        if(observed==0||max<=0){text(c,"Нет полных минут с наблюдениями в окне",left,top+14*d,10*d,ink);return;}
        c.save();c.clipRect(left,top,right,bottom);
        for(FlowSeries.Point row:rows){
            if(row.t<tv.start||row.t+Market.MIN>tv.end)continue;
            float x=tv.x(row.t)*ratio,r=tv.x(row.t+Market.MIN)*ratio;
            float padding=Math.min(d,(r-x)*.12f);x+=padding;r-=padding;
            if(r<=x)continue;
            p.setColor(row.partial?(DesignSystem.buy(f.dark)&0xffffff)|0x77000000:DesignSystem.buy(f.dark));c.drawRect(x,zero-(float)(row.buy/max)*(zero-top),r,zero,p);
            p.setColor(row.partial?(DesignSystem.sell(f.dark)&0xffffff)|0x77000000:DesignSystem.sell(f.dark));c.drawRect(x,zero,r,zero+(float)(row.sell/max)*(bottom-zero),p);
        }
        if(f.selection>=tv.start&&f.selection<tv.end){float x=tv.x(f.selection+tv.width/2)*ratio;p.setColor(ink);c.drawLine(x,top,x,bottom,p);}
        c.restore();
        text(c,observed+" мин. с наблюдениями · "+partial+" неполных",left,h-1*d,9*d,ink);
    }
    private void drawDelta(Canvas c,MarketChart.PanelFrame f,ChartViewport.Time tv,float ratio,float left,float right,float top,float bottom,float d,int ink){
        java.util.List<FlowSeries.Point> rows=FlowSeries.capture(f.snapshot.flow,f.evidence,tv);
        text(c,"Delta / CVD M1 · price×qty",left,14*d,10*d,ink);
        if(rows.isEmpty()){text(c,"Нет наблюдений или окно больше 6ч",left,top+14*d,10*d,ink);return;}
        double md=0,mc=0;int complete=0,segments=0,archived=0;
        for(FlowSeries.Point row:rows){md=Math.max(md,Math.abs(row.delta));if(Double.isFinite(row.cvd)){mc=Math.max(mc,Math.abs(row.cvd));complete++;if(row.segmentStart)segments++;}if(row.archived)archived++;}
        md=Math.max(1e-12,md);mc=Math.max(1e-12,mc);
        float middle=top+(bottom-top)/2,zero=top+(middle-top)/2,cz=middle+(bottom-middle)/2;
        p.setColor(ink);c.drawLine(left,zero,right,zero,p);c.drawLine(left,cz,right,cz,p);
        c.save();c.clipRect(left,top,right,bottom);
        float px=0,py=0;boolean prev=false;FlowSeries.Point chosen=null;int opposing=0;
        java.util.Map<Long,Market.Bar> bars=new java.util.HashMap<>();for(Market.Bar b:f.snapshot.bars)bars.put(b.t,b);
        for(FlowSeries.Point row:rows){
            float x=tv.x(row.t)*ratio,r=tv.x(row.t+Market.MIN)*ratio,center=(x+r)/2;
            float pad=Math.min(d,(r-x)*.12f),dy=(float)(row.delta/md)*(middle-top)*.43f;
            p.setColor(row.delta>=0?(row.partial?(DesignSystem.buy(f.dark)&0xffffff)|0x77000000:DesignSystem.buy(f.dark)):(row.partial?(DesignSystem.sell(f.dark)&0xffffff)|0x77000000:DesignSystem.sell(f.dark)));
            if(dy!=0&&r-pad>x+pad)c.drawRect(x+pad,Math.min(zero,zero-dy),r-pad,Math.max(zero,zero-dy),p);
            Market.Bar bar=bars.get(row.t);if(!row.partial&&bar!=null&&row.delta!=0&&Double.compare(bar.c,bar.o)*Math.signum(row.delta)<0){opposing++;p.setColor(0xffd5a35b);c.drawCircle(center,zero,1.7f*d,p);}
            if(f.selection==row.t)chosen=row;
            if(Double.isFinite(row.cvd)){
                float yy=cz-(float)(row.cvd/mc)*(bottom-middle)*.43f;
                p.setColor(f.dark?0xff9bbfee:0xff3261ac);p.setStrokeWidth(Math.max(1,d));
                if(prev&&!row.segmentStart)c.drawLine(px,py,center,yy,p);else c.drawCircle(center,yy,1.8f*d,p);
                px=center;py=yy;prev=true;
            }else prev=false;
        }
        if(f.selection>=tv.start&&f.selection<tv.end){float x=tv.x(f.selection+tv.width/2)*ratio;p.setColor(ink);c.drawLine(x,top,x,bottom,p);}
        c.restore();
        text(c,chosen==null?"CVD: "+complete+"/"+rows.size()+" · сегм. "+segments+" · расх. "+opposing:String.format(java.util.Locale.US,"Δ %.3g · CVD %s",chosen.delta,Double.isFinite(chosen.cvd)?String.format(java.util.Locale.US,"%.3g",chosen.cvd):"—"),left,getHeight()-d,9*d,ink);
    }
}
