package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.enaclee.enaverse.cfd.*;
import java.util.Locale;

/** Observed bid/ask samples and a distinct, locked 15s midpoint scenario if eligible. */
public final class CfdChart extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private FirebaseCfdFeed.Snapshot data;
    private final boolean dark;
    private final DashPathEffect forecastLine;
    public CfdChart(Context context) { this(context,true); }
    public CfdChart(Context context, boolean dark) {
        super(context);
        this.dark=dark;
        float scale=getResources().getDisplayMetrics().density;
        forecastLine=new DashPathEffect(new float[]{4*scale,3*scale},0);
        setContentDescription("CFD · bid и ask за 120 секунд и условная оценка на 15 секунд");
    }
    public void update(FirebaseCfdFeed.Snapshot value) { data=value; invalidate(); }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas); canvas.drawColor(DesignSystem.surface(dark));
        float scale=getResources().getDisplayMetrics().density, left=12*scale, right=getWidth()-84*scale;
        float top=32*scale, bottom=getHeight()-30*scale;
        pen.setTextSize(12*scale); pen.setColor(DesignSystem.muted(dark));
        canvas.drawText("Bid / Ask · последние 120с",left,20*scale,pen);
        FirebaseCfdFeed.Snapshot s=data;
        if(s==null||s.points.isEmpty()||right<=left||bottom<=top) {
            canvas.drawText("Ожидание котировок Firebase",left,60*scale,pen);return;
        }
        CfdStudy.View study=s.study;
        long start=s.now-120_000;
        float present=left+(right-left)*.78f;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(CfdQuote q:s.points) if(q.receivedElapsed>=start) { low=Math.min(low,q.bid);high=Math.max(high,q.ask); }
        if(!Double.isFinite(low)) { canvas.drawText("Нет свежих наблюдений",left,60*scale,pen);return; }
        if(study.visible){
            low=Math.min(low,study.estimate-study.radius);
            high=Math.max(high,study.estimate+study.radius);
        }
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
                float x=left+(present-left)*(q.receivedElapsed-start)/120_000f;
                float y=(float)(bottom-((side==0?q.bid:q.ask)-low)/(high-low)*(bottom-top));
                if(previous!=null&&q.receivedElapsed-previous.receivedElapsed<=CfdQuote.FRESH_MS)canvas.drawLine(px,py,x,y,pen);
                else canvas.drawCircle(x,y,2*scale,pen);
                previous=q;px=x;py=y;
            }
        }
        pen.setStrokeWidth(scale);pen.setColor(DesignSystem.muted(dark));
        canvas.drawLine(present,top,present,bottom,pen);
        canvas.drawText("−120 с",left,getHeight()-10*scale,pen);
        canvas.drawText("Сейчас",present-38*scale,getHeight()-10*scale,pen);
        canvas.drawText("+15 с",right-22*scale,getHeight()-10*scale,pen);
        if(study.visible){
            float x0=left+(present-left)*(study.at-start)/120_000f;
            float x1=present+(right-present)*(study.due-s.now)/15_000f;
            float y0=(float)(bottom-(study.start-low)/(high-low)*(bottom-top));
            float y1=(float)(bottom-(study.estimate-low)/(high-low)*(bottom-top));
            float radius=(float)(study.radius/(high-low)*(bottom-top));
            pen.setColor(DesignSystem.accent(dark));pen.setStrokeWidth(1.7f*scale);
            pen.setPathEffect(forecastLine);
            canvas.drawLine(x0,y0,x1,y1,pen);pen.setPathEffect(null);
            canvas.drawLine(x1,y1-radius,x1,y1+radius,pen);
            canvas.drawCircle(x1,y1,3*scale,pen);
        }
    }
}
