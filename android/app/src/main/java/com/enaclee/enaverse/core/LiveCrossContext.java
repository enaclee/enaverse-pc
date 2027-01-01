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
        private final long basisRemainingMs;
        Pair(String s,String p,PairStatus status,double basis,double sr,double pr,long skew){
            this(s,p,status,basis,sr,pr,skew,-1);
        }
        private Pair(String s,String p,PairStatus status,double basis,double sr,double pr,long skew,long remaining){
            basisRemainingMs=remaining;
            spot=s;perpetual=p;this.status=status;basisBps=basis;spotReturn3=sr;perpetualReturn3=pr;quoteSkewMs=skew;
        }
    }
    public static final class Snapshot{
        public final long at,closedAt;public final Pair pair;public final int breadthExpected,breadthObserved,up,down,flat;
        public final double breadth;public final List<String> votes;
        /** Recheck both legs when rendering a queued snapshot. */
        public boolean basisFresh(long now){return now>=at&&now-at<=pair.basisRemainingMs;}
        public boolean currentClose(long now){return now>=at&&now/MIN*MIN==closedAt;}
        public final Map<String,Double> returns3ByMarket;
        Snapshot(long at,long closedAt,Pair pair,int expected,int n,int up,int down,int flat,List<String> votes){
            this(at,closedAt,pair,expected,n,up,down,flat,votes,Collections.emptyMap());
        }
        private Snapshot(long at,long closedAt,Pair pair,int expected,int n,int up,int down,int flat,List<String> votes,Map<String,Double> returns){
            returns3ByMarket=Collections.unmodifiableMap(new TreeMap<>(returns));
            this.at=at;this.closedAt=closedAt;this.pair=pair;breadthExpected=expected;breadthObserved=n;this.up=up;this.down=down;this.flat=flat;breadth=n>=4?(up-down)/(double)n:Double.NaN;this.votes=Collections.unmodifiableList(new ArrayList<>(votes));
        }
    }
    private static InstrumentRegistry.Spec spec(Input i,long now,long elapsed){
        if(i==null||i.blocked||i.instrument==null||i.instrument.fetch!=InstrumentRegistry.Fetch.FOUND)return null;
        InstrumentRegistry.Spec s=i.instrument.spec;
        return s!=null&&i.market.id.equals(s.id())&&s.fresh(now,elapsed)&&s.trading(now)?s:null;
    }
    private static long remaining(Quote q,InstrumentRegistry.Spec spec,long now,long elapsed){
        long metadata=InstrumentRegistry.TTL_MS-Math.max(now-spec.observedUtc,elapsed-spec.observedElapsed);
        if(spec.delivery>0)metadata=Math.min(metadata,spec.delivery-now-1);
        return Math.min(metadata,Quote.TTL_MS-q.age(now,elapsed));
    }
    private static Pair pair(String symbol,Map<String,Input> inputs,long now,long elapsed){
        String spot="spot:"+symbol,perp="linear:"+symbol;
        Input a=inputs.get(spot),b=inputs.get(perp);
        InstrumentRegistry.Spec sa=spec(a,now,elapsed),sb=spec(b,now,elapsed);
        // Keep each independently confirmed closed return. A pair still needs both legs.
        boolean validSpot=sa!=null&&spot.equals(sa.id())&&"Spot".equals(sa.contract);
        boolean validPerp=sb!=null&&perp.equals(sb.id())&&"LinearPerpetual".equals(sb.contract);
        double sr=validSpot?a.return3:Double.NaN,pr=validPerp?b.return3:Double.NaN;
        if(a==null||b==null)return new Pair(spot,perp,PairStatus.MISSING_PAIR,Double.NaN,sr,pr,-1);
        if(sa==null||sb==null)return new Pair(spot,perp,PairStatus.METADATA_UNCONFIRMED,Double.NaN,sr,pr,-1);
        if(!validSpot||!validPerp||!sa.base.equals(sb.base)||!sa.quote.equals(sb.quote))
            return new Pair(spot,perp,PairStatus.INCOMPATIBLE_SPEC,Double.NaN,Double.NaN,Double.NaN,-1);
        Quote qa=a.quote,qb=b.quote;
        if(!fresh(qa,now,elapsed)||!fresh(qb,now,elapsed))return new Pair(spot,perp,PairStatus.QUOTE_UNAVAILABLE,Double.NaN,sr,pr,-1);
        long skew=Math.abs(qa.publishedAt-qb.publishedAt);
        if(skew>2000)return new Pair(spot,perp,PairStatus.QUOTE_NOT_ALIGNED,Double.NaN,sr,pr,skew);
        double basis=(qb.mid()/qa.mid()-1)*10000;
        if(!Double.isFinite(basis))return new Pair(spot,perp,PairStatus.QUOTE_UNAVAILABLE,Double.NaN,sr,pr,skew);
        return new Pair(spot,perp,PairStatus.AVAILABLE,basis,sr,pr,skew,
            Math.min(remaining(qa,sa,now,elapsed),remaining(qb,sb,now,elapsed)));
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
        Map<String,Double> returns=new TreeMap<>();
        for(Map.Entry<String,Input> entry:inputs.entrySet()){
            Input i=entry.getValue();
            InstrumentRegistry.Spec s=spec(i,now,elapsed);
            if(s==null||!entry.getKey().equals(i.market.id)||!Double.isFinite(i.return3))continue;
            String contract="spot".equals(i.market.category)?"Spot":"LinearPerpetual";
            if(contract.equals(s.contract)&&"USDT".equals(s.quote)&&i.market.symbol.equals(s.base+s.quote))
                returns.put(i.market.id,i.return3);
        }
        return new Snapshot(now,now/MIN*MIN,pair(selected.symbol,inputs,now,elapsed),groups.size(),votes.size(),up,down,flat,votes,returns);
    }
}
