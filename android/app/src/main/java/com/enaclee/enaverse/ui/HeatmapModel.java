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
        TreeMap<Long,Sample> rows=new TreeMap<>();
        if(e!=null)for(ChartEvidence.Depth d:e.depth){if(d.publishedAt<t.start||d.publishedAt>=t.end)continue;List<Level> levels=new ArrayList<>();for(ChartEvidence.Level l:d.levels)levels.add(new Level(l.price,l.quantity,l.bid));rows.put(d.publishedAt,new Sample(d.publishedAt,false,levels));}
        if(tape!=null)for(ChartTape.Depth d:tape.depth){if(d.at<t.start||d.at>=t.end)continue;List<Level> levels=new ArrayList<>();for(ChartTape.Level l:d.levels)levels.add(new Level(l.price,l.quantity,l.bid));rows.put(d.at,new Sample(d.at,true,levels));}
        TreeMap<Integer,Sample> pixels=new TreeMap<>();int maxSlices=Math.max(1,Math.min(240,(int)((t.right-t.left)/2)));int live=0;
        for(Sample s:rows.values()){
            if(s.live)live++;
            int bin=(int)Math.floor((s.publishedAt-t.start)/(double)t.span*maxSlices);
            pixels.put(bin,s);
        }
        double max=0;for(Sample s:pixels.values())for(Level l:s.levels)max=Math.max(max,l.quantity);
        return new Frame(pixels.isEmpty()?State.NO_OBSERVATIONS:State.AVAILABLE,new ArrayList<>(pixels.values()),max,rows.size(),live);
    }
}
