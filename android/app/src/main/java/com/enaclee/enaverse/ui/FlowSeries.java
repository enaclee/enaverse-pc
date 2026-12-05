package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.data.ChartEvidence;
/** Descriptive execution delta, exact UTC M1 windows. CVD is local to each contiguous complete segment. */
public final class FlowSeries{
    private FlowSeries(){}
    public static final class Point{
        public final long t;
        public final double buy,sell,delta,cvd;
        public final boolean partial,archived,segmentStart;
        Point(long t,double buy,double sell,boolean partial,boolean archived,double cvd,boolean start){
            this.t=t;this.buy=buy;this.sell=sell;delta=buy-sell;this.partial=partial;this.archived=archived;this.cvd=cvd;segmentStart=start;
        }
    }
    public static List<Point> capture(List<OrderFlow.Candle> flow,ChartEvidence evidence,ChartViewport.Time tv){
        if(tv==null||tv.span>360*Market.MIN)return Collections.emptyList();
        TreeMap<Long,Point> rows=new TreeMap<>();
        if(evidence!=null)for(ChartEvidence.Minute a:evidence.minutes)if(inside(a.t,tv)&&valid(a.buy,a.sell))
            rows.put(a.t,new Point(a.t,a.buy,a.sell,a.aggregatePartial,true,Double.NaN,false));
        for(OrderFlow.Candle a:flow)if(inside(a.t,tv)&&valid(a.buy,a.sell)){
            Point old=rows.get(a.t);if(old!=null&&!old.partial&&a.aggregatePartial)continue;
            rows.put(a.t,new Point(a.t,a.buy,a.sell,a.aggregatePartial,false,Double.NaN,false));
        }
        List<Point> out=new ArrayList<>(rows.size());long prev=Long.MIN_VALUE;double sum=0;
        for(Point a:rows.values()){
            boolean start=prev==Long.MIN_VALUE||a.t!=prev+Market.MIN;
            if(a.partial){out.add(a);prev=Long.MIN_VALUE;sum=0;continue;}
            if(start)sum=0;sum+=a.delta;
            if(!Double.isFinite(sum)){out.add(new Point(a.t,a.buy,a.sell,true,a.archived,Double.NaN,false));prev=Long.MIN_VALUE;sum=0;continue;}
            out.add(new Point(a.t,a.buy,a.sell,false,a.archived,sum,start));prev=a.t;
        }
        return Collections.unmodifiableList(out);
    }
    private static boolean inside(long t,ChartViewport.Time tv){return t>=tv.start&&t+Market.MIN<=tv.end;}
    private static boolean valid(double b,double s){return Double.isFinite(b)&&Double.isFinite(s)&&b>=0&&s>=0&&Double.isFinite(b+s)&&b+s>0;}
}
