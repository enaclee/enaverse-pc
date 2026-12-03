package com.enaclee.enaverse.core;
/** Shared invariant for prospective research journals, not a model quality certification. */
public final class PredictionGate {
    public static final long PUBLICATION_WINDOW_MS=30000;
    private PredictionGate(){}
    public static boolean valid(long origin,long now,double anchor,double[] low,double[] mid,double[] high){
        if(origin<Market.MIN*2||origin%Market.MIN!=0||origin>Long.MAX_VALUE-5*Market.MIN||now<origin||now-origin>PUBLICATION_WINDOW_MS||!Market.positive(anchor))return false;
        if(low==null||mid==null||high==null||low.length!=5||mid.length!=5||high.length!=5)return false;
        for(int i=0;i<5;i++)if(!Market.positive(low[i])||!Market.positive(mid[i])||!Market.positive(high[i])||low[i]>mid[i]||mid[i]>high[i])return false;
        return true;
    }
}
