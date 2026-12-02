package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Closed contiguous bars only; swing pivots require two subsequent closed bars. */
public final class Structure {
    public static List<Bar> tail(NavigableMap<Long,Bar> map,int max){
        ArrayList<Bar> a=new ArrayList<>();long prev=0;
        for(Bar b:map.descendingMap().values()){if(prev!=0&&prev-b.t!=MIN)break;a.add(b);prev=b.t;if(a.size()==max)break;}
        Collections.reverse(a);return a;
    }
    public static final class Result{
        public final double support,resistance,volatility,move5,relativeVolume,trendSlope,atr,previousHigh,previousLow;public final String state;public final int n;
        Result(double s,double r,double vol,double move,double rv,double slope,double atr,double hi,double lo,String state,int n){support=s;resistance=r;volatility=vol;move5=move;relativeVolume=rv;trendSlope=slope;this.atr=atr;previousHigh=hi;previousLow=lo;this.state=state;this.n=n;}
    }
    public static Result analyze(List<Bar> a){
        int n=a.size();if(n<31)return null;Bar end=a.get(n-1);double c=end.c;
        double support=Double.NaN,res=Double.NaN,hi=-Double.MAX_VALUE,lo=Double.MAX_VALUE;
        for(int i=Math.max(2,n-121);i<n-2;i++){
            Bar b=a.get(i);boolean high=true,low=true;
            for(int j=i-2;j<=i+2;j++)if(j!=i){high&=b.h>a.get(j).h;low&=b.l<a.get(j).l;}
            // Exclude the two bars next to current to keep levels known before the last candle.
            if(i+2>=n-1)continue;
            if(high&&b.h>=c&&(Double.isNaN(res)||b.h<res))res=b.h;
            if(low&&b.l<=c&&(Double.isNaN(support)||b.l>support))support=b.l;
        }
        for(int i=n-31;i<n-1;i++){hi=Math.max(hi,a.get(i).h);lo=Math.min(lo,a.get(i).l);}
        double sum=0,sq=0,tr=0;double[] volumes=new double[30];double sx=0,sy=0,sxx=0,sxy=0;
        for(int i=n-30;i<n;i++){Bar b=a.get(i),prev=a.get(i-1);double x=bps(b.c,prev.c);sum+=x;sq+=x*x;tr+=Math.max(b.h-b.l,Math.max(Math.abs(b.h-prev.c),Math.abs(b.l-prev.c)));volumes[i-(n-30)]=prev.v;double t=i-(n-30);sx+=t;sy+=b.c;sxx+=t*t;sxy+=t*b.c;}
        Arrays.sort(volumes);double med=(volumes[14]+volumes[15])/2;
        String state=end.c>hi?"CLOSE_ABOVE_30M_HIGH":end.c<lo?"CLOSE_BELOW_30M_LOW":end.h>hi?"UPPER_WICK_REJECTION":end.l<lo?"LOWER_WICK_REJECTION":"INSIDE_RANGE";
        return new Result(support,res,Math.sqrt(Math.max(0,(sq-sum*sum/30)/29)),bps(c,a.get(n-6).c),med>0?end.v/med:Double.NaN,(30*sxy-sx*sy)/(30*sxx-sx*sx),tr/30,hi,lo,state,n);
    }
}
