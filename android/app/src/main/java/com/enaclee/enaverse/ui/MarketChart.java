package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.View;
import java.util.*;
import com.enaclee.enaverse.core.*;
import static com.enaclee.enaverse.core.Market.*;
/** Render only received candles and computed overlays. Forecasts are historical-screen research, not a future known path. */
public final class MarketChart extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Engine.View snapshot;private boolean dark=true;private long selectedMinute=-1,chartFirst=0,chartSpan=0;private float chartLeft,chartRight;private Runnable selectionChanged=()->{};
    public MarketChart(Context c){super(c);setContentDescription("График рынка и исследовательская траектория");}
    public void update(Engine.View s,boolean d){if(s==null||snapshot==null||!snapshot.market.id.equals(s.market.id))selectedMinute=-1;snapshot=s;dark=d;invalidate();}
    public void onSelection(Runnable r){selectionChanged=r;}
    public long selectedMinute(){return selectedMinute;}
    @Override public boolean onTouchEvent(android.view.MotionEvent ev){if(ev.getAction()==android.view.MotionEvent.ACTION_UP&&chartSpan>0&&snapshot!=null){float pos=ev.getX();if(pos>=chartLeft&&pos<=chartRight){long t=chartFirst+(long)((pos-chartLeft)/(chartRight-chartLeft)*chartSpan);selectedMinute=t-t%MIN;selectionChanged.run();invalidate();performClick();}return true;}return ev.getAction()==android.view.MotionEvent.ACTION_DOWN;}
    @Override public boolean performClick(){super.performClick();return true;}
    private int ink(){return dark?Color.rgb(240,240,240):Color.rgb(20,20,20);}
    private int soft(){return dark?0xff999999:0xff666666;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
    private void line(Canvas c,float x,float y,float xx,float yy,int color,float width,boolean dashed){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setPathEffect(dashed?new DashPathEffect(new float[]{8,6},0):null);c.drawLine(x,y,xx,yy,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);}
    private static String fmt(double v){return String.format(Locale.US,"%.6g",v);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);chartSpan=0;float w=getWidth(),h=getHeight(),density=getResources().getDisplayMetrics().density;
        c.drawColor(dark?0xff0a0a0a:Color.WHITE);
        Engine.View s=snapshot;if(s==null){text(c,"Ожидание данных",12*density,28*density,13*density,soft());return;}
        List<Bar> all=new ArrayList<>(s.bars);if(all.size()>80)all=new ArrayList<>(all.subList(all.size()-80,all.size()));
        if(s.forming!=null&&(all.isEmpty()||s.forming.t>all.get(all.size()-1).t))all.add(s.forming);
        if(all.isEmpty()){text(c,"Нет свечей. WebSocket накапливает историю.",12*density,28*density,12*density,soft());if(s.quote!=null)text(c,"Mid "+fmt(s.quote.mid()),12*density,52*density,16*density,ink());return;}
        float left=9*density,right=w-72*density,top=18*density,bottom=h-38*density;
        if(right<=left||bottom<=top)return;
        long first=all.get(0).t,last=all.get(all.size()-1).t;
        Forecast.Result f=s.forecast;long now=System.currentTimeMillis();
        boolean show=f!=null&&f.available()&&now>=f.origin&&now<f.origin+Forecast.H*MIN&&s.barsFresh(now)&&s.quote!=null;
        long end=Math.max(last+MIN,show?f.origin+Forecast.H*MIN:last+MIN);
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(Bar b:all){lo=Math.min(lo,b.l);hi=Math.max(hi,b.h);}
        if(s.quote!=null){lo=Math.min(lo,s.quote.bid);hi=Math.max(hi,s.quote.ask);}
        if(show)for(int i=0;i<Forecast.H;i++){lo=Math.min(lo,f.low[i]);hi=Math.max(hi,f.high[i]);}
        double pad=Math.max((hi-lo)*.08,hi*.0002);lo-=pad;hi+=pad;
        final double l=lo,range=hi-lo;final long span=Math.max(MIN,end-first+MIN);chartFirst=first;chartSpan=span;chartLeft=left;chartRight=right;
        java.util.function.DoubleFunction<Float> y=v->(float)(bottom-(v-l)/range*(bottom-top));
        java.util.function.LongFunction<Float> x=t->(float)(left+(t-first)/(double)span*(right-left));
        int grid=dark?0xff232323:0xffe6e6e6,green=0xff22a06b,red=0xffd45e5e,blue=dark?0xff91b7ef:0xff3261ac;
        for(int i=0;i<=4;i++){float yy=top+i*(bottom-top)/4;line(c,left,yy,right,yy,grid,1,false);text(c,fmt(hi-i*range/4),right+3*density,yy+4*density,10*density,soft());}
        c.save();c.clipRect(left,top,right,bottom);
        // Profile horizontal widths correspond to actual matched base volume within the retained rolling window.
        if(s.profile!=null){double max=0;for(double v:s.profile.volumes)max=Math.max(max,v);if(max>0){for(int i=0;i<s.profile.prices.length;i++){double price=s.profile.prices[i];float yy=y.apply(price);p.setColor(dark?0x3659a6a6:0x30508080);float width=(float)(s.profile.volumes[i]/max*(right-left)*.25);c.drawRect(right-width,yy-2*density,right,yy+2*density,p);}line(c,left,y.apply(s.profile.poc),right,y.apply(s.profile.poc),0xffb5a16b,1.4f,true);line(c,left,y.apply(s.profile.val),right,y.apply(s.profile.val),0xff82968c,1,true);line(c,left,y.apply(s.profile.vah),right,y.apply(s.profile.vah),0xff82968c,1,true);}}
        if(s.priceActivity!=null&&s.barsFresh(now)&&Double.isFinite(s.priceActivity.vwapTypical))line(c,left,y.apply(s.priceActivity.vwapTypical),right,y.apply(s.priceActivity.vwapTypical),0xff8e99a5,1.3f,true);
        if(s.structure!=null&&s.barsFresh(now)){
            if(Double.isFinite(s.structure.support))line(c,left,y.apply(s.structure.support),right,y.apply(s.structure.support),green,1.4f,true);
            if(Double.isFinite(s.structure.resistance))line(c,left,y.apply(s.structure.resistance),right,y.apply(s.structure.resistance),red,1.4f,true);
            line(c,left,y.apply(s.structure.previousHigh),right,y.apply(s.structure.previousHigh),red,1,true);line(c,left,y.apply(s.structure.previousLow),right,y.apply(s.structure.previousLow),green,1,true);
            if(s.bars.size()>=30){List<Bar> trend=s.bars.subList(s.bars.size()-30,s.bars.size());double mean=0;for(Bar b:trend)mean+=b.c;mean/=30;line(c,x.apply(trend.get(0).t+MIN),y.apply(mean-14.5*s.structure.trendSlope),x.apply(trend.get(29).t+MIN),y.apply(mean+14.5*s.structure.trendSlope),0xffa3a3a3,1.3f,false);}
        }
        if(s.barsFresh(now)&&s.retest!=null){float yy=y.apply(s.retest.level);line(c,left,yy,right,yy,0xff6589ce,1.4f,true);}
        float cw=Math.max(1,Math.min(12*density,(right-left)*MIN/span*.65f));
        for(Bar b:all){float xx=x.apply(b.t+MIN/2),yo=y.apply(b.o),yc=y.apply(b.c);int col=b.c>=b.o?green:red;line(c,xx,y.apply(b.h),xx,y.apply(b.l),col,Math.max(1,density*.7f),false);p.setColor(col);c.drawRect(xx-cw/2,Math.min(yo,yc),xx+cw/2,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
        if(selectedMinute>=first&&selectedMinute<=last){p.setColor(0x225689ce);c.drawRect(x.apply(selectedMinute),top,x.apply(selectedMinute+MIN),bottom,p);}
        for(OrderFlow.Candle flow:s.flow){if(flow.t<first||flow.t>last)continue;for(OrderFlow.Marker mark:flow.markers){float xx=x.apply(mark.time),yy=y.apply(mark.price);float r=(float)Math.min(8*density,(2+Math.log1p(mark.notional/mark.threshold))*density);p.setColor(mark.buy?0xb022a06b:0xb0d45e5e);c.drawCircle(xx,yy,r,p);p.setColor(mark.buy?green:red);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(density);c.drawCircle(xx,yy,r,p);p.setStyle(Paint.Style.FILL);}}
        if(s.quote!=null){float yy=y.apply(s.quote.mid());line(c,left,yy,right,yy,soft(),1,true);}
        if(show){
            float xx=x.apply(f.origin);double anchor=s.bars.get(s.bars.size()-1).c;
            // Last closed bar may be newer than the forecast origin; use the exact origin anchor.
            boolean anchorFound=false;for(Bar b:s.bars)if(b.t==f.origin-MIN){anchor=b.c;anchorFound=true;break;}
            if(anchorFound){
                Path band=new Path();band.moveTo(xx,y.apply(anchor));for(int i=0;i<Forecast.H;i++)band.lineTo(x.apply(f.origin+(i+1)*MIN),y.apply(f.high[i]));for(int i=Forecast.H-1;i>=0;i--)band.lineTo(x.apply(f.origin+(i+1)*MIN),y.apply(f.low[i]));band.close();p.setColor(dark?0x30568fdf:0x30568fdf);c.drawPath(band,p);
                float prevX=xx,prevY=y.apply(anchor);for(int i=0;i<Forecast.H;i++){float nx=x.apply(f.origin+(i+1)*MIN),ny=y.apply(f.median[i]);line(c,prevX,prevY,nx,ny,blue,2*density,true);prevX=nx;prevY=ny;}
            }
        }
        c.restore();text(c,"M1 · "+(s.barsFresh(now)?"закрытые + текущая":"история устарела"),left,h-17*density,10*density,soft());if(show)text(c,"P10–P90 / P50 · 5 мин",Math.max(left,right-118*density),h-17*density,9*density,blue);
    }
}
