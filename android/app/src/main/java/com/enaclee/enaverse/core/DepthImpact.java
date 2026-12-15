package com.enaclee.enaverse.core;

import java.util.Map;
import java.util.NavigableMap;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Snapshot liquidity diagnostic. Measure the price distance from the best ask
 * or bid to the volume-weighted price of a fixed USDT interval of that side.
 * Independent sides, continuous sizes. No order, lot rounding, fees or latency
 * model. The public book does not describe all executable liquidity.
 */
public final class DepthImpact {
    private DepthImpact(){}
    public static final double NOTIONAL=10_000d;
    public static final long MAX_AGE_MS=2_000;
    private static final double EPS=16*Math.ulp(NOTIONAL);
    public enum State { OK, PARTIAL, MISSING, STALE, CONFLICT, INVALID, BLOCKED }

    public static boolean supported(InstrumentRegistry.View instrument,long now,long elapsed){
        if(instrument==null||!instrument.confirmed(now,elapsed))return false;
        InstrumentRegistry.Spec spec=instrument.spec;
        return "USDT".equals(spec.quote)&&("spot".equals(spec.category)||
            ("linear".equals(spec.category)&&"USDT".equals(spec.settle)));
    }

    private static Object number(double value){return Double.isFinite(value)?value:JSONObject.NULL;}

    public static final class Side {
        public final double best,vwap,bps,covered,edge;
        public final int levels;
        public final boolean complete;
        private Side(double best,double vwap,double bps,double covered,double edge,int levels){
            this.best=best;this.vwap=vwap;this.bps=bps;this.covered=covered;this.edge=edge;
            this.levels=levels;complete=Double.isFinite(bps);
        }
        private JSONObject json()throws JSONException{
            return new JSONObject().put("complete",complete).put("levels",levels)
                .put("covered_usdt",number(covered)).put("best",number(best))
                .put("last_level",number(edge)).put("vwap",number(vwap)).put("bps_from_best",number(bps));
        }
    }
    private static final Side UNAVAILABLE=new Side(Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,0);

    public static final class Result {
        public final State state;
        public final Side buy,sell;
        public final double notional=NOTIONAL;
        public final long at,evaluatedAt;
        private final Market.Quote book,visible;
        private Result(State state,Market.Quote q,Market.Quote v,long now,Side buy,Side sell){
            this.state=state;book=q;visible=v;at=q==null?-1:q.publishedAt;evaluatedAt=now;
            this.buy=buy;this.sell=sell;
        }
        /** Views can remain attached after the feed stops. Gate each redraw too. */
        public boolean current(long now,long elapsed){
            return (state==State.OK||state==State.PARTIAL)&&now>=evaluatedAt
                &&fresh(book,now,elapsed)&&fresh(visible,now,elapsed);
        }
        public JSONObject json()throws JSONException{
            return new JSONObject().put("scope","visible-l50-usdt-v1; continuous size, excludes fees and latency")
                .put("state",state.name()).put("notional_usdt",notional)
                .put("evaluated_at_ms",evaluatedAt).put("max_age_ms",MAX_AGE_MS)
                .put("published_at_ms",book==null?JSONObject.NULL:at)
                .put("received_at_ms",book==null?JSONObject.NULL:book.received)
                .put("matching_at_ms",book==null||book.matchingAt==0?JSONObject.NULL:book.matchingAt)
                .put("update_id",book==null?JSONObject.NULL:book.updateId)
                .put("visible_depth",visible==null?JSONObject.NULL:visible.depth)
                .put("buy",buy.json()).put("sell",sell.json());
        }
    }

    private static boolean fresh(Market.Quote q,long now,long elapsed){
        return q!=null&&q.publishedAt<=now&&q.age(now,elapsed)<=MAX_AGE_MS
            &&(q.matchingAt==0||q.matchingAt<=now&&now-q.matchingAt<=MAX_AGE_MS);
    }

    static Result assess(Market.Quote book,Market.Quote visible,NavigableMap<Double,Double> bids,
                         NavigableMap<Double,Double> asks,long now,long elapsed,boolean enabled){
        State state;
        if(!enabled)state=State.BLOCKED;
        else if(book==null)state=State.MISSING;
        else if(book.depth!=50||book.bid>=book.ask)state=State.INVALID;
        else if(!fresh(book,now,elapsed))state=State.STALE;
        else if(visible==null)state=State.MISSING;
        else if(!fresh(visible,now,elapsed))state=State.STALE;
        else if(visible.bid!=book.bid||visible.ask!=book.ask)state=State.CONFLICT;
        else{
            Side buy=measure(asks,book.ask,true),sell=measure(bids,book.bid,false);
            if(buy!=null&&sell!=null){
                state=buy.complete&&sell.complete?State.OK:State.PARTIAL;
                return new Result(state,book,visible,now,buy,sell);
            }
            state=State.INVALID;
        }
        return new Result(state,book,visible,now,UNAVAILABLE,UNAVAILABLE);
    }

    /** The book orders each side from its best price outwards. No arrays or deep copies. */
    private static Side measure(NavigableMap<Double,Double> rows,double best,boolean buy){
        if(rows.isEmpty()||rows.size()>50)return null;
        int n=0;
        double covered=0,base=0,last=0;
        for(Map.Entry<Double,Double> row:rows.entrySet()){
            double price=row.getKey(),qty=row.getValue(),available=price*qty;
            if(!Market.positive(price)||!Market.positive(qty)||!Market.positive(available))return null;
            if(n==0?price!=best:(buy?price<=last:price>=last))return null;
            n++;last=price;
            double remaining=NOTIONAL-covered;
            if(available+EPS>=remaining){
                base+=remaining/price;
                if(!Market.positive(base))return null;
                // Rounding at an endpoint must not create artificial price improvement.
                double raw=NOTIONAL/base;
                if(!Market.positive(raw))return null;
                double vwap=buy?Math.max(best,Math.min(last,raw)):Math.min(best,Math.max(last,raw));
                double bps=Math.abs(vwap-best)/best*10_000d;
                return Double.isFinite(bps)?new Side(best,vwap,bps,NOTIONAL,last,n):null;
            }
            covered+=available;base+=qty;
            if(!Double.isFinite(base))return null;
        }
        return new Side(best,Double.NaN,Double.NaN,covered,last,n);
    }
}
