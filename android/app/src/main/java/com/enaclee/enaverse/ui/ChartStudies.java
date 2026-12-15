package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.ChartSeries;
import com.enaclee.enaverse.core.Market;
/** Causal chart studies. No future samples, no gap filling and no predictive claims. */
public final class ChartStudies {
    private ChartStudies(){}
    public static final int PERIOD=20,RANGE_PERIOD=10;
    public static final class Point {
        public final long at;public final double mean,upper,lower,ema,rangeHigh,rangeLow;
        Point(long at,double mean,double upper,double lower,double ema,double hi,double lo){this.at=at;this.mean=mean;this.upper=upper;this.lower=lower;this.ema=ema;rangeHigh=hi;rangeLow=lo;}
    }
    public static List<Point> calculate(List<ChartSeries.Candle> candles,long width,long now){
        if(width<=0)throw new IllegalArgumentException("interval");
        ArrayDeque<ChartSeries.Candle> window=new ArrayDeque<>();ArrayList<Point> out=new ArrayList<>(candles.size());
        long previous=-1;double ema=Double.NaN;
        for(ChartSeries.Candle b:candles){
            boolean forming=width==Market.MIN&&b.t<=now&&now-b.t<width;
            if(previous>=0&&b.t-previous!=width||b.conflict||b.partial&&!forming||b.t>now){window.clear();ema=Double.NaN;}
            previous=b.t;
            if(b.t>now||b.conflict||b.partial&&!forming)continue;
            double hi=Double.NaN,lo=Double.NaN;
            if(window.size()>=RANGE_PERIOD){hi=0;lo=Double.POSITIVE_INFINITY;int skip=window.size()-RANGE_PERIOD;for(ChartSeries.Candle a:window){if(skip-->0)continue;hi=Math.max(hi,a.h);lo=Math.min(lo,a.l);}}
            window.addLast(b);if(window.size()>PERIOD)window.removeFirst();
            double mean=Double.NaN,upper=Double.NaN,lower=Double.NaN;
            if(window.size()==PERIOD){
                double sum=0;for(ChartSeries.Candle a:window)sum+=a.c;mean=sum/PERIOD;
                double sq=0;for(ChartSeries.Candle a:window){double d=a.c-mean;sq+=d*d;}double dev=Math.sqrt(sq/PERIOD);
                upper=mean+2*dev;lower=mean-2*dev;
                ema=Double.isFinite(ema)?ema+(b.c-ema)*2/(PERIOD+1):mean;
            }
            out.add(new Point(b.t,mean,upper,lower,ema,hi,lo));
        }
        return out;
    }
    public static final class Weighted {
        public final long at;public final double value;
        Weighted(long at,double value){this.at=at;this.value=value;}
    }
    /** Rolling approximate VWAP on 20 contiguous closed M1 bars, HLC3 weighted by base volume. */
    public static List<Weighted> vwap(List<Market.Bar> bars,long now){
        return vwap(bars,now,Collections.emptySet());
    }
    static List<Weighted> vwap(List<Market.Bar> bars,long now,Set<Long> disputed){
        ArrayDeque<Market.Bar> w=new ArrayDeque<>();ArrayList<Weighted> out=new ArrayList<>();long prev=-1;
        for(Market.Bar b:bars){
            if(b.t+Market.MIN>now)break;
            if(prev>=0&&b.t-prev!=Market.MIN)w.clear();prev=b.t;
            if(disputed.contains(b.t)){w.clear();continue;}
            w.addLast(b);if(w.size()>PERIOD)w.removeFirst();
            if(w.size()!=PERIOD)continue;
            double v=0,pv=0;for(Market.Bar a:w){v+=a.v;pv+=(a.h+a.l+a.c)/3*a.v;}
            if(v>0&&Double.isFinite(pv))out.add(new Weighted(b.t+Market.MIN,pv/v));
        }return out;
    }
}
