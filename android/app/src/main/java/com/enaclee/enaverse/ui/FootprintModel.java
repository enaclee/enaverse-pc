package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.data.ChartEvidence;
/** Read-only display of actual observed regular executions, not a reconstruction of exact ticks.
 * Limit dense rendering to 30 minute intervals; no merging across time or filling missing bins. */
public final class FootprintModel {
    private FootprintModel(){}
    public enum State{AVAILABLE,REQUIRES_M1,ZOOM_IN,NO_OBSERVATIONS}
    public static final class Cell{
        public final long minute;
        public final double center,low,high,buy,sell;
        public final boolean partial,archived;
        Cell(long t,double center,double buy,double sell,boolean partial,boolean archived){
            minute=t;this.center=center;this.buy=buy;this.sell=sell;this.partial=partial;this.archived=archived;
            low=center*Math.exp(-OrderFlow.LOG_PRICE_STEP/2);high=center*Math.exp(OrderFlow.LOG_PRICE_STEP/2);
        }
    }
    public static final class Frame{
        public final State state;public final List<Cell> cells;public final int observedMinutes,partialMinutes,archivedMinutes;
        public final double maxSide;
        Frame(State s,List<Cell> cells,int n,int partial,int archived,double max){state=s;this.cells=Collections.unmodifiableList(cells);observedMinutes=n;partialMinutes=partial;archivedMinutes=archived;maxSide=max;}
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
}
