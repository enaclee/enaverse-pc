package com.enaclee.enaverse.core;

/** Causal, uncalibrated intraminute pressure observations. Not a forecast, trading signal or probability.
 * All inputs are snapshots taken at decision time; missing data is not imputed. */
public final class LivePressure {
    private LivePressure(){}
    public enum State { NO_DATA, WARMING, BUY_PRESSURE, SELL_PRESSURE, BUY_BUILDING, SELL_BUILDING, DIVERGENCE, MIXED }
    public static final String VERSION="pressure-v1-fixed";
    public static final int MIN_TRADES=5;
    public static final double TRADE_THRESHOLD=.20,QUEUE_THRESHOLD=.10;
    public static final class Result {
        public final long at; public final State state;
        public final double delta5,delta15,delta30,queue,microprice,spreadBps,ofi;
        public final boolean ofiPartial;public final long trades5,quoteAgeMs,l1AgeMs;
        Result(long at,State state,double d5,double d15,double d30,double queue,double micro,double spread,double ofi,boolean partial,long n,long age,long l1age){
            this.at=at;this.state=state;delta5=d5;delta15=d15;delta30=d30;this.queue=queue;microprice=micro;spreadBps=spread;this.ofi=ofi;ofiPartial=partial;trades5=n;quoteAgeMs=age;l1AgeMs=l1age;
        }
    }
    private static double delta(LiveMarketState.Window w){
        if(!w.tradeObserved)return Double.NaN;
        double total=w.buyNotional+w.sellNotional;
        return Double.isFinite(total)&&total>0?(w.buyNotional-w.sellNotional)/total:Double.NaN;
    }
    private static boolean fresh(Market.Quote q,long now,long elapsed){return q!=null&&q.publishedAt<=now&&q.age(now,elapsed)<=2000;}
    public static Result assess(LiveMarketState.Snapshot s,Market.Quote q,Market.Quote l1,Book.Flow book,long now,long elapsed){
        if(s==null||s.at!=now||!s.freshQuote||!fresh(q,now,elapsed))
            return new Result(now,State.NO_DATA,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,false,0,-1,-1);
        LiveMarketState.Window w=s.window(5);
        double d5=delta(w),d15=delta(s.window(15)),d30=delta(s.window(30));
        boolean level1=fresh(l1,now,elapsed)&&l1.depth==1&&Math.abs(q.publishedAt-l1.publishedAt)<=1500;
        double queue=level1?l1.imbalance:Double.NaN;
        // Size-weighted mid (not Stoikov's fitted micro-price estimator).
        double micro=level1?l1.mid()+(l1.ask-l1.bid)*queue/2:Double.NaN;
        double spread=(q.ask-q.bid)/q.mid()*10000;
        State state=State.WARMING;
        if(level1&&Double.isFinite(d5)&&w.tradeCount>=MIN_TRADES&&w.direction!=LiveMarketState.Direction.UNAVAILABLE){
            boolean buy=d5>=TRADE_THRESHOLD&&queue>=QUEUE_THRESHOLD;
            boolean sell=d5<=-TRADE_THRESHOLD&&queue<=-QUEUE_THRESHOLD;
            if(buy&&w.direction==LiveMarketState.Direction.DOWN||sell&&w.direction==LiveMarketState.Direction.UP)state=State.DIVERGENCE;
            else if(buy)state=w.direction==LiveMarketState.Direction.UP?State.BUY_PRESSURE:State.BUY_BUILDING;
            else if(sell)state=w.direction==LiveMarketState.Direction.DOWN?State.SELL_PRESSURE:State.SELL_BUILDING;
            else if(d5>=TRADE_THRESHOLD&&queue<=-QUEUE_THRESHOLD||d5<=-TRADE_THRESHOLD&&queue>=QUEUE_THRESHOLD)state=State.DIVERGENCE;
            else state=State.MIXED;
        }
        double ofi=book==null||book.count<=0?Double.NaN:book.normalizedMean;
        return new Result(now,state,d5,d15,d30,queue,micro,spread,ofi,book!=null&&book.partial,w.tradeCount,q.age(now,elapsed),level1?l1.age(now,elapsed):-1);
    }
}
