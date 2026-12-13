package com.enaclee.enaverse.ui;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;
import com.enaclee.enaverse.core.*;
import static com.enaclee.enaverse.core.Market.*;
/** Native chart. Continuous viewport, frame-scheduled redraw, shared price axis for history and the experimental +60s estimate. */
public final class MarketChart extends View{
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final DashPathEffect dash=new DashPathEffect(new float[]{7,5},0);
    private final Path band=new Path(),eventDiamond=new Path();
    private final java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",Locale.US),secondsClock=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US);
    private final java.text.DecimalFormat large=new java.text.DecimalFormat("0.00",java.text.DecimalFormatSymbols.getInstance(Locale.US)),small=new java.text.DecimalFormat("0.0000",java.text.DecimalFormatSymbols.getInstance(Locale.US)),tiny=new java.text.DecimalFormat("0.000000",java.text.DecimalFormatSymbols.getInstance(Locale.US));
    private Engine.View snapshot,pendingSnapshot;private boolean pendingUpdate=false,dark=true,scalp=false,flowLayer=true,profileLayer=true,structureLayer=true,scenarioLayer=true,gestureActive=false;
    private boolean footprintLayer=false,heatmapLayer=false;private long lastGroupTicks;
    private com.enaclee.enaverse.data.ChartEvidence chartEvidence,pendingEvidence;
    private long selectedMinute=-1,chartFirst=0,chartSpan=0,anchor=Long.MAX_VALUE;
    public interface DrawListener {void drawn(String market,long origin);}
    private DrawListener drawListener;
    private long lastReportedOrigin=-1;
    private String lastReportedMarket="";
    private final Rect visibleRect=new Rect();
    public void onDrawn(DrawListener listener){drawListener=listener;}
    private long autoDrawAt=-1,autoDrawOrigin=-1;private String autoDrawState="NOT_DRAWN",autoDrawMarket="";private int autoEventCount;
    private int interval=60;private double visibleBars=55,priceScale=1;private boolean expanded;private int displayedPrints;
    private ChartViewport.Time timeViewport;
    private ChartViewport.Price manualPrice,lastPrice;
    private final ArrayList<RectF> overlayLabels=new ArrayList<>(16);
    private final long[] drawTimes=new long[128];private int drawIndex,drawCount;private long drawTotal;
    private static final int[] LABEL_SHIFTS={0,1,-1,2,-2};
    private float chartLeft,chartRight,axisStart,axisWidth,plotTop,plotBottom,downX,downY,lastX,lastY;
    private boolean moved,scaled,axisDrag,plotDrag,inspectDrag;private double cursorPrice=Double.NaN;
    private boolean boll,ema,vwap,range;private int printFilter=1;private Engine.View studySnapshot;private List<ChartStudies.Point> studies=Collections.emptyList();private List<ChartStudies.Weighted> weighted=Collections.emptyList();
    private Runnable selectionChanged=()->{};
    private java.util.function.Consumer<PanelFrame> panelListener=f->{};
    /** Single coherent reference to the actual drawn snapshot and its UTC viewport. UI-thread only. */
    public static final class PanelFrame{
        public final Engine.View snapshot;public final ChartViewport.Time time;public final long selection;public final int width;public final boolean dark;public final com.enaclee.enaverse.data.ChartEvidence evidence;
        PanelFrame(Engine.View s,ChartViewport.Time t,long selection,int width,boolean dark,com.enaclee.enaverse.data.ChartEvidence evidence){snapshot=s;time=t;this.selection=selection;this.width=width;this.dark=dark;this.evidence=evidence;}
    }
    private PanelFrame published;
    private void publishPanels(Engine.View view,ChartViewport.Time time,long selected,int width,boolean theme,com.enaclee.enaverse.data.ChartEvidence evidence){
        PanelFrame old=published;
        if(old!=null&&old.snapshot==view&&old.evidence==evidence&&old.selection==selected&&old.width==width&&old.dark==theme){
            ChartViewport.Time prior=old.time;
            if(time==prior||time!=null&&prior!=null&&time.start==prior.start&&time.end==prior.end&&time.width==prior.width&&time.left==prior.left&&time.right==prior.right)return;
        }
        published=new PanelFrame(view,time,selected,width,theme,evidence);panelListener.accept(published);
    }
    public void onPanelFrame(java.util.function.Consumer<PanelFrame> listener){published=null;panelListener=Objects.requireNonNull(listener);postInvalidateOnAnimation();}
    private final ScaleGestureDetector scale;
    private final GestureDetector taps;
    public MarketChart(Context c){super(c);setClickable(true);setContentDescription("График: два пальца — масштаб времени, шкала справа — масштаб цены, двойное касание — сброс");
        scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){scaled=moved=true;return true;}
            @Override public boolean onScale(ScaleGestureDetector d){
                float px=d.getPreviousSpanX(),py=d.getPreviousSpanY(),cx=d.getCurrentSpanX(),cy=d.getCurrentSpanY();
                if(plotDrag&&px>12&&Math.abs(cx-px)>=Math.abs(cy-py)*.55f)zoomAt(cx/px,d.getFocusX());
                if(plotDrag&&py>12&&cy>12&&Math.abs(cy-py)>Math.abs(cx-px)*1.25f)scalePrice(py/cy,d.getFocusY());
                return true;
            }
        });
        scale.setQuickScaleEnabled(false);scale.setStylusScaleEnabled(false);
        taps=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){moved=true;resetViewport();selectionChanged.run();return true;}
            @Override public void onLongPress(MotionEvent e){if(gestureActive&&plotDrag&&!moved&&!scaled){inspectDrag=true;moved=true;inspect(e.getX(),e.getY());}}
        });
    }
    public void expanded(boolean enabled){expanded=enabled;postInvalidateOnAnimation();}
    public int displayedPrints(){return displayedPrints;}
    public void indicators(boolean b,boolean e,boolean v,boolean r){if(boll==b&&ema==e&&vwap==v&&range==r)return;boll=b;ema=e;vwap=v;range=r;studySnapshot=null;postInvalidateOnAnimation();}
    public void printFilter(int n){printFilter=Math.max(1,Math.min(5,n));postInvalidateOnAnimation();}
    public double cursorPrice(){return cursorPrice;}
    public void interval(int sec){if(interval!=sec){interval=sec;resetViewport();}}
    public int interval(){return interval;}
    public void mode(boolean enabled){if(scalp!=enabled){scalp=enabled;postInvalidateOnAnimation();}}
    public boolean isScalpMode(){return scalp;}
    public void layers(boolean flow,boolean profile,boolean structure,boolean scenario){flowLayer=flow;profileLayer=profile;structureLayer=structure;scenarioLayer=scenario;postInvalidateOnAnimation();}
    public long footprintGroupTicks(){return lastGroupTicks;}
    public void footprint(boolean enabled){if(enabled&&!footprintLayer&&interval==60)visibleBars=Math.min(visibleBars,getWidth()>getHeight()&&getHeight()>0?8:4);footprintLayer=enabled;postInvalidateOnAnimation();}
    public void heatmap(boolean enabled){heatmapLayer=enabled;postInvalidateOnAnimation();}
    public void resetViewport(){anchor=Long.MAX_VALUE;selectedMinute=-1;cursorPrice=Double.NaN;visibleBars=footprintLayer?(getWidth()>getHeight()?8:4):(getWidth()>getHeight()?70:40);priceScale=1;manualPrice=lastPrice=null;timeViewport=null;postInvalidateOnAnimation();}
    public void live(){anchor=Long.MAX_VALUE;selectedMinute=-1;cursorPrice=Double.NaN;priceScale=1;manualPrice=lastPrice=null;postInvalidateOnAnimation();selectionChanged.run();}
    public void zoom(float factor){zoomAt(factor,chartRight);}
    private void zoomAt(float factor,float focus){
        if(!Float.isFinite(factor)||factor<=0)return;double next=ChartViewport.bars(visibleBars/factor);
        if(next==visibleBars)return;
        if(timeViewport!=null&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
            List<ChartSeries.Candle> a=snapshot.chartCandles;
            anchor=timeViewport.zoomAnchor(next,focus,a.get(0).t,a.get(a.size()-1).t);
            timeViewport=new ChartViewport.Time(anchor,a.get(0).t,a.get(a.size()-1).t,timeViewport.width,next,timeViewport.left,timeViewport.right);
        }
        visibleBars=next;postInvalidateOnAnimation();
    }
    private void scalePrice(double f,float focus){
        if(!Double.isFinite(f)||f<=0||lastPrice==null)return;
        manualPrice=(manualPrice==null?lastPrice:manualPrice).zoom(f,focus,plotTop,plotBottom);
        priceScale=1;postInvalidateOnAnimation();
    }
    public double priceCenter(){return manualPrice==null?Double.NaN:manualPrice.center;}
    public double priceExtent(){return manualPrice==null?Double.NaN:manualPrice.extent;}
    public void restoreManualPrice(double center,double extent){
        manualPrice=Double.isFinite(center)&&center>0&&Double.isFinite(extent)&&extent>0?new ChartViewport.Price(center,extent):null;
        postInvalidateOnAnimation();
    }
    public boolean interacting(){return gestureActive;}
    public double priceScale(){return priceScale;}
    public void restorePriceScale(double factor){if(Double.isFinite(factor)&&factor>0)priceScale=Math.max(.15,Math.min(8,factor));postInvalidateOnAnimation();}
    public boolean isLive(){return anchor==Long.MAX_VALUE;}
    public long anchor(){return anchor;}
    public int visibleBars(){return (int)Math.round(visibleBars);}
    public void restoreViewport(long at,int bars,long selection){anchor=at;visibleBars=ChartViewport.bars(bars);selectedMinute=selection;postInvalidateOnAnimation();}
    public static String label(int sec){return sec<60?sec+"с":sec<3600?sec/60+"м":sec/3600+"ч";}
    /** Detach ephemeral data without losing the user's time window or manual scale on resume. */
    public void releaseSnapshot(){
        pendingUpdate=false;pendingSnapshot=null;pendingEvidence=null;
        snapshot=null;chartEvidence=null;studySnapshot=null;
        studies=Collections.emptyList();weighted=Collections.emptyList();
        gestureActive=false;inspectDrag=false;lastPrice=null;timeViewport=null;
        publishPanels(null,null,-1,getWidth(),dark,null);
        postInvalidateOnAnimation();
    }
    public void update(Engine.View s,boolean d){update(s,d,null);}
    public void update(Engine.View s,boolean d,com.enaclee.enaverse.data.ChartEvidence evidence){
        if(evidence!=null&&(s==null||!s.market.id.equals(evidence.market)))evidence=null;
        dark=d;if(gestureActive&&s!=null&&snapshot!=null&&snapshot.market.id.equals(s.market.id)){pendingSnapshot=s;pendingEvidence=evidence;pendingUpdate=true;return;}
        if(snapshot!=null&&(s==null||!snapshot.market.id.equals(s.market.id))){pendingUpdate=false;pendingSnapshot=null;pendingEvidence=null;resetViewport();publishPanels(null,null,-1,getWidth(),dark,null);}snapshot=s;chartEvidence=evidence;postInvalidateOnAnimation();
    }
    /** ScrollView may skip an offscreen price chart. Publish a coherent data viewport without waiting for onDraw.
     * Actual onDraw still publishes the exact geometry when it is visible. */
    public void refreshOffscreenPanels(){
        // Publish on every accepted snapshot; drawing/visibility must not drive data freshness.
        if(gestureActive)return;
        Engine.View s=snapshot;List<ChartSeries.Candle> rows=s==null?Collections.emptyList():s.chartCandles;
        if(rows.isEmpty()||getWidth()<=0){publishPanels(s,null,-1,getWidth(),dark,chartEvidence);return;}
        float d=getResources().getDisplayMetrics().density,left=8*d,w=getWidth();
        p.setTextSize(10*d);
        float axis=Math.max(49*d,Math.min(94*d,p.measureText(fmt(rows.get(rows.size()-1).c))+12*d));
        float gutter=profileLayer?Math.min(76*d,Math.max(0,(w-axis-left)*.22f)):0;
        float split=w-axis-gutter-autoPaneWidth(w,left,axis,d,anchor==Long.MAX_VALUE);
        if(split<=left)return;
        long oldest=rows.get(0).t,newest=rows.get(rows.size()-1).t;
        ChartViewport.Time t=new ChartViewport.Time(anchor,oldest,newest,interval*1000L,visibleBars,left,split);
        publishPanels(s,t,selectedMinute,getWidth(),dark,chartEvidence);
    }
    public void onSelection(Runnable r){selectionChanged=r;}
    public long selectedMinute(){return selectedMinute;}
    private void finishGesture(){gestureActive=false;inspectDrag=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);if(pendingUpdate){snapshot=pendingSnapshot;chartEvidence=pendingEvidence;pendingSnapshot=null;pendingEvidence=null;pendingUpdate=false;}postInvalidateOnAnimation();selectionChanged.run();}
    @Override public boolean onTouchEvent(MotionEvent ev){
        int action=ev.getActionMasked();if(action==MotionEvent.ACTION_DOWN){gestureActive=true;downX=lastX=ev.getX();downY=lastY=ev.getY();moved=scaled=inspectDrag=false;axisDrag=downX>=axisStart&&downX<=axisStart+axisWidth&&axisStart>0;plotDrag=downX>=chartLeft&&downX<chartRight&&downY>=plotTop&&downY<=plotBottom;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
        taps.onTouchEvent(ev);scale.onTouchEvent(ev);
        switch(action){
            case MotionEvent.ACTION_DOWN:return true;
            case MotionEvent.ACTION_POINTER_DOWN:scaled=moved=true;inspectDrag=false;return true;
            case MotionEvent.ACTION_MOVE:
                if(inspectDrag&&!scaled&&ev.getPointerCount()==1){inspect(ev.getX(),ev.getY());return true;}
                if(!scale.isInProgress()&&!scaled&&ev.getPointerCount()==1&&chartSpan>0&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
                    float x=ev.getX(),y=ev.getY(),dx=x-lastX,dy=y-lastY;
                    if(Math.abs(x-downX)>3||Math.abs(y-downY)>3)moved=true;
                    if(moved){
                        if(axisDrag)scalePrice(Math.exp(dy/Math.max(1,plotBottom-plotTop)*2),(plotTop+plotBottom)/2);
                        else if(plotDrag&&Math.abs(x-downX)>=Math.abs(y-downY)*.65f&&timeViewport!=null){
                            List<ChartSeries.Candle> a=snapshot.chartCandles;long oldest=a.get(0).t,newest=a.get(a.size()-1).t;
                            anchor=timeViewport.panAnchor(dx,oldest,newest);
                            timeViewport=new ChartViewport.Time(anchor,oldest,newest,timeViewport.width,visibleBars,timeViewport.left,timeViewport.right);
                            postInvalidateOnAnimation();
                        }else if(plotDrag&&lastPrice!=null){
                            manualPrice=(manualPrice==null?lastPrice:manualPrice).pan(dy,plotTop,plotBottom);priceScale=1;postInvalidateOnAnimation();
                        }
                    }lastX=x;lastY=y;
                }return true;
            case MotionEvent.ACTION_UP:
                if(!moved&&!scaled&&plotDrag&&chartSpan>0&&snapshot!=null&&ev.getX()>=chartLeft&&ev.getX()<=chartRight){
                    inspect(ev.getX(),ev.getY());performClick();
                }finishGesture();return true;
            case MotionEvent.ACTION_CANCEL:finishGesture();return true;
            default:return true;
        }
    }
    private void inspect(float x,float y){
        if(snapshot==null||timeViewport==null||lastPrice==null)return;
        long key=timeViewport.bucket(Math.max(chartLeft,Math.min(chartRight-.01f,x)));int pos=lowerBound(snapshot.chartCandles,key);
        selectedMinute=pos<snapshot.chartCandles.size()&&snapshot.chartCandles.get(pos).t==key?key:-1;
        cursorPrice=lastPrice.value(Math.max(plotTop,Math.min(plotBottom,y)),plotTop,plotBottom);postInvalidateOnAnimation();
    }
    @Override public boolean performClick(){super.performClick();return true;}
    private int ink(){return DesignSystem.ink(dark);}
    private int soft(){return DesignSystem.muted(dark);}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
    private void line(Canvas c,float x,float y,float xx,float yy,int color,float width,boolean dashed){p.setColor(color);p.setStrokeWidth(width);p.setStyle(Paint.Style.STROKE);p.setPathEffect(dashed?dash:null);c.drawLine(x,y,xx,yy,p);p.setPathEffect(null);p.setStyle(Paint.Style.FILL);}
    private String fmt(double v){return v>=100?large.format(v):v>=1?small.format(v):tiny.format(v);}
    private static int lowerBound(List<ChartSeries.Candle> rows,long at){int lo=0,hi=rows.size();while(lo<hi){int m=(lo+hi)>>>1;if(rows.get(m).t<at)lo=m+1;else hi=m;}return lo;}
    private boolean overlay(Canvas c,String label,float preferredX,float preferredY,float size,int color,float left,float right,float top,float bottom,float d){
        p.setTextSize(size);float width=p.measureText(label),height=size+4*d;if(width+4*d>right-left||height>bottom-top)return false;
        float xx=Math.max(left+2*d,Math.min(right-width-2*d,preferredX));
        for(int shift:LABEL_SHIFTS){
            float yy=Math.max(top+size+2*d,Math.min(bottom-2*d,preferredY+shift*height));
            RectF box=new RectF(xx-2*d,yy-size-2*d,xx+width+2*d,yy+2*d);boolean free=true;
            for(RectF used:overlayLabels)if(RectF.intersects(box,used)){free=false;break;}
            if(free){overlayLabels.add(box);p.setColor((DesignSystem.surface(dark)&0xffffff)|0xe6000000);c.drawRect(box,p);text(c,label,xx,yy,size,color);return true;}
        }return false;
    }
    /** Immutable geometry for synchronized native panels; null until an actual draw. */
    public ChartViewport.Time timeViewport(){return timeViewport;}
    public String viewportMarket(){return snapshot==null?null:snapshot.market.id;}
    public org.json.JSONObject renderMetrics()throws org.json.JSONException{
        long[] sorted=Arrays.copyOf(drawTimes,drawCount);Arrays.sort(sorted);
        return new org.json.JSONObject().put("captured_ms",System.currentTimeMillis()).put("view_draws",drawTotal).put("recent_samples",drawCount)
            .put("p50_ns",drawCount==0?org.json.JSONObject.NULL:sorted[(drawCount-1)/2])
            .put("p95_ns",drawCount==0?org.json.JSONObject.NULL:sorted[(int)Math.ceil(drawCount*.95)-1])
            .put("recent_max_ns",drawCount==0?org.json.JSONObject.NULL:sorted[drawCount-1])
            .put("width_px",getWidth()).put("height_px",getHeight()).put("interval_seconds",interval)
            .put("market",viewportMarket()==null?org.json.JSONObject.NULL:viewportMarket()).put("scalp_enabled",scalp).put("scenario_layer",scenarioLayer).put("live_viewport",isLive()).put("expanded",expanded).put("dark",dark).put("visible_bars",visibleBars).put("viewport_anchor",anchor).put("selected_minute",selectedMinute).put("order_flow",flowLayer).put("profile",profileLayer).put("structure",structureLayer).put("footprint_layer",footprintLayer).put("heatmap_layer",heatmapLayer).put("boll",boll).put("ema",ema).put("vwap",vwap).put("range",range).put("auto_draw_market",autoDrawMarket).put("auto_draw_at",autoDrawAt).put("auto_draw_origin",autoDrawOrigin).put("auto_draw_state",autoDrawState).put("auto_event_markers",autoEventCount)
            .put("scope","Main chart CPU onDraw only, current view lifetime, excludes GPU/compositor/auxiliary panels; not FPS");
    }
    public String renderReport(){
        if(drawCount==0)return "График: нет измерений отрисовки";
        long[] sorted=Arrays.copyOf(drawTimes,drawCount);Arrays.sort(sorted);
        return String.format(Locale.US,"График onDraw: n=%d · p50 %.2f мс · p95 %.2f мс · max %.2f мс (CPU, не FPS)",drawCount,sorted[(drawCount-1)/2]/1e6,sorted[(int)Math.ceil(drawCount*.95)-1]/1e6,sorted[drawCount-1]/1e6);
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        long begin=System.nanoTime();try{drawChart(c);}finally{drawTimes[drawIndex]=Math.max(0,System.nanoTime()-begin);drawIndex=(drawIndex+1)%drawTimes.length;drawCount=Math.min(drawTimes.length,drawCount+1);drawTotal++;}
        publishPanels(snapshot,timeViewport,selectedMinute,getWidth(),dark,chartEvidence);
    }
    public static boolean validatedForecastDisplay(){return false;}
    private void drawChart(Canvas c){
        autoDrawAt=System.currentTimeMillis();autoDrawOrigin=-1;autoDrawState=!scalp?"MODE_OFF":interval!=60?"NOT_M1":!scenarioLayer?"LAYER_OFF":!isLive()?"HISTORY_VIEW":"NO_PANE_OR_DATA";autoDrawMarket=snapshot==null?"":snapshot.market.id;autoEventCount=0;
        displayedPrints=0;chartSpan=0;timeViewport=null;float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;c.drawColor(DesignSystem.surface(dark));
        Engine.View s=snapshot;if(s==null){text(c,"Ожидание данных",10*d,26*d,13*d,soft());return;}
        List<ChartSeries.Candle> source=s.chartCandles;if(source.isEmpty()){text(c,interval<60?"Ожидание реальных сделок":"Ожидание свечей",10*d,26*d,12*d,soft());return;}
        float left=8*d,baseTop=(expanded?20:24)*d,bottom=h-(expanded?36:40)*d;
        long width=interval*1000L,newest=source.get(source.size()-1).t,oldest=source.get(0).t;
        if(anchor!=Long.MAX_VALUE)anchor=ChartViewport.bound(anchor,oldest,newest);
        boolean live=anchor==Long.MAX_VALUE;
        long now=System.currentTimeMillis();boolean fresh=s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())&&s.barsFresh(now);
        ScalpStudy.Result sr=s.scalp;
        // The field cohort has not independently qualified any model. Keep the forecast plot disabled.
        boolean current=validatedForecastDisplay()&&scalp&&interval==60&&live&&scenarioLayer&&fresh&&sr!=null&&sr.available()&&s.scalpJournaled&&sr.historicalPathPassed()&&s.scenarioState==ScenarioGuard.State.CURRENT&&now>=sr.origin&&now-sr.origin<MIN;
        boolean candidate=current&&s.scalpJournaled;
        p.setTextSize(10*d);
        float axis=Math.max(49*d,Math.min(94*d,p.measureText(fmt(source.get(source.size()-1).c))+12*d));
        boolean auto=scalp&&interval==60&&live&&scenarioLayer;
        float oldPane=ChartViewport.scenarioWidth(w-left-axis,d,current),autoPane=autoPaneWidth(w,left,axis,d,live);
        float pane=oldPane+autoPane;boolean panel=oldPane>0;
        final float top=baseTop+(auto?26*d:0);
        AutoScalpDisplay autoDisplay=auto?AutoScalpDisplay.from(s,now,android.os.SystemClock.elapsedRealtime()):null;
        MinuteLab.Result reference=auto&&autoDisplay.forecast==null?AutoScalpDisplay.reference(s,now,android.os.SystemClock.elapsedRealtime()):null;
        float gutter=profileLayer?Math.min(76*d,Math.max(0,(w-axis-left)*.22f)):0;
        float split=w-axis-pane-gutter,priceAxis=split+gutter+autoPane,right=priceAxis+axis;
        if(split<=left||bottom<=top)return;
        ChartViewport.Time tv=new ChartViewport.Time(anchor,oldest,newest,width,visibleBars,left,split);
        timeViewport=tv;long start=tv.start,end=tv.end,span=tv.span;
        List<ChartSeries.Candle> all=source.subList(lowerBound(source,start-width+1),lowerBound(source,end));
        chartFirst=start;chartSpan=span;chartLeft=left;chartRight=split;axisStart=priceAxis;axisWidth=axis;plotTop=top;plotBottom=bottom;
        overlayLabels.clear();
        if(all.isEmpty()){text(c,"В этом окне нет свечей",left,top+18*d,12*d,soft());return;}
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(ChartSeries.Candle b:all){low=Math.min(low,b.l);high=Math.max(high,b.h);}
        if(live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())){low=Math.min(low,s.quote.bid);high=Math.max(high,s.quote.ask);}
        if((boll||ema||vwap||range)&&studySnapshot!=s){
            long at=s.observed==null?now:s.observed.at;
            studies=ChartStudies.calculate(source,width,at);weighted=vwap?ChartStudies.vwap(s.bars,at):Collections.emptyList();studySnapshot=s;
        }
        if(boll||ema||range)for(ChartStudies.Point a:studies)if(a.at>=start&&a.at<end){
            if(boll&&positive(a.lower)&&positive(a.upper)){low=Math.min(low,a.lower);high=Math.max(high,a.upper);}
            if(ema&&positive(a.ema)){low=Math.min(low,a.ema);high=Math.max(high,a.ema);}
            if(range&&positive(a.rangeLow)&&positive(a.rangeHigh)){low=Math.min(low,a.rangeLow);high=Math.max(high,a.rangeHigh);}
        }
        if(vwap)for(ChartStudies.Weighted a:weighted)if(a.at>=start&&a.at<end&&positive(a.value)){low=Math.min(low,a.value);high=Math.max(high,a.value);}
        if(reference!=null){low=Math.min(low,reference.low());high=Math.max(high,reference.high());}
        if(autoDisplay!=null&&autoDisplay.forecast!=null){low=Math.min(low,autoDisplay.forecast.low());high=Math.max(high,autoDisplay.forecast.high());}
        ChartViewport.Price pv=manualPrice==null?ChartViewport.Price.auto(low,high,priceScale):manualPrice;
        lastPrice=pv;final double floor=pv.floor(),extent=pv.extent;
        java.util.function.DoubleFunction<Float> y=v->pv.y(v,top,bottom);
        java.util.function.LongFunction<Float> x=tv::x;
        int grid=DesignSystem.grid(dark),green=DesignSystem.buy(dark),red=DesignSystem.sell(dark),blue=DesignSystem.accent(dark);
        float liveY=live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())?y.apply(s.quote.mid()):Float.NaN;
        for(int i=0;i<=4;i++){
            float yy=top+i*(bottom-top)/4;line(c,left,yy,split,yy,grid,1,false);
            if(!Float.isFinite(liveY)||Math.abs(yy-liveY)>16*d)text(c,fmt(floor+extent*(1-i/4.0)),priceAxis+3*d,yy+4*d,10*d,soft());
        }
        WindowProfile.Result windowProfile=profileLayer?profile(s,tv):null;
        if(gutter>0){line(c,split,top,split,bottom,grid,1,false);text(c,"Объём",split+3*d,top-5*d,9*d,soft());}
        if(windowProfile!=null){
            c.save();c.clipRect(split,top,split+gutter,bottom);
            for(int i=0;i<windowProfile.prices.length;i++){boolean inValue=windowProfile.prices[i]>=windowProfile.val&&windowProfile.prices[i]<=windowProfile.vah;p.setColor(inValue?(dark?0xbb59a6a6:0xaa508080):(dark?0x5059a6a6:0x50508080));float pw=(float)(windowProfile.volumes[i]/windowProfile.max*Math.max(0,gutter-3*d));float yt=y.apply(windowProfile.prices[i]*Math.exp(OrderFlow.LOG_PRICE_STEP/2)),yb=y.apply(windowProfile.prices[i]*Math.exp(-OrderFlow.LOG_PRICE_STEP/2));if(yb>yt)c.drawRect(split+gutter-pw,yt,split+gutter,yb,p);}
            c.restore();
        }
        c.save();c.clipRect(left,top,split,bottom);
        drawStudies(c,tv,pv,top,bottom,d);
        HeatmapModel.Frame heat=heatmapLayer?heatmap(s,tv):null;
        if(heat!=null&&heat.state==HeatmapModel.State.AVAILABLE)drawHeatmap(c,heat,tv,pv,top,bottom,d);
        if(windowProfile!=null){
            level(c,left,split,y.apply(windowProfile.poc),0xffb5a16b,top,bottom);level(c,left,split,y.apply(windowProfile.val),0xff82968c,top,bottom);level(c,left,split,y.apply(windowProfile.vah),0xff82968c,top,bottom);
            overlay(c,"POC "+fmt(windowProfile.poc),left+3*d,y.apply(windowProfile.poc)-3*d,9*d,0xffb5a16b,left,split,top,bottom,d);
            overlay(c,"VAH "+fmt(windowProfile.vah),left+3*d,y.apply(windowProfile.vah)-3*d,9*d,soft(),left,split,top,bottom,d);
            overlay(c,"VAL "+fmt(windowProfile.val),left+3*d,y.apply(windowProfile.val)-3*d,9*d,soft(),left,split,top,bottom,d);
        }
        if(live&&structureLayer&&s.barsFresh(now)){
            if(s.priceActivity!=null&&Double.isFinite(s.priceActivity.vwapTypical))level(c,left,split,y.apply(s.priceActivity.vwapTypical),0xff8e99a5,top,bottom);
            if(s.structure!=null){level(c,left,split,y.apply(s.structure.support),green,top,bottom);level(c,left,split,y.apply(s.structure.resistance),red,top,bottom);level(c,left,split,y.apply(s.structure.previousHigh),0xff906363,top,bottom);level(c,left,split,y.apply(s.structure.previousLow),0xff638e76,top,bottom);if(interval>=60&&s.bars.size()>=30){List<Bar> trend=s.bars.subList(s.bars.size()-30,s.bars.size());double mean=0;for(Bar b:trend)mean+=b.c;mean/=30;line(c,x.apply(trend.get(0).t+MIN),y.apply(mean-14.5*s.structure.trendSlope),x.apply(trend.get(29).t+MIN),y.apply(mean+14.5*s.structure.trendSlope),soft(),1,false);}}
            if(s.retest!=null)level(c,left,split,y.apply(s.retest.level),blue,top,bottom);
            if(s.observed!=null&&s.observed.freshQuote&&s.quote!=null&&s.quote.age(now,android.os.SystemClock.elapsedRealtime())<=2000){
                LivePressure.Liquidity liquidity=LivePressure.liquidity(s.tape,s.market.id,now);
                if(liquidity!=null){
                    for(ChartTape.Level a:new ChartTape.Level[]{liquidity.bid,liquidity.ask}){
                        if(a==null)continue;float yy=y.apply(a.price);if(yy<top||yy>bottom)continue;
                        int color=a.bid?0xff38b7df:0xffdd6e94;
                        float from=Math.max(left,split-(split-left)*.30f);
                        level(c,from,split,yy,color,top,bottom);
                        overlay(c,(a.bid?"L50 bid ":"L50 ask ")+fmt(a.price),from,yy-3*d,9*d,color,left,split,top,bottom,d);
                    }
                }
            }
        }
        // Historical transition markers belong to a historical inspection, not a live forecast.
        ScalpStructure.Result st=!live&&scalp&&structureLayer&&interval==60&&sr!=null?sr.structure:null;
        if(st!=null&&st.balance()&&st.to>start&&st.from<end){float bx=Math.max(left,x.apply(st.from)),ex=Math.min(split,x.apply(st.to)),yt=y.apply(st.high),yb=y.apply(st.low);p.setColor(dark?0x205d92cc:0x205d92cc);c.drawRect(bx,yt,ex,yb,p);line(c,bx,yt,ex,yt,blue,1,true);line(c,bx,yb,ex,yb,blue,1,true);overlay(c,"Баланс",bx+3*d,yt+12*d,10*d,blue,left,split,top,bottom,d);}
        long groupTicks=FootprintModel.groupTicks(s.tape,pv.extent,bottom-top,13*d);lastGroupTicks=groupTicks;
        FootprintModel.Frame footprints=footprintLayer?FootprintModel.capturePro(s.flow,chartEvidence,s.tape,tv,groupTicks):null;
        if(footprints!=null&&footprints.state==FootprintModel.State.AVAILABLE)drawFootprint(c,footprints,tv,pv,top,bottom,d);
        float cw=Math.max(1,Math.min(16*d,(split-left)*width/span*.72f));
        if(footprintLayer)cw=Math.max(1,Math.min(cw,1.5f*d));
        for(ChartSeries.Candle b:all){float xx=x.apply(b.t+width/2),yo=y.apply(b.o),yc=y.apply(b.c);int col=b.c>=b.o?green:red;if(b.conflict)col=DesignSystem.amber(dark);else if(b.partial)col=(col&0x00ffffff)|0x99000000;line(c,xx,y.apply(b.h),xx,y.apply(b.l),col,Math.max(1,d*.7f),false);p.setColor(col);c.drawRect(xx-cw/2,Math.min(yo,yc),xx+cw/2,Math.max(Math.min(yo,yc)+1,Math.max(yo,yc)),p);}
        if(selectedMinute>=start&&selectedMinute<end){
            int selected=lowerBound(source,selectedMinute);
            if(selected<source.size()&&source.get(selected).t==selectedMinute){
                ChartSeries.Candle chosen=source.get(selected);float xx=x.apply(selectedMinute+width/2),yy=y.apply(Double.isFinite(cursorPrice)?cursorPrice:chosen.c);
                p.setColor(0x225689ce);c.drawRect(x.apply(selectedMinute),top,x.apply(selectedMinute+width),bottom,p);
                line(c,xx,top,xx,bottom,soft(),1,true);
                if(yy>=top&&yy<=bottom)line(c,left,yy,split,yy,soft(),1,true);
            }
        }
        if(flowLayer){
            for(int i=s.flow.size()-1;i>=0&&displayedPrints<30;i--){
                OrderFlow.Candle row=s.flow.get(i);if(row.t+MIN<=start||row.t>=end)continue;
                int perMinute=0;for(OrderFlow.Marker m:row.markers){
                    if(m.time<start||m.time>=end||m.time>now||!positive(m.threshold)||!positive(m.notional)||m.notional<m.threshold*printFilter)continue;
                    float xx=x.apply(m.time),yy=y.apply(m.price);if(yy<top||yy>bottom)continue;
                    int col=m.buy?green:red;float r=(float)Math.min(7*d,(2.2+Math.log1p(m.notional/m.threshold)*1.4)*d);
                    p.setColor((col&0xffffff)|0x99000000);c.drawCircle(xx,yy,r,p);
                    p.setColor(col);c.drawCircle(xx,yy,Math.max(1.2f,d),p);
                    overlay(c,compact(m.notional),xx+r+2*d,yy-r,9*d,col,left,split,top,bottom,d);
                    displayedPrints++;if(++perMinute>=2||displayedPrints>=30)break;
                }
            }
        }
        if(scalp&&interval==60&&scenarioLayer&&s.autoScalp!=null)drawScalpEvents(c,s.autoScalp.events,tv,pv,top,bottom,d,now);
        if(st!=null){int labels=0;float lastLabel=Float.POSITIVE_INFINITY;for(int i=st.events.size()-1;i>=0;i--){ScalpStructure.Event ev=st.events.get(i);if(ev.at<start||ev.at>end)continue;float xx=x.apply(ev.at),yy=y.apply(ev.price);if(yy<top||yy>bottom)continue;int col=ev.direction>0?green:red;p.setColor(col);c.drawCircle(xx,yy,2.4f*d,p);if(labels<5&&lastLabel-xx>48*d){float tx=Math.max(left+2*d,Math.min(split-95*d,xx-25*d));float ty=Math.max(top+11*d,Math.min(bottom-3*d,yy+(ev.direction>0?13:-5)*d));if(overlay(c,ev.label,tx,ty,9*d,col,left,split,top,bottom,d)){lastLabel=xx;labels++;}}}}
        if(!live&&structureLayer&&interval>=60){
            int drawn=0;float lastX=Float.POSITIVE_INFINITY;
            for(int i=s.regimeMarkers.size()-1;i>=0&&drawn<5;i--){
                com.enaclee.enaverse.data.RegimeJournal.Marker mark=s.regimeMarkers.get(i);
                if(mark.minutes!=1||mark.confirmedAt<start||mark.confirmedAt>=end||mark.state==RegimeDetector.State.UNKNOWN||mark.state==RegimeDetector.State.ILLQ_OR_DATA_GAP)continue;
                float xx=x.apply(mark.confirmedAt);if(lastX-xx<45*d)continue;
                int col=mark.state==RegimeDetector.State.TREND_UP?green:mark.state==RegimeDetector.State.TREND_DOWN?red:blue;
                line(c,xx,top,xx,top+14*d,col,1,true);if(overlay(c,RegimeDetector.label(mark.state),xx+2*d,top+10*d,9*d,col,left,split,top,bottom,d)){lastX=xx;drawn++;}
            }
        }
        c.restore();
        if(expanded&&selectedMinute>=start&&selectedMinute<end){
            int pos=lowerBound(source,selectedMinute);
            if(pos<source.size()&&source.get(pos).t==selectedMinute)drawCandlePopup(c,source.get(pos),s,tv,top,bottom,d);
        }
        if(footprints!=null){
            String status;
            switch(footprints.state){
                case AVAILABLE:status=(split-left)/visibleBars<52*d?"Приблизь для чисел Bid × Ask":footprints.tickMinutes>0?footprints.groupTicks+" тик/зона · "+footprints.partialMinutes+" неполн.":"Архивные лог-зоны · не точные тики";break;
                case REQUIRES_M1:status="Footprint: выбери M1";break;
                case ZOOM_IN:status="Footprint: приблизь до 30 свечей";break;
                default:status="Footprint: нет наблюдавшихся исполнений";
            }
            // Existing bottom status remains; fit overlay text without touching price labels.
            overlay(c,status,left+2*d,bottom-3*d,9*d,soft(),left,split,top,bottom,d);
        }
        if(profileLayer){String status=windowProfile==null?"Профиль: нет сделок / окно до 120м":"Профиль price×qty · "+windowProfile.observed+"/"+windowProfile.expected+"м · "+windowProfile.partial+" неполн.";overlay(c,status,left+2*d,bottom-16*d,9*d,soft(),left,split,top,bottom,d);}
        if(heat!=null){String status=heat.state==HeatmapModel.State.AVAILABLE?"L50 · "+heat.samples.size()+"/"+heat.observed+" сним. · "+heat.live+" сессия":heat.state==HeatmapModel.State.ZOOM_IN?"L50: окно до 120 минут":"L50: нет сохранённых снимков";overlay(c,status,left+2*d,top+13*d,9*d,soft(),left,split,top,bottom,d);}
        if((heatmapLayer||footprintLayer)&&chartEvidence!=null&&!"OK".equals(chartEvidence.status))overlay(c,"Архив: "+chartEvidence.status,left+2*d,top+27*d,9*d,soft(),left,split,top,bottom,d);
        if(selectedMinute>=start&&selectedMinute<end&&positive(cursorPrice)){
            float cy=y.apply(cursorPrice);
            if(cy>=top&&cy<=bottom&&(!Float.isFinite(liveY)||Math.abs(cy-liveY)>27*d)){
                p.setColor(dark?0xff393939:0xffe4e4e4);c.drawRect(priceAxis,cy-8*d,right,cy+8*d,p);text(c,fmt(cursorPrice),priceAxis+3*d,cy+3*d,9*d,ink());
            }
        }
        if(Float.isFinite(liveY)){
            float yy=Math.max(top+8*d,Math.min(bottom-8*d,liveY));
            if(liveY>=top&&liveY<=bottom)line(c,left,liveY,split,liveY,soft(),1,true);
            boolean countdown=live&&newest<=now&&now<newest+width;
            float hh=countdown?13*d:8*d;
            yy=Math.max(top+hh,Math.min(bottom-hh,yy));
            p.setColor(ink());c.drawRect(priceAxis,yy-hh,right,yy+hh,p);
            int tagInk=dark?Color.BLACK:Color.WHITE;
            text(c,(liveY<top?"↑":liveY>bottom?"↓":"")+fmt(s.quote.mid()),priceAxis+3*d,yy+(countdown?-1:3)*d,10*d,tagInk);
            if(countdown){long sec=(newest+width-now+999)/1000;text(c,String.format(Locale.US,"%02d:%02d",sec/60,sec%60),priceAxis+3*d,yy+10*d,9*d,tagInk);}
        }
        if(panel){
            float x0=right+4*d,x1=w-5*d,pt=top+17*d,pb=bottom-17*d,step=(x1-x0)/5;
            double lo=sr.anchor,hi=sr.anchor;
            for(int j=0;j<ScalpStudy.H;j++){lo=Math.min(lo,sr.low[j]);hi=Math.max(hi,sr.high[j]);}
            for(double[] path:sr.paths)for(double value:path)if(positive(value)){lo=Math.min(lo,value);hi=Math.max(hi,value);}
            ChartViewport.Price scenarioPrice=ChartViewport.Price.auto(lo,hi,1);
            java.util.function.DoubleFunction<Float> sy=v->scenarioPrice.y(v,pt,pb);
            p.setColor(dark?0xff11151b:0xfff4f6f9);c.drawRect(right,top,w,bottom,p);
            line(c,right,top,right,bottom,soft(),1,true);
            text(c,candidate?"Эксп. сценарий":"Ист. аналоги",right+3*d,top-6*d,9*d,candidate?blue:soft());
            text(c,fmt(scenarioPrice.floor()+scenarioPrice.extent),x0,top+11*d,9*d,soft());text(c,fmt(scenarioPrice.floor()),x0,bottom-4*d,9*d,soft());
            c.save();c.clipRect(right,pt,w,pb);
            for(double[] path:sr.paths){float px=x0,py=sy.apply(sr.anchor);for(int j=0;j<ScalpStudy.H;j++){float nx=x0+(j+1)*step,ny=sy.apply(path[j]);line(c,px,py,nx,ny,dark?0x408fa1b8:0x40536580,1,false);px=nx;py=ny;}}
            band.reset();band.moveTo(x0,sy.apply(sr.anchor));for(int j=0;j<ScalpStudy.H;j++)band.lineTo(x0+(j+1)*step,sy.apply(sr.high[j]));for(int j=ScalpStudy.H-1;j>=0;j--)band.lineTo(x0+(j+1)*step,sy.apply(sr.low[j]));band.close();
            p.setColor(candidate?0x40568fdf:0x255e7290);c.drawPath(band,p);
            float px=x0,py=sy.apply(sr.anchor);for(int j=0;j<ScalpStudy.H;j++){float nx=x0+(j+1)*step,ny=sy.apply(sr.median[j]);line(c,px,py,nx,ny,candidate?blue:soft(),1.7f*d,true);px=nx;py=ny;}c.restore();
            text(c,"+5м",w-24*d,bottom+13*d,9*d,soft());
            text(c,candidate?"Эксп. журнал":"Не прогноз",right+3*d,h-9*d,9*d,soft());
        }
        java.text.SimpleDateFormat time=interval<60?secondsClock:clock;
        int ticks=split-left>280*d?4:3;float previousRight=left-10*d;
        for(int i=0;i<ticks;i++){long t=start+span*i/(ticks-1);String label=time.format(new Date(t));p.setTextSize(10*d);float tw=p.measureText(label),xx=Math.max(left,Math.min(split-tw,x.apply(t)-tw/2));if(xx>=previousRight+4*d){text(c,label,xx,bottom+13*d,10*d,soft());previousRight=xx+tw;}}
        text(c,label(interval)+" · "+(live?(fresh?"Сейчас":"Нет свежих данных"):"История")+" · "+all.size()+" свечей",left,h-9*d,10*d,soft());
        String legend=(boll?"BOLL(20,2) ":"")+(ema?"EMA20 ":"")+(vwap?"VWAP≈20м ":"")+(range?"Диапазон 10 свечей":"");
        if(!legend.isEmpty()){
            long wanted=selectedMinute>=start&&selectedMinute<end?selectedMinute:all.get(all.size()-1).t;
            ChartStudies.Point value=null;for(ChartStudies.Point point:studies)if(point.at==wanted){value=point;break;}
            String detail=legend;
            if(value!=null){
                detail=(boll?"BOLL "+(Double.isFinite(value.mean)?fmt(value.mean)+" / "+fmt(value.upper)+" / "+fmt(value.lower):"—")+"  ":"")
                    +(ema?"EMA "+(Double.isFinite(value.ema)?fmt(value.ema):"—")+"  ":"")+(vwap?"VWAP≈20м  ":"")
                    +(range?"RNG "+(Double.isFinite(value.rangeLow)?fmt(value.rangeLow)+"–"+fmt(value.rangeHigh):"—"):"");
            }
            p.setTextSize(9*d);text(c,p.measureText(detail)<split-left?detail:legend,left,top-4*d,9*d,soft());
        }
        if(auto)drawAutoScalp(c,autoDisplay,reference,now,left,split+gutter,priceAxis,top,bottom,d,tv,pv);
        if(validatedForecastDisplay()&&!panel&&scalp&&interval==60&&live&&scenarioLayer){
            String state=current?"Панель: мало места":s.scenarioState==ScenarioGuard.State.CONFLICT||s.scenarioState==ScenarioGuard.State.SESSION_RESET||s.scenarioState==ScenarioGuard.State.SELECTION_CHANGED?"Сценарий снят":s.scenarioState==ScenarioGuard.State.EXPIRED?"Сценарий устарел":"Сценарий недоступен";
            text(c,state,left,top-6*d,10*d,soft());
        }
    }
    private static int eventPriority(ScalpTimeline.Event e){if(!positive(e.price))return -1;switch(e.type){case CONFLICT:return 5;case REVISION:return 4;case PAUSE:case RESUME:return 3;case FLOW:return 2;case LIQUIDITY:return 1;default:return 0;}}
    private void drawScalpEvents(Canvas c,List<ScalpTimeline.Event> events,ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,float d,long now){
        int count=0,labels=0;float lastX=Float.POSITIVE_INFINITY;
        // Newest-first, bounded visual density. Full recorded events remain in candle details.
        for(int i=events.size()-1;i>=0&&count<16;){
            ScalpTimeline.Event e=events.get(i--);
            // Prefer a conflict/revision over liquidity when several events share a capture.
            while(i>=0&&events.get(i).at==e.at){ScalpTimeline.Event other=events.get(i--);if(eventPriority(other)>eventPriority(e))e=other;}
            if(e.at<tv.start||e.at>=tv.end||e.at>now||!positive(e.price))continue;
            float xx=tv.x(e.at),yy=pv.y(e.price,top,bottom);
            if(yy<top+4*d||yy>bottom-4*d||lastX-xx<9*d)continue;
            int color=e.type==ScalpTimeline.Type.CONFLICT||e.type==ScalpTimeline.Type.PAUSE?DesignSystem.amber(dark):e.type==ScalpTimeline.Type.LIQUIDITY?(e.side>0?0xff38b7df:0xffdd6e94):DesignSystem.accent(dark);
            // Diamond distinguishes observed-event mark from circular execution bubbles.
            eventDiamond.reset();eventDiamond.moveTo(xx,yy-3.5f*d);eventDiamond.lineTo(xx+3.5f*d,yy);eventDiamond.lineTo(xx,yy+3.5f*d);eventDiamond.lineTo(xx-3.5f*d,yy);eventDiamond.close();p.setColor(color);c.drawPath(eventDiamond,p);
            if(labels<4&&overlay(c,MarketPresentation.eventLabel(e),xx+5*d,yy-5*d,9*d,color,tv.left,tv.right,top,bottom,d))labels++;
            count++;lastX=xx;autoEventCount=count;
        }
    }
    private float autoPaneWidth(float w,float left,float axis,float d,boolean live){
        return projectionWidth(w-left-axis,d,scalp&&interval==60&&live&&scenarioLayer);
    }
    public static float projectionWidth(float available,float d,boolean active){
        return active&&d>0&&available>=180*d?Math.min(150*d,Math.max(64*d,available*.26f)):0;
    }
    void drawAutoScalp(Canvas c,AutoScalpDisplay display,MinuteLab.Result ref,long now,float left,float start,float end,float top,float bottom,float d,ChartViewport.Time tv,ChartViewport.Price pv){
        if(ref!=null&&(!ref.current(now)||display.forecast!=null))ref=null;
        autoDrawState=display.state;autoDrawOrigin=display.forecast==null?-1:display.forecast.at;
        c.save();c.clipRect(left,0,getWidth(),top);
        text(c,ref==null?"AutoScalp +60с · эксперимент":"M1 · разброс по истории",left,14*d,10*d,ink());
        text(c,display.detail,left,28*d,9*d,soft());c.restore();
        if(end-start<24*d){autoDrawState="NO_PANE";autoDrawOrigin=-1;return;}
        p.setColor(dark?0x405480a0:0x155480a0);c.drawRect(start,top,end,bottom,p);
        line(c,start,top,start,bottom,soft(),1,true);
        if(ref!=null){
            autoDrawState="M1_REFERENCE_"+display.state;
            float yHigh=pv.y(ref.high(),top,bottom),yLow=pv.y(ref.low(),top,bottom);
            c.save();c.clipRect(start,top,end,bottom);
            p.setStyle(Paint.Style.FILL);p.setColor(dark?0x404eb6be:0x30558a96);
            c.drawRect(start+2*d,yHigh,end-2*d,yLow,p);
            line(c,start+2*d,yHigh,end-2*d,yHigh,soft(),1,true);
            line(c,start+2*d,yLow,end-2*d,yLow,soft(),1,true);
            text(c,"История M1",start+3*d,top+12*d,8*d,ink());
            text(c,"до "+Math.max(1,(ref.target-now+999)/1000)+" с",start+3*d,top+23*d,8*d,soft());
            c.restore();text(c,"закрытие",start+3*d,bottom+13*d,8*d,soft());return;
        }
        text(c,"+60с",start+4*d,bottom+13*d,9*d,soft());
        AutoScalp.Forecast f=display.forecast;if(f==null){text(c,"Ожидание",start+4*d,top+14*d,8*d,soft());return;}
        // Endpoint estimate, NOT an invented sequence of future ticks. Future time is expanded.
        float x0=tv.x(f.at),x1=start+(end-start-8*d)*Math.min(1,Math.max(0,(f.target-now)/60000f));
        float y0=pv.y(f.anchor,top,bottom),y1=pv.y(f.center(),top,bottom);
        c.save();c.clipRect(left,top,end,bottom);
        band.reset();band.moveTo(x0,y0);band.lineTo(x1,pv.y(f.high(),top,bottom));band.lineTo(x1,pv.y(f.low(),top,bottom));band.close();
        p.setColor(dark?0x306f9fc9:0x20507090);c.drawPath(band,p);
        int tint=f.guard.supported?DesignSystem.accent(dark):soft();
        line(c,x0,y0,x1,y1,tint,1.6f*d,true);
        // A stable endpoint color distinguishes an actual estimate from the unmarked historical band.
        p.setColor(DesignSystem.accent(dark));c.drawCircle(x1,y1,2.6f*d,p);c.restore();
        if(y1<top||y1>bottom)autoDrawState="ENDPOINT_OUTSIDE_SCALE";
        else if(drawListener!=null&&(f.at!=lastReportedOrigin||!lastReportedMarket.equals(autoDrawMarket))
                &&getLocalVisibleRect(visibleRect)&&visibleRect.contains((int)x1,(int)y1)){
            lastReportedOrigin=f.at;lastReportedMarket=autoDrawMarket;
            drawListener.drawn(autoDrawMarket,f.at);
        }
        text(c,"через "+Math.max(0,(f.target-now+999)/1000)+"с",start+3*d,top+12*d,8*d,soft());
    }
    private void drawStudies(Canvas c,ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,float d){
        if(!boll&&!ema&&!vwap&&!range)return;
        long width=tv.width;int bandColor=dark?0xff76adc7:0xff477d9a;
        ChartStudies.Point prev=null;
        for(ChartStudies.Point a:studies){
            if(a.at<tv.start-width){prev=a;continue;}if(a.at>=tv.end)break;
            if(prev!=null&&a.at-prev.at==width){
                float x0=tv.x(prev.at+width/2),x1=tv.x(a.at+width/2);
                if(boll&&Double.isFinite(prev.upper)&&Double.isFinite(a.upper)){
                    float u0=pv.y(prev.upper,top,bottom),u1=pv.y(a.upper,top,bottom),l0=pv.y(prev.lower,top,bottom),l1=pv.y(a.lower,top,bottom);
                    band.reset();band.moveTo(x0,u0);band.lineTo(x1,u1);band.lineTo(x1,l1);band.lineTo(x0,l0);band.close();p.setColor(0x2076adc7);c.drawPath(band,p);
                    line(c,x0,u0,x1,u1,bandColor,d,false);line(c,x0,l0,x1,l1,bandColor,d,false);line(c,x0,pv.y(prev.mean,top,bottom),x1,pv.y(a.mean,top,bottom),0xffc7a651,d,false);
                }
                if(ema&&Double.isFinite(prev.ema)&&Double.isFinite(a.ema))line(c,x0,pv.y(prev.ema,top,bottom),x1,pv.y(a.ema,top,bottom),0xffb77bd0,d,false);
                if(range&&Double.isFinite(prev.rangeHigh)&&Double.isFinite(a.rangeHigh)){
                    line(c,x0,pv.y(prev.rangeHigh,top,bottom),x1,pv.y(a.rangeHigh,top,bottom),0xffbb8470,d,true);
                    line(c,x0,pv.y(prev.rangeLow,top,bottom),x1,pv.y(a.rangeLow,top,bottom),0xff63a78a,d,true);
                }
            }prev=a;
        }
        if(vwap){ChartStudies.Weighted prior=null;for(ChartStudies.Weighted a:weighted){
            if(a.at>tv.end)break;
            if(prior!=null&&a.at>=tv.start&&a.at-prior.at==MIN)line(c,tv.x(prior.at),pv.y(prior.value,top,bottom),tv.x(a.at),pv.y(a.value,top,bottom),0xffc4a254,d*1.2f,false);
            prior=a;
        }}
    }
    private void drawCandlePopup(Canvas c,ChartSeries.Candle b,Engine.View s,ChartViewport.Time tv,float top,float bottom,float d){
        ArrayList<String> rows=new ArrayList<>();
        rows.add(new java.text.SimpleDateFormat("dd.MM HH:mm:ss",Locale.US).format(new Date(b.t))+(b.conflict?" · конфликт M1":b.partial?" · неполн.":""));
        rows.add("O "+fmt(b.o)+"   H "+fmt(b.h));rows.add("L "+fmt(b.l)+"   C "+fmt(b.c));
        rows.add(String.format(Locale.US,"Изм. %+.2f%% · диапазон %.2f%%",(b.c/b.o-1)*100,(b.h-b.l)/b.o*100));
        if(interval==60){
            Market.Bar bar=null;for(Market.Bar a:s.bars)if(a.t==b.t){bar=a;break;}
            if(bar==null&&s.forming!=null&&s.forming.t==b.t)bar=s.forming;
            if(bar!=null)rows.add("Объём (base) "+compact(bar.v));
            boolean hasFlow=false;
            for(OrderFlow.Candle f:s.flow)if(f.t==b.t){
                rows.add("Buy "+compact(f.buy)+" / Sell "+compact(f.sell));
                rows.add("Δ "+compact(f.delta())+" · "+f.count+" сделок"+(f.aggregatePartial?" · неполн.":""));hasFlow=true;break;
            }
            if(!hasFlow&&chartEvidence!=null)for(com.enaclee.enaverse.data.ChartEvidence.Minute f:chartEvidence.minutes)if(f.t==b.t){
                rows.add("Buy "+compact(f.buy)+" / Sell "+compact(f.sell));rows.add("Δ "+compact(f.buy-f.sell)+(f.aggregatePartial?" · неполн.":" · архив"));hasFlow=true;break;
            }
            if(!hasFlow)rows.add("Исполнения: нет данных");
        }
        if(interval==60&&scalp&&s.autoScalp!=null){for(int i=s.autoScalp.events.size()-1;i>=0;i--){ScalpTimeline.Event e=s.autoScalp.events.get(i);if(e.at>=b.t&&e.at<b.t+MIN){rows.add("AutoScalp: "+MarketPresentation.eventLabel(e));break;}}}
        if(positive(cursorPrice))rows.add("Курсор "+fmt(cursorPrice));
        float size=10*d,lh=13*d;p.setTextSize(size);float boxW=0;for(String line:rows)boxW=Math.max(boxW,p.measureText(line));
        boxW+=12*d;float boxH=rows.size()*lh+8*d;
        if(boxW>tv.right-tv.left||boxH>bottom-top)return;
        float xx=tv.x(b.t+tv.width/2)>(tv.left+tv.right)/2?tv.left+4*d:tv.right-boxW-4*d,yy=top+4*d;
        p.setColor((DesignSystem.background(dark)&0xffffff)|0xf0000000);c.drawRoundRect(xx,yy,xx+boxW,yy+boxH,4*d,4*d,p);
        for(int i=0;i<rows.size();i++)text(c,rows.get(i),xx+6*d,yy+13*d+i*lh,size,ink());
    }
    private Engine.View profileSnapshot;private com.enaclee.enaverse.data.ChartEvidence profileEvidence;
    private long profileStart=Long.MIN_VALUE,profileEnd=Long.MIN_VALUE;private WindowProfile.Result cachedProfile;
    private WindowProfile.Result profile(Engine.View s,ChartViewport.Time tv){
        if(profileSnapshot!=s||profileEvidence!=chartEvidence||profileStart!=tv.start||profileEnd!=tv.end){profileSnapshot=s;profileEvidence=chartEvidence;profileStart=tv.start;profileEnd=tv.end;cachedProfile=WindowProfile.capture(s.flow,chartEvidence,tv);}
        return cachedProfile;
    }
    private ChartTape.Snapshot heatTape;private com.enaclee.enaverse.data.ChartEvidence heatEvidence;private long heatStart=Long.MIN_VALUE,heatEnd=Long.MIN_VALUE;private float heatWidth=-1;private HeatmapModel.Frame cachedHeat;
    private HeatmapModel.Frame heatmap(Engine.View s,ChartViewport.Time tv){
        float width=tv.right-tv.left;
        if(cachedHeat==null||heatTape!=s.tape||heatEvidence!=chartEvidence||heatStart!=tv.start||heatEnd!=tv.end||heatWidth!=width){heatTape=s.tape;heatEvidence=chartEvidence;heatStart=tv.start;heatEnd=tv.end;heatWidth=width;cachedHeat=HeatmapModel.capture(chartEvidence,s.tape,tv);}
        return cachedHeat;
    }
    private void drawHeatmap(Canvas c,HeatmapModel.Frame frame,ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,float d){
        // Narrow timestamp-local glyphs; no assumption of order lifetime between samples.
        float minutePx=tv.x(tv.start+MIN)-tv.left;
        for(HeatmapModel.Sample sample:frame.samples){
            float xx=tv.x(sample.publishedAt),half=sample.live?Math.max(.5f,Math.min(1.5f*d,minutePx/120)):Math.max(.5f,Math.min(2*d,minutePx*.12f));
            for(HeatmapModel.Level level:sample.levels){
                float yy=pv.y(level.price,top,bottom);if(!Float.isFinite(yy)||yy<top||yy>bottom)continue;
                double strength=Math.sqrt(level.quantity/frame.maxQuantity);int alpha=(int)(25+205*strength);int col=strength>.75?(level.bid?0x00b8e3a1:0x00ffc26b):(level.bid?0x00349bc1:0x00ae648a);p.setColor((alpha<<24)|col);
                c.drawRect(xx-half,yy-d/2,xx+half,yy+d/2,p);
            }
        }
    }
    private void drawFootprint(Canvas c,FootprintModel.Frame frame,ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,float d){
        for(FootprintModel.Cell cell:frame.cells){
            float left=tv.x(cell.minute),right=tv.x(cell.minute+MIN),mid=(left+right)/2;
            float yTop=pv.y(cell.high,top,bottom),yBottom=pv.y(cell.low,top,bottom);
            if(yBottom<=top||yTop>=bottom||!Float.isFinite(yTop)||!Float.isFinite(yBottom)||yBottom<=yTop)continue;
            // Do not widen a bin vertically or extend outside its time interval.
            float half=Math.max(0,(right-left)/2-d);
            if(half<=d/2)continue;
            if(cell.sell>0){double strength=Math.sqrt(cell.sell/frame.maxSide);int alpha=(int)(20+(cell.tickBased?95:45)*strength);if(cell.partial)alpha/=2;p.setColor((alpha<<24)|0x00d45e5e);c.drawRect(mid-d/2-(float)((half-d/2)*strength),yTop,mid-d/2,yBottom,p);}
            if(cell.buy>0){double strength=Math.sqrt(cell.buy/frame.maxSide);int alpha=(int)(20+(cell.tickBased?95:45)*strength);if(cell.partial)alpha/=2;p.setColor((alpha<<24)|0x0022a06b);c.drawRect(mid+d/2,yTop,mid+d/2+(float)((half-d/2)*strength),yBottom,p);}
            if(cell.buyImbalance)line(c,mid+half,yTop,mid+half,yBottom,0xff7be5ab,Math.max(1,d),false);
            if(cell.sellImbalance)line(c,mid-half,yTop,mid-half,yBottom,0xffff9a9a,Math.max(1,d),false);
            if(yBottom-yTop>=12*d&&half>=23*d&&yTop>=top&&yBottom<=bottom){
                p.setTextSize(9*d);float baseline=(yTop+yBottom)/2+3*d;
                String sell=compact(cell.sell),buy=compact(cell.buy);
                float sw=p.measureText(sell),bw=p.measureText(buy);
                if(cell.sell>0&&sw<half-2*d)text(c,sell,mid-d-sw,baseline,9*d,ink());
                if(cell.buy>0&&bw<half-2*d)text(c,buy,mid+d,baseline,9*d,ink());
            }
        }
    }
    private static String compact(double n){if(n<0)return "−"+compact(-n);return n>=1000000?String.format(Locale.US,"%.1fM",n/1000000):n>=1000?String.format(Locale.US,"%.1fk",n/1000):String.format(Locale.US,"%.2f",n);}
    private void level(Canvas c,float left,float right,float y,int color,float top,float bottom){if(Float.isFinite(y)&&y>=top&&y<=bottom)line(c,left,y,right,y,color,1,true);}
}
