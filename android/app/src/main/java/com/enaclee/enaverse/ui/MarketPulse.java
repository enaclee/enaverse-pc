package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import com.enaclee.enaverse.core.*;
/** Actual executed notional; gaps are blank, partial observations translucent. */
public final class MarketPulse extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private Engine.View data;private boolean dark;
    public MarketPulse(Context c){super(c);setContentDescription("Поток исполнений за последние 12 минут");}
    public void update(Engine.View d,boolean dark){this.data=d;this.dark=dark;invalidate();}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;int ink=dark?0xffaaaaaa:0xff666666;
        p.setColor(ink);p.setTextSize(12*d);c.drawText("Покупки / продажи · 12 минут",4*d,14*d,p);
        if(data==null||data.flow.isEmpty()){c.drawText("Нет данных",4*d,38*d,p);return;}
        long end=data.flow.get(data.flow.size()-1).t,now=System.currentTimeMillis();if(now<end||now-end>=2*Market.MIN){c.drawText("Нет свежих данных",4*d,38*d,p);return;}
        double max=0;for(OrderFlow.Candle row:data.flow)if(row.t>=end-11*Market.MIN&&row.t<=end)max=Math.max(max,Math.max(row.buy,row.sell));
        if(!Double.isFinite(max)||max<=0){c.drawText("Нет наблюдавшихся объёмов",4*d,38*d,p);return;}
        float top=22*d,bottom=h-8*d,zero=(top+bottom)/2,step=w/12;
        p.setColor(ink);c.drawLine(0,zero,w,zero,p);
        for(OrderFlow.Candle row:data.flow){long index=(row.t-(end-11*Market.MIN))/Market.MIN;if(index<0||index>=12||!Double.isFinite(row.buy)||!Double.isFinite(row.sell))continue;float x=index*step+2*d,right=(index+1)*step-2*d;
            p.setColor(row.partial?0x7722a06b:0xff22a06b);c.drawRect(x,zero-(float)(row.buy/max)*(zero-top),right,zero,p);
            p.setColor(row.partial?0x77d45e5e:0xffd45e5e);c.drawRect(x,zero,right,zero+(float)(row.sell/max)*(bottom-zero),p);}
    }
}
