package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** UTC aligned, completed higher timeframe windows and causal breakout/retest state. */
public final class MarketContext {
    public static final class Frame{
        public final int minutes,count;public final double high,low,rms,change;public final long endAt;
        Frame(int m,int n,double h,double l,double r,double c,long endAt){minutes=m;count=n;high=h;low=l;rms=r;change=c;this.endAt=endAt;}
    }
    public static List<Frame> frames(List<Bar> bars){
        List<Frame> out=new ArrayList<>();
        for(int minutes:new int[]{5,15,60,240}){
            long width=minutes*MIN;TreeMap<Long,List<Bar>> bins=new TreeMap<>();
            for(Bar b:bars)bins.computeIfAbsent(b.t-b.t%width,k->new ArrayList<>()).add(b);
            List<Bar> complete=new ArrayList<>();
            for(Map.Entry<Long,List<Bar>> e:bins.entrySet()){
                List<Bar> a=e.getValue();if(a.size()!=minutes)continue;boolean valid=true;double high=0,low=Double.POSITIVE_INFINITY,v=0;
                for(int i=0;i<minutes;i++){Bar b=a.get(i);if(b.t!=e.getKey()+i*MIN){valid=false;break;}high=Math.max(high,b.h);low=Math.min(low,b.l);v+=b.v;}
                if(valid)complete.add(new Bar(e.getKey(),a.get(0).o,high,low,a.get(minutes-1).c,v));
            }
            if(complete.isEmpty())continue;
            int last=complete.size()-1,first=last;
            while(first>0&&last-first<29&&complete.get(first).t-complete.get(first-1).t==width)first--;
            double high=0,low=Double.POSITIVE_INFINITY,sq=0;int n=last-first+1;
            for(int i=first;i<=last;i++){Bar b=complete.get(i);high=Math.max(high,b.h);low=Math.min(low,b.l);if(i>first){double r=bps(b.c,complete.get(i-1).c);sq+=r*r;}}
            out.add(new Frame(minutes,n,high,low,n>1?Math.sqrt(sq/(n-1)):Double.NaN,bps(complete.get(last).c,complete.get(first).o),complete.get(last).t+width));
        }
        return Collections.unmodifiableList(out);
    }
    public static final class Retest{
        public final String state;public final int direction,age;public final double level,tolerance;public final long trigger;
        Retest(String s,int d,int a,double l,double tol,long t){state=s;direction=d;age=a;level=l;tolerance=tol;trigger=t;}
    }
    public static Retest retest(List<Bar> a){
        int n=a.size();if(n<31)return null;Retest result=null;int trigger=-1,phase=0,dir=0;double level=0,tol=0;
        for(int i=Math.max(30,n-120);i<n;i++){
            Bar b=a.get(i);
            if(trigger>=0&&(i-trigger>15||i>0&&b.t-a.get(i-1).t!=MIN)){trigger=-1;phase=0;result=null;}
            if(trigger>=0){
                int age=i-trigger;double close=dir*(b.c-level);
                if(close< -tol){result=new Retest("FAILED_BREAKOUT",dir,age,level,tol,a.get(trigger).t);trigger=-1;phase=0;continue;}
                if(phase==0&&age==1){
                    if(close>tol){phase=1;result=new Retest("ACCEPTED_BREAKOUT",dir,age,level,tol,a.get(trigger).t);}
                    else {result=new Retest("BREAKOUT_NOT_CONFIRMED",dir,age,level,tol,a.get(trigger).t);trigger=-1;}
                    continue;
                }
                if(phase==1){
                    boolean touch=dir==1?b.l<=level+tol:b.h>=level-tol;
                    if(touch){phase=2;result=new Retest("RETEST_TOUCHED",dir,age,level,tol,a.get(trigger).t);}
                    else result=new Retest("ACCEPTED_BREAKOUT",dir,age,level,tol,a.get(trigger).t);
                }else if(phase==2&&close>2*tol){result=new Retest("RETEST_HELD",dir,age,level,tol,a.get(trigger).t);trigger=-1;phase=0;}
                continue;
            }
            double hi=0,lo=Double.POSITIVE_INFINITY,tr=0;boolean contiguous=true;
            for(int j=i-30;j<i;j++){Bar x=a.get(j);if(a.get(j+1).t-x.t!=MIN){contiguous=false;break;}hi=Math.max(hi,x.h);lo=Math.min(lo,x.l);tr+=x.h-x.l;}
            if(!contiguous)continue;tol=Math.max(tr/30*.35,b.c*.0001);
            if(b.c>hi+tol||b.c<lo-tol){dir=b.c>hi+tol?1:-1;level=dir==1?hi:lo;trigger=i;phase=0;result=new Retest("BREAKOUT_CANDIDATE",dir,0,level,tol,b.t);}
        }
        if(result!=null&&a.get(n-1).t-result.trigger>15*MIN)return null;
        return result;
    }
}
