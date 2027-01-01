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
    private final Path band=new Path();
    private final java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",Locale.US),secondsClock=new java.text.SimpleDateFormat("HH:mm:ss",Locale.US);
    private final java.text.DecimalFormat large=new java.text.DecimalFormat("0.00",java.text.DecimalFormatSymbols.getInstance(Locale.US)),small=new java.text.DecimalFormat("0.0000",java.text.DecimalFormatSymbols.getInstance(Locale.US)),tiny=new java.text.DecimalFormat("0.000000",java.text.DecimalFormatSymbols.getInstance(Locale.US));
    private Engine.View snapshot,pendingSnapshot;private boolean pendingUpdate=false,dark=true,scalp=false,flowLayer=true,profileLayer=false,structureLayer=true,scenarioLayer=true,gestureActive=false;
    private boolean footprintLayer=false,heatmapLayer=false;private long lastGroupTicks;
    private com.enaclee.enaverse.data.ChartEvidence chartEvidence,pendingEvidence;
    private long selectedMinute=-1,selectedPrintAt=-1,chartFirst=0,chartSpan=0,anchor=Long.MAX_VALUE;
    public interface DrawListener {void drawn(String market,long origin);}
    private DrawListener drawListener;
    private long lastReportedOrigin=-1;
    private String lastReportedMarket="";
    private final Rect visibleRect=new Rect();
    public void onDrawn(DrawListener listener){drawListener=listener;}
    private long autoDrawAt=-1,autoDrawOrigin=-1;private String autoDrawState="NOT_DRAWN",autoDrawMarket="";private int autoEventCount;
    private int interval=60;private double visibleBars=55,priceScale=1;private boolean expanded;private int displayedPrints;
    private CandleFlow.Frame volume;
    private int large2,large5,shownFills,shownLabels;
    private ExecutionMap.Frame prints;
    private List<OrderFlow.Candle> drawnFlow=Collections.emptyList();
    private final Map<RectF,ExecutionMap.Point> amountHits=new LinkedHashMap<>();
    private java.util.function.Consumer<String> printListener;
    private String pendingDetail;
    private final Runnable openPrint=()->{
        String detail=pendingDetail;pendingDetail=null;
        if(detail!=null&&isAttachedToWindow()&&printListener!=null)printListener.accept(detail);
    };
    public void onPrint(java.util.function.Consumer<String> listener){printListener=listener;}
    private void cancelPrint(){removeCallbacks(openPrint);pendingDetail=null;}
    private void resetPrintSelection(){
        cancelPrint();clearPrintMap();
        if(selectedPrintAt>=0){selectedPrintAt=-1;cursorPrice=Double.NaN;}
    }
    private void clearPrintMap(){
        prints=null;amountHits.clear();drawnFlow=Collections.emptyList();
        displayedPrints=large2=large5=shownFills=shownLabels=0;
    }
    private float volumeTop,volumeBottom;
    private boolean volumeDrag;
    private ChartLevels levels;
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
    private final float pinchSlop;
    private float pinchSpanX,pinchSpanY;
    private boolean pinchStarted;
    private final GestureDetector taps;
    public MarketChart(Context c){super(c);setClickable(true);setContentDescription("График: два пальца — масштаб времени, шкала справа — масштаб цены, двойное касание — сброс");
        pinchSlop=2f*ViewConfiguration.get(c).getScaledTouchSlop();
        taps=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){moved=true;resetViewport();selectionChanged.run();return true;}
            @Override public void onLongPress(MotionEvent e){if(gestureActive&&plotDrag&&!moved&&!scaled){inspectDrag=true;moved=true;inspect(e.getX(),e.getY());}}
        });
    }
    /** ScaleGestureDetector can wait for a 32 mm span on tablets, then discard
     * the displacement that got there. Measure from pointer-down instead and
     * apply the first significant change once, including on a compact chart. */
    private void pinch(MotionEvent event){
        if(!plotDrag)return;
        int action=event.getActionMasked(),count=event.getPointerCount();
        int lifted=action==MotionEvent.ACTION_POINTER_UP?event.getActionIndex():-1;
        int active=count-(lifted>=0?1:0);
        if(active<2)return;
        float fx=0,fy=0;
        for(int i=0;i<count;i++)if(i!=lifted){fx+=event.getX(i);fy+=event.getY(i);}
        fx/=active;fy/=active;
        // Twice the mean deviation equals the finger separation for two fingers.
        float x=0,y=0;
        for(int i=0;i<count;i++)if(i!=lifted){
            x+=Math.abs(event.getX(i)-fx);y+=Math.abs(event.getY(i)-fy);
        }
        x*=2f/active;y*=2f/active;
        if(action!=MotionEvent.ACTION_MOVE){
            // Rebase when a finger joins or leaves, without changing either axis.
            pinchStarted=false;pinchSpanX=x;pinchSpanY=y;return;
        }
        float px=pinchSpanX,py=pinchSpanY;
        if(!pinchStarted&&Math.abs(Math.hypot(x,y)-Math.hypot(px,py))<=pinchSlop)return;
        pinchStarted=true;pinchSpanX=x;pinchSpanY=y;
        float dx=Math.abs(x-px),dy=Math.abs(y-py);
        if(Math.min(px,x)>pinchSlop&&dx>=dy*.55f)zoomAt(x/px,fx);
        if(!volumeDrag&&Math.min(py,y)>pinchSlop&&dy>dx*1.25f)scalePrice(py/y,fy);
    }
    public void expanded(boolean enabled){expanded=enabled;postInvalidateOnAnimation();}
    public int displayedPrints(){return displayedPrints;}
    public void indicators(boolean b,boolean e,boolean v,boolean r){if(boll==b&&ema==e&&vwap==v&&range==r)return;boll=b;ema=e;vwap=v;range=r;studySnapshot=null;postInvalidateOnAnimation();}
    public void printFilter(int n){
        int next=Math.max(1,Math.min(5,n));
        if(printFilter==next)return;
        resetPrintSelection();printFilter=next;postInvalidateOnAnimation();
    }
    public double cursorPrice(){return cursorPrice;}
    public void interval(int sec){if(interval!=sec){interval=sec;resetViewport();}}
    public int interval(){return interval;}
    public void mode(boolean enabled){if(scalp!=enabled){scalp=enabled;postInvalidateOnAnimation();}}
    public boolean isScalpMode(){return scalp;}
    public void layers(boolean flow,boolean profile,boolean structure,boolean scenario){
        if(flowLayer&&!flow)resetPrintSelection();
        flowLayer=flow;profileLayer=profile;structureLayer=structure;scenarioLayer=scenario;postInvalidateOnAnimation();
    }
    public long footprintGroupTicks(){return lastGroupTicks;}
    public void footprint(boolean enabled){if(enabled&&!footprintLayer&&interval==60)visibleBars=Math.min(visibleBars,getWidth()>getHeight()&&getHeight()>0?8:4);footprintLayer=enabled;postInvalidateOnAnimation();}
    public void heatmap(boolean enabled){heatmapLayer=enabled;postInvalidateOnAnimation();}
    public void resetViewport(){cancelPrint();clearPrintMap();anchor=Long.MAX_VALUE;selectedMinute=selectedPrintAt=-1;cursorPrice=Double.NaN;visibleBars=footprintLayer?(getWidth()>getHeight()?8:4):(getWidth()>getHeight()?70:40);priceScale=1;manualPrice=lastPrice=null;timeViewport=null;postInvalidateOnAnimation();}
    public void live(){anchor=Long.MAX_VALUE;selectedMinute=selectedPrintAt=-1;cursorPrice=Double.NaN;priceScale=1;manualPrice=lastPrice=null;postInvalidateOnAnimation();selectionChanged.run();}
    public void zoom(float factor){zoomAt(factor,chartRight);}
    private void zoomAt(float factor,float focus){
        if(!Float.isFinite(factor)||factor<=0)return;double next=ChartViewport.bars(visibleBars/factor);
        if(next==visibleBars)return;
        if(timeViewport!=null&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
            List<ChartSeries.Candle> a=snapshot.chartCandles;
            // Only scrolling should take the user away from the live candle.
            if(!isLive())anchor=timeViewport.zoomAnchor(next,focus,a.get(0).t,a.get(a.size()-1).t);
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
    public void restoreViewport(long at,int bars,long selection){anchor=at;visibleBars=ChartViewport.bars(bars);selectedMinute=selection;selectedPrintAt=-1;postInvalidateOnAnimation();}
    public static String label(int sec){return sec<60?sec+"с":sec<3600?sec/60+"м":sec/3600+"ч";}
    /** Detach ephemeral data without losing the user's time window or manual scale on resume. */
    public void releaseSnapshot(){
        cancelPrint();clearPrintMap();
        pendingUpdate=false;pendingSnapshot=null;pendingEvidence=null;
        snapshot=null;chartEvidence=null;studySnapshot=null;
        studies=Collections.emptyList();weighted=Collections.emptyList();
        profileSnapshot=null;profileEvidence=null;cachedProfile=null;
        heatTape=null;heatEvidence=null;cachedHeat=null;
        volume=null;levels=null;
        gestureActive=false;inspectDrag=false;lastPrice=null;timeViewport=null;
        publishPanels(null,null,-1,getWidth(),dark,null);
        postInvalidateOnAnimation();
    }
    public void update(Engine.View s,boolean d){update(s,d,null);}
    public void update(Engine.View s,boolean d,com.enaclee.enaverse.data.ChartEvidence evidence){
        if(evidence!=null&&(s==null||!s.market.id.equals(evidence.market)))evidence=null;
        // Freeze a pending tap and history inspection on their drawn frame. Pinching
        // a live chart can keep consuming snapshots because its right edge is fixed.
        dark=d;if(gestureActive&&!(scaled&&isLive())&&s!=null&&snapshot!=null&&snapshot.market.id.equals(s.market.id)){pendingSnapshot=s;pendingEvidence=evidence;pendingUpdate=true;return;}
        pendingUpdate=false;pendingSnapshot=null;pendingEvidence=null;
        if(snapshot!=null&&(s==null||!snapshot.market.id.equals(s.market.id))){resetViewport();publishPanels(null,null,-1,getWidth(),dark,null);}
        snapshot=s;chartEvidence=evidence;postInvalidateOnAnimation();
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
        float split=w-axis-autoPaneWidth(w,left,axis,d,anchor==Long.MAX_VALUE);
        if(split<=left)return;
        long oldest=rows.get(0).t,newest=rows.get(rows.size()-1).t;
        ChartViewport.Time t=new ChartViewport.Time(anchor,oldest,newest,interval*1000L,visibleBars,left,split);
        publishPanels(s,t,selectedMinute,getWidth(),dark,chartEvidence);
    }
    public void onSelection(Runnable r){selectionChanged=r;}
    public long selectedMinute(){return selectedMinute;}
    private void finishGesture(){gestureActive=false;inspectDrag=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);if(pendingUpdate){snapshot=pendingSnapshot;chartEvidence=pendingEvidence;pendingSnapshot=null;pendingEvidence=null;pendingUpdate=false;}postInvalidateOnAnimation();selectionChanged.run();}
    @Override public boolean onTouchEvent(MotionEvent ev){
        int action=ev.getActionMasked();if(action==MotionEvent.ACTION_DOWN){cancelPrint();gestureActive=true;downX=lastX=ev.getX();downY=lastY=ev.getY();moved=scaled=inspectDrag=false;axisDrag=downX>=axisStart&&downX<=axisStart+axisWidth&&axisStart>0;volumeDrag=volume!=null&&downY>=volumeTop&&downY<volumeBottom;plotDrag=downX>=chartLeft&&downX<chartRight&&((downY>=plotTop&&downY<=plotBottom)||volumeDrag);if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
        taps.onTouchEvent(ev);
        switch(action){
            case MotionEvent.ACTION_DOWN:return true;
            case MotionEvent.ACTION_POINTER_DOWN:
                scaled=moved=true;inspectDrag=false;
                pinch(ev);
                if(isLive()&&pendingUpdate)update(pendingSnapshot,dark,pendingEvidence);
                return true;
            case MotionEvent.ACTION_POINTER_UP:pinch(ev);return true;
            case MotionEvent.ACTION_MOVE:
                if(scaled&&ev.getPointerCount()>1){pinch(ev);return true;}
                if(inspectDrag&&!scaled&&ev.getPointerCount()==1){inspect(ev.getX(),ev.getY());return true;}
                if(!scaled&&ev.getPointerCount()==1&&chartSpan>0&&snapshot!=null&&!snapshot.chartCandles.isEmpty()){
                    float x=ev.getX(),y=ev.getY(),dx=x-lastX,dy=y-lastY;
                    if(!moved&&Math.hypot(x-downX,y-downY)>ViewConfiguration.get(getContext()).getScaledTouchSlop())moved=true;
                    if(moved){
                        if(axisDrag)scalePrice(Math.exp(dy/Math.max(1,plotBottom-plotTop)*2),(plotTop+plotBottom)/2);
                        else if(plotDrag&&Math.abs(x-downX)>=Math.abs(y-downY)*.65f&&timeViewport!=null){
                            List<ChartSeries.Candle> a=snapshot.chartCandles;long oldest=a.get(0).t,newest=a.get(a.size()-1).t;
                            anchor=timeViewport.panAnchor(dx,oldest,newest);
                            timeViewport=new ChartViewport.Time(anchor,oldest,newest,timeViewport.width,visibleBars,timeViewport.left,timeViewport.right);
                            postInvalidateOnAnimation();
                        }else if(plotDrag&&!volumeDrag&&lastPrice!=null){
                            manualPrice=(manualPrice==null?lastPrice:manualPrice).pan(dy,plotTop,plotBottom);priceScale=1;postInvalidateOnAnimation();
                        }
                    }lastX=x;lastY=y;
                }return true;
            case MotionEvent.ACTION_UP:
                if(!moved&&!scaled&&!isLive()&&downX>getWidth()*.52f&&downY<29*getResources().getDisplayMetrics().density){
                    live();performClick();finishGesture();return true;
                }
                if(!moved&&!scaled&&plotDrag&&chartSpan>0&&snapshot!=null&&ev.getX()>=chartLeft&&ev.getX()<=chartRight){
                    if(!volumeDrag)selectPrint(ev.getX(),ev.getY());
                    if(pendingDetail==null)inspect(ev.getX(),ev.getY());
                    performClick();
                }finishGesture();return true;
            case MotionEvent.ACTION_CANCEL:finishGesture();return true;
            default:return true;
        }
    }
    private void inspect(float x,float y){
        if(snapshot==null||timeViewport==null||lastPrice==null)return;
        selectedPrintAt=-1;
        long key=timeViewport.bucket(Math.max(chartLeft,Math.min(chartRight-.01f,x)));int pos=lowerBound(snapshot.chartCandles,key);
        selectedMinute=pos<snapshot.chartCandles.size()&&snapshot.chartCandles.get(pos).t==key?key:-1;
        cursorPrice=volumeDrag?Double.NaN:lastPrice.value(Math.max(plotTop,Math.min(plotBottom,y)),plotTop,plotBottom);postInvalidateOnAnimation();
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
            .put("volume_top_px",volume==null?org.json.JSONObject.NULL:volumeTop)
            .put("volume_bottom_px",volume==null?org.json.JSONObject.NULL:volumeBottom)
            .put("volume_columns",volume==null?0:volume.columns.length-volume.missing)
            .put("volume_missing",volume==null?0:volume.missing)
            .put("volume_partial",volume==null?0:volume.partial)
            .put("volume_units","USDT regular taker notional").put("large_filter",printFilter)
            .put("displayed_prints",displayedPrints).put("displayed_at_least_2x",large2).put("displayed_at_least_5x",large5)
            .put("large_visible_groups",displayedPrints).put("large_visible_fills",shownFills)
            .put("large_visible_labels",shownLabels).put("large_groups_in_window",prints==null?0:prints.groups)
            .put("large_fills_in_window",prints==null?0:prints.trades).put("large_dropped_in_minutes",prints==null?0:prints.dropped)
            .put("large_sum_usdt",prints==null?0:prints.sum)
            .put("large_detailed",prints!=null&&prints.detailed)
            .put("large_policy","regular > prior P99, К below 5x / К+ at least 5x, no identity")
            .put("support_m1",levels!=null&&positive(levels.support)?levels.support:org.json.JSONObject.NULL)
            .put("resistance_m1",levels!=null&&positive(levels.resistance)?levels.resistance:org.json.JSONObject.NULL)
            .put("range_floor_30m",levels!=null&&levels.floor30&&positive(levels.support))
            .put("range_ceiling_30m",levels!=null&&levels.ceiling30&&positive(levels.resistance))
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
        clearPrintMap();levels=null;volume=null;chartSpan=0;timeViewport=null;float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;c.drawColor(DesignSystem.surface(dark));
        Engine.View s=snapshot;if(s==null){text(c,"Ожидание данных",10*d,26*d,13*d,soft());return;}
        List<ChartSeries.Candle> source=s.chartCandles;if(source.isEmpty()){text(c,interval<60?"Ожидание реальных сделок":"Ожидание свечей",10*d,26*d,12*d,soft());return;}
        float left=8*d;
        long width=interval*1000L,newest=source.get(source.size()-1).t,oldest=source.get(0).t;
        if(anchor!=Long.MAX_VALUE)anchor=ChartViewport.bound(anchor,oldest,newest);
        boolean live=anchor==Long.MAX_VALUE;
        long now=System.currentTimeMillis();boolean fresh=s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())&&s.barsFresh(now);
        ScalpStudy.Result sr=s.scalp;
        p.setTextSize(10*d);
        float axis=Math.max(49*d,Math.min(94*d,p.measureText(fmt(source.get(source.size()-1).c))+12*d));
        boolean auto=scalp&&interval==60&&live&&scenarioLayer;
        float autoPane=autoPaneWidth(w,left,axis,d,live);
        boolean showLevels=live&&structureLayer&&interval==60;
        boolean legendEnabled=boll||ema||vwap||range;
        float header=(auto?38:live?4:24)*d;
        if(!live){
            fit(c,"История",left,w*.46f,header-7*d,12*d,soft());
            String back="К рынку →";p.setTextSize(12*d);
            text(c,back,w-left-p.measureText(back),header-7*d,12*d,ink());
        }
        final float top=header+(showLevels?15*d:0)+(legendEnabled?15*d:0)+6*d;
        // The time mapping is independent of every volume option. Profile is a separate
        // price histogram below the shared time axis and the taker volume strip.
        float space=h-top-16*d;
        float profileHeight=profileLayer&&space>=125*d?Math.min(58*d,space*.24f):0;
        float flowHeight=space>=60*d?Math.min(80*d,space*.26f):0;
        final float bottom=h-16*d-flowHeight-profileHeight;
        volumeTop=bottom+16*d;volumeBottom=volumeTop+flowHeight;
        AutoScalpDisplay autoDisplay=auto?AutoScalpDisplay.from(s,now,android.os.SystemClock.elapsedRealtime()):null;
        MinuteLab.Result reference=auto&&autoDisplay.forecast==null?AutoScalpDisplay.reference(s,now,android.os.SystemClock.elapsedRealtime()):null;
        float split=w-axis-autoPane,priceAxis=w-axis,right=w;
        if(split<=left||bottom<=top)return;
        ChartViewport.Time tv=new ChartViewport.Time(anchor,oldest,newest,width,visibleBars,left,split);
        timeViewport=tv;long start=tv.start,end=tv.end,span=tv.span;
        List<ChartSeries.Candle> all=source.subList(lowerBound(source,start-width+1),lowerBound(source,end));
        chartFirst=start;chartSpan=span;chartLeft=left;chartRight=split;axisStart=priceAxis;axisWidth=axis;plotTop=top;plotBottom=bottom;
        overlayLabels.clear();
        if(all.isEmpty()){text(c,"В этом окне нет свечей",left,top+18*d,12*d,soft());return;}
        if(flowHeight>0)volume=CandleFlow.capture(all,width,s.flow,chartEvidence);
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        for(ChartSeries.Candle b:all){low=Math.min(low,b.l);high=Math.max(high,b.h);}
        if(live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())){low=Math.min(low,s.quote.bid);high=Math.max(high,s.quote.ask);}
        // A public fill can arrive before the next kline. Include its real level
        // on the automatic axis without extending the OHLC or the manual scale.
        if(flowLayer&&manualPrice==null&&live&&newest<=now&&now<end){
            for(OrderFlow.Candle row:s.flow){
                if(row.t+MIN<=newest||row.t>=end)continue;
                for(OrderFlow.Marker m:row.markers){
                    if(m.time<newest||!ExecutionMap.eligible(m,printFilter,now))continue;
                    low=Math.min(low,m.price);high=Math.max(high,m.price);
                }
            }
        }
        if((boll||ema||vwap||range)&&studySnapshot!=s){
            long at=s.observed==null?now:s.observed.at;
            studies=ChartStudies.calculate(source,width,at);weighted=vwap?ChartStudies.vwap(s.bars,at,s.disputedBars):Collections.emptyList();studySnapshot=s;
        }
        if(boll||ema||range)for(ChartStudies.Point a:studies)if(a.at>=start&&a.at<end){
            if(boll&&positive(a.lower)&&positive(a.upper)){low=Math.min(low,a.lower);high=Math.max(high,a.upper);}
            if(ema&&positive(a.ema)){low=Math.min(low,a.ema);high=Math.max(high,a.ema);}
            if(range&&positive(a.rangeLow)&&positive(a.rangeHigh)){low=Math.min(low,a.rangeLow);high=Math.max(high,a.rangeHigh);}
        }
        if(vwap)for(ChartStudies.Weighted a:weighted)if(a.at>=start&&a.at<end&&positive(a.value)){low=Math.min(low,a.value);high=Math.max(high,a.value);}
        if(reference!=null){low=Math.min(low,reference.low());high=Math.max(high,reference.high());}
        if(autoDisplay!=null&&autoDisplay.forecast!=null){low=Math.min(low,autoDisplay.forecast.low());high=Math.max(high,autoDisplay.forecast.high());}
        if(live&&structureLayer&&fresh){
            levels=ChartLevels.confirmed(s,now);
            if(levels!=null){
                // Avoid compressing the candles to fit a distant pivot. Off-scale values
                // remain visible in the header, never clamped to false price positions.
                double pad=(high-low)*.25;
                if(positive(levels.support)&&levels.support>=low-pad)low=Math.min(low,levels.support);
                if(positive(levels.resistance)&&levels.resistance<=high+pad)high=Math.max(high,levels.resistance);
            }
        }
        ChartViewport.Price pv=manualPrice==null?ChartViewport.Price.auto(low,high,priceScale):manualPrice;
        lastPrice=pv;final double floor=pv.floor(),extent=pv.extent;
        java.util.function.DoubleFunction<Float> y=v->pv.y(v,top,bottom);
        java.util.function.LongFunction<Float> x=tv::x;
        int grid=DesignSystem.grid(dark),green=DesignSystem.buy(dark),red=DesignSystem.sell(dark),blue=DesignSystem.accent(dark);
        float liveY=live&&s.quote!=null&&s.quote.fresh(now,android.os.SystemClock.elapsedRealtime())?y.apply(s.quote.mid()):Float.NaN;
        int gridRows=Math.max(1,Math.min(4,(int)((bottom-top)/(24*d))));
        for(int i=0;i<=gridRows;i++){
            float yy=top+i*(bottom-top)/gridRows;line(c,left,yy,split,yy,grid,1,false);
            if(!Float.isFinite(liveY)||Math.abs(yy-liveY)>20*d)text(c,fmt(floor+extent*(1-i/(double)gridRows)),priceAxis+3*d,yy+4*d,10*d,soft());
        }
        if(showLevels)drawLevelsHeader(c,levels,left,w-left,header+11*d,d);
        c.save();c.clipRect(left,top,split,bottom);
        drawStudies(c,tv,pv,top,bottom,d);
        HeatmapModel.Frame heat=heatmapLayer?heatmap(s,tv):null;
        if(heat!=null&&heat.state==HeatmapModel.State.AVAILABLE)drawHeatmap(c,heat,tv,pv,top,bottom,d);
        if(levels!=null){
            drawLevel(c,tv,pv,levels.support,levels.supportFrom,top,bottom,d,true);
            drawLevel(c,tv,pv,levels.resistance,levels.resistanceFrom,top,bottom,d,false);
        }
        // Historical transition markers belong to a historical inspection, not a live forecast.
        ScalpStructure.Result st=!live&&scalp&&structureLayer&&interval==60&&sr!=null?sr.structure:null;
        if(st!=null&&st.balance()&&st.to>start&&st.from<end){float bx=Math.max(left,x.apply(st.from)),ex=Math.min(split,x.apply(st.to)),yt=y.apply(st.high),yb=y.apply(st.low);p.setColor(dark?0x20ffffff:0x20292929);c.drawRect(bx,yt,ex,yb,p);line(c,bx,yt,ex,yt,blue,1,true);line(c,bx,yb,ex,yb,blue,1,true);overlay(c,"Баланс",bx+3*d,yt+12*d,10*d,blue,left,split,top,bottom,d);}
        long groupTicks=FootprintModel.groupTicks(s.tape,pv.extent,bottom-top,13*d);lastGroupTicks=groupTicks;
        FootprintModel.Frame footprints=footprintLayer?FootprintModel.capturePro(s.flow,chartEvidence,s.tape,tv,groupTicks):null;
        if(footprints!=null&&footprints.state==FootprintModel.State.AVAILABLE)drawFootprint(c,footprints,tv,pv,top,bottom,d);
        if((split-left)*width/span>=42*d)for(ChartSeries.Candle bar:all){
            float edge=x.apply(bar.t);line(c,edge,top,edge,bottom,DesignSystem.grid(dark),1,false);
        }
        if(selectedMinute>=start&&selectedMinute<end){
            int selected=lowerBound(source,selectedMinute);
            if(selected<source.size()&&source.get(selected).t==selectedMinute){
                ChartSeries.Candle chosen=source.get(selected);
                float xx=x.apply(selectedPrintAt>=0?selectedPrintAt:selectedMinute+width/2),yy=y.apply(Double.isFinite(cursorPrice)?cursorPrice:chosen.c);
                p.setColor(dark?0x22ffffff:0x18181818);c.drawRect(x.apply(selectedMinute),top,x.apply(selectedMinute+width),bottom,p);
                line(c,xx,top,xx,bottom,soft(),1,true);
                if(yy>=top&&yy<=bottom)line(c,left,yy,split,yy,soft(),1,true);
            }
        }

        float cw=Math.max(1,Math.min(16*d,(split-left)*width/span*.72f));
        if(footprintLayer)cw=Math.max(1,Math.min(cw,1.5f*d));
        for(ChartSeries.Candle b:all){
            float xx=x.apply(b.t+width/2),yo=y.apply(b.o),yc=y.apply(b.c);
            drawPriceBar(c,xx,y.apply(b.h),y.apply(b.l),yo,yc,cw,d,b.partial,b.conflict);
            if(flowLayer){
                float half=cw/2+Math.min(3*d,cw*.25f);
                overlayLabels.add(new RectF(xx-half,Math.min(yo,yc)-2*d,xx+half,Math.max(yo,yc)+2*d));
                overlayLabels.add(new RectF(xx-d,y.apply(b.h)-d,xx+d,y.apply(b.l)+d));
            }
        }
        // Conflicts and revisions are retained in the journal and candle details.
        // Execution symbols on live candles are exclusively real large trades.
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
        if(heat!=null){String status=heat.state==HeatmapModel.State.AVAILABLE?"L50 · "+heat.samples.size()+"/"+heat.observed+" сним. · "+heat.live+" сессия":heat.state==HeatmapModel.State.ZOOM_IN?"L50: окно до 120 минут":"L50: нет сохранённых снимков";overlay(c,status,left+2*d,top+13*d,9*d,soft(),left,split,top,bottom,d);}
        if((heatmapLayer||footprintLayer)&&chartEvidence!=null&&!"OK".equals(chartEvidence.status))overlay(c,"Архив: "+chartEvidence.status,left+2*d,top+27*d,9*d,soft(),left,split,top,bottom,d);
        if(selectedMinute>=start&&selectedMinute<end&&positive(cursorPrice)){
            float cy=y.apply(cursorPrice);
            if(cy>=top&&cy<=bottom&&(!Float.isFinite(liveY)||Math.abs(cy-liveY)>27*d)){
                String label=selectedPrintAt>=0?ExecutionMap.value(cursorPrice):fmt(cursorPrice);
                p.setTextSize(9*d);
                float size=9*d*Math.min(1,(right-priceAxis-5*d)/Math.max(1,p.measureText(label)));
                p.setColor(dark?0xff393939:0xffe4e4e4);c.drawRect(priceAxis,cy-8*d,right,cy+8*d,p);text(c,label,priceAxis+3*d,cy+3*d,size,ink());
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
        if(flowLayer){
            c.save();c.clipRect(left,top,split,bottom);
            drawPrints(c,s,all,tv,pv,top,bottom,d,now);
            c.restore();
        }
        java.text.SimpleDateFormat time=interval<60?secondsClock:clock;
        int ticks=Math.min(all.size(),split-left>280*d?5:3);
        float previousRight=left-10*d;
        for(int i=0;i<ticks;i++){
            ChartSeries.Candle bar=all.get(Math.round(i*(all.size()-1f)/Math.max(1,ticks-1)));
            String label=time.format(new Date(bar.t));p.setTextSize(10*d);
            float tw=p.measureText(label),xx=Math.max(left,Math.min(split-tw,x.apply(bar.t+width/2)-tw/2));
            if(xx>=previousRight+4*d){text(c,label,xx,bottom+13*d,10*d,soft());previousRight=xx+tw;}
        }
        if(volume!=null)drawVolume(c,volume,all,tv,volumeTop,volumeBottom,w-left,d,live?(fresh?"":"Нет свежих данных"):"История");
        if(profileHeight>0)drawPriceProfile(c,profile(s,tv),left,w-left,volumeBottom,h,d);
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
            p.setTextSize(9*d);fit(c,p.measureText(detail)<w-left*2?detail:legend,left,w-left,top-7*d,9*d,soft());
        }
        if(expanded&&selectedMinute>=start&&selectedMinute<end){
            int pos=lowerBound(source,selectedMinute);
            if(pos<source.size()&&source.get(pos).t==selectedMinute)drawCandlePopup(c,source.get(pos),s,tv,top,bottom,d);
        }
        if(auto)drawAutoScalp(c,autoDisplay,reference,now,left,split,priceAxis,top,bottom,d,tv,pv);
    }
    private void fit(Canvas c,String label,float left,float right,float baseline,float size,int color){
        if(right<=left)return;
        p.setTextSize(size);
        float width=right-left;
        if(p.measureText(label)>width){
            int n=p.breakText(label,true,Math.max(0,width-p.measureText("…")),null);
            if(n<=0)return;
            label=label.substring(0,n)+"…";
        }
        text(c,label,left,baseline,size,color);
    }

    private void outline(Canvas c,float l,float t,float r,float b,int color,float width){
        if(r<=l||b<=t)return;
        float stroke=Math.min(width,Math.min(r-l,b-t)/2),inset=stroke/2;
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(stroke);p.setColor(color);
        c.drawRect(l+inset,t+inset,r-inset,b-inset,p);p.setStyle(Paint.Style.FILL);
    }

    private void drawLevelsHeader(Canvas c,ChartLevels v,float left,float right,float baseline,float d){
        if(v==null){
            fit(c,"Уровни M1 · ждём свежую цену и закрытые свечи",left,right,baseline,10*d,soft());
            return;
        }
        float mid=(left+right)/2;
        String a=(v.floor30?"Мин. 30м ":"Поддержка ")+(positive(v.support)?fmt(v.support):"—");
        String b=(v.ceiling30?"Макс. 30м ":"Сопротивл. ")+(positive(v.resistance)?fmt(v.resistance):"—");
        fit(c,a,left,mid-3*d,baseline,10*d,DesignSystem.buy(dark));
        fit(c,b,mid+3*d,right,baseline,10*d,DesignSystem.sell(dark));
    }

    private void drawLevel(Canvas c,ChartViewport.Time tv,ChartViewport.Price pv,double value,long from,float top,float bottom,float d,boolean support){
        if(!positive(value)||from>=tv.end)return;
        float y=pv.y(value,top,bottom);if(y<top||y>bottom)return;
        int color=support?DesignSystem.buy(dark):DesignSystem.sell(dark);
        float x=Math.max(tv.left,tv.x(from));
        line(c,x,y,tv.right,y,(color&0xffffff)|0x99000000,Math.max(1,d*.85f),!support);
        line(c,Math.max(x,tv.right-8*d),y,tv.right,y,color,1.8f*d,false);
    }

    /** Monochrome bodies and OHLC ticks. The left tick opens, the right tick closes.
     * With subpixel body width use the OHLC line instead of drawing a filled ghost. */
    void drawPriceBar(Canvas c,float x,float high,float low,float open,float close,float width,float d,
                      boolean partial,boolean conflict){
        float t=Math.min(open,close),b=Math.max(open,close);
        int edge=DesignSystem.candleEdge(dark),inside=close<open?edge:DesignSystem.candleBody(dark);
        float stroke=Math.max(1,Math.min(d*1.1f,width*.23f));
        float half=width*.5f,tip=Math.min(d*2.7f,width*.19f);
        float wick=Math.max(1,d*.78f);
        line(c,x,high,x,t,edge,wick,false);line(c,x,b,x,low,edge,wick,false);
        if(width>=3&&b-t>2*stroke){
            p.setColor(inside);p.setStyle(Paint.Style.FILL);
            c.drawRect(x-half,t,x+half,b,p);outline(c,x-half,t,x+half,b,edge,stroke);
            // Stronger closing edge remains readable when the side ticks get short.
            if(b-t>=4*stroke)line(c,x-half,close+(close<open?1:-1)*stroke,x+half,
                    close+(close<open?1:-1)*stroke,edge,stroke*1.4f,false);
        }else if(b-t<stroke*2)line(c,x-half,(t+b)*.5f,x+half,(t+b)*.5f,edge,stroke,false);
        else line(c,x,t,x,b,edge,Math.max(1,width*.55f),false);
        if(width>=3){
            line(c,x-half-tip,open,x-half+stroke,open,edge,stroke,false);
            line(c,x+half-stroke,close,x+half+tip,close,edge,stroke,false);
        }
        if(partial||conflict){
            float len=Math.min(half,3*d);
            line(c,x-len,low+3*d,x+len,low+3*d,edge,wick,false);
            if(conflict)line(c,x-len,low+5*d,x+len,low+5*d,edge,wick,false);
        }
    }

    private void drawPrints(Canvas c,Engine.View s,List<ChartSeries.Candle> bars,ChartViewport.Time tv,
                            ChartViewport.Price pv,float top,float bottom,float d,long now){
        prints=ExecutionMap.layout(s.flow,bars,tv,pv,top,bottom,d,now,printFilter,selectedMinute);
        drawnFlow=s.flow;
        // Reserve every point first. A later print cannot land on a previously placed amount.
        for(ExecutionMap.Point pt:prints.points){
            float x=pt.x,y=pt.y,r=pt.radius;
            ExecutionMap.Group g=pt.group;
            int color=DesignSystem.execution(dark,g.buy);
            if(x!=pt.anchorX){
                line(c,pt.anchorX,y,x,y,color,Math.max(1,d*.7f),false);
            }
            float pad=r+d;
            overlayLabels.add(new RectF(Math.min(pt.anchorX,x-pad),y-pad,Math.max(pt.anchorX,x+pad),y+pad));
            displayedPrints++;shownFills+=g.count();large2+=g.twice();
            if(g.large)large5+=g.count();
        }
        for(ExecutionMap.Point pt:prints.points){
            ExecutionMap.Group g=pt.group;
            int color=DesignSystem.execution(dark,g.buy);
            float x=pt.x,y=pt.y,r=pt.radius;
            p.setStyle(Paint.Style.FILL);p.setColor(DesignSystem.background(dark));
            c.drawCircle(x,y,r+Math.min(d*.75f,r*.18f),p);
            p.setColor(color);
            if(g.buy)c.drawCircle(x,y,r,p);
            else{
                p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.min(r,Math.max(1,d*1.5f)));
                c.drawCircle(x,y,r-p.getStrokeWidth()/2,p);p.setStyle(Paint.Style.FILL);
            }
            if(r>=5.6f*d){
                float size=(g.large?6.5f:8f)*d;
                p.setTextSize(size);p.setFakeBoldText(true);
                text(c,g.code(),x-p.measureText(g.code())/2,y-(p.ascent()+p.descent())/2,size,
                    g.buy?DesignSystem.background(dark):color);
                p.setFakeBoldText(false);
            }
        }
        // In a collision only the badge moves. The leader terminates at the
        // original timestamp, on the same price, even inside another badge.
        for(ExecutionMap.Point pt:prints.points)if(pt.x!=pt.anchorX){
            p.setColor(DesignSystem.execution(dark,pt.group.buy));
            c.drawCircle(pt.anchorX,pt.y,Math.max(1,d),p);
        }
        float pitch=(float)((tv.right-tv.left)*tv.width/(double)tv.span);
        int max=Math.min(expanded?9:5,Math.max(1,(int)((tv.right-tv.left)/(67*d))));
        for(ExecutionMap.Point pt:prints.points){
            ExecutionMap.Group g=pt.group;
            boolean selected=g.bar==selectedMinute;
            if(shownLabels>=max)break;
            if(!selected&&!g.large&&pitch<17*d)continue;
            String value=(g.buy?"+":"−")+compact(g.sum())+(g.count()>1?" ×"+g.count():"");
            if(amountLabel(c,pt,g.code()+" "+value,tv,top,bottom,d)||
                    amountLabel(c,pt,value,tv,top,bottom,d))shownLabels++;
        }
    }
    /** Place amounts directly beside their own mark. Never clamp a label to a
     * different candle or move it several rows away when the plot is crowded. */
    private boolean amountLabel(Canvas c,ExecutionMap.Point pt,String label,ChartViewport.Time tv,
                                float top,float bottom,float d){
        float size=10*d;
        p.setTextSize(size);
        float width=p.measureText(label)+4*d,half=(p.descent()-p.ascent())/2+d;
        if(pt.y-half<top||pt.y+half>bottom)return false;
        for(int dir=1;dir>=-1;dir-=2){
            float l=dir==1?pt.x+pt.radius+2*d:pt.x-pt.radius-2*d-width;
            if(l<tv.left||l+width>tv.right)continue;
            RectF box=new RectF(l,pt.y-half,l+width,pt.y+half);
            boolean free=true;
            for(RectF used:overlayLabels)if(RectF.intersects(box,used)){free=false;break;}
            if(!free)continue;
            p.setStyle(Paint.Style.FILL);p.setColor(DesignSystem.surface(dark));
            c.drawRect(box,p);text(c,label,l+2*d,pt.y-(p.ascent()+p.descent())/2,size,DesignSystem.execution(dark,pt.group.buy));
            overlayLabels.add(box);amountHits.put(box,pt);return true;
        }
        return false;
    }
    private void selectPrint(float x,float y){
        if(!flowLayer||prints==null||printListener==null)return;
        ExecutionMap.Point hit=null;
        for(Map.Entry<RectF,ExecutionMap.Point> e:amountHits.entrySet())if(e.getKey().contains(x,y)){hit=e.getValue();break;}
        if(hit==null)hit=prints.nearest(x,y,5*getResources().getDisplayMetrics().density);
        if(hit==null)return;
        List<OrderFlow.Marker> members=prints.members(drawnFlow,hit);
        ExecutionMap.Group g=hit.group;
        if(members.isEmpty()||members.size()!=g.count())return;
        selectedMinute=g.bar;selectedPrintAt=g.time();cursorPrice=g.price();
        pendingDetail=ExecutionMap.detail(members,g,prints.dropped>0);
        // Keep double tap for viewport reset. Details describe the touched frame.
        postDelayed(openPrint,ViewConfiguration.getDoubleTapTimeout());
        postInvalidateOnAnimation();
    }

    private void drawVolume(Canvas c,CandleFlow.Frame frame,List<ChartSeries.Candle> rows,ChartViewport.Time tv,
                            float top,float bottom,float right,float d,String status){
        if(bottom<=top)return;
        line(c,tv.left,top,right,top,DesignSystem.grid(dark),1,false);
        int selected=selectedMinute>=tv.start&&selectedMinute<tv.end?lowerBound(rows,selectedMinute):rows.size()-1;
        if(selected>=rows.size()||selected<0)return;
        CandleFlow.Column focus=frame.columns[selected];
        boolean captions=bottom-top>=30*d;
        boolean twoLines=bottom-top>=51*d;
        if(captions||frame.maximum<=0){
            String stamp=(interval<60?secondsClock:clock).format(new Date(rows.get(selected).t));
            String note=stamp+" · "+(status.isEmpty()?"":status+" · ");
            if(focus==null)fit(c,note+"нет данных о сторонах",tv.left,right,top+12*d,10*d,soft());
            else{
                String quality=focus.partial?"неполный объём":"объём";
                if(twoLines){
                    fit(c,note+quality+" · USDT",tv.left,right,top+12*d,10*d,soft());
                    float middle=(tv.left+right)*.5f;
                    fit(c,"Покупки "+compact(focus.buy),tv.left,middle-2*d,top+25*d,10*d,DesignSystem.buy(dark));
                    fit(c,"Продажи "+compact(focus.sell),middle,right,top+25*d,10*d,DesignSystem.sell(dark));
                }else fit(c,stamp+(focus.partial?" · неполн.":"")+"  Пок. "+compact(focus.buy)+"  Прод. "+compact(focus.sell),tv.left,right,top+12*d,10*d,soft());
            }
        }
        if(frame.maximum<=0)return;
        float base=bottom-5*d;
        float range=base-top-(twoLines?30:captions?18:3)*d;
        if(range<=0)return;
        float half=Math.min(8*d,(tv.right-tv.left)*tv.width/tv.span*.36f);
        int buy=DesignSystem.buy(dark),sell=DesignSystem.sell(dark);
        c.save();c.clipRect(tv.left,top,tv.right,bottom);
        for(int i=0;i<rows.size();i++){
            CandleFlow.Column row=frame.columns[i];
            if(row==null){
                float xx=tv.x(rows.get(i).t+tv.width/2);
                line(c,xx-half,base,xx+half,base,soft(),1,false);
                continue;
            }
            float xx=row.center(tv);
            float join=base-(float)(range*row.buy/frame.maximum);
            float high=base-(float)(range*row.total()/frame.maximum);
            int alpha=row.partial?0xb0000000:0xff000000;
            float x0=xx-half,x1=xx+half;
            if(row.buy>0){p.setColor((buy&0xffffff)|alpha);c.drawRect(x0,join,x1,base,p);}
            if(row.sell>0){
                int sellInk=(sell&0xffffff)|alpha;
                p.setColor(sellInk);c.drawRect(x0,high,x1,join,p);
            }
            if(row.partial){p.setColor(soft());c.drawCircle(xx,base+2.5f*d,Math.min(half,d),p);}
            if(row.time==selectedMinute)line(c,x0,base+3*d,x1,base+3*d,ink(),1.5f*d,false);
        }
        c.restore();
    }

    /** Separate price axis running low-to-high. Preserve the log bin spacing and leave empty bins empty. */
    private void drawPriceProfile(Canvas c,WindowProfile.Result data,float left,float right,float top,float bottom,float d){
        line(c,left,top,right,top,DesignSystem.grid(dark),1,false);
        if(data==null){fit(c,"Профиль по цене · нужны сделки и окно 1–120 мин",left,right,top+13*d,10*d,soft());return;}
        String heading="По цене · пик "+fmt(data.poc)+" · "+data.observed+"/"+data.expected+" м"+(data.partial>0?" · неполн. "+data.partial:"");
        fit(c,heading,left,right,top+12*d,10*d,soft());
        int n=data.prices.length;
        float base=bottom-14*d,available=base-top-16*d;
        if(available<2*d)return;
        double step=OrderFlow.LOG_PRICE_STEP,minLog=Math.log(data.prices[0]),maxLog=Math.log(data.prices[n-1]);
        double spacing=(right-left)/(maxLog-minLog+step);
        float half=(float)(step*spacing*.46);
        for(int i=0;i<n;i++){
            double price=data.prices[i];
            float x=left+(float)((Math.log(price)-minLog+step/2)*spacing);
            int color=price==data.poc?DesignSystem.accent(dark):price>=data.val&&price<=data.vah?soft():DesignSystem.border(dark);
            p.setColor(color);c.drawRect(x-half,base-(float)(available*data.volumes[i]/data.max),x+half,base,p);
        }
        String low=fmt(data.prices[0]),high=fmt(data.prices[n-1]);
        text(c,low,left,bottom-3*d,9*d,soft());
        if(n>1&&p.measureText(low)+p.measureText(high)<right-left)
            text(c,high,right-p.measureText(high),bottom-3*d,9*d,soft());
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
        AutoScalp.Forecast estimate=display.forecast;
        boolean outside=ref!=null&&snapshot!=null&&snapshot.quote!=null&&ref.outside(snapshot.quote.mid());
        String heading=estimate==null?(ref==null?"Поток · 60 с"
                :"История M1 · "+fmt(ref.low())+" – "+fmt(ref.high())+(outside?" · цена вне диапазона":""))
            :"60 с   "+MarketPresentation.autoDirection(estimate);
        String note=estimate==null?(ref==null?"":"Поток · ")+display.detail:MarketPresentation.forecastNote(estimate);
        DesignSystem.label(c,p,heading,left,15*d,getWidth()-5*d,12*d,ink());
        DesignSystem.label(c,p,note,left,31*d,getWidth()-5*d,10*d,soft());c.restore();
        if(end-start<24*d){autoDrawState="NO_PANE";autoDrawOrigin=-1;return;}
        p.setStyle(Paint.Style.FILL);p.setColor(dark?0x10ffffff:0x10101010);c.drawRect(start,top,end,bottom,p);
        line(c,start,top,start,bottom,soft(),1,true);
        if(ref!=null){
            autoDrawState="M1_REFERENCE_"+display.state;
            float yHigh=pv.y(ref.high(),top,bottom),yLow=pv.y(ref.low(),top,bottom);
            c.save();c.clipRect(start,top,end,bottom);
            p.setStyle(Paint.Style.FILL);p.setColor(dark?0x28ffffff:0x25252525);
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
        p.setColor(dark?0x22ffffff:0x20181818);c.drawPath(band,p);
        int tint=f.direction()!=0?DesignSystem.accent(dark):soft();
        line(c,x0,y0,x1,y1,tint,1.6f*d,f.direction()==0);
        // A stable endpoint color distinguishes an actual estimate from the unmarked historical band.
        p.setStyle(Paint.Style.FILL);p.setColor(DesignSystem.accent(dark));c.drawCircle(x1,y1,2.6f*d,p);c.restore();
        if(y1<top||y1>bottom)autoDrawState="ENDPOINT_OUTSIDE_SCALE";
        else if(drawListener!=null&&(f.at!=lastReportedOrigin||!lastReportedMarket.equals(autoDrawMarket))
                &&getLocalVisibleRect(visibleRect)&&visibleRect.contains((int)x1,(int)y1)){
            lastReportedOrigin=f.at;lastReportedMarket=autoDrawMarket;
            drawListener.drawn(autoDrawMarket,f.at);
        }
        DesignSystem.label(c,p,"ещё "+Math.max(0,(f.target-now+999)/1000)+" с",start+3*d,top+12*d,end-d,9*d,soft());
    }
    private void drawStudies(Canvas c,ChartViewport.Time tv,ChartViewport.Price pv,float top,float bottom,float d){
        if(!boll&&!ema&&!vwap&&!range)return;
        long width=tv.width;int bandColor=dark?0xffc7c7c7:0xff477d9a;
        ChartStudies.Point prev=null;
        for(ChartStudies.Point a:studies){
            if(a.at<tv.start-width){prev=a;continue;}if(a.at>=tv.end)break;
            if(prev!=null&&a.at-prev.at==width){
                float x0=tv.x(prev.at+width/2),x1=tv.x(a.at+width/2);
                if(boll&&Double.isFinite(prev.upper)&&Double.isFinite(a.upper)){
                    float u0=pv.y(prev.upper,top,bottom),u1=pv.y(a.upper,top,bottom),l0=pv.y(prev.lower,top,bottom),l1=pv.y(a.lower,top,bottom);
                    band.reset();band.moveTo(x0,u0);band.lineTo(x1,u1);band.lineTo(x1,l1);band.lineTo(x0,l0);band.close();p.setColor(dark?0x20ffffff:0x2076adc7);c.drawPath(band,p);
                    line(c,x0,u0,x1,u1,bandColor,d,false);line(c,x0,l0,x1,l1,bandColor,d,false);line(c,x0,pv.y(prev.mean,top,bottom),x1,pv.y(a.mean,top,bottom),dark?0xffcecece:0xffc7a651,d,false);
                }
                if(ema&&Double.isFinite(prev.ema)&&Double.isFinite(a.ema))line(c,x0,pv.y(prev.ema,top,bottom),x1,pv.y(a.ema,top,bottom),dark?0xffededed:0xffb77bd0,d,false);
                if(range&&Double.isFinite(prev.rangeHigh)&&Double.isFinite(a.rangeHigh)){
                    line(c,x0,pv.y(prev.rangeHigh,top,bottom),x1,pv.y(a.rangeHigh,top,bottom),dark?0xff888888:0xffbb8470,d,true);
                    line(c,x0,pv.y(prev.rangeLow,top,bottom),x1,pv.y(a.rangeLow,top,bottom),dark?0xffbbbbbb:0xff63a78a,d,true);
                }
            }prev=a;
        }
        if(vwap){ChartStudies.Weighted prior=null;for(ChartStudies.Weighted a:weighted){
            if(a.at>tv.end)break;
            if(prior!=null&&a.at>=tv.start&&a.at-prior.at==MIN)line(c,tv.x(prior.at),pv.y(prior.value,top,bottom),tv.x(a.at),pv.y(a.value,top,bottom),dark?0xffaaaaaa:0xffc4a254,d*1.2f,false);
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
        }
        CandleFlow.Column amounts=null;
        if(volume!=null)for(CandleFlow.Column item:volume.columns)if(item!=null&&item.time==b.t){amounts=item;break;}
        if(amounts!=null){
            rows.add("Пок. "+compact(amounts.buy)+" / Прод. "+compact(amounts.sell));
            rows.add("Δ "+compact(amounts.buy-amounts.sell)+" USDT"+(amounts.partial?" · неполн.":""));
        }else if(volume!=null)rows.add("Исполнения · нет данных");
        if(flowLayer){
            OrderFlow.Marker largest=null;
            long time=System.currentTimeMillis();
            for(OrderFlow.Candle row:s.flow){
                if(row.t+MIN<=b.t||row.t>=b.t+tv.width)continue;
                for(OrderFlow.Marker m:row.markers){
                    if(m.time<b.t||m.time>=b.t+tv.width||!ExecutionMap.eligible(m,printFilter,time))continue;
                    if(largest==null||m.notional>largest.notional)largest=m;
                }
            }
            if(largest!=null)rows.add("Макс. "+(largest.buy?"Пок. ":"Прод. ")+compact(largest.notional)+" @ "+ExecutionMap.value(largest.price));
        }
        if(interval==60&&scalp&&s.autoScalp!=null){for(int i=s.autoScalp.events.size()-1;i>=0;i--){ScalpTimeline.Event e=s.autoScalp.events.get(i);if(e.at>=b.t&&e.at<b.t+MIN){rows.add("AutoScalp: "+MarketPresentation.eventLabel(e));break;}}}
        if(positive(cursorPrice))rows.add("Курсор "+(selectedPrintAt>=0?ExecutionMap.value(cursorPrice):fmt(cursorPrice)));
        float size=10*d,lh=13*d;p.setTextSize(size);float boxW=0;for(String line:rows)boxW=Math.max(boxW,p.measureText(line));
        boxW+=12*d;float boxH=rows.size()*lh+8*d;
        if(boxW+8*d>tv.right-tv.left||boxH+4*d>bottom-top)return;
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
                double strength=Math.sqrt(level.quantity/frame.maxQuantity);int alpha=(int)(25+205*strength);int col=dark?(level.bid?0x00ffffff:0x00aaaaaa):strength>.75?(level.bid?0x00b8e3a1:0x00ffc26b):(level.bid?0x00349bc1:0x00ae648a);p.setColor((alpha<<24)|col);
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
            if(cell.sell>0){double strength=Math.sqrt(cell.sell/frame.maxSide);int alpha=(int)(20+(cell.tickBased?95:45)*strength);if(cell.partial)alpha/=2;p.setColor((alpha<<24)|(dark?0x00999999:0x00d45e5e));c.drawRect(mid-d/2-(float)((half-d/2)*strength),yTop,mid-d/2,yBottom,p);}
            if(cell.buy>0){double strength=Math.sqrt(cell.buy/frame.maxSide);int alpha=(int)(20+(cell.tickBased?95:45)*strength);if(cell.partial)alpha/=2;p.setColor((alpha<<24)|(dark?0x00ffffff:0x0022a06b));c.drawRect(mid+d/2,yTop,mid+d/2+(float)((half-d/2)*strength),yBottom,p);}
            if(cell.buyImbalance)line(c,mid+half,yTop,mid+half,yBottom,dark?0xffeeeeee:0xff7be5ab,Math.max(1,d),false);
            if(cell.sellImbalance)line(c,mid-half,yTop,mid-half,yBottom,dark?0xff999999:0xffff9a9a,Math.max(1,d),false);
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
}
