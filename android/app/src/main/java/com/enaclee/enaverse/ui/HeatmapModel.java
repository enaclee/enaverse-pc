package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.data.ChartEvidence;
import com.enaclee.enaverse.core.Market;
/** Sampled depth, not continuous liquidity or interpolated history. */
public final class HeatmapModel{
    private HeatmapModel(){}
    public enum State{AVAILABLE,ZOOM_IN,NO_OBSERVATIONS}
    public static final class Frame{
        public final State state;public final List<ChartEvidence.Depth> samples;public final double maxQuantity;
        Frame(State s,List<ChartEvidence.Depth> rows,double max){state=s;samples=Collections.unmodifiableList(rows);maxQuantity=max;}
    }
    public static Frame capture(ChartEvidence e,ChartViewport.Time t){
        if(t==null||t.span>120*Market.MIN)return new Frame(State.ZOOM_IN,Collections.emptyList(),0);
        List<ChartEvidence.Depth> rows=new ArrayList<>();double max=0;
        if(e!=null)for(ChartEvidence.Depth d:e.depth){if(d.publishedAt<t.start||d.publishedAt>=t.end)continue;rows.add(d);for(ChartEvidence.Level l:d.levels)max=Math.max(max,l.quantity);}
        return new Frame(rows.isEmpty()?State.NO_OBSERVATIONS:State.AVAILABLE,rows,max);
    }
}
