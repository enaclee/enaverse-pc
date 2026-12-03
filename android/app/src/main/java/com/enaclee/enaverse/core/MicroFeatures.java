package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.FeatureFrame.*;
import static com.enaclee.enaverse.core.Market.*;
/** Live observed microstructure; no fabricated order-cancel cause or inferred trade intent.
 * Aggregates use conservative local snapshot availability, not event receipt as application proof. */
public final class MicroFeatures {
    private MicroFeatures(){}
    private static void v(Builder b,String id,String unit,String formula,String src,String win,Role role,Quality q,double x,int n,int min,long event,long now){
        b.add(id,unit,formula,src,win,role,q,x,n,min,event,q==Quality.AVAILABLE||q==Quality.PARTIAL?now:0);
    }
    private static Quality q(boolean ok){return ok?Quality.AVAILABLE:Quality.MISSING;}
    private static boolean fresh(Quote x,long now,long elapsed){return x!=null&&x.publishedAt<=now&&x.received<=now&&x.fresh(now,elapsed);}
    public static void add(Builder b,Market m,long now,long elapsed,Quote l1,Quote l50,Book.Depth depth,Book.Flow ofi,List<OrderFlow.Candle> flow,int thresholdN,double threshold,VolumeProfile.Result profile,DerivativeState.Snapshot d,Liquidations.Result liq,NavigableMap<Long,Bar> eligible){
        add(b,m,now,elapsed,l1,l50,depth,ofi,flow,thresholdN,threshold,profile,d,liq,eligible,false);
    }
    public static void add(Builder b,Market m,long now,long elapsed,Quote l1,Quote l50,Book.Depth depth,Book.Flow ofi,List<OrderFlow.Candle> flow,int thresholdN,double threshold,VolumeProfile.Result profile,DerivativeState.Snapshot d,Liquidations.Result liq,NavigableMap<Long,Bar> eligible,boolean replay){
        final String scope=replay?"observed receipt replay, not original application time":"local applied snapshot";
        final String book="Bybit public orderbook; "+scope;
        boolean one=fresh(l1,now,elapsed),fifty=fresh(l50,now,elapsed);
        for(int level:new int[]{1,50}){
            Quote x=level==1?l1:l50;boolean ok=level==1?one:fifty;long at=ok?x.publishedAt:0;
            v(b,"book.l"+level+".spread","bps","10000*(ask-bid)/mid",book,"latest fresh L"+level,Role.DESCRIPTIVE,q(ok),ok?(x.ask-x.bid)/x.mid()*10000:Double.NaN,ok?1:0,1,at,now);
            v(b,"book.l"+level+".imbalance","ratio","(sum bid sizes - sum ask sizes)/(sum sizes)",book,"latest fresh L"+level,Role.CANDIDATE,q(ok),ok?x.imbalance:Double.NaN,ok?1:0,1,at,now);
        }
        v(b,"book.l1.microprice","price","mid + (ask-bid)/2 * L1 queue imbalance",book,"fresh L1",Role.CANDIDATE,q(one),one?l1.mid()+(l1.ask-l1.bid)/2*l1.imbalance:Double.NaN,one?1:0,1,one?l1.publishedAt:0,now);
        boolean dep=fifty&&depth!=null&&depth.published<=now;
        v(b,"book.l50.total_depth","native_qty","sum of displayed bid and ask quantities",book,"latest L50; variable level count",Role.DESCRIPTIVE,dep?depth.bids<50||depth.asks<50?Quality.PARTIAL:Quality.AVAILABLE:Quality.MISSING,dep?depth.bidSize+depth.askSize:Double.NaN,dep?depth.bids+depth.asks:0,1,dep?depth.published:0,now);
        v(b,"book.l50.depth_change","native_qty","current minus previous displayed total; cause unknown",book,"adjacent fresh L50 deltas",Role.CANDIDATE,q(dep&&Double.isFinite(depth.change)),dep?depth.change:Double.NaN,dep&&Double.isFinite(depth.change)?2:0,2,dep?depth.published:0,now);
        Quality oq=ofi==null||!fifty?Quality.MISSING:ofi.partial?Quality.PARTIAL:Quality.AVAILABLE;
        v(b,"book.ofi.normalized","ratio","mean best-queue OFI / average top depth per update",book,"60s; batched updates",Role.CANDIDATE,oq,ofi==null?Double.NaN:ofi.normalizedMean,ofi==null?0:ofi.count,1,0,now);
        double buy=0,sell=0,block=0,settledDelta=0;int trades=0,n=0,partial=0,bins=0,settled=0;long end=now/MIN*MIN;
        OrderFlow.Candle latest=null;
        for(OrderFlow.Candle c:flow)if(c.t>=end-5*MIN&&c.t<end){buy+=c.buy;sell+=c.sell;block+=c.block;trades+=c.count;n++;Bar strict=eligible.get(c.t);boolean mismatch=strict==null||Math.abs(c.base-strict.v)>Math.max(1e-8,strict.v*.01);if(c.aggregatePartial||mismatch)partial++;if(c.footprintPartial||mismatch)bins++;if(!c.aggregatePartial&&!mismatch){settled++;settledDelta+=c.delta();if(latest==null||latest.t<c.t)latest=c;}}
        String fs="Bybit public trades; "+scope+"; price*size native units, block separate; no currency conversion";
        Quality fq=n==0?Quality.MISSING:n<5||partial>0?Quality.PARTIAL:Quality.AVAILABLE;
        v(b,"flow.delta5","price_x_native_qty","sum taker buy minus sell, regular trades",fs,"5 closed UTC minutes, observed",Role.CANDIDATE,fq,buy-sell,n,1,0,now);
        v(b,"flow.imbalance5","ratio","(buy-sell)/(buy+sell)",fs,"5 closed UTC minutes",Role.CANDIDATE,buy+sell>0?fq:Quality.MISSING,(buy-sell)/(buy+sell),n,1,0,now);
        v(b,"flow.settled_delta5","price_x_native_qty","sum taker buy minus sell over aggregate-reconciled observed minutes only",fs,"5 closed UTC minutes; excludes partial aggregates",Role.CANDIDATE,settled==0?Quality.MISSING:settled<5?Quality.PARTIAL:Quality.AVAILABLE,settledDelta,settled,1,0,now);
        v(b,"flow.block5","price_x_native_qty","sum separately flagged block trades",fs,"5 closed UTC minutes",Role.DESCRIPTIVE,fq,block,n,1,0,now);
        v(b,"flow.intensity5","trades/sec","observed regular trade count / 300s; lower bound if partial",fs,"5 closed UTC minutes",Role.CANDIDATE,fq,trades/300d,n,1,0,now);
        v(b,"flow.aggregate_partial5","minutes","observed minutes with aggregate uncertainty",fs,"5 closed UTC minutes",Role.DESCRIPTIVE,q(n>0),partial,n,1,0,now);
        v(b,"flow.footprint_partial5","minutes","observed minutes with footprint or aggregate uncertainty",fs,"5 closed UTC minutes",Role.DESCRIPTIVE,q(n>0),bins,n,1,0,now);
        v(b,"flow.large_threshold","price_x_native_qty","previous observed regular trade P99, refreshed every 32 trades",fs,"up to 512 trades; local market only",Role.DESCRIPTIVE,q(thresholdN>=128&&Double.isFinite(threshold)),threshold,thresholdN,128,0,now);
        Bar cb=latest==null?null:eligible.get(latest.t);
        boolean abs=latest!=null&&!latest.aggregatePartial&&cb!=null&&Math.abs(latest.base-cb.v)<=Math.max(1e-8,cb.v*.01)&&Double.isFinite(latest.imbalance())&&cb.h>cb.l;
        v(b,"flow.absorption_candidate","ratio","abs(taker imbalance)*(1-abs(close-open)/(high-low)); descriptive pattern, not proven absorption",fs+" + eligible M1","latest observed closed minute, reconciled aggregate",Role.CANDIDATE,q(abs),abs?Math.abs(latest.imbalance())*(1-Math.abs(cb.c-cb.o)/(cb.h-cb.l)):Double.NaN,abs?1:0,1,abs?cb.t+MIN:0,now);
        Quality pq=profile==null?Quality.MISSING:profile.partial?Quality.PARTIAL:Quality.AVAILABLE;
        for(String name:new String[]{"poc","val","vah"}){
            double x=profile==null?Double.NaN:name.equals("poc")?profile.poc:name.equals("val")?profile.val:profile.vah;
            v(b,"profile."+name,"price",name.equals("poc")?"highest observed native-size log-price bin":"70% observed native-size value area around POC",fs,"60m; bounded observed regular trades",Role.DESCRIPTIVE,pq,x,profile==null?0:profile.count,1,0,now);
        }
        for(DerivativeState.Field field:DerivativeState.Field.values()){
            DerivativeState.Observation o=d.get(field);String key=field.name().toLowerCase(Locale.ROOT);
            Quality quality=!m.category.equals("linear")?Quality.UNSUPPORTED:o.quality==DerivativeState.Quality.FRESH?(o.publishedAt<=now&&o.receivedAt<=now?Quality.AVAILABLE:Quality.INVALID):o.quality==DerivativeState.Quality.STALE?Quality.STALE:o.quality==DerivativeState.Quality.NOT_OBSERVED?Quality.MISSING:Quality.INVALID;
            String unit=field==DerivativeState.Field.FUNDING?"fraction":field==DerivativeState.Field.OPEN_INTEREST?"native_oi":"price";
            v(b,"derivative."+key,unit,"last explicitly observed ticker field; no interpolation","Bybit ticker; "+scope,o.ttlMs+" ms TTL",Role.DESCRIPTIVE,quality,o.value,o.publishedAt>0?1:0,1,o.publishedAt,now);
            if(field==DerivativeState.Field.FUNDING||field==DerivativeState.Field.OPEN_INTEREST){
                DerivativeState.Change ch=d.change(field);boolean ok=ch!=null&&quality==Quality.AVAILABLE&&ch.published<=now&&ch.received<=now;
                v(b,"derivative."+key+".change",unit,"current explicit observation minus previous explicit observation, same session","Bybit ticker; "+scope,ok?(ch.published-ch.previousPublished)+" ms observed interval":"two distinct observations",Role.CANDIDATE,quality==Quality.UNSUPPORTED?quality:q(ok),ok?ch.delta:Double.NaN,ok?2:0,2,ok?ch.published:0,now);
            }
        }
        DerivativeState.Observation mark=d.get(DerivativeState.Field.MARK),index=d.get(DerivativeState.Field.INDEX);
        boolean aligned=mark.quality==DerivativeState.Quality.FRESH&&index.quality==DerivativeState.Quality.FRESH&&mark.publishedAt<=now&&index.publishedAt<=now&&Math.abs(mark.publishedAt-index.publishedAt)<=2000;
        v(b,"derivative.mark_index_basis","bps","10000*(mark/index-1), publication alignment <=2s","Bybit ticker; "+scope,"fresh fields",Role.CANDIDATE,m.category.equals("spot")?Quality.UNSUPPORTED:q(aligned),aligned?(mark.value/index.value-1)*10000:Double.NaN,aligned?2:0,2,aligned?Math.max(mark.publishedAt,index.publishedAt):0,now);
        Quality lq=m.category.equals("spot")?Quality.UNSUPPORTED:liq==null||liq.count==0?Quality.MISSING:liq.partial?Quality.PARTIAL:Quality.AVAILABLE;
        v(b,"liquidations.intensity","price_x_native_qty/sec","observed liquidation bankruptcy price*size /300s; not execution price or complete exchange flow","Bybit allLiquidation; "+scope,"5m",Role.CANDIDATE,lq,liq==null?Double.NaN:(liq.longs+liq.shorts)/300,liq==null?0:liq.count,1,0,now);
    }
}
