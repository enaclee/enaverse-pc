package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Synchronous descriptive cross-market observation. No model fit or prediction.
 * Caller takes all inputs in the same Engine monitor pass. No I/O. */
public final class LiveCrossContext{
    private LiveCrossContext(){}
    public static final class Input{
        public final Market market;public final Quote quote;public final InstrumentRegistry.View instrument;public final double return3;public final boolean blocked;
        public Input(Market m,Quote q,InstrumentRegistry.View spec,double r,boolean blocked){market=Objects.requireNonNull(m);quote=q;instrument=spec;return3=r;this.blocked=blocked;}
    }
    public enum PairStatus{AVAILABLE,MISSING_PAIR,METADATA_UNCONFIRMED,INCOMPATIBLE_SPEC,QUOTE_UNAVAILABLE,QUOTE_NOT_ALIGNED}
    public static final class Pair{
        public final String spot,perpetual;public final PairStatus status;
        public final double basisBps,spotReturn3,perpetualReturn3;public final long quoteSkewMs;
        Pair(String s,String p,PairStatus status,double basis,double sr,double pr,long skew){
            spot=s;perpetual=p;this.status=status;basisBps=basis;spotReturn3=sr;perpetualReturn3=pr;quoteSkewMs=skew;
        }
    }
    public static final class Snapshot{
        public final long at,closedAt;public final Pair pair;public final int breadthExpected,breadthObserved,up,down,flat;
        public final double breadth;public final List<String> votes;
        Snapshot(long at,long closedAt,Pair pair,int expected,int n,int up,int down,int flat,List<String> votes){
            this.at=at;this.closedAt=closedAt;this.pair=pair;breadthExpected=expected;breadthObserved=n;this.up=up;this.down=down;this.flat=flat;breadth=n>=4?(up-down)/(double)n:Double.NaN;this.votes=Collections.unmodifiableList(new ArrayList<>(votes));
        }
    }
    private static InstrumentRegistry.Spec spec(Input i,long now,long elapsed){
        if(i==null||i.blocked||i.instrument==null||i.instrument.fetch!=InstrumentRegistry.Fetch.FOUND)return null;
        InstrumentRegistry.Spec s=i.instrument.spec;
        return s!=null&&i.market.id.equals(s.id())&&s.fresh(now,elapsed)&&s.trading(now)?s:null;
    }
    private static Pair pair(String symbol,Map<String,Input> inputs,long now,long elapsed){
        String spot="spot:"+symbol,perp="linear:"+symbol;
        Input a=inputs.get(spot),b=inputs.get(perp);
        if(a==null||b==null)return new Pair(spot,perp,PairStatus.MISSING_PAIR,Double.NaN,Double.NaN,Double.NaN,-1);
        InstrumentRegistry.Spec sa=spec(a,now,elapsed),sb=spec(b,now,elapsed);
        if(sa==null||sb==null)return new Pair(spot,perp,PairStatus.METADATA_UNCONFIRMED,Double.NaN,Double.NaN,Double.NaN,-1);
        if(!"Spot".equals(sa.contract)||!"LinearPerpetual".equals(sb.contract)||!sa.base.equals(sb.base)||!sa.quote.equals(sb.quote))
            return new Pair(spot,perp,PairStatus.INCOMPATIBLE_SPEC,Double.NaN,Double.NaN,Double.NaN,-1);
        double sr=a.return3,pr=b.return3;Quote qa=a.quote,qb=b.quote;
        if(!fresh(qa,now,elapsed)||!fresh(qb,now,elapsed))return new Pair(spot,perp,PairStatus.QUOTE_UNAVAILABLE,Double.NaN,sr,pr,-1);
        long skew=Math.abs(qa.publishedAt-qb.publishedAt);
        if(skew>2000)return new Pair(spot,perp,PairStatus.QUOTE_NOT_ALIGNED,Double.NaN,sr,pr,skew);
        double basis=(qb.mid()/qa.mid()-1)*10000;
        if(!Double.isFinite(basis))return new Pair(spot,perp,PairStatus.QUOTE_UNAVAILABLE,Double.NaN,sr,pr,skew);
        return new Pair(spot,perp,PairStatus.AVAILABLE,basis,sr,pr,skew);
    }
    private static boolean fresh(Quote q,long now,long elapsed){return q!=null&&q.publishedAt<=now&&q.received<=now&&q.fresh(now,elapsed);}
    public static double return3(NavigableMap<Long,Bar> bars,long now){return CrossMarket.ret(bars,now/MIN*MIN-MIN,3);}
    /** A disputed close in the four-minute source window invalidates this pair comparison. */
    public static double return3(NavigableMap<Long,Bar> bars,NavigableSet<Long> disputed,long now){
        long closed=now/MIN*MIN-MIN;
        Long t=disputed.ceiling(closed-3*MIN);
        return t!=null&&t<=closed?Double.NaN:return3(bars,now);
    }
    public static Snapshot capture(Market selected,Map<String,Input> inputs,long now,long elapsed){
        if(now<=0||elapsed<0||inputs.size()>32)throw new IllegalArgumentException("Cross snapshot bounds");
        Map<String,String> groups=new TreeMap<>();
        for(Input i:inputs.values())if(i.market.target&&!i.market.asset.equals(selected.asset)){
            String symbol=i.market.asset.equals("GOLD")?"XAUTUSDT":i.market.symbol;
            groups.merge(i.market.asset,symbol,(a,b)->a.compareTo(b)<=0?a:b);
        }
        int up=0,down=0,flat=0;List<String> votes=new ArrayList<>();
        for(Map.Entry<String,String> g:groups.entrySet()){
            Pair p=pair(g.getValue(),inputs,now,elapsed);
            if(!Double.isFinite(p.spotReturn3)||!Double.isFinite(p.perpetualReturn3))continue;
            double r=p.spotReturn3/2+p.perpetualReturn3/2;
            if(r>0)up++;else if(r<0)down++;else flat++;
            votes.add(g.getKey()+":"+g.getValue());
        }
        return new Snapshot(now,now/MIN*MIN,pair(selected.symbol,inputs,now,elapsed),groups.size(),votes.size(),up,down,flat,votes);
    }
}
