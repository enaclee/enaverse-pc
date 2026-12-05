package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.core.ChartTape;
import com.enaclee.enaverse.data.ChartEvidence;
/** Read-only display of actual observed regular executions, not a reconstruction of exact ticks.
 * Limit dense rendering to 30 minute intervals; no merging across time or filling missing bins. */
public final class FootprintModel {
    private FootprintModel(){}
    public enum State{AVAILABLE,REQUIRES_M1,ZOOM_IN,NO_OBSERVATIONS}
    public static final class Cell{
        public final long minute;
        public final double center,low,high,buy,sell;
        public final boolean partial,archived,tickBased,buyImbalance,sellImbalance;
        Cell(long t,double center,double buy,double sell,boolean partial,boolean archived){
            minute=t;this.center=center;this.buy=buy;this.sell=sell;this.partial=partial;this.archived=archived;
            low=center*Math.exp(-OrderFlow.LOG_PRICE_STEP/2);high=center*Math.exp(OrderFlow.LOG_PRICE_STEP/2);tickBased=buyImbalance=sellImbalance=false;
        }
        Cell(long t,double low,double high,double buy,double sell,boolean partial,boolean buyImbalance,boolean sellImbalance){
            minute=t;this.low=low;this.high=high;center=low+(high-low)/2;this.buy=buy;this.sell=sell;this.partial=partial;
            archived=false;tickBased=true;this.buyImbalance=buyImbalance;this.sellImbalance=sellImbalance;
        }
    }
    public static final class Frame{
        public final State state;public final List<Cell> cells;public final int observedMinutes,partialMinutes,archivedMinutes,tickMinutes;public final long groupTicks;
        public final double maxSide;
        Frame(State s,List<Cell> cells,int n,int partial,int archived,double max){this(s,cells,n,partial,archived,max,0,0);}
        Frame(State s,List<Cell> cells,int n,int partial,int archived,double max,int tickMinutes,long groupTicks){state=s;this.cells=Collections.unmodifiableList(cells);observedMinutes=n;partialMinutes=partial;archivedMinutes=archived;maxSide=max;this.tickMinutes=tickMinutes;this.groupTicks=groupTicks;}
    }
    private static Frame empty(State s){return new Frame(s,Collections.emptyList(),0,0,0,0);}
    public static Frame capture(List<OrderFlow.Candle> flow,ChartViewport.Time time){return capture(flow,null,time);}
    public static Frame capture(List<OrderFlow.Candle> flow,ChartEvidence evidence,ChartViewport.Time time){
        if(time==null||time.width!=Market.MIN)return empty(State.REQUIRES_M1);
        if(time.span>30*Market.MIN)return empty(State.ZOOM_IN);
        TreeMap<Long,List<Cell>> byMinute=new TreeMap<>();
        if(evidence!=null)for(ChartEvidence.Minute minute:evidence.minutes){
            if(minute.t<time.start||minute.t+Market.MIN>time.end)continue;
            List<Cell> cells=new ArrayList<>();for(ChartEvidence.Bin b:minute.bins)cells.add(new Cell(minute.t,b.price,b.buy,b.sell,minute.partial,true));
            if(!cells.isEmpty())byMinute.put(minute.t,cells);
        }
        for(OrderFlow.Candle row:flow){
            if(row.t<time.start||row.t+Market.MIN>time.end)continue;
            List<Cell> old=byMinute.get(row.t);
            if(old!=null&&!old.get(0).partial&&row.footprintPartial)continue;
            List<Cell> cells=new ArrayList<>();
            for(int i=0;i<row.prices.length;i++){double p=row.prices[i],b=row.buys[i],s=row.sells[i];
                if(!Double.isFinite(p)||p<=0||!Double.isFinite(b)||!Double.isFinite(s)||b<0||s<0||!Double.isFinite(b+s)||b+s<=0)continue;
                cells.add(new Cell(row.t,p,b,s,row.footprintPartial,false));}
            if(!cells.isEmpty())byMinute.put(row.t,cells);
        }
        List<Cell> result=new ArrayList<>();int partial=0,archived=0;double max=0;
        for(List<Cell> cells:byMinute.values()){
            if(cells.get(0).partial)partial++;if(cells.get(0).archived)archived++;
            for(Cell cell:cells){result.add(cell);max=Math.max(max,Math.max(cell.buy,cell.sell));}
        }
        return result.isEmpty()?empty(State.NO_OBSERVATIONS):new Frame(State.AVAILABLE,result,byMinute.size(),partial,archived,max);
    }
    /** Adaptive integer grouping of actual exchange ticks. Legacy log bins remain clearly labelled.
     * Never replace a minute with a smaller observed aggregate or combine two versions of its trades. */
    public static Frame capturePro(List<OrderFlow.Candle> flow,ChartEvidence evidence,ChartTape.Snapshot tape,ChartViewport.Time time,long groupTicks){
        Frame old=capture(flow,evidence,time);if(tape==null||groupTicks<1||groupTicks>1000000000L||time==null||time.width!=Market.MIN||time.span>30*Market.MIN)return old;
        TreeMap<Long,List<Cell>> rows=new TreeMap<>();
        for(Cell cell:old.cells)rows.computeIfAbsent(cell.minute,k->new ArrayList<>()).add(cell);
        Map<Long,OrderFlow.Candle> aggregate=new HashMap<>();for(OrderFlow.Candle row:flow)aggregate.put(row.t,row);
        int tickMinutes=0;
        for(ChartTape.Minute m:tape.minutes){
            if(m.t<time.start||m.t+Market.MIN>time.end||m.partial)continue;
            OrderFlow.Candle a=aggregate.get(m.t);if(a==null)continue;
            List<Cell> previous=rows.get(m.t);
            if(previous!=null&&previous.get(0).archived&&!previous.get(0).partial&&a.aggregatePartial)continue;
            TreeMap<Long,double[]> bins=new TreeMap<>();double buy=0,sell=0;
            for(ChartTape.Tick k:m.ticks){long group=k.index/groupTicks;double[] q=bins.computeIfAbsent(group,g->new double[2]);q[0]+=k.buy;q[1]+=k.sell;buy+=k.buy;sell+=k.sell;}
            if(!close(buy,a.buy)||!close(sell,a.sell)||bins.isEmpty())continue;
            List<Cell> cells=new ArrayList<>();
            for(Map.Entry<Long,double[]> entry:bins.entrySet()){
                long k=entry.getKey();double[] v=entry.getValue(),lower=bins.get(k-1),higher=bins.get(k+1);
                boolean bi=!a.aggregatePartial&&lower!=null&&lower[1]>0&&v[0]/lower[1]>=3;
                boolean si=!a.aggregatePartial&&higher!=null&&higher[0]>0&&v[1]/higher[0]>=3;
                double low=(k*(double)groupTicks-.5)*m.tick,high=(k*(double)groupTicks+groupTicks-.5)*m.tick;
                if(!Double.isFinite(low)||!Double.isFinite(high)||high<=low){cells.clear();break;}
                cells.add(new Cell(m.t,Math.max(0,low),high,v[0],v[1],a.aggregatePartial,bi,si));
            }
            if(!cells.isEmpty()){rows.put(m.t,cells);tickMinutes++;}
        }
        if(tickMinutes==0)return old;
        int partial=0,archived=0;double max=0;List<Cell> out=new ArrayList<>();
        for(List<Cell> cells:rows.values()){
            if(cells.get(0).partial)partial++;if(cells.get(0).archived)archived++;
            for(Cell cell:cells){out.add(cell);max=Math.max(max,Math.max(cell.buy,cell.sell));}
        }
        return new Frame(State.AVAILABLE,out,rows.size(),partial,archived,max,tickMinutes,groupTicks);
    }
    private static boolean close(double a,double b){return Double.isFinite(a)&&Double.isFinite(b)&&Math.abs(a-b)<=Math.max(1e-8,Math.abs(b)*1e-8);}
    public static long groupTicks(ChartTape.Snapshot tape,double extent,float height,float rowHeight){
        if(tape==null||tape.minutes.isEmpty()||!Double.isFinite(extent)||extent<=0||height<=0||rowHeight<=0)return 0;
        double tick=tape.minutes.get(tape.minutes.size()-1).tick;
        double n=Math.ceil(extent*rowHeight/(height*tick));
        return Double.isFinite(n)&&n<=1000000000L?Math.max(1,(long)n):0;
    }
}
