package com.enaclee.enaverse.ui;

import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.core.Market.Bar;
import com.enaclee.enaverse.core.Structure;
import static com.enaclee.enaverse.core.Market.*;
import java.util.List;

/** Display-only projection of Structure on a contiguous, undisputed M1 suffix.
 * A level cannot be drawn before its confirming bars have closed. */
final class ChartLevels {
    final double support,resistance;
    final long supportFrom,resistanceFrom;
    final boolean floor30,ceiling30;

    private ChartLevels(List<Bar> bars,Structure.Result levels,double mid){
        double floor=levels.support,ceiling=levels.resistance;
        floor30=!positive(floor)||floor>mid;
        ceiling30=!positive(ceiling)||ceiling<mid;
        if(floor30)floor=levels.previousLow;
        if(ceiling30)ceiling=levels.previousHigh;
        support=floor<=mid?floor:Double.NaN;
        resistance=ceiling>=mid&&ceiling!=support?ceiling:Double.NaN;
        supportFrom=confirmed(bars,support,floor30,true);
        resistanceFrom=confirmed(bars,resistance,ceiling30,false);
    }

    private static long confirmed(List<Bar> bars,double level,boolean range,boolean floor){
        if(!positive(level))return Long.MAX_VALUE;
        long last=bars.get(bars.size()-1).t;
        if(range)return last;
        // The last matching extremum is conservative if the same price occurred twice.
        for(int i=bars.size()-4;i>=2;i--){
            Bar b=bars.get(i);
            if((floor?b.l:b.h)==level)return b.t+3*MIN;
        }
        return last;
    }

    static ChartLevels confirmed(Engine.View view,long now){
        if(view.quote==null||!view.barsFresh(now)||!view.analysisPause.isEmpty()||view.quote.publishedAt>now||
                view.quote.age(now,android.os.SystemClock.elapsedRealtime())>2000)return null;
        return fromClosed(view.bars,view.disputedBars,now,view.quote.mid());
    }

    static ChartLevels fromClosed(List<Bar> bars,java.util.Set<Long> disputed,long now,double mid){
        if(!positive(mid)||bars.isEmpty())return null;
        long closed=now-now%MIN-MIN;
        int i=bars.size()-1;
        while(i>=0&&bars.get(i).t>closed)i--;
        int end=i+1;
        while(i>=0&&end-i<=124&&bars.get(i).t==closed&&!disputed.contains(closed)){
            i--;closed-=MIN;
        }
        if(end-i-1<31)return null;
        List<Bar> confirmed=bars.subList(i+1,end);
        return new ChartLevels(confirmed,Structure.analyze(confirmed),mid);
    }
}
