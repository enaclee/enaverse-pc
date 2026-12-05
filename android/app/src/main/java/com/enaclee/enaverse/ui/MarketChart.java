package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import com.enaclee.enaverse.core.*;
import static com.enaclee.enaverse.core.Market.*;
/** Native chart. Continuous viewport, frame-scheduled redraw, independent history/scenario axes. */
public final class MarketChart extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash=new DashPathEffect(new float[]{7,5},0);
    private final Path band=new Path();
    private final java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",Locale.US),secondsClock=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US);
    private final java.text.DecimalFormat large=new java.text.DecimalFormat("0.00",java.text.DecimalFormatSymbols.getInstance(Locale.US)),small=new java.text.DecimalFormat("0.0000",java.text.DecimalFormatSymbols.getInstance(Locale.US)),tiny=new java.text.DecimalFormat("0.000000",java.text.DecimalFormatSymbols.getInstance(Locale.US));
    private Engine.View snapshot,pendingSnapshot;private boolean pendingUpdate=false,dark=true,scalp=false,flowLayer=true,profileLayer=true,structureLayer=true,scenarioLayer=true,gestureActive=false;
    private long selectedMinute=-1,chartFirst=0,chartSpan=0,anchor=Long.MAX_VALUE;
    private int interval=60;private double visibleBars=55,priceScale=1;
    private float chartLeft,chartRight,axisStart,plotTop,plotBottom,downX,downY,lastX,lastY;
    private boolean moved,scaled,axisDrag;
    private Runnable selectionChanged=()->{};
    private final ScaleGestureDetector scale;
    private final GestureDetector taps;
    public MarketChart(Context c){super(c);setClickable(true);setContentDescription("График: два пальца — масштаб времени, шкала справа — масштаб цены, двойное касание — сброс");
        scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){scaled=moved=true;return true;}
            @Override public boolean onScale(ScaleGestureDetector d){
                float px=d.getPreviousSpanX(),py=d.getPreviousSpanY(),cx=d.getCurrentSpanX(),cy=d.getCurrentSpanY();
                if(px>12&&Math.abs(cx-px)>=Math.abs(cy-py)*.55f)zoomAt(cx/px,d.getFocusX());
                if(py>12&&Math.abs(cy-py)>Math.abs(cx-px)*1.25f)scalePrice(py/cy);
                return true;
            }
        });
        scale.setQuickScaleEnabled(false);scale.setStylusScaleEnabled(false);
        taps=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){moved=true;resetViewport();selectionChanged.run();return true;}
        });
    }
    public void interval(int sec){if(interval!=sec){interval=sec;resetViewport();}}
    public int interval(){return interval;}
    public void mode(boolean enabled){if(scalp!=enabled){scalp=enabled;postInvalidateOnAnimation();}}
    public boolean isScalpMode(){return scalp;}
    public void layers(boolean flow,boolean profile,boolean structure,boolean scenario){flowLayer=flow;profileLayer=profile;structureLayer=structure;scenarioLayer=scenario;postInvalidateOnAnimation();}
    public void resetViewport(){anchor=Long.MAX_VALUE;selectedMinute=-1;visibleBars=getWidth()>getHeight()?100:55;priceScale=1;postInvalidateOnAnimation();}
    public void live(){anchor=Long.MAX_VALUE;selectedMinute=-1;priceScale=1;postInvalidateOnAnimation();selectionChanged.run();}
    public void zoom(float factor){zoomAt(factor,chartRight);}
    private void zoomAt(float factor,float focus){
        if(!Float.isFinite(factor)||factor<=0)return;double old=visibleBars,next=Math.max(8,Math.min(300,old/factor));visibleBars=next;
        if(anchor!=Long.MAX_VALUE&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
            double fraction=Math.max(0,Math.min(1,(focus-chartLeft)/Math.max(1,chartRight-chartLeft)));
            anchor=boundAnchor(anchor+Math.round((next-old)*(1-fraction)*interval*1000L));
        }postInvalidateOnAnimation();
    }
    private long boundAnchor(long t){if(snapshot==null||snapshot.chartCandles.isEmpty())return Long.MAX_VALUE;List<ChartSeries.Candle> a=snapshot.chartCandles;long newest=a.get(a.size()-1).t;return t>=newest?Long.MAX_VALUE:Math.max(a.get(0).t,t);}
    private void scalePrice(double f){if(Double.isFinite(f)&&f>0){priceScale=Math.max(.15,Math.min(8,priceScale*f));postInvalidateOnAnimation();}}
    public boolean interacting(){return gestureActive;}
    public double priceScale(){return priceScale;}
    public void restorePriceScale(double factor){if(Double.isFinite(factor)&&factor>0)priceScale=Math.max(.15,Math.min(8,factor));postInvalidateOnAnimation();}
    public boolean isLive(){return anchor==Long.MAX_VALUE;}
    public long anchor(){return anchor;}
    public int visibleBars(){return (int)Math.round(visibleBars);}
    public void restoreViewport(long at,int bars,long selection){anchor=at;visibleBars=Math.max(8,Math.min(300,bars));selectedMinute=selection;postInvalidateOnAnimation();}
    public static String label(int sec){return sec<60?sec+"с":sec<3600?sec/60+"м":sec/3600+"ч";}
    public void update(Engine.View s,boolean d){
        dark=d;if(gestureActive&&s!=null&&snapshot!=null&&snapshot.market.id.equals(s.market.id)){pendingSnapshot=s;pendingUpdate=true;return;}
        if(snapshot!=null&&(s==null||!snapshot.market.id.equals(s.market.id))){pendingUpdate=false;pendingSnapshot=null;resetViewport();}snapshot=s;postInvalidateOnAnimation();
    }
    public void onSelection(Runnable r){selectionChanged=r;}
    public long selectedMinute(){return selectedMinute;}
    private void finishGesture(){gestureActive=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);if(pendingUpdate){snapshot=pendingSnapshot;pendingSnapshot=null;pendingUpdate=false;}postInvalidateOnAnimation();}
    @Override public boolean onTouchEvent(MotionEvent ev){
        int action=ev.getActionMasked();if(action==MotionEvent.ACTION_DOWN){gestureActive=true;downX=lastX=ev.getX();downY=lastY=ev.getY();moved=scaled=false;axisDrag=downX>=axisStart&&axisStart>0;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
        taps.onTouchEvent(ev);scale.onTouchEvent(ev);
        switch(action){
            case MotionEvent.ACTION_DOWN:return true;
            case MotionEvent.ACTION_POINTER_DOWN:scaled=moved=true;return true;
            case MotionEvent.ACTION_MOVE:
                if(!scale.isInProgress()&&!scaled&&ev.getPointerCount()==1&&chartSpan>0&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
                    float x=ev.getX(),y=ev.getY(),dx=x-lastX,dy=y-lastY;
                    if(Math.abs(x-downX)>3||Math.abs(y-downY)>3)moved=true;
                    if(moved){
                        if(axisDrag)scalePrice(Math.exp(dy/Math.max(1,plotBottom-plotTop)*2));
                        else if(Math.abs(x-downX)>=Math.abs(y-downY)*.65f){long newest=snapshot.chartCandles.get(snapshot.chartCandles.size()-1).t;long current=anchor==Long.MAX_VALUE?newest:anchor;anchor=boundAnchor(current-Math.round(dx*chartSpan/(double)Math.max(1,chartRight-chartLeft)));postInvalidateOnAnimation();}
                    }lastX=x;lastY=y;
                }return true;
            case MotionEvent.ACTION_UP:
                if(!moved&&!scaled&&chartSpan>0&&snapshot!=null&&ev.getX()>=chartLeft&&ev.getX()<=chartRight){
                    long t=chartFirst+(long)((ev.getX()-chartLeft)/(chartRight-chartLeft)*chartSpan);long width=interval*1000L;long key=t-t%width;
                    selectedMinute=-1;for(ChartSeries.Candle b:snapshot.chartCandles)if(b.t==key){selectedMinute=key;break;}
                    selectionChanged.run();performClick();
                }finishGesture();return true;
            case MotionEvent.ACTION_CANCEL:finishGesture();return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private int ink(){return dark?0xfff0f0f0:0xff171717;}
    private int soft(){return dark?0xffa3a3a3:0xff656565;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
    private void line(Canvas c,float x,float y,float xx,float yy,int color,float width,boolean dashed){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setPathEffect(dashed?dash:null);c.drawLine(x,y,xx,yy,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);}
    private String fmt(double v){return v>=100?large.format(v):v>=1?small.format(v):tiny.format(v);}
    private static double finiteMin(double a,double b){return Double.isFinite(b)?Math.min(a,b):a;}
    private static double finiteMax(double a,double b){return Double.isFinite(b)?Math.max(a,b):a;}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);chartSpan=0;float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;c.drawColor(dark?0xff0a0a0a:Color.WHITE);
        Engine.View s=snapshot;if(s==null){text(c,"Ожидание данных",10*d,26*d,13*d,soft());return;}
        List<ChartSeries.Candle> source=s.chartCandles;if(source.isEmpty()){text(c,interval<60?"Ожидание реальных сделок":"Ожидание свечей",10*d,26*d,12*d,soft());return;}
        float left=8*d,right=w-76*d,top=22*d,bottom=h-42*d;if(right<=left||bottom<=top)return;
        long width=interval*1000L,newest=source.get(source.size()-1).t,oldest=source.get(0).t;boolean live=anchor==Long.MAX_VALUE;
        long last=live?newest:Math.max(oldest,Math.min(anchor,newest));long end=last+width;
        long first=Math.max(oldest,end-Math.round(visibleBars*width));if(end<=first)end=first+width;
        boolean panel=scalp&&interval==60&&live&&scenarioLayer&&right-left>150*d;
        float split=panel?right-Math.max(58*d,(right-left)*.32f):right;
        List<ChartSeries.Candle> all=new ArrayList<>();for(ChartSeries.Candle b:source)if(b.t+width>first&&b.t<end)all.add(b);
        final long start=first,span=Math.max(width,end-first);chartFirst=start;chartSpan=span;chartLeft=left;chartRight=split;axisStart=right;plotTop=top;plotBottom=bottom;
        if(all.isEmpty()){text(c,"В этом окне нет свечей",left,top+18*d,12*d,soft());return;}
        long now=System.currentTimeMillis();boolean fresh=s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())&&s.barsFresh(now);
        Forecast.Result f=s.forecast;ScalpStudy.Result sr=s.scalp;
        boolean current=panel&&fresh&&sr!=null&&sr.available()&&s.scenarioState==ScenarioGuard.State.CURRENT&&now>=sr.origin&&now-sr.origin<MIN;
        boolean candidate=current&&s.scalpJournaled;
        // Never substitute a different legacy forecast after invalidation.
        boolean actualForecast=false;
        boolean analog=current;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(ChartSeries.Candle b:all){low=Math.min(low,b.l);high=Math.max(high,b.h);}
        if(live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())){low=Math.min(low,s.quote.bid);high=Math.max(high,s.quote.ask);}
        if(actualForecast)for(int j=0;j<Forecast.H;j++){low=finiteMin(low,f.low[j]);high=finiteMax(high,f.high[j]);}
        if(analog)for(int j=0;j<ScalpStudy.H;j++){low=finiteMin(low,sr.low[j]);high=finiteMax(high,sr.high[j]);}
        double center=(low+high)/2,range=Math.max((high-low)*1.12,center*.00008)*priceScale;
        final double floor=center-range/2,extent=range;
        java.util.function.DoubleFunction<Float> y=v->(float)(bottom-(v-floor)/extent*(bottom-top));
        java.util.function.LongFunction<Float> x=t->(float)(left+(t-start)/(double)span*(split-left));
        int grid=dark?0xff252525:0xffe6e6e6,green=0xff22a06b,red=0xffd45e5e,blue=dark?0xff9bbfee:0xff3261ac;
        if(panel){p.setColor(dark?0xff11151b:0xfff4f6f9);c.drawRect(split,top,right,bottom,p);}
        for(int i=0;i<=4;i++){float yy=top+i*(bottom-top)/4;line(c,left,yy,right,yy,grid,1,false);text(c,fmt(floor+extent*(1-i/4.0)),right+3*d,yy+4*d,10*d,soft());}
        c.save();c.clipRect(left,top,split,bottom);
        if(live&&profileLayer&&s.profile!=null){double max=0;for(double v:s.profile.volumes)max=Math.max(max,v);if(max>0){for(int i=0;i<s.profile.prices.length;i++){float yy=y.apply(s.profile.prices[i]);if(yy<top||yy>bottom)continue;p.setColor(dark?0x3659a6a6:0x30508080);float pw=(float)(s.profile.volumes[i]/max*(split-left)*.18);c.drawRect(split-pw,yy-2*d,split,yy+2*d,p);}level(c,left,split,y.apply(s.profile.poc),0xffb5a16b,top,bottom);level(c,left,split,y.apply(s.profile.val),0xff82968c,top,bottom);level(c,left,split,y.apply(s.profile.vah),0xff82968c,top,bottom);}}
        if(live&&structureLayer&&s.barsFresh(now)){
            if(s.priceActivity!=null&&Double.isFinite(s.priceActivity.vwapTypical))level(c,left,split,y.apply(s.priceActivity.vwapTypical),0xff8e99a5,top,bottom);
            if(s.structure!=null){level(c,left,split,y.apply(s.structure.support),green,top,bottom);level(c,left,split,y.apply(s.structure.resistance),red,top,bottom);level(c,left,split,y.apply(s.structure.previousHigh),0xff906363,top,bottom);level(c,left,split,y.apply(s.structure.previousLow),0xff638e76,top,bottom);if(interval>=60&&s.bars.size()>=30){List<Bar> trend=s.bars.subList(s.bars.size()-30,s.bars.size());double mean=0;for(Bar b:trend)mean+=b.c;mean/=30;line(c,x.apply(trend.get(0).t+MIN),y.apply(mean-14.5*s.structure.trendSlope),x.apply(trend.get(29).t+MIN),y.apply(mean+14.5*s.structure.trendSlope),soft(),1,false);}}
            if(s.retest!=null)level(c,left,split,y.apply(s.retest.level),blue,top,bottom);
        }
        ScalpStructure.Result st=scalp&&structureLayer&&interval==60&&sr!=null?sr.structure:null;
        if(st!=null&&st.balance()&&st.to>start&&st.from<end){float bx=Math.max(left,x.apply(st.from)),ex=Math.min(split,x.apply(st.to)),yt=y.apply(st.high),yb=y.apply(st.low);p.setColor(dark?0x205d92cc:0x205d92cc);c.drawRect(bx,yt,ex,yb,p);line(c,bx,yt,ex,yt,blue,1,true);line(c,bx,yb,ex,yb,blue,1,true);text(c,"Баланс",bx+3*d,Math.max(top+10*d,yt+12*d),10*d,blue);}
        float cw=Math.max(1,Math.min(16*d,(split-left)*width/span*.72f));
        for(ChartSeries.Candle b:all){float xx=x.apply(b.t+width/2),yo=y.apply(b.o),yc=y.apply(b.c);int col=b.c>=b.o?green:red;if(b.partial)col=(col&0x00ffffff)|0x99000000;line(c,xx,y.apply(b.h),xx,y.apply(b.l),col,Math.max(1,d*.7f),false);p.setColor(col);c.drawRect(xx-cw/2,Math.min(yo,yc),xx+cw/2,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
        if(selectedMinute>=start&&selectedMinute<end){p.setColor(0x225689ce);c.drawRect(x.apply(selectedMinute),top,x.apply(selectedMinute+width),bottom,p);}
        if(flowLayer){int drawn=0;for(int i=s.flow.size()-1;i>=0&&drawn<30;i--){OrderFlow.Candle row=s.flow.get(i);if(row.t+MIN<=start||row.t>=end)continue;OrderFlow.Marker best=null;for(OrderFlow.Marker m:row.markers)if(m.time>=start&&m.time<end&&(best==null||m.notional>best.notional))best=m;if(best==null)continue;float xx=x.apply(best.time),yy=y.apply(best.price);if(yy<top||yy>bottom)continue;float r=(float)Math.min(4.5*d,(1.6+Math.log1p(best.notional/best.threshold)*.8)*d);p.setColor(best.buy?0xb022a06b:0xb0d45e5e);c.drawCircle(xx,yy,r,p);drawn++;}}
        if(st!=null){int labels=0;float lastLabel=Float.POSITIVE_INFINITY;for(int i=st.events.size()-1;i>=0;i--){ScalpStructure.Event ev=st.events.get(i);if(ev.at<start||ev.at>end)continue;float xx=x.apply(ev.at),yy=y.apply(ev.price);if(yy<top||yy>bottom)continue;int col=ev.direction>0?green:red;p.setColor(col);c.drawCircle(xx,yy,2.4f*d,p);if(labels<5&&lastLabel-xx>48*d){float tx=Math.max(left+2*d,Math.min(split-95*d,xx-25*d));float ty=Math.max(top+11*d,Math.min(bottom-3*d,yy+(ev.direction>0?13:-5)*d));text(c,ev.label,tx,ty,9*d,col);lastLabel=xx;labels++;}}}
        if(structureLayer&&interval>=60){
            int drawn=0;float lastX=Float.POSITIVE_INFINITY;
            for(int i=s.regimeMarkers.size()-1;i>=0&&drawn<5;i--){
                com.enaclee.enaverse.data.RegimeJournal.Marker mark=s.regimeMarkers.get(i);
                if(mark.minutes!=1||mark.confirmedAt<start||mark.confirmedAt>=end||mark.state==RegimeDetector.State.UNKNOWN||mark.state==RegimeDetector.State.ILLQ_OR_DATA_GAP)continue;
                float xx=x.apply(mark.confirmedAt);if(lastX-xx<45*d)continue;
                int col=mark.state==RegimeDetector.State.TREND_UP?green:mark.state==RegimeDetector.State.TREND_DOWN?red:blue;
                line(c,xx,top,xx,top+14*d,col,1,true);text(c,RegimeDetector.label(mark.state),Math.max(left,Math.min(split-85*d,xx+2*d)),top+10*d,9*d,col);lastX=xx;drawn++;
            }
        }
        c.restore();
        if(live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())){float yy=y.apply(s.quote.mid());if(yy>=top&&yy<=bottom){line(c,left,yy,right,yy,soft(),1,true);p.setColor(ink());c.drawRect(right,yy-8*d,w,yy+8*d,p);text(c,fmt(s.quote.mid()),right+3*d,yy+3*d,10*d,dark?Color.BLACK:Color.WHITE);}}
        if(panel){
            line(c,split,top,split,bottom,soft(),1,true);
            c.save();c.clipRect(split,top,right,bottom);
            if(actualForecast||analog){
                long origin=actualForecast?f.origin:sr.origin;double anchorPrice=analog?sr.anchor:Double.NaN;
                if(actualForecast)for(Bar b:s.bars)if(b.t==origin-MIN){anchorPrice=b.c;break;}
                if(Double.isFinite(anchorPrice)){
                    double[] lo=actualForecast?f.low:sr.low,mid=actualForecast?f.median:sr.median,hi=actualForecast?f.high:sr.high;
                    float x0=split+2*d,x1=right-2*d,step=(x1-x0)/5;
                    if(analog){for(double[] path:sr.paths){float px=x0,py=y.apply(anchorPrice);for(int j=0;j<5;j++){float nx=x0+(j+1)*step,ny=y.apply(path[j]);line(c,px,py,nx,ny,dark?0x408fa1b8:0x40536580,1,false);px=nx;py=ny;}}}
                    band.reset();band.moveTo(x0,y.apply(anchorPrice));for(int j=0;j<5;j++)band.lineTo(x0+(j+1)*step,y.apply(hi[j]));for(int j=4;j>=0;j--)band.lineTo(x0+(j+1)*step,y.apply(lo[j]));band.close();p.setColor(actualForecast||candidate?0x40568fdf:0x255e7290);c.drawPath(band,p);
                    float px=x0,py=y.apply(anchorPrice);for(int j=0;j<5;j++){float nx=x0+(j+1)*step,ny=y.apply(mid[j]);line(c,px,py,nx,ny,actualForecast||candidate?blue:soft(),1.7f*d,true);px=nx;py=ny;}
                    if(structureLayer&&s.structure!=null){float ys=y.apply(s.structure.support),yr=y.apply(s.structure.resistance);level(c,split,right,ys,green,top,bottom);level(c,split,right,yr,red,top,bottom);if(Float.isFinite(yr)&&yr>top+12*d&&yr<bottom-5*d)text(c,"Сопр.",split+4*d,yr-3*d,9*d,red);if(Float.isFinite(ys)&&ys>top+5*d&&ys<bottom-12*d&&(!Float.isFinite(yr)||Math.abs(ys-yr)>13*d))text(c,"Подд.",split+4*d,ys+10*d,9*d,green);}
                }
            }else text(c,!fresh?"Нет данных":(s.scenarioState==ScenarioGuard.State.CONFLICT||s.scenarioState==ScenarioGuard.State.SESSION_RESET||s.scenarioState==ScenarioGuard.State.SELECTION_CHANGED)?"Отменён":s.scenarioState==ScenarioGuard.State.EXPIRED?"Устарел":"Расчёт…",split+4*d,top+18*d,10*d,soft());
            c.restore();
            text(c,candidate?"CScalp прогноз":actualForecast?"Прогноз":analog?"Аналоги":"CScalp",split+3*d,top-6*d,9*d,actualForecast||candidate?blue:soft());
            text(c,actualForecast||analog?clock.format(new Date(actualForecast?f.origin:sr.origin)):"",split+3*d,bottom+13*d,9*d,soft());text(c,"+5м",right-22*d,bottom+13*d,9*d,soft());
        }
        java.text.SimpleDateFormat time=interval<60?secondsClock:clock;
        int ticks=split-left>280*d?4:3;for(int i=0;i<ticks;i++){long t=start+span*i/(ticks-1);float xx=x.apply(t);text(c,time.format(new Date(t)),Math.max(left,Math.min(split-38*d,xx-10*d)),bottom+13*d,10*d,soft());}
        text(c,label(interval)+" · "+(live?(fresh?"Сейчас":"Нет свежих данных"):"История")+" · "+all.size()+" свечей",left,h-9*d,10*d,soft());
        if(panel)text(c,candidate?"Эксп. журнал":actualForecast?"Журнал M1":analog?"Не прогноз":"",split+3*d,h-9*d,9*d,soft());
    }
    private void level(Canvas c,float left,float right,float y,int color,float top,float bottom){if(Float.isFinite(y)&&y>=top&&y<=bottom)line(c,left,y,right,y,color,1,true);}
}
