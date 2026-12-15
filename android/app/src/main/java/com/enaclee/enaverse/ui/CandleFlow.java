package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.OrderFlow;
import com.enaclee.enaverse.data.ChartEvidence;
import static com.enaclee.enaverse.core.Market.MIN;
import java.util.*;

/** One display column per real price candle. UTC boundaries are identical to ChartSeries.
 * Unknown time buckets remain absent. A partially covered bucket retains its observed sides.
 * No tick interpolation, conversion of OHLC volume, or summing two snapshots of the same minute. */
final class CandleFlow {
    private CandleFlow(){}
    static final class Column {
        final long time;
        final double buy,sell;
        final boolean partial;
        Column(long time,double buy,double sell,boolean partial){
            this.time=time;this.buy=buy;this.sell=sell;this.partial=partial;
        }
        double total(){return buy+sell;}
        float center(ChartViewport.Time view){return view.x(time+view.width/2);}
    }
    static final class Frame {
        final Column[] columns;
        final int partial,missing;
        final double maximum;
        Frame(Column[] columns){
            this.columns=columns;
            int gaps=0,provisional=0;double peak=0;
            for(Column point:columns){
                if(point==null){gaps++;continue;}
                if(point.partial)provisional++;
                peak=Math.max(peak,point.total());
            }
            maximum=peak;partial=provisional;missing=gaps;
        }
    }

    private static boolean valid(double buy,double sell){
        return buy>=0&&sell>=0&&Double.isFinite(buy+sell)&&buy+sell>0;
    }
    private static final class Sum {
        double buy,sell;int count;boolean partial;
        void add(Column c){buy+=c.buy;sell+=c.sell;partial|=c.partial;count++;}
    }

    static Frame capture(List<ChartSeries.Candle> rows,long width,List<OrderFlow.Candle> flow,ChartEvidence archive){
        Column[] columns=new Column[rows.size()];
        if(rows.isEmpty()||width<=0)return new Frame(columns);
        if(width<MIN){
            for(int i=0;i<rows.size();i++){
                ChartSeries.Candle row=rows.get(i);
                if(valid(row.buyNotional,row.sellNotional))
                    columns[i]=new Column(row.t,row.buyNotional,row.sellNotional,row.partial);
            }
            return new Frame(columns);
        }
        if(width%MIN!=0)return new Frame(columns);
        long from=rows.get(0).t,to=rows.get(rows.size()-1).t+width;
        Map<Long,Column> minutes=new HashMap<>();
        if(archive!=null)for(ChartEvidence.Minute a:archive.minutes){
            if(a.t<from||a.t>=to||!valid(a.buy,a.sell))continue;
            minutes.put(a.t,new Column(a.t,a.buy,a.sell,a.aggregatePartial));
        }
        for(OrderFlow.Candle a:flow){
            if(a.t<from||a.t>=to||!valid(a.buy,a.sell))continue;
            Column old=minutes.get(a.t);
            if(old!=null&&!old.partial&&a.aggregatePartial)continue;
            minutes.put(a.t,new Column(a.t,a.buy,a.sell,a.aggregatePartial));
        }
        Map<Long,Sum> sums=new HashMap<>();
        for(Column a:minutes.values()){
            long bucket=a.time-a.time%width;
            sums.computeIfAbsent(bucket,k->new Sum()).add(a);
        }
        for(int i=0;i<rows.size();i++){
            ChartSeries.Candle row=rows.get(i);Sum sum=sums.get(row.t);
            if(sum!=null&&valid(sum.buy,sum.sell))
                columns[i]=new Column(row.t,sum.buy,sum.sell,row.partial||row.conflict||sum.partial||sum.count!=width/MIN);
        }
        return new Frame(columns);
    }

    /** Tier relative to the market's recorded P99 before each execution. No participant identity. */
    static int tier(double notional,double threshold){
        if(!Double.isFinite(notional)||!Double.isFinite(threshold)||threshold<=0||notional<=threshold)return 0;
        return notional>=5*threshold?5:notional>=2*threshold?2:1;
    }
}
