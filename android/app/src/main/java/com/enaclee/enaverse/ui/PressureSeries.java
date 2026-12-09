package com.enaclee.enaverse.ui;
import java.util.*;
/** Local observed 120s trace. A hole remains a hole; ticks are not trades or institutional identities. */
public final class PressureSeries {
    public static final long WINDOW=120000,GAP=2000;
    public static final class Point {
        public final long at;public final double spread,delta,queue;
        Point(long at,double spread,double delta,double queue){this.at=at;this.spread=spread;this.delta=delta;this.queue=queue;}
    }
    private String market="";private final ArrayDeque<Point> rows=new ArrayDeque<>();
    public void add(String id,long at,long now,double spread,double delta,double queue){
        if(!market.equals(id)){market=id;rows.clear();}
        while(!rows.isEmpty()&&now-rows.peekFirst().at>WINDOW)rows.removeFirst();
        if(at<=0||at>now||now-at>GAP)return;
        spread=Double.isFinite(spread)&&spread>=0?spread:Double.NaN;
        delta=Double.isFinite(delta)&&Math.abs(delta)<=1?delta:Double.NaN;
        queue=Double.isFinite(queue)&&Math.abs(queue)<=1?queue:Double.NaN;
        if(!Double.isFinite(spread)&&!Double.isFinite(delta)&&!Double.isFinite(queue))return;
        if(!rows.isEmpty()&&at-rows.peekLast().at<250)return;
        rows.addLast(new Point(at,spread,delta,queue));while(rows.size()>480)rows.removeFirst();
    }
    public void clear(){rows.clear();market="";}
    public List<Point> points(){return new ArrayList<>(rows);}
}
