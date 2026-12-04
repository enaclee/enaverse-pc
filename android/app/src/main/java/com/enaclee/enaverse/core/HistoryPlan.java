package com.enaclee.enaverse.core;
/** Fixed UTC calendar windows. A successful empty page advances the attempted range,
 * not observed coverage. Persist the cursor only after the actual DB write. */
public final class HistoryPlan {
    public static final int DAYS=90,PAGE_MINUTES=1000;
    public final long floor,end,cursor;
    public HistoryPlan(long floor,long end,long cursor){
        if(floor<=0||end<=floor||end-floor>DAYS*1440L*Market.MIN||cursor<floor||cursor>end||floor%Market.MIN!=0||end%Market.MIN!=0||cursor%Market.MIN!=0)throw new IllegalArgumentException("Invalid history checkpoint");
        this.floor=floor;this.end=end;this.cursor=cursor;
    }
    public static HistoryPlan start(long now,long launch,long delivery){
        HistoryPlan plan=startDays(now,launch,delivery,DAYS);
        if(plan==null)throw new IllegalArgumentException("No complete history interval");
        return plan;
    }
    /** A bounded frozen calendar range; null when no full closed minute is eligible. */
    public static HistoryPlan startDays(long now,long launch,long delivery,int days){
        if(now<=0||launch<0||delivery<0||days<1||days>DAYS)throw new IllegalArgumentException("Invalid history times");
        long end=(delivery>0?Math.min(now,delivery):now)/Market.MIN*Market.MIN;
        long floor=Math.max(Math.max(Market.MIN,end-days*1440L*Market.MIN),launch==0?0:((launch-1)/Market.MIN+1)*Market.MIN);
        return floor>=end?null:new HistoryPlan(floor,end,end);
    }
    public boolean done(){return cursor==floor;}
    public long pageStart(){return Math.max(floor,cursor-PAGE_MINUTES*Market.MIN);}
    public long pageEndInclusive(){if(done())throw new IllegalStateException("History complete");return cursor-1;}
    public HistoryPlan advance(){if(done())return this;return new HistoryPlan(floor,end,pageStart());}
    public boolean accepts(long t){return !done()&&t>=pageStart()&&t<cursor&&t%Market.MIN==0;}
    public int attemptedMinutes(){return (int)((end-cursor)/Market.MIN);}
    public int totalMinutes(){return (int)((end-floor)/Market.MIN);}
}
