package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Causal closed M1 structure. A pivot is known only after two right-hand bars. */
public final class ScalpStructure {
    public static final class Event {
        public final long at;public final double price;public final String label;public final int direction;
        Event(long at,double price,String label,int direction){this.at=at;this.price=price;this.label=label;this.direction=direction;}
    }
    public static final class Result {
        public final List<Event> events;public final long from,to;public final double low,high;
        Result(List<Event> e,long f,long t,double l,double h){events=Collections.unmodifiableList(new ArrayList<>(e));from=f;to=t;low=l;high=h;}
        public boolean balance(){return from>0&&positive(low)&&high>low;}
    }
    public static Result compute(NavigableMap<Long,Bar> history){
        List<Bar> a=Structure.tail(history,160);List<Event> events=new ArrayList<>();
        double swingHigh=Double.NaN,swingLow=Double.NaN,hi=Double.NaN,lo=Double.NaN;long from=0,to=0;int lastBreak=0;
        for(int i=4;i<a.size();i++){
            Bar b=a.get(i);int k=i-2;Bar pivot=a.get(k);boolean upper=true,lower=true;
            for(int j=k-2;j<=k+2;j++)if(j!=k){upper&=pivot.h>a.get(j).h;lower&=pivot.l<a.get(j).l;}
            // Evaluate break against previously confirmed swings before adding pivots confirmed now.
            double tol=b.c*.0001;
            if(positive(swingHigh)&&b.c>swingHigh+tol){events.add(new Event(b.t+MIN,swingHigh,lastBreak<0?"Смена вверх":"Пробой вверх",1));lastBreak=1;swingHigh=Double.NaN;}
            else if(positive(swingHigh)&&b.h>swingHigh+tol&&b.c<swingHigh){events.add(new Event(b.t+MIN,swingHigh,"Ложный вынос", -1));}
            if(positive(swingLow)&&b.c<swingLow-tol){events.add(new Event(b.t+MIN,swingLow,lastBreak>0?"Смена вниз":"Пробой вниз",-1));lastBreak=-1;swingLow=Double.NaN;}
            else if(positive(swingLow)&&b.l<swingLow-tol&&b.c>swingLow){events.add(new Event(b.t+MIN,swingLow,"Ложный вынос",1));}
            if(upper)swingHigh=pivot.h;if(lower)swingLow=pivot.l;
            if(i==a.size()-1&&i>=20){
                double h=0,l=Double.POSITIVE_INFINITY,tr=0;
                for(int j=i-20;j<i;j++){Bar x=a.get(j);h=Math.max(h,x.h);l=Math.min(l,x.l);tr+=x.h-x.l;}
                double range=h-l;int top=0,bottom=0;boolean wasTop=false,wasBottom=false;
                for(int j=i-20;j<i;j++){Bar x=a.get(j);boolean t=x.h>=h-range*.15,d=x.l<=l+range*.15;if(t&&!wasTop)top++;if(d&&!wasBottom)bottom++;wasTop=t;wasBottom=d;}
                if(range>0&&range<=5*tr/20&&top>=2&&bottom>=2&&Math.abs(a.get(i-1).c-a.get(i-20).o)<=range*.4&&b.c>=l&&b.c<=h){from=a.get(i-20).t;to=b.t+MIN;lo=l;hi=h;}
            }
        }
        MarketContext.Retest r=MarketContext.retest(a);
        if(r!=null){String label=null;switch(r.state){case "ACCEPTED_BREAKOUT":label="Подтверждённый пробой";break;case "RETEST_TOUCHED":label="Касание ретеста";break;case "RETEST_HELD":label="Ретест удержан";break;case "FAILED_BREAKOUT":label="Пробой не удержан";break;default:break;}if(label!=null)events.add(new Event(r.trigger+(r.age+1L)*MIN,r.level,label,r.direction));}
        events.sort(Comparator.comparingLong(x->x.at));return new Result(events.subList(Math.max(0,events.size()-18),events.size()),from,to,lo,hi);
    }
}
