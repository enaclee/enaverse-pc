package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.VenueMatrix;
import java.util.Arrays;
import java.math.BigDecimal;

/** Descriptive range across independent venues. Never a replacement for a Bybit print. */
final class VenueRange {
    final int count;
    final double low, high, median;
    private VenueRange(int count,double low,double high,double median){
        this.count=count;this.low=low;this.high=high;this.median=median;
    }
    private static boolean eligible(VenueMatrix.Print x, long now, long mono) {
        return x != null && x.at <= now && x.age(now,mono) <= VenueMatrix.ALIGN_MS;
    }
    /** UI only. Never feed an alternate reference into the Bybit archive or study. */
    double versusMedian(VenueMatrix.Print x,long now,long mono){
        if(!Double.isFinite(median)||!eligible(x,now,mono))return Double.NaN;
        double gap=(x.price/median-1)*10000;
        return Double.isFinite(gap)?gap:Double.NaN;
    }
    static VenueRange observed(VenueMatrix.Frame f,long now,long mono){
        double[] prices=new double[f.rows.size()];
        int count=0;
        if(f.current(now,mono))for(VenueMatrix.Row row:f.rows){
            VenueMatrix.Print x=row.print;
            if(eligible(x,now,mono))prices[count++]=x.price;
        }
        if(count<3)return new VenueRange(count,Double.NaN,Double.NaN,Double.NaN);
        Arrays.sort(prices,0,count);
        int middle=count/2;
        // Preserve the midpoint of the two decimal quotes, including sub-tick precision.
        double median=count%2==0?BigDecimal.valueOf(prices[middle-1])
                .add(BigDecimal.valueOf(prices[middle])).divide(BigDecimal.valueOf(2)).doubleValue():prices[middle];
        return new VenueRange(count,prices[0],prices[count-1],median);
    }
}
