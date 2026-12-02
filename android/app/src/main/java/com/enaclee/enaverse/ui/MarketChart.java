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
    private int interval=60,visibleBars=55;private long anchor=Long.MAX_VALUE;private float downX,downY,lastX,dragRemainder;private boolean moved,scaled;
    private final android.view.ScaleGestureDetector scale;
    public void interval(int sec){if(interval!=sec){interval=sec;resetViewport();}}
    public int interval(){return interval;}
    public void resetViewport(){anchor=Long.MAX_VALUE;selectedMinute=-1;visibleBars=getWidth()>getHeight()?100:55;invalidate();}
    public void live(){anchor=Long.MAX_VALUE;selectedMinute=-1;invalidate();selectionChanged.run();}
    public void zoom(float factor){visibleBars=Math.max(8,Math.min(300,Math.round(visibleBars/factor)));invalidate();}
    public boolean isLive(){return anchor==Long.MAX_VALUE;}
    public long anchor(){return anchor;}
    public int visibleBars(){return visibleBars;}
    public void restoreViewport(long at,int bars,long selection){anchor=at;visibleBars=Math.max(8,Math.min(300,bars));selectedMinute=selection;invalidate();}
    public static String label(int sec){return sec<60?sec+"с":sec<3600?sec/60+"м":sec/3600+"ч";}
    public MarketChart(Context c){super(c);setContentDescription("Интерактивный график: двумя пальцами масштаб, одним пальцем история, касание свечи");
        scale=new android.view.ScaleGestureDetector(c,new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(android.view.ScaleGestureDetector d){scaled=true;moved=true;return true;}
            @Override public boolean onScale(android.view.ScaleGestureDetector d){zoom(d.getScaleFactor());return true;}
        });setClickable(true);
    }
    public void update(Engine.View s,boolean d){if(snapshot!=null&&(s==null||!snapshot.market.id.equals(s.market.id)))resetViewport();snapshot=s;dark=d;invalidate();}
    public void onSelection(Runnable r){selectionChanged=r;}
    public long selectedMinute(){return selectedMinute;}
    @Override public boolean onTouchEvent(android.view.MotionEvent ev){
        if(ev.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){downX=lastX=ev.getX();downY=ev.getY();dragRemainder=0;moved=scaled=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
        scale.onTouchEvent(ev);
        switch(ev.getActionMasked()){
            case android.view.MotionEvent.ACTION_DOWN:return true;
            case android.view.MotionEvent.ACTION_POINTER_DOWN:scaled=moved=true;return true;
            case android.view.MotionEvent.ACTION_MOVE:
                if(!scale.isInProgress()&&!scaled&&ev.getPointerCount()==1&&chartSpan>0&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
                    float dx=ev.getX()-lastX;if(Math.abs(ev.getX()-downX)>6||Math.abs(ev.getY()-downY)>6)moved=true;
                    if(moved){dragRemainder+=dx*chartSpan/Math.max(1,chartRight-chartLeft);long width=interval*1000L;long steps=(long)(dragRemainder/width);
                        if(steps!=0){long newest=snapshot.chartCandles.get(snapshot.chartCandles.size()-1).t,oldest=snapshot.chartCandles.get(0).t;
                            long current=anchor==Long.MAX_VALUE?newest:anchor;long next=Math.max(oldest,Math.min(newest,current-steps*width));anchor=next>=newest?Long.MAX_VALUE:next;dragRemainder-=steps*width;invalidate();}}
                    lastX=ev.getX();
                }return true;
            case android.view.MotionEvent.ACTION_UP:
                if(!moved&&!scaled&&chartSpan>0&&snapshot!=null&&ev.getX()>=chartLeft&&ev.getX()<=chartRight){
                    long t=chartFirst+(long)((ev.getX()-chartLeft)/(chartRight-chartLeft)*chartSpan);long width=interval*1000L;long key=t-t%width;
                    selectedMinute=-1;for(ChartSeries.Candle b:snapshot.chartCandles)if(b.t==key){selectedMinute=key;break;}
                    selectionChanged.run();invalidate();performClick();
                }
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);return true;
            case android.view.MotionEvent.ACTION_CANCEL:if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private int ink(){return dark?Color.rgb(240,240,240):Color.rgb(20,20,20);}
    private int soft(){return dark?0xff999999:0xff666666;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
    private void line(Canvas c,float x,float y,float xx,float yy,int color,float width,boolean dashed){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setPathEffect(dashed?new DashPathEffect(new float[]{8,6},0):null);c.drawLine(x,y,xx,yy,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);}
    private static String fmt(double v){return String.format(Locale.US,v>=100?"%.2f":v>=1?"%.4f":"%.6f",v);}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);chartSpan=0;float w=getWidth(),h=getHeight(),density=getResources().getDisplayMetrics().density;
        c.drawColor(dark?0xff0a0a0a:Color.WHITE);
        Engine.View s=snapshot;if(s==null){text(c,"Ожидание данных",12*density,28*density,13*density,soft());return;}
        List<ChartSeries.Candle> source=s.chartCandles;
        if(source.isEmpty()){text(c,interval<60?"Секундные свечи: ожидание реальных сделок":"Ожидание свечей",10*density,28*density,12*density,soft());return;}
        float left=9*density,right=w-76*density,top=16*density,bottom=h-46*density;
        if(right<=left||bottom<=top)return;
        long width=interval*1000L,newest=source.get(source.size()-1).t;
        long last=anchor==Long.MAX_VALUE?newest:Math.max(source.get(0).t,Math.min(anchor,newest));
        long first=Math.max(source.get(0).t,last-(visibleBars-1L)*width);
        List<ChartSeries.Candle> all=new ArrayList<>();for(ChartSeries.Candle bar:source)if(bar.t>=first&&bar.t<=last)all.add(bar);
        if(all.isEmpty()){text(c,"Нет сделок в этом окне · вернуться LIVE",10*density,28*density,12*density,soft());chartFirst=first;chartSpan=Math.max(width,last-first+width);chartLeft=left;chartRight=right;return;}
        Forecast.Result f=s.forecast;long now=System.currentTimeMillis();
        boolean show=interval==60&&anchor==Long.MAX_VALUE&&f!=null&&f.available()&&now>=f.origin&&now<f.origin+Forecast.H*MIN&&s.barsFresh(now)&&s.quote!=null;
        long end=Math.max(last+width,show?f.origin+Forecast.H*MIN:last+width);
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
        for(ChartSeries.Candle b:all){lo=Math.min(lo,b.l);hi=Math.max(hi,b.h);}
        if(anchor==Long.MAX_VALUE&&s.quote!=null){lo=Math.min(lo,s.quote.bid);hi=Math.max(hi,s.quote.ask);}
        if(show)for(int i=0;i<Forecast.H;i++){lo=Math.min(lo,f.low[i]);hi=Math.max(hi,f.high[i]);}
        double pad=Math.max((hi-lo)*.08,hi*.0002);lo-=pad;hi+=pad;
        final double l=lo,range=hi-lo;final long span=Math.max(width,end-first+width/2);chartFirst=first;chartSpan=span;chartLeft=left;chartRight=right;
        java.util.function.DoubleFunction<Float> y=v->(float)(bottom-(v-l)/range*(bottom-top));
        java.util.function.LongFunction<Float> x=t->(float)(left+(t-first)/(double)span*(right-left));
        int grid=dark?0xff232323:0xffe6e6e6,green=0xff22a06b,red=0xffd45e5e,blue=dark?0xff91b7ef:0xff3261ac;
        for(int i=0;i<=4;i++){float yy=top+i*(bottom-top)/4;line(c,left,yy,right,yy,grid,1,false);text(c,fmt(hi-i*range/4),right+3*density,yy+4*density,10*density,soft());}
        c.save();c.clipRect(left,top,right,bottom);
        // Profile horizontal widths correspond to actual matched base volume within the retained rolling window.
        if(anchor==Long.MAX_VALUE&&s.profile!=null){double max=0;for(double v:s.profile.volumes)max=Math.max(max,v);if(max>0){for(int i=0;i<s.profile.prices.length;i++){double price=s.profile.prices[i];float yy=y.apply(price);p.setColor(dark?0x3659a6a6:0x30508080);float profileWidth=(float)(s.profile.volumes[i]/max*(right-left)*.25);c.drawRect(right-profileWidth,yy-2*density,right,yy+2*density,p);}line(c,left,y.apply(s.profile.poc),right,y.apply(s.profile.poc),0xffb5a16b,1.4f,true);line(c,left,y.apply(s.profile.val),right,y.apply(s.profile.val),0xff82968c,1,true);line(c,left,y.apply(s.profile.vah),right,y.apply(s.profile.vah),0xff82968c,1,true);}}
        if(anchor==Long.MAX_VALUE&&s.priceActivity!=null&&s.barsFresh(now)&&Double.isFinite(s.priceActivity.vwapTypical))line(c,left,y.apply(s.priceActivity.vwapTypical),right,y.apply(s.priceActivity.vwapTypical),0xff8e99a5,1.3f,true);
        if(anchor==Long.MAX_VALUE&&s.structure!=null&&s.barsFresh(now)){
            if(Double.isFinite(s.structure.support))line(c,left,y.apply(s.structure.support),right,y.apply(s.structure.support),green,1.4f,true);
            if(Double.isFinite(s.structure.resistance))line(c,left,y.apply(s.structure.resistance),right,y.apply(s.structure.resistance),red,1.4f,true);
            line(c,left,y.apply(s.structure.previousHigh),right,y.apply(s.structure.previousHigh),red,1,true);line(c,left,y.apply(s.structure.previousLow),right,y.apply(s.structure.previousLow),green,1,true);
            if(interval>=60&&s.bars.size()>=30){List<Bar> trend=s.bars.subList(s.bars.size()-30,s.bars.size());double mean=0;for(Bar b:trend)mean+=b.c;mean/=30;line(c,x.apply(trend.get(0).t+MIN),y.apply(mean-14.5*s.structure.trendSlope),x.apply(trend.get(29).t+MIN),y.apply(mean+14.5*s.structure.trendSlope),0xffa3a3a3,1.3f,false);}
        }
        if(anchor==Long.MAX_VALUE&&s.barsFresh(now)&&s.retest!=null){float yy=y.apply(s.retest.level);line(c,left,yy,right,yy,0xff6589ce,1.4f,true);}
        float cw=Math.max(1,Math.min(12*density,(right-left)*width/span*.72f));
        for(ChartSeries.Candle b:all){float xx=x.apply(b.t+width/2),yo=y.apply(b.o),yc=y.apply(b.c);int col=b.c>=b.o?green:red;if(b.partial)col=(col&0x00ffffff)|0x99000000;line(c,xx,y.apply(b.h),xx,y.apply(b.l),col,Math.max(1,density*.7f),false);p.setColor(col);c.drawRect(xx-cw/2,Math.min(yo,yc),xx+cw/2,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
        if(selectedMinute>=first&&selectedMinute<=last){p.setColor(0x225689ce);c.drawRect(x.apply(selectedMinute),top,x.apply(selectedMinute+width),bottom,p);}
        for(OrderFlow.Candle flow:s.flow){if(flow.t+MIN<=first||flow.t>last+width)continue;for(OrderFlow.Marker mark:flow.markers){float xx=x.apply(mark.time),yy=y.apply(mark.price);float r=(float)Math.min(8*density,(2+Math.log1p(mark.notional/mark.threshold))*density);p.setColor(mark.buy?0xb022a06b:0xb0d45e5e);c.drawCircle(xx,yy,r,p);p.setColor(mark.buy?green:red);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(density);c.drawCircle(xx,yy,r,p);p.setStyle(Paint.Style.FILL);}}
        if(anchor==Long.MAX_VALUE&&s.quote!=null){float yy=y.apply(s.quote.mid());line(c,left,yy,right,yy,soft(),1,true);}
        if(show){
            float xx=x.apply(f.origin);double anchor=s.bars.get(s.bars.size()-1).c;
            // Last closed bar may be newer than the forecast origin; use the exact origin anchor.
            boolean anchorFound=false;for(Bar b:s.bars)if(b.t==f.origin-MIN){anchor=b.c;anchorFound=true;break;}
            if(anchorFound){
                Path band=new Path();band.moveTo(xx,y.apply(anchor));for(int i=0;i<Forecast.H;i++)band.lineTo(x.apply(f.origin+(i+1)*MIN),y.apply(f.high[i]));for(int i=Forecast.H-1;i>=0;i--)band.lineTo(x.apply(f.origin+(i+1)*MIN),y.apply(f.low[i]));band.close();p.setColor(dark?0x30568fdf:0x30568fdf);c.drawPath(band,p);
                float prevX=xx,prevY=y.apply(anchor);for(int i=0;i<Forecast.H;i++){float nx=x.apply(f.origin+(i+1)*MIN),ny=y.apply(f.median[i]);line(c,prevX,prevY,nx,ny,blue,2*density,true);prevX=nx;prevY=ny;}
            }
        }
        c.restore();
        java.text.SimpleDateFormat time=new java.text.SimpleDateFormat(interval<60?"HH:mm:ss":"HH:mm",Locale.US);
        for(int i=0;i<4;i++){long t=first+(end-first)*i/3;float xx=x.apply(t);String label=time.format(new Date(t));text(c,label,Math.max(left,Math.min(right-38*density,xx-12*density)),bottom+14*density,10*density,soft());}
        text(c,label(interval)+" · "+(anchor==Long.MAX_VALUE?(s.quote==null?"Нет свежей котировки":interval<60&&newest+width<now-5000?"Нет свежих сделок":"LIVE"):"История")+" · "+all.size()+" свечей",left,h-9*density,10*density,soft());
        if(show)text(c,"Прогноз M1 · 5 мин",Math.max(left,right-108*density),h-9*density,9*density,blue);
    }
}
