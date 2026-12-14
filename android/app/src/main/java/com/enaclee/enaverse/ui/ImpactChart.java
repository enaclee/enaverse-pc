package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;
import com.enaclee.enaverse.core.*;
import java.util.Locale;

/** Five-minute strip of distinct captured observations. Missing depth has no numeric substitute. */
public final class ImpactChart extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Engine.View data;
    private boolean dark;
    private float d;
    public ImpactChart(Context context){super(context);setContentDescription("Оценка проскальзывания по L50 за пять минут");}
    public void update(Engine.View view,boolean theme){data=view;dark=theme;postInvalidateOnAnimation();}
    private void label(Canvas c,String label,float x,float y,float end,float size,int color){
        DesignSystem.label(c,p,label,x,y,end,size*d,color);
    }
    private void side(Canvas c,boolean buy,float top,float bottom,long now,double max,boolean fresh){
        final float left=10*d,right=getWidth()-left;
        int color=buy?DesignSystem.buy(dark):DesignSystem.sell(dark);
        DepthImpact.Side s=buy?data.impact.buy:data.impact.sell;
        String text=fresh?MarketPresentation.impactSide(s):"нет свежей оценки";
        label(c,(buy?"Покупка   ":"Продажа   ")+text,left,top+14*d,right,12,color);
        float y0=top+22*d;
        p.setColor(DesignSystem.border(dark));p.setStrokeWidth(d);c.drawLine(left,bottom,right,bottom,p);
        for(DepthImpact.Result point:data.impactHistory){
            long age=now-point.evaluatedAt;
            if(age<0||age>300000)continue;
            DepthImpact.Side row=buy?point.buy:point.sell;
            if(!row.complete)continue;
            float x=right-(right-left)*age/300000f;
            float h=(float)(row.bps/max)*(bottom-y0);
            p.setColor(color);p.setStyle(buy?Paint.Style.FILL:Paint.Style.STROKE);
            float bar=Math.max(d,(right-left)/180);
            if(h<d)c.drawCircle(x,bottom-d,d,p);
            else c.drawRect(x-bar,bottom-h,x+bar,bottom,p);
        }
        p.setStyle(Paint.Style.FILL);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);d=getResources().getDisplayMetrics().density;
        float w=getWidth(),h=getHeight();long now=System.currentTimeMillis();
        c.drawColor(DesignSystem.surface(dark));
        int ink=DesignSystem.ink(dark),muted=DesignSystem.muted(dark);
        if(data==null){label(c,"Ждём синхронные L50 и котировку",10*d,24*d,w-8*d,12,muted);return;}
        boolean fresh=data.impact.current(now,SystemClock.elapsedRealtime());
        double max=.01;int count=0;
        for(DepthImpact.Result r:data.impactHistory){
            long age=now-r.evaluatedAt;if(age<0||age>300000)continue;
            if(r.buy.complete)max=Math.max(max,r.buy.bps);
            if(r.sell.complete)max=Math.max(max,r.sell.bps);
            if(r.buy.complete||r.sell.complete)count++;
        }
        String header=fresh?"L50 · 10 000 USDT"+(data.impact.state==DepthImpact.State.PARTIAL?" · частично":""):MarketPresentation.impactStatus(data.impact);
        label(c,header,10*d,17*d,w-6*d,12,ink);
        if(h<128*d)return;
        float m=(h-5*d)*.5f;
        side(c,true,24*d,m-4*d,now,max,fresh);
        side(c,false,m,h-25*d,now,max,fresh);
        label(c,count==0?"Пока нет полных замеров":String.format(Locale.US,"−5 мин     0–%.2f б.п.   ·   %d замеров      сейчас",max,count),10*d,h-7*d,w-6*d,10,muted);
    }
}
