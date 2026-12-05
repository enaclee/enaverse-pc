package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.data.ChartEvidence;
import com.enaclee.enaverse.core.*;
/** Actual sampled L50 states. Decimation picks one real observation per pixel group, never interpolation. */
public final class HeatmapModel{
    private HeatmapModel(){}
    public enum State{AVAILABLE,ZOOM_IN,NO_OBSERVATIONS}
    public static final class Level{
        public final double price,quantity;public final boolean bid;
        Level(double p,double q,boolean bid){price=p;quantity=q;this.bid=bid;}
    }
    public static final class Sample{
        public final long publishedAt;public final boolean live;public final List<Level> levels;
        Sample(long t,boolean live,List<Level> levels){publishedAt=t;this.live=live;this.levels=Collections.unmodifiableList(levels);}
    }
    public static final class Frame{
        public final State state;public final List<Sample> samples;public final double maxQuantity;public final int observed,live;
        Frame(State s,List<Sample> rows,double max,int observed,int live){state=s;samples=Collections.unmodifiableList(rows);maxQuantity=max;this.observed=observed;this.live=live;}
    }
    public static Frame capture(ChartEvidence e,ChartViewport.Time t){return capture(e,null,t);}
    public static Frame capture(ChartEvidence e,ChartTape.Snapshot tape,ChartViewport.Time t){
        if(t==null||t.span>120*Market.MIN)return new Frame(State.ZOOM_IN,Collections.emptyList(),0,0,0);
        TreeMap<Long,Object> rows=new TreeMap<>();
        if(e!=null)for(ChartEvidence.Depth d:e.depth)if(d.publishedAt>=t.start&&d.publishedAt<t.end)rows.put(d.publishedAt,d);
        if(tape!=null)for(ChartTape.Depth d:tape.depth)if(d.at>=t.start&&d.at<t.end)rows.put(d.at,d);
        TreeMap<Integer,Map.Entry<Long,Object>> pixels=new TreeMap<>();int maxSlices=Math.max(1,Math.min(160,(int)((t.right-t.left)/2)));int live=0;
        for(Map.Entry<Long,Object> item:rows.entrySet()){
            if(item.getValue() instanceof ChartTape.Depth)live++;
            int bin=(int)Math.floor((item.getKey()-t.start)/(double)t.span*maxSlices);
            pixels.put(bin,item);
        }
        List<Sample> samples=new ArrayList<>();double max=0;
        for(Map.Entry<Long,Object> item:pixels.values()){
            boolean current=item.getValue() instanceof ChartTape.Depth;List<Level> levels=new ArrayList<>();
            if(current){for(ChartTape.Level l:((ChartTape.Depth)item.getValue()).levels)levels.add(new Level(l.price,l.quantity,l.bid));}
            else{for(ChartEvidence.Level l:((ChartEvidence.Depth)item.getValue()).levels)levels.add(new Level(l.price,l.quantity,l.bid));}
            for(Level l:levels)max=Math.max(max,l.quantity);samples.add(new Sample(item.getKey(),current,levels));
        }
        return new Frame(samples.isEmpty()?State.NO_OBSERVATIONS:State.AVAILABLE,samples,max,rows.size(),live);
    }
}
