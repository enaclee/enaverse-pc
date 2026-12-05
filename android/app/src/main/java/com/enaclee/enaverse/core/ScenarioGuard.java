package com.enaclee.enaverse.core;
/** Display-only conservative invalidation, not a new prediction or probability calibration. */
public final class ScenarioGuard{
    public enum State{WAITING,NO_FRESH_DATA,EXPIRED,CONFLICT,SESSION_RESET,SELECTION_CHANGED,CURRENT}
    private ScenarioGuard(){}
    /** Sticky invalidation for one origin; older observations cannot erase a newer invalidation. */
    public static final class Latch{
        private long origin=-1;private State reason=State.WAITING;
        public void clear(){origin=-1;reason=State.WAITING;}
        public void invalidate(long origin,State reason){
            if(origin>this.origin&&(reason==State.CONFLICT||reason==State.SESSION_RESET||reason==State.SELECTION_CHANGED)){this.origin=origin;this.reason=reason;}
        }
        public State apply(long origin,State observed){
            if(observed==State.CONFLICT)invalidate(origin,observed);
            return origin>0&&origin<=this.origin&&observed==State.CURRENT?reason:observed;
        }
    }
    public static State assess(long origin,long now,double anchor,double[] low,double[] mid,double[] high,Market.Quote quote,boolean ready){
        if(!ready||quote==null||!quote.fresh(now)||quote.publishedAt>now)return State.NO_FRESH_DATA;
        if(origin<=0||low==null||mid==null||high==null||low.length!=5||mid.length!=5||high.length!=5||!Market.positive(anchor))return State.WAITING;
        if(now<origin||now-origin>=Market.MIN||quote.publishedAt<origin)return State.EXPIRED;
        for(int i=0;i<5;i++)if(!Market.positive(low[i])||!Market.positive(mid[i])||!Market.positive(high[i])||low[i]>mid[i]||mid[i]>high[i])return State.WAITING;
        // First-minute envelope and counter-move threshold are display guards, not statistical intraminute bounds.
        double spread=quote.ask-quote.bid,margin=Math.max(2*spread,.20*(high[0]-low[0]));
        if(quote.bid>Math.max(anchor,high[0])+spread||quote.ask<Math.min(anchor,low[0])-spread||
            mid[0]<anchor&&quote.mid()>anchor+margin||mid[0]>anchor&&quote.mid()<anchor-margin)return State.CONFLICT;
        return State.CURRENT;
    }
}
