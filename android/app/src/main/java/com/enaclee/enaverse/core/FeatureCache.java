package com.enaclee.enaverse.core;
import java.util.*;
/** One immutable history snapshot, one compute lane. Never survives a revision. */
public final class FeatureCache {
    private final Map<String,Market> markets;
    private final Map<String,NavigableMap<Long,Market.Bar>> history;
    private final Map<Long,Map<String,Double>> returns=new LinkedHashMap<>();
    private long hits,misses;
    public FeatureCache(Map<String,Market> m,Map<String,NavigableMap<Long,Market.Bar>> h){markets=m;history=h;}
    private Map<String,Double> at(long t){
        Map<String,Double> f=returns.get(t);if(f!=null){hits++;return f;}misses++;
        f=new HashMap<>();for(Map.Entry<String,NavigableMap<Long,Market.Bar>> e:history.entrySet())f.put(e.getKey(),CrossMarket.ret(e.getValue(),t,3));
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
        Map<String,Double> f=at(t);double own=value(f,m.id),peer=reference(f,m);int n=0,sign=0;
        for(Market other:markets.values())if(other.target&&!other.id.equals(m.id)){double r=value(f,other.id),p=reference(f,other);if(Double.isFinite(r)&&Double.isFinite(p)){n++;sign+=Double.compare((r+p)/2,0);}}
        if(n<4||!Double.isFinite(own)||!Double.isFinite(peer))return -1;
        double breadth=sign/(double)n;return (own>=0?4:0)|(own-peer>=0?2:0)|(breadth>=0?1:0);
    }
    public String report(){return "Feature cache · hits="+hits+" · misses="+misses+" · rows="+returns.size();}
}
