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
    private long hits,misses;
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
    public String report(){return "Feature cache · hits="+hits+" · misses="+misses+" · rows="+returns.size()+" · shared reference/votes";}
}
