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
    private int ink(){return dark?0xffeeeeee:0xff222222;}
    private int soft(){return dark?0xffaaaaaa:0xff555555;}
    private void text(Canvas c,String s,float x,float y,float size,int color){p.setColor(color);p.setTextSize(size);p.setStyle(Paint.Style.FILL);c.drawText(s,x,y,p);}
    private void right(Canvas c,String s,float x,float y,float size,int color){p.setTextSize(size);text(c,s,x-p.measureText(s),y,size,color);}
    private static String num(double x){return x>=1e9?String.format(Locale.US,"%.1fB",x/1e9):x>=1e6?String.format(Locale.US,"%.1fM",x/1e6):x>=1000?String.format(Locale.US,"%.1fk",x/1000):String.format(Locale.US,x>=10?"%.0f":"%.2f",x);}
    private static String price(double x){return String.format(Locale.US,x>=100?"%.2f":x>=1?"%.4f":"%.6f",x);}
    private void grid(Canvas c,ChartViewport.Time t,ChartViewport.Price v,float top,float bottom,float d){
        for(int i=0;i<=4;i++){float y=top+(bottom-top)*i/4;
            p.setColor(dark?0xff252525:0xffdddddd);c.drawLine(t.left,y,t.right,y,p);
            text(c,price(v.floor()+v.extent*(1-i/4d)),t.right+3*d,y+3*d,9*d,soft());
        }
    }
    private void timeLabels(Canvas c,ChartViewport.Time t,float bottom,float d,int count,boolean center){
        for(int i=0;i<count;i++){long ts=t.start+(center?(2*i+1)*t.span/(2*count):i*t.span/(count-1));String label=t.span<=90000?secondsClock.format(new Date(ts)):clock.format(new Date(ts));
            p.setTextSize(10*d);float x=Math.max(t.left,Math.min(t.right-p.measureText(label),t.x(ts)-p.measureText(label)/2));
            text(c,label,x,bottom+13*d,10*d,soft());}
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
        float d=getResources().getDisplayMetrics().density,w=getWidth(),h=getHeight();c.drawColor(dark?0xff0a0a0a:0xffffffff);
        displayedObservations=0;displayedSpan=0;float left=7*d,right=w-65*d,top=46*d,bottom=h-22*d;
        boolean old=snapshot!=null&&snapshot.observed!=null&&System.currentTimeMillis()-snapshot.observed.at>2000;
        String heading=mode==Mode.FOOTPRINT?"Footprint · M1 · исполнения":"Heatmap · L50 · лимитная ликвидность";
        text(c,old?heading+" · устарело":heading,left,16*d,old?10*d:12*d,old?soft():ink());
        if(snapshot==null||snapshot.observed==null){text(c,"Ожидание данных рынка",left,33*d,10*d,soft());return;}
        if(right<=left||bottom<=top)return;
        long now=snapshot.observed.at;
        if(mode==Mode.FOOTPRINT)footprint(c,now,left,right,top,bottom,d);
        else heatmap(c,now,left,right,top,bottom,d);
    }
    private void footprint(Canvas c,long now,float left,float right,float top,float bottom,float d){
        // Three minute columns fit mobile screens; newest is the forming minute.
        long minute=now/Market.MIN*Market.MIN;
        ChartViewport.Time t=new ChartViewport.Time(ChartViewport.LIVE,minute-2*Market.MIN,minute,Market.MIN,3,left,right);
        displayedSpan=t.span;
        FootprintModel.Frame base=FootprintModel.capture(snapshot.flow,evidence,t);
        double lo=Double.POSITIVE_INFINITY,hi=0;
        for(FootprintModel.Cell a:base.cells){lo=Math.min(lo,a.low);hi=Math.max(hi,a.high);}
        if(snapshot.tape!=null)for(ChartTape.Minute m:snapshot.tape.minutes)if(m.t>=t.start&&m.t<t.end)for(ChartTape.Tick k:m.ticks){
            lo=Math.min(lo,k.index*m.tick);hi=Math.max(hi,k.index*m.tick);}
        if(!Market.positive(lo)||hi<lo){text(c,"Нет наблюдавшихся исполнений за 3м",left,33*d,10*d,soft());return;}
        ChartViewport.Price v=range(lo,hi);
        int rowCount=Math.max(4,Math.min(28,(int)((bottom-top)/(15*d))));
        long group=FootprintModel.groupTicks(snapshot.tape,v.extent,bottom-top,15*d);
        FootprintModel.Frame f=FootprintModel.capturePro(snapshot.flow,evidence,snapshot.tape,t,group);
        if(f.cells.isEmpty()){text(c,"Нет сопоставимых исполнений",left,33*d,10*d,soft());return;}
        // Aggregate whole source bins by center for readable display. Not exact ticks; no diagonal imbalance inference.
        double[][] buy=new double[3][rowCount],sell=new double[3][rowCount];boolean[][] seen=new boolean[3][rowCount],partial=new boolean[3][rowCount];
        for(FootprintModel.Cell a:f.cells){
            int col=(int)((a.minute-t.start)/Market.MIN);
            if(col<0||col>=3)continue;
            int row=Math.max(0,Math.min(rowCount-1,(int)((a.center-v.floor())/v.extent*rowCount)));
            buy[col][row]+=a.buy;sell[col][row]+=a.sell;seen[col][row]=true;partial[col][row]|=a.partial||a.minute==minute;
        }
        double max=0;for(int col=0;col<3;col++)for(int row=0;row<rowCount;row++)max=Math.max(max,Math.max(buy[col][row],sell[col][row]));
        if(!(max>0&&Double.isFinite(max))){text(c,"Некорректный объём",left,33*d,10*d,soft());return;}
        displayedObservations=f.observedMinutes;
        text(c,"Продажи × покупки · price×qty · агр. зон",left,30*d,10*d,soft());
        text(c,f.observedMinutes+"/3м · бледные = неполные"+(f.tickMinutes>0?" · тики "+f.tickMinutes:" · лог-зоны"),left,41*d,9*d,soft());
        grid(c,t,v,top,bottom,d);
        float ch=(right-left)/3,rh=(bottom-top)/rowCount;
        c.save();c.clipRect(left,top,right,bottom);
        for(int col=0;col<3;col++)for(int row=0;row<rowCount;row++)if(seen[col][row]){
            float x=left+ch*col,mid=x+ch/2,y=bottom-(row+1)*rh;
            double b=buy[col][row],s=sell[col][row];int cap=partial[col][row]?105:185;
            p.setColor(((int)(18+cap*Math.sqrt(s/max))<<24)|0x00d45e5e);c.drawRect(x+1,y+1,mid-1,y+rh-1,p);
            p.setColor(((int)(18+cap*Math.sqrt(b/max))<<24)|0x0022a06b);c.drawRect(mid+1,y+1,x+ch-1,y+rh-1,p);
            float font=Math.min(10*d,rh*.70f);String ss=num(s),bb=num(b);p.setTextSize(font);
            if(p.measureText(ss)<ch/2-3*d)right(c,ss,mid-2*d,y+rh*.73f,font,ink());
            if(p.measureText(bb)<ch/2-3*d)text(c,bb,mid+2*d,y+rh*.73f,font,ink());
        }
        c.restore();timeLabels(c,t,bottom,d,3,true);
    }
    private void heatmap(Canvas c,long now,float left,float right,float top,float bottom,float d){
        long end=now+1;
        heatNewest=end-2000;heatOldest=Math.max(1,heatNewest-600000);
        if(heatAnchor!=ChartViewport.LIVE)heatAnchor=ChartViewport.bound(heatAnchor,heatOldest,heatNewest);
        ChartViewport.Time t=new ChartViewport.Time(heatAnchor,heatOldest,heatNewest,2000,heatBars,left,right);
        heatTime=t;heatTop=top;heatBottom=bottom;
        displayedSpan=t.span;
        HeatmapModel.Frame f=HeatmapModel.capture(evidence,snapshot.tape,t);
        if(f.samples.isEmpty()){text(c,"Нет наблюдавшихся снимков L50 в окне",left,33*d,10*d,soft());return;}
        double lo=Double.POSITIVE_INFINITY,hi=0;
        for(HeatmapModel.Sample s:f.samples)for(HeatmapModel.Level a:s.levels)if(Market.positive(a.price)&&Market.positive(a.quantity)){lo=Math.min(lo,a.price);hi=Math.max(hi,a.price);}
        if(!Market.positive(lo)||hi<lo)return;
        ChartViewport.Price v=manualHeatPrice==null?range(lo,hi):manualHeatPrice;
        heatPrice=v;
        int rows=Math.max(8,Math.min(64,(int)((bottom-top)/(3*d))));
        int n=f.samples.size();double[][] bids=new double[n][rows],asks=new double[n][rows];double max=0;
        for(int i=0;i<n;i++)for(HeatmapModel.Level a:f.samples.get(i).levels){
            if(!Market.positive(a.price)||!Market.positive(a.quantity))continue;
            int row=(int)Math.floor((a.price-v.floor())/v.extent*rows);
            if(row<0||row>=rows)continue;
            if(a.bid)bids[i][row]+=a.quantity;else asks[i][row]+=a.quantity;
            max=Math.max(max,Math.max(bids[i][row],asks[i][row]));
        }
        if(!(max>0&&Double.isFinite(max))){grid(c,t,v,top,bottom,d);text(c,"Нет ликвидности в выбранной зоне",left,33*d,10*d,soft());timeLabels(c,t,bottom,d,4,false);return;}
        displayedObservations=f.observed;
        long age=Math.max(0,System.currentTimeMillis()-f.samples.get(n-1).publishedAt);
        text(c,"Синий bid · красный ask · qty / зона",left,30*d,10*d,soft());
        text(c,"Снимки "+n+"/"+f.observed+" · "+t.span/1000+"с · "+(heatAnchor==ChartViewport.LIVE?"live":"история")+" · возраст "+age/1000+"с",left,41*d,9*d,soft());
        grid(c,t,v,top,bottom,d);
        float rh=(bottom-top)/rows,half=Math.max(.75f,Math.min(3*d,(right-left)*500/t.span));
        c.save();c.clipRect(left,top,right,bottom);
        for(int i=0;i<n;i++){
            float x=t.x(f.samples.get(i).publishedAt);
            for(int j=0;j<rows;j++){float y=bottom-(j+1)*rh;
                if(bids[i][j]>0){p.setColor(((int)(65+190*Math.pow(bids[i][j]/max,.35))<<24)|(dark?0x0038b7df:0x00136c98));c.drawRect(x-half,y,x,y+rh,p);}
                if(asks[i][j]>0){p.setColor(((int)(65+190*Math.pow(asks[i][j]/max,.35))<<24)|(dark?0x00dd6e94:0x00a72c57));c.drawRect(x,y,x+half,y+rh,p);}
            }
        }
        c.restore();
        if(heatAnchor==ChartViewport.LIVE&&snapshot.quote!=null&&snapshot.quote.fresh(System.currentTimeMillis(),android.os.SystemClock.elapsedRealtime())){
            float y=v.y(snapshot.quote.mid(),top,bottom);
            if(y>=top&&y<=bottom){p.setColor(ink());p.setStrokeWidth(Math.max(1,d));c.drawLine(Math.max(left,right-28*d),y,right,y,p);text(c,price(snapshot.quote.mid()),right+3*d,y+3*d,9*d,ink());}
        }
        timeLabels(c,t,bottom,d,4,false);
    }
}
