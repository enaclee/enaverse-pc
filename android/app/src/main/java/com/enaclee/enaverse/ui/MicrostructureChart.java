package com.enaclee.enaverse.ui;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.text.SimpleDateFormat;
import java.util.*;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.ChartEvidence;

/** Independent live windows: never inherit the candle chart viewport or manual price scaling.
 * Bounded, observed data only; display price aggregation is explicitly labelled. */
public final class MicrostructureChart extends View {
    public enum Mode { FOOTPRINT, HEATMAP }
    private final Mode mode;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SimpleDateFormat clock=new SimpleDateFormat("HH:mm",Locale.US),secondsClock=new SimpleDateFormat("HH:mm:ss",Locale.US);
    private Engine.View snapshot;
    private ChartEvidence evidence;
    private boolean dark=true;
    private long displayedSpan;
    private double preferredHeatBars=150,heatBars=150;private final long[] drawTimes=new long[128];private int drawIndex,drawCount;private long drawTotal;private long heatAnchor=ChartViewport.LIVE,heatOldest,heatNewest;
    private ChartViewport.Time heatTime;private ChartViewport.Price heatPrice,manualHeatPrice;
    private float heatTop,heatBottom,downX,downY,lastX,lastY;private boolean heatDrag,heatAxis,heatScaled;
    private final ScaleGestureDetector scale;private final GestureDetector taps;
    private int displayedObservations;
    private double[] bidCells=new double[0],askCells=new double[0];
    /** The layout preview and the plain Context constructor show the executions panel. */
    public MicrostructureChart(Context c){this(c,Mode.FOOTPRINT);}
    public MicrostructureChart(Context c,Mode mode){super(c);this.mode=Objects.requireNonNull(mode);
        setTag(mode==Mode.FOOTPRINT?"market-footprint-chart":"market-heatmap-chart");
        setContentDescription(mode==Mode.FOOTPRINT?"Footprint · отдельный график исполнений":"Heatmap · два пальца: масштаб, горизонтальное движение: история, шкала справа: цена, двойное касание: сброс");
        scale=new ScaleGestureDetector(c,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){heatScaled=true;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);return true;}
            @Override public boolean onScale(ScaleGestureDetector d){
                float px=d.getPreviousSpanX(),py=d.getPreviousSpanY(),cx=d.getCurrentSpanX(),cy=d.getCurrentSpanY();
                if(px>8&&cx>8&&Math.abs(cx-px)>=Math.abs(cy-py)*.55f)zoomHeatAt(cx/px,d.getFocusX());
                if(heatPrice!=null&&py>8&&cy>8&&Math.abs(cy-py)>Math.abs(cx-px)*1.25f){
                    manualHeatPrice=heatPrice.zoom(py/cy,d.getFocusY(),heatTop,heatBottom);heatPrice=manualHeatPrice;postInvalidateOnAnimation();
                }return true;
            }
        });
        scale.setQuickScaleEnabled(false);
        taps=new GestureDetector(c,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){resetHeat();return true;}
        });
    }
    public void update(Engine.View s,boolean dark,ChartEvidence e){
        if(snapshot!=null&&(s==null||!snapshot.market.id.equals(s.market.id)))resetHeat();
        snapshot=s;this.dark=dark;evidence=e!=null&&s!=null&&s.market.id.equals(e.market)?e:null;
        if(s==null){displayedSpan=0;displayedObservations=0;}
        postInvalidateOnAnimation();
    }
    public long displayedSpan(){return displayedSpan;}
    public void resetHeat(){heatBars=preferredHeatBars;heatAnchor=ChartViewport.LIVE;heatTime=null;heatPrice=manualHeatPrice=null;postInvalidateOnAnimation();}
    public void preferredHeatWindow(int seconds){preferredHeatBars=Math.max(8,Math.min(300,seconds/2d));resetHeat();}
    public void heatWindow(int seconds){if(mode!=Mode.HEATMAP)return;heatBars=Math.max(8,Math.min(300,seconds/2d));heatAnchor=ChartViewport.LIVE;manualHeatPrice=null;postInvalidateOnAnimation();}
    public void zoomHeat(float factor){if(heatTime!=null)zoomHeatAt(factor,heatTime.right);}
    private void zoomHeatAt(float factor,float focus){
        if(heatTime==null||!Float.isFinite(factor)||factor<=0)return;
        double n=Math.max(8,Math.min(300,heatBars/factor));
        if(n==heatBars)return;
        heatAnchor=heatTime.zoomAnchor(n,focus,heatOldest,heatNewest);heatBars=n;
        heatTime=new ChartViewport.Time(heatAnchor,heatOldest,heatNewest,2000,heatBars,heatTime.left,heatTime.right);postInvalidateOnAnimation();
    }
    @Override public boolean onTouchEvent(MotionEvent e){
        if(mode!=Mode.HEATMAP)return super.onTouchEvent(e);
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            if(heatTime==null)return false;
            downX=lastX=e.getX();downY=lastY=e.getY();heatDrag=heatScaled=false;heatAxis=downX>=heatTime.right;
            if(heatAxis&&getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
        }
        taps.onTouchEvent(e);scale.onTouchEvent(e);
        switch(action){
            case MotionEvent.ACTION_DOWN:return true;
            case MotionEvent.ACTION_POINTER_DOWN:heatScaled=true;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);return true;
            case MotionEvent.ACTION_MOVE:
                if(!heatScaled&&!scale.isInProgress()&&heatTime!=null&&e.getPointerCount()==1){
                    float x=e.getX(),y=e.getY(),dx=x-lastX,dy=y-lastY;
                    if(!heatDrag&&(heatAxis||Math.abs(x-downX)>8&&Math.abs(x-downX)>Math.abs(y-downY))){heatDrag=true;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);}
                    if(heatDrag){
                        if(heatAxis&&heatPrice!=null){manualHeatPrice=heatPrice.pan(dy,heatTop,heatBottom);heatPrice=manualHeatPrice;}
                        else{heatAnchor=heatTime.panAnchor(dx,heatOldest,heatNewest);heatTime=new ChartViewport.Time(heatAnchor,heatOldest,heatNewest,2000,heatBars,heatTime.left,heatTime.right);}
                        postInvalidateOnAnimation();
                    }lastX=x;lastY=y;
                }return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                if(action==MotionEvent.ACTION_UP&&!heatDrag&&!heatScaled)performClick();return true;
            default:return true;
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    public int displayedObservations(){return displayedObservations;}
    public String displayedMarket(){return snapshot==null?null:snapshot.market.id;}
    private int ink(){return DesignSystem.ink(dark);}
    private int soft(){return DesignSystem.muted(dark);}
    private void label(Canvas c,String s,float x,float y,float size,int color){
        DesignSystem.label(c,p,s,x,y,getWidth()-4*getResources().getDisplayMetrics().density,size,color);
    }
    private void centered(Canvas c,String s,float center,float y,float size,float maxWidth,int color){
        if(maxWidth<=0)return;
        p.setTextSize(size);float width=p.measureText(s);
        if(width>maxWidth){
            size*=maxWidth/width;
            if(size<8*getResources().getDisplayMetrics().density)return;
            p.setTextSize(size);width=p.measureText(s);
        }
        p.setStyle(Paint.Style.FILL);p.setColor(color);c.drawText(s,center-width/2,y,p);
    }
    private final java.text.DecimalFormat amount=new java.text.DecimalFormat("0.#",java.text.DecimalFormatSymbols.getInstance(Locale.US));
    private String num(double x){
        if(x==0)return "0";
        if(x<.1)return "<0.1";
        return x>=1e9?amount.format(x/1e9)+"B":x>=1e6?amount.format(x/1e6)+"M":x>=1000?amount.format(x/1000)+"k":amount.format(x);
    }
    private String price(double x,double extent){
        int digits=Math.max(x>=100?2:x>=1?4:6,(int)Math.ceil(-Math.log10(extent/4)));
        return String.format(Locale.US,"%."+Math.min(9,digits)+"f",x);
    }
    private void axis(Canvas c,ChartViewport.Time t,ChartViewport.Price v,double quote,float y,float d,int color){
        String value=price(quote,v.extent);
        centered(c,value,(getWidth()+t.right)/2,y+3*d,10*d,getWidth()-t.right-5*d,color);
    }
    private void grid(Canvas c,ChartViewport.Time t,ChartViewport.Price v,float top,float bottom,float d,double mid){
        float marker=Market.positive(mid)?v.y(mid,top,bottom):Float.NaN;
        if(marker<top||marker>bottom)marker=Float.NaN;
        int count=bottom-top>=88*d?4:bottom-top>=42*d?2:1;
        p.setStrokeWidth(Math.max(1,.75f*d));
        for(int i=0;i<=count;i++){
            float y=top+(bottom-top)*i/count;
            p.setColor(DesignSystem.grid(dark));c.drawLine(t.left,y,t.right,y,p);
            if(!Float.isFinite(marker)||Math.abs(y-marker)>15*d)axis(c,t,v,v.value(y,top,bottom),y,d,soft());
        }
        if(Float.isFinite(marker)){
            p.setColor(DesignSystem.border(dark));c.drawRect(t.right,marker-7*d,getWidth(),marker+7*d,p);
            axis(c,t,v,mid,marker,d,ink());
        }
    }
    private void timeLabels(Canvas c,ChartViewport.Time t,float bottom,float d){
        p.setTextSize(10*d);
        boolean seconds=t.span<=180000;
        float slot=p.measureText(seconds?"00:00:00":"00:00")+10*d;
        int n=Math.min(5,Math.max(1,(int)((t.right-t.left)/slot)));
        float step=(t.right-t.left)/n;
        for(int i=0;i<n;i++){
            long ts=t.start+(2*i+1)*t.span/(2*n);
            String s=(seconds?secondsClock:clock).format(new Date(ts));
            centered(c,s,t.x(ts),bottom+16*d,10*d,step-4*d,soft());
        }
    }
    private ChartViewport.Price range(double lo,double hi){return ChartViewport.Price.auto(lo,hi,1);}
    public org.json.JSONObject renderMetrics()throws org.json.JSONException{
        long[] sorted=Arrays.copyOf(drawTimes,drawCount);Arrays.sort(sorted);
        return new org.json.JSONObject().put("mode",mode.name()).put("view_draws",drawTotal).put("recent_samples",drawCount)
            .put("p95_ns",drawCount==0?org.json.JSONObject.NULL:sorted[(int)Math.ceil(drawCount*.95)-1])
            .put("recent_max_ns",drawCount==0?org.json.JSONObject.NULL:sorted[drawCount-1]).put("width_px",getWidth()).put("height_px",getHeight())
            .put("scope","CPU onDraw only; not FPS");
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);long at=System.nanoTime();try{drawMicrostructure(c);}finally{
            drawTimes[drawIndex]=Math.max(0,System.nanoTime()-at);drawIndex=(drawIndex+1)%drawTimes.length;drawCount=Math.min(drawTimes.length,drawCount+1);drawTotal++;
        }
    }
    private void drawMicrostructure(Canvas c){
        float d=getResources().getDisplayMetrics().density,w=getWidth(),h=getHeight();
        c.drawColor(DesignSystem.surface(dark));
        displayedObservations=0;displayedSpan=0;
        float left=8*d,right=w-Math.min(72*d,w*.25f);
        boolean fp=mode==Mode.FOOTPRINT;
        float top=62*d,bottom=h-(fp?40:25)*d;
        long clockNow=System.currentTimeMillis();
        boolean old=snapshot!=null&&snapshot.observed!=null
            &&(clockNow<snapshot.observed.at||clockNow-snapshot.observed.at>2000);
        String heading=fp?"Исполнения · 3 минуты":"Стакан L50 · заявки";
        label(c,old?heading+" · устарело":heading,left,18*d,13*d,old?soft():ink());
        if(snapshot==null||snapshot.observed==null){label(c,"Ожидание данных рынка",left,35*d,11*d,soft());return;}
        if(right<=left||bottom<=top)return;
        long now=snapshot.observed.at;
        if(fp)footprint(c,now,left,right,top,bottom,d);
        else heatmap(c,now,left,right,top,bottom,d);
    }
    private void footprint(Canvas c,long now,float left,float right,float top,float bottom,float d){
        long minute=now/Market.MIN*Market.MIN;
        ChartViewport.Time t=new ChartViewport.Time(ChartViewport.LIVE,minute-2*Market.MIN,minute,Market.MIN,3,left,right);
        displayedSpan=t.span;
        FootprintModel.Frame base=FootprintModel.capture(snapshot.flow,evidence,t);
        double lo=Double.POSITIVE_INFINITY,hi=0;
        for(FootprintModel.Cell a:base.cells){lo=Math.min(lo,a.low);hi=Math.max(hi,a.high);}
        if(snapshot.tape!=null)for(ChartTape.Minute m:snapshot.tape.minutes)if(m.t>=t.start&&m.t<t.end)for(ChartTape.Tick k:m.ticks){
            lo=Math.min(lo,k.index*m.tick);hi=Math.max(hi,k.index*m.tick);
        }
        if(!Market.positive(lo)||hi<lo){label(c,"За 3 мин нет записанных сделок",left,35*d,11*d,soft());return;}
        ChartViewport.Price v=range(lo,hi);
        int rowCount=Math.max(2,Math.min(28,(int)((bottom-top)/(16*d))));
        long group=FootprintModel.groupTicks(snapshot.tape,v.extent,bottom-top,16*d);
        FootprintModel.Frame f=FootprintModel.capturePro(snapshot.flow,evidence,snapshot.tape,t,group);
        if(f.cells.isEmpty()){label(c,"Нет сопоставимых исполнений",left,35*d,11*d,soft());return;}
        // Place each observed bin exactly once by its centre. Minute totals are calculated before rounding.
        double[][] buy=new double[3][rowCount],sell=new double[3][rowCount];
        double[] delta=new double[3];boolean[] present=new boolean[3],partial=new boolean[3];
        for(FootprintModel.Cell a:f.cells){
            int col=(int)((a.minute-t.start)/Market.MIN);
            if(col<0||col>=3)continue;
            int row=Math.max(0,Math.min(rowCount-1,(int)((a.center-v.floor())/v.extent*rowCount)));
            buy[col][row]+=a.buy;sell[col][row]+=a.sell;
            present[col]=true;partial[col]|=a.partial||a.minute==minute;
            delta[col]+=a.buy-a.sell;
        }
        double max=0;
        for(int col=0;col<3;col++)for(int row=0;row<rowCount;row++)max=Math.max(max,Math.max(buy[col][row],sell[col][row]));
        if(!(max>0&&Double.isFinite(max))){label(c,"Некорректный объём",left,35*d,11*d,soft());return;}
        displayedObservations=f.observedMinutes;
        label(c,"Слева продажи, справа покупки · USDT",left,34*d,11*d,soft());
        label(c,"Зоны цены · Δ внизу · * неполная минута",left,49*d,10*d,soft());
        grid(c,t,v,top,bottom,d,Double.NaN);
        float ch=(right-left)/3,rh=(bottom-top)/rowCount;
        int buyer=DesignSystem.buy(dark),seller=DesignSystem.sell(dark);
        for(int col=0;col<3;col++){
            float x=left+ch*col,mid=x+ch/2;
            if(col>0){p.setColor(DesignSystem.grid(dark));c.drawLine(x,top,x,bottom,p);}
            for(int row=0;row<rowCount;row++){
                double b=buy[col][row],s=sell[col][row];
                if(b+s<=0)continue;
                float y=bottom-(row+1)*rh;
                float cap=partial[col]?.54f:1f;
                // Limit the fill so foreground digits remain legible on either palette.
                if(s>0){
                    p.setColor(((int)(14+cap*(dark?114:83)*Math.sqrt(s/max))<<24)|(seller&0xffffff));
                    c.drawRect(x+d,y+.5f*d,mid-.5f*d,y+rh-.5f*d,p);
                    p.setColor(seller);c.drawRect(x+d,y+d,x+2*d,y+rh-d,p);
                }
                if(b>0){
                    p.setColor(((int)(14+cap*(dark?66:76)*Math.sqrt(b/max))<<24)|(buyer&0xffffff));
                    c.drawRect(mid+.5f*d,y+.5f*d,x+ch-d,y+rh-.5f*d,p);
                    p.setColor(buyer);c.drawRect(x+ch-2*d,y+d,x+ch-d,y+rh-d,p);
                }
                float font=Math.min(10*d,rh*.65f),baseline=y+rh/2+font*.33f;
                centered(c,num(s),x+ch*.25f+d,baseline,font,ch/2-4*d,ink());
                centered(c,num(b),mid+ch*.25f-d,baseline,font,ch/2-4*d,ink());
            }
            String time=clock.format(new Date(t.start+col*Market.MIN))+(partial[col]?" *":"");
            centered(c,time,mid,bottom+15*d,10*d,ch-3*d,soft());
            String total=present[col]?(delta[col]>0?"+":delta[col]<0?"−":"")+num(Math.abs(delta[col])):"—";
            centered(c,total,mid,bottom+30*d,11*d,ch-3*d,delta[col]>0?buyer:delta[col]<0?seller:soft());
        }
    }
    private void heatmap(Canvas c,long now,float left,float right,float top,float bottom,float d){
        heatNewest=now+1-2000;heatOldest=Math.max(1,heatNewest-600000);
        if(heatAnchor!=ChartViewport.LIVE)heatAnchor=ChartViewport.bound(heatAnchor,heatOldest,heatNewest);
        ChartViewport.Time t=new ChartViewport.Time(heatAnchor,heatOldest,heatNewest,2000,heatBars,left,right);
        heatTime=t;heatTop=top;heatBottom=bottom;
        displayedSpan=t.span;
        HeatmapModel.Frame f=HeatmapModel.capture(evidence,snapshot.tape,t);
        if(f.samples.isEmpty()){label(c,"Нет снимков L50 в этом окне",left,35*d,11*d,soft());return;}
        double lo=Double.POSITIVE_INFINITY,hi=0;
        for(HeatmapModel.Sample s:f.samples)for(HeatmapModel.Level a:s.levels)if(Market.positive(a.price)&&Market.positive(a.quantity)){
            lo=Math.min(lo,a.price);hi=Math.max(hi,a.price);
        }
        if(!Market.positive(lo)||hi<lo){label(c,"Нет проверенных уровней L50",left,35*d,11*d,soft());return;}
        ChartViewport.Price v=manualHeatPrice==null?range(lo,hi):manualHeatPrice;
        heatPrice=v;
        int rows=Math.max(8,Math.min(64,(int)((bottom-top)/(3*d))));
        // HeatmapModel keeps at most 160 time slices, with at most 64 rows per slice.
        int n=f.samples.size(),cells=n*rows;
        if(bidCells.length<cells){bidCells=new double[cells];askCells=new double[cells];}
        else{Arrays.fill(bidCells,0,cells,0);Arrays.fill(askCells,0,cells,0);}
        double max=0;
        for(int i=0;i<n;i++)for(HeatmapModel.Level a:f.samples.get(i).levels){
            if(!Market.positive(a.price)||!Market.positive(a.quantity))continue;
            int row=(int)Math.floor((a.price-v.floor())/v.extent*rows);
            if(row<0||row>=rows)continue;
            if(a.bid)bidCells[i*rows+row]+=a.quantity;else askCells[i*rows+row]+=a.quantity;
            max=Math.max(max,Math.max(bidCells[i*rows+row],askCells[i*rows+row]));
        }
        long system=System.currentTimeMillis();
        boolean live=heatAnchor==ChartViewport.LIVE;
        double mid=live&&snapshot.quote!=null&&snapshot.quote.publishedAt<=system
            &&snapshot.quote.fresh(system,android.os.SystemClock.elapsedRealtime())?snapshot.quote.mid():Double.NaN;
        grid(c,t,v,top,bottom,d,mid);
        timeLabels(c,t,bottom,d);
        if(!(max>0&&Double.isFinite(max))){label(c,"Нет заявок в выбранной зоне",left,35*d,11*d,soft());return;}
        displayedObservations=f.observed;
        long age=system-f.samples.get(n-1).publishedAt;
        String status=!live?"История":age<0?"Проверка времени":age>2000?"Данные устарели":"Сейчас";
        label(c,dark?"Спрос сплошной · предложение штрихами":"Спрос зелёный · предложение красное",left,34*d,11*d,soft());
        label(c,status+" · "+t.span/1000+" с · "+n+" из "+f.observed+" сним.",left,49*d,10*d,soft());
        float rh=(bottom-top)/rows,half=Math.max(.85f,Math.min(3*d,(right-left)*500/t.span));
        int buyer=DesignSystem.buy(dark)&0xffffff,seller=DesignSystem.sell(dark)&0xffffff;
        c.save();c.clipRect(left,top,right,bottom);
        for(int i=0;i<n;i++){
            float x=t.x(f.samples.get(i).publishedAt);
            for(int j=0;j<rows;j++){
                float y=bottom-(j+1)*rh;
                if(bidCells[i*rows+j]>0){
                    p.setColor(((int)(65+190*Math.pow(bidCells[i*rows+j]/max,.35))<<24)|buyer);
                    c.drawRect(x-half,y,x,y+rh,p);
                }
                if(askCells[i*rows+j]>0){
                    p.setColor(((int)(65+190*Math.pow(askCells[i*rows+j]/max,.35))<<24)|seller);
                    if(dark&&rh>=3){
                        c.drawRect(x,y,x+half,y+rh*.37f,p);
                        c.drawRect(x,y+rh*.63f,x+half,y+rh,p);
                    }else c.drawRect(x,y,x+half,y+rh,p);
                }
            }
        }
        c.restore();
        if(Market.positive(mid)){
            float y=v.y(mid,top,bottom);
            if(y>=top&&y<=bottom){p.setColor(ink());p.setStrokeWidth(Math.max(1,d));c.drawLine(Math.max(left,right-28*d),y,right,y,p);}
        }
    }
}
