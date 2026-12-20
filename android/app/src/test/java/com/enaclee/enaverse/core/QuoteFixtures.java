package com.enaclee.enaverse.core;

/** Unit tests with explicit, synchronous synthetic feed receipts. */
public final class QuoteFixtures {
    private QuoteFixtures(){}
    public static AutoScalp.Frame tick(AutoScalp m,long at,AutoScalp.Sample s,boolean replay){
        return tick(m,at,s,s==null?Double.NaN:s.mid(),replay);
    }
    public static AutoScalp.Frame tick(AutoScalp m,long at,AutoScalp.Sample s,double mid,boolean replay){
        Market.Quote q=Market.positive(mid)?new Market.Quote(at,at,s==null?mid-.005:s.bid,s==null?mid+.005:s.ask,0):null;
        return m.step(at,s,mid,replay,null,f->q);
    }
}
