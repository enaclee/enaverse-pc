package com.enaclee.enaverse.ui;
import java.util.*;
import com.enaclee.enaverse.core.ChartSeries;
/** Trailing closed-candle return over 5 intervals and realized RMS log return over 20.
 * No use of forming, disputed or missing candles. Values dated at close, not open. */
public final class MomentumSeries{
    private MomentumSeries(){}
    public static final class Point{
        public final long at;public final double momentum,volatility,acceleration,shortRms,volatilityRatio;
        Point(long at,double m,double v,double acceleration,double shortRms){this.at=at;momentum=m;volatility=v;this.acceleration=acceleration;this.shortRms=shortRms;volatilityRatio=v>0?shortRms/v:Double.NaN;}
    }
    public static List<Point> capture(List<ChartSeries.Candle> candles,long width,long now,long start,long end){
        if(width<60000||width>14400000||end<=start)return Collections.emptyList();
        List<Point> out=new ArrayList<>();int contiguous=0;long prev=Long.MIN_VALUE;
        for(int i=0;i<candles.size();i++){
            ChartSeries.Candle b=candles.get(i);
            if(b.partial||b.conflict||b.t>now-width||!Double.isFinite(b.c)||b.c<=0){contiguous=0;prev=Long.MIN_VALUE;continue;}
            contiguous=prev!=Long.MIN_VALUE&&b.t==prev+width?contiguous+1:1;prev=b.t;
            long at=b.t+width;if(contiguous<21||at<start||at>end)continue;
            double m=(Math.log(b.c)-Math.log(candles.get(i-5).c))*10000,sum=0,shortSum=0;
            double previous=(Math.log(candles.get(i-1).c)-Math.log(candles.get(i-6).c))*10000;
            for(int j=i-19;j<=i;j++){double r=(Math.log(candles.get(j).c)-Math.log(candles.get(j-1).c))*10000;sum+=r*r;if(j>i-5)shortSum+=r*r;}
            double v=Math.sqrt(sum/20);
            if(Double.isFinite(m)&&Double.isFinite(v))out.add(new Point(at,m,v,m-previous,Math.sqrt(shortSum/5)));
        }
        return Collections.unmodifiableList(out);
    }
}
