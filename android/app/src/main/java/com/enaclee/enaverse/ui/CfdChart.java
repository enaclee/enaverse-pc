package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.enaclee.enaverse.cfd.*;
import java.util.Locale;

/** Observed bid/ask samples, not candle history, traded volume, or a forecast. */
public final class CfdChart extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Mt5Bridge.Snapshot data;
    private final boolean dark;
    public CfdChart(Context context, boolean dark) { super(context); this.dark=dark; setContentDescription("CFD: наблюдаемые bid и ask за 120 секунд"); }
    public void update(Mt5Bridge.Snapshot value) { data=value; invalidate(); }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas); canvas.drawColor(DesignSystem.surface(dark));
        float scale=getResources().getDisplayMetrics().density, left=12*scale, right=getWidth()-84*scale;
        float top=32*scale, bottom=getHeight()-30*scale;
        pen.setTextSize(12*scale); pen.setColor(DesignSystem.muted(dark));
        canvas.drawText("Bid / Ask · последние 120с",left,20*scale,pen);
        Mt5Bridge.Snapshot s=data;
        if(s==null||s.points.isEmpty()||right<=left||bottom<=top) {
            canvas.drawText("Ожидание котировок MT5",left,60*scale,pen);return;
        }
        long start=s.now-120_000;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(CfdQuote q:s.points) if(q.receivedElapsed>=start) { low=Math.min(low,q.bid);high=Math.max(high,q.ask); }
        if(!Double.isFinite(low)) { canvas.drawText("Нет свежих наблюдений",left,60*scale,pen);return; }
        double padding=Math.max(Math.pow(10,-s.digits)*2,(high-low)*.15);low-=padding;high+=padding;
        pen.setStrokeWidth(scale);
        for(int i=0;i<4;i++) {
            float y=top+(bottom-top)*i/3;pen.setColor(DesignSystem.grid(dark));canvas.drawLine(left,y,right,y,pen);
            pen.setColor(DesignSystem.muted(dark));canvas.drawText(String.format(Locale.US,"%."+s.digits+"f",high-(high-low)*i/3),right+5*scale,y+4*scale,pen);
        }
        for(int side=0;side<2;side++) {
            pen.setColor(!s.fresh?DesignSystem.muted(dark):side==0?DesignSystem.buy(dark):DesignSystem.sell(dark));
            pen.setStrokeWidth(1.5f*scale); CfdQuote previous=null;float px=0,py=0;
            for(CfdQuote q:s.points) {
                if(q.receivedElapsed<start)continue;
                float x=left+(right-left)*(q.receivedElapsed-start)/120_000f;
                float y=(float)(bottom-((side==0?q.bid:q.ask)-low)/(high-low)*(bottom-top));
                if(previous!=null&&q.receivedElapsed-previous.receivedElapsed<=2500)canvas.drawLine(px,py,x,y,pen);
                else canvas.drawCircle(x,y,2*scale,pen);
                previous=q;px=x;py=y;
            }
        }
        pen.setColor(DesignSystem.muted(dark));canvas.drawText("−120с                 Время получения",left,getHeight()-10*scale,pen);
    }
}
