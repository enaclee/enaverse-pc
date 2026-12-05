package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
/** Read-only display of actual observed regular executions, not a reconstruction of exact ticks.
 * Limit dense rendering to 30 minute intervals; no merging across time or filling missing bins. */
public final class FootprintModel {
    private FootprintModel(){}
    public enum State{AVAILABLE,REQUIRES_M1,ZOOM_IN,NO_OBSERVATIONS}
    public static final class Cell{
        public final long minute;
        public final double center,low,high,buy,sell;
        public final boolean partial;
        Cell(long t,double center,double buy,double sell,boolean partial){
            minute=t;this.center=center;this.buy=buy;this.sell=sell;this.partial=partial;
            low=center*Math.exp(-OrderFlow.LOG_PRICE_STEP/2);high=center*Math.exp(OrderFlow.LOG_PRICE_STEP/2);
        }
    }
    public static final class Frame{
        public final State state;public final List<Cell> cells;public final int observedMinutes,partialMinutes;
        public final double maxSide;
        Frame(State s,List<Cell> cells,int n,int partial,double max){state=s;this.cells=Collections.unmodifiableList(cells);observedMinutes=n;partialMinutes=partial;maxSide=max;}
    }
    private static Frame empty(State s){return new Frame(s,Collections.emptyList(),0,0,0);}
    public static Frame capture(List<OrderFlow.Candle> flow,ChartViewport.Time time){
        if(time==null||time.width!=Market.MIN)return empty(State.REQUIRES_M1);
        if(time.span>30*Market.MIN)return empty(State.ZOOM_IN);
        List<Cell> result=new ArrayList<>();int n=0,partial=0;double max=0;
        for(OrderFlow.Candle row:flow){
            if(row.t<time.start||row.t+Market.MIN>time.end)continue;
            int before=result.size();
            for(int i=0;i<row.prices.length;i++){
                double p=row.prices[i],b=row.buys[i],s=row.sells[i];
                if(!Double.isFinite(p)||p<=0||!Double.isFinite(b)||!Double.isFinite(s)||b<0||s<0||b+s<=0)continue;
                result.add(new Cell(row.t,p,b,s,row.footprintPartial));max=Math.max(max,Math.max(b,s));
            }
            if(result.size()>before){n++;if(row.footprintPartial)partial++;}
        }
        return result.isEmpty()?empty(State.NO_OBSERVATIONS):new Frame(State.AVAILABLE,result,n,partial,max);
    }
}
