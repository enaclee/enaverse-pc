package com.enaclee.enaverse.core;
/** Display-only conservative invalidation, not a new prediction or probability calibration. */
public final class ScenarioGuard{
    public enum State{WAITING,NO_FRESH_DATA,EXPIRED,CONFLICT,CURRENT}
    private ScenarioGuard(){}
    public static State assess(long origin,long now,double anchor,double[] low,double[] mid,double[] high,Market.Quote quote,boolean ready){
        if(!ready||quote==null||!quote.fresh(now)||quote.publishedAt>now)return State.NO_FRESH_DATA;
        if(origin<=0||low==null||mid==null||high==null||low.length!=5||mid.length!=5||high.length!=5||!Market.positive(anchor))return State.WAITING;
        if(now<origin||now-origin>=Market.MIN||quote.publishedAt<origin)return State.EXPIRED;
        for(int i=0;i<5;i++)if(!Market.positive(low[i])||!Market.positive(mid[i])||!Market.positive(high[i])||low[i]>mid[i]||mid[i]>high[i])return State.WAITING;
        // First-minute envelope is a conservative display guard only, not a statistical intraminute bound.
        double spread=quote.ask-quote.bid,margin=Math.max(2*spread,Math.max(Math.abs(mid[0]-anchor),.25*(high[0]-low[0])));
        if(quote.bid>Math.max(anchor,high[0])+spread||quote.ask<Math.min(anchor,low[0])-spread||
            mid[0]<anchor&&quote.bid>anchor+margin||mid[0]>anchor&&quote.ask<anchor-margin)return State.CONFLICT;
        return State.CURRENT;
    }
}
