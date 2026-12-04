package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Timestamp joins only. No zero filling, no same-symbol spot/linear collisions. */
public final class CrossMarket {
    public static double ret(NavigableMap<Long,Bar> m,long t,int h){
        if(m==null)return Double.NaN;Bar a=m.get(t-h*MIN),b=m.get(t);if(a==null||b==null)return Double.NaN;
        for(int i=1;i<h;i++)if(!m.containsKey(t-i*MIN))return Double.NaN;
        return bps(b.c,a.c);
    }
    public static double correlation(NavigableMap<Long,Bar> a,NavigableMap<Long,Bar> b,long end,int lag){
        if(a==null||b==null)return Double.NaN;
        double sx=0,sy=0,sxx=0,syy=0,sxy=0;int n=0;
        for(int i=0;i<120;i++){long t=end-i*MIN;long tx=t-Math.max(0,lag)*MIN,ty=t+Math.min(0,lag)*MIN;double x=ret(a,tx,1),y=ret(b,ty,1);if(!Double.isFinite(x)||!Double.isFinite(y))continue;n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;}
        double den=Math.sqrt(Math.max(0,(n*sxx-sx*sx)*(n*syy-sy*sy)));
        return n>=40&&den>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/den)):Double.NaN;
    }
    public static final class Edge {
        public final double zero,best;public final int lag;
        Edge(double z,double b,int l){zero=z;best=b;lag=l;}
        public Edge reverse(){return new Edge(zero,best,-lag);}
    }
    public static Edge edge(NavigableMap<Long,Bar> a,NavigableMap<Long,Bar> b,long end){
        double zero=correlation(a,b,end,0);if(!Double.isFinite(zero))return null;
        double best=zero;int lag=0;
        for(int k=-3;k<=3;k++){if(k==0)continue;double r=correlation(a,b,end,k);if(Double.isFinite(r)&&Math.abs(r)>Math.abs(best)+1e-10){best=r;lag=k;}}
        return new Edge(zero,best,lag);
    }
    public static double breadth(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> history,String exclude,long t){
        int n=0,sign=0;
        for(Market m:markets.values())if(m.target&&!m.id.equals(exclude)){
            double r=ret(history.get(m.id),t,3),peer=reference(markets,history,m,t);
            if(Double.isFinite(r)&&Double.isFinite(peer)){n++;sign+=Double.compare((r+peer)/2,0);}
        }
        return n>=4?sign/(double)n:Double.NaN;
    }
    /** Equal source weights inside gold; each asset contributes one vote to the global breadth. */
    public static double reference(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> h,Market m,long t){
        if(!m.asset.equals("GOLD"))return ret(h.get(m.peer()),t,3);
        double sum=0;int n=0;boolean spot=false;
        for(Market other:markets.values())if(other.asset.equals("GOLD")&&!other.id.equals(m.id)){
            double r=ret(h.get(other.id),t,3);if(Double.isFinite(r)){sum+=r;n++;spot|=other.category.equals("spot");}
        }
        return n>=2&&spot?sum/n:Double.NaN;
    }
    public static int bucket(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> h,Market m,long t){
        double own=ret(h.get(m.id),t,3),peer=reference(markets,h,m,t),breadth=breadth(markets,h,m.id,t);
        if(!Double.isFinite(own)||!Double.isFinite(peer)||!Double.isFinite(breadth))return -1;
        return (own>=0?4:0)|(own-peer>=0?2:0)|(breadth>=0?1:0);
    }
}
