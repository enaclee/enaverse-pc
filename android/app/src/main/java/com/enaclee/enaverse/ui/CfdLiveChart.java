package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.enaclee.enaverse.cfd.CfdLiveState;
import java.util.*;
import java.time.*;
import java.time.format.DateTimeFormatter;

/** Native partial M1 midpoint candles, anchored to last observation rather than fabricating closed-market ticks. */
public final class CfdLiveChart extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final boolean dark;
    private List<CfdLiveState.Candle> bars=Collections.emptyList();
    private boolean fresh;
    public CfdLiveChart(Context c,boolean dark){super(c);this.dark=dark;setContentDescription("XAUUSD.s · наблюдаемые минутные свечи средней цены");}
    public void update(CfdLiveState state,boolean fresh){bars=state.candles();this.fresh=fresh;invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);c.drawColor(DesignSystem.surface(dark));
        float d=getResources().getDisplayMetrics().density,l=12*d,r=getWidth()-82*d,t=42*d,b=getHeight()-28*d;
        p.setColor(DesignSystem.muted(dark));p.setTextSize(12*d);c.drawText("M1 · середина Bid/Ask · неполные свечи",l,18*d,p);
        if(bars.isEmpty()||r<=l||b<=t){c.drawText("Нет данных источника XAUUSD.s",l,58*d,p);return;}
        c.drawText(fresh?"Свежий пакет":"Последнее наблюдение · архив",l,34*d,p);
        long end=bars.get(bars.size()-1).minute,start=end-59*60000;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(CfdLiveState.Candle q:bars){low=Math.min(low,q.low);high=Math.max(high,q.high);}
        double pad=Math.max(.02,(high-low)*.08);low-=pad;high+=pad;
        final double lo=low,hi=high;
        p.setStrokeWidth(d);
        for(int i=0;i<4;i++){float y=t+(b-t)*i/3;p.setColor(DesignSystem.grid(dark));c.drawLine(l,y,r,y,p);p.setColor(DesignSystem.muted(dark));c.drawText(String.format(Locale.US,"%.2f",hi-(hi-lo)*i/3),r+4*d,y+4*d,p);}
        float step=(r-l)/60;
        for(CfdLiveState.Candle q:bars){
            float x=l+(q.minute-start)/60000*step+step/2;
            float yh=(float)(b-(q.high-lo)/(hi-lo)*(b-t)),yl=(float)(b-(q.low-lo)/(hi-lo)*(b-t));
            float yo=(float)(b-(q.open-lo)/(hi-lo)*(b-t)),yc=(float)(b-(q.close-lo)/(hi-lo)*(b-t));
            p.setColor(!fresh?DesignSystem.muted(dark):q.close>=q.open?DesignSystem.buy(dark):DesignSystem.sell(dark));
            c.drawLine(x,yh,x,yl,p);float w=Math.max(d,step*.65f);c.drawRect(x-w/2,Math.min(yo,yc),x+w/2,Math.max(Math.min(yo,yc)+d,Math.max(yo,yc)),p);
        }
        p.setColor(DesignSystem.muted(dark));DateTimeFormatter fmt=DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
        c.drawText(fmt.format(Instant.ofEpochMilli(start)),l,getHeight()-9*d,p);
        c.drawText(fmt.format(Instant.ofEpochMilli(end)),Math.max(l,r-34*d),getHeight()-9*d,p);
    }
}
