package com.enaclee.enaverse.core;
import java.util.*;
/** Snapshot-local shared returns and reference features; no cross-revision state. */
public final class FeatureCache {
    private final Map<String,Market> markets;
    private final Map<String,NavigableMap<Long,Market.Bar>> history;
    private final Map<Long,Frame> returns=new LinkedHashMap<>();
    private static final class Frame {
        final Map<String,Double> values=new HashMap<>(),references=new HashMap<>();
        final Map<String,Integer> votes=new HashMap<>();int n,sign;
    }
    private long hits,misses,edgeHits,edgeMisses;
    // At most 512 timestamps per source; one snapshot only.
    private final Map<String,LinkedHashMap<Long,Double>> oneMinute=new HashMap<>();
    private double one(String id,long t){
        LinkedHashMap<Long,Double> values=oneMinute.computeIfAbsent(id,k->new LinkedHashMap<>());
        Double r=values.get(t);if(r!=null){edgeHits++;return r;}
        edgeMisses++;double x=CrossMarket.ret(history.get(id),t,1);
        if(values.size()>=512)values.remove(values.keySet().iterator().next());
        values.put(t,x);return x;
    }
    public double correlation(String a,String b,long end,int lag){
        if(!history.containsKey(a)||!history.containsKey(b))return Double.NaN;
        double sx=0,sy=0,sxx=0,syy=0,sxy=0;int n=0;
        for(int i=0;i<120;i++){long t=end-i*Market.MIN;long tx=t-Math.max(0,lag)*Market.MIN,ty=t+Math.min(0,lag)*Market.MIN;
            double x=one(a,tx),y=one(b,ty);if(!Double.isFinite(x)||!Double.isFinite(y))continue;n++;sx+=x;sy+=y;sxx+=x*x;syy+=y*y;sxy+=x*y;
        }
        double den=Math.sqrt(Math.max(0,(n*sxx-sx*sx)*(n*syy-sy*sy)));
        return n>=40&&den>0?Math.max(-1,Math.min(1,(n*sxy-sx*sy)/den)):Double.NaN;
    }
    public CrossMarket.Edge edge(String a,String b,long end){
        double zero=correlation(a,b,end,0);if(!Double.isFinite(zero))return null;
        double best=zero;int lag=0;
        for(int k=-3;k<=3;k++){if(k==0)continue;double r=correlation(a,b,end,k);if(Double.isFinite(r)&&Math.abs(r)>Math.abs(best)+1e-10){best=r;lag=k;}}
        return new CrossMarket.Edge(zero,best,lag);
    }
    public FeatureCache(Map<String,Market> m,Map<String,NavigableMap<Long,Market.Bar>> h){markets=m;history=h;}
    private Frame at(long t){
        Frame f=returns.get(t);if(f!=null){hits++;return f;}misses++;
        f=new Frame();for(Map.Entry<String,NavigableMap<Long,Market.Bar>> e:history.entrySet())f.values.put(e.getKey(),CrossMarket.ret(e.getValue(),t,3));
        for(Market m:markets.values()){
            double p=reference(f.values,m),r=value(f.values,m.id);f.references.put(m.id,p);
            if(m.target&&Double.isFinite(r)&&Double.isFinite(p)){int vote=Double.compare((r+p)/2,0);f.votes.put(m.id,vote);f.n++;f.sign+=vote;}
        }
        if(returns.size()>=4096)returns.remove(returns.keySet().iterator().next());
        returns.put(t,f);return f;
    }
    private double value(Map<String,Double> f,String id){return f.getOrDefault(id,Double.NaN);}
    private double reference(Map<String,Double> f,Market m){
        if(!m.asset.equals("GOLD"))return value(f,m.peer());
        double sum=0;int n=0;boolean spot=false;
        for(Market other:markets.values())if(other.asset.equals("GOLD")&&!other.id.equals(m.id)){double r=value(f,other.id);if(Double.isFinite(r)){sum+=r;n++;spot|=other.category.equals("spot");}}
        return n>=2&&spot?sum/n:Double.NaN;
    }
    public int bucket(Market m,long t){
        Frame f=at(t);double own=value(f.values,m.id),peer=f.references.containsKey(m.id)?f.references.get(m.id):reference(f.values,m);
        Integer vote=f.votes.get(m.id);int n=f.n-(vote==null?0:1),sign=f.sign-(vote==null?0:vote);
        if(n<4||!Double.isFinite(own)||!Double.isFinite(peer))return -1;
        double breadth=sign/(double)n;return (own>=0?4:0)|(own-peer>=0?2:0)|(breadth>=0?1:0);
    }
    public String report(){return "Feature cache · hits="+hits+" · misses="+misses+" · rows="+returns.size()+" · shared reference/votes · edge hits="+edgeHits+" · edge misses="+edgeMisses;}
}
