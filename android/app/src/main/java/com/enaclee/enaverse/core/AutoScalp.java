package com.enaclee.enaverse.core;
import java.util.*;
/** R14: bounded, delayed-feedback research. No trade execution or publication authorization.
 * One pending forecast per horizon; it is scored even when the display is cancelled. */
public final class AutoScalp {
    public static final String VERSION="autoscalp-category-shrink-v1";
    public static final int[] HORIZONS={15,30};
    public static final long MAX_GAP=7500,MAX_LATE=6500;
    public static final int PRIOR=20,MIN_CATEGORY=12,MIN_CAL=40,CAP=512;
    public enum Kind { ALIGNED, BOOK_TRADE_CONFLICT, PRICE_CONFLICT, BUILDING, MIXED }
    public static final class Sample {
        public final long at;public final double bid,ask,delta,queue;
        public final LiveMarketState.Direction priceDirection;public final Kind kind;public final int sign;
        public Sample(long at,double bid,double ask,double delta,double queue,LiveMarketState.Direction direction){
            if(at<=0||!Market.positive(bid)||!Market.positive(ask)||ask<=bid||!Double.isFinite(delta)||Math.abs(delta)>1.000001||!Double.isFinite(queue)||Math.abs(queue)>1.000001||direction==null||direction==LiveMarketState.Direction.UNAVAILABLE)throw new IllegalArgumentException("Invalid pressure sample");
            this.at=at;this.bid=bid;this.ask=ask;this.delta=delta;this.queue=queue;priceDirection=direction;sign=delta>=0?1:-1;
            if(Math.abs(delta)<.20||Math.abs(queue)<.10)kind=Kind.MIXED;
            else if(delta*queue<0)kind=Kind.BOOK_TRADE_CONFLICT;
            else if(direction==LiveMarketState.Direction.UP&&delta<0||direction==LiveMarketState.Direction.DOWN&&delta>0)kind=Kind.PRICE_CONFLICT;
            else if(direction==LiveMarketState.Direction.WITHIN_SPREAD)kind=Kind.BUILDING;
            else kind=Kind.ALIGNED;
        }
        public double mid(){return bid+(ask-bid)/2;}
        public static Sample from(LivePressure.Result r,Market.Quote q,LiveMarketState.Snapshot s){
            if(r==null||q==null||s==null||r.at!=s.at||!s.freshQuote||r.quoteAgeMs<0||r.quoteAgeMs>2000||r.l1AgeMs<0||r.l1AgeMs>2000||r.trades5<5||r.state==LivePressure.State.NO_DATA||r.state==LivePressure.State.WARMING)return null;
            try{return new Sample(r.at,q.bid,q.ask,r.delta5,r.queue,s.window(5).direction);}catch(IllegalArgumentException ex){return null;}
        }
    }
    private static final class Mean {
        final ArrayDeque<Double> window=new ArrayDeque<>();double sum;
        void add(double x){window.addLast(x);sum+=x;if(window.size()>CAP)sum-=window.removeFirst();}
        double value(){return sum/(window.size()+PRIOR);}
        int n(){return window.size();}
    }
    public static final class Forecast {
        public final int horizon,sign,categoryN,calibrationN;
        public final long at,target;public final Kind kind;
        public final double anchor,estimateBps,pooledBps,radiusBps;
        Forecast(int h,Sample s,Mean category,Mean pooled,ArrayDeque<Double> residuals){
            horizon=h;at=s.at;target=at+h*1000L;kind=s.kind;sign=s.sign;anchor=s.mid();
            categoryN=category.n();calibrationN=residuals.size();estimateBps=category.value()*sign;pooledBps=pooled.value()*sign;
            if(calibrationN<MIN_CAL||categoryN<MIN_CATEGORY)radiusBps=Double.NaN;
            else{double[] a=new double[calibrationN];int i=0;for(double v:residuals)a[i++]=v;Arrays.sort(a);int rank=(int)Math.ceil(.8*(a.length+1));radiusBps=a[Math.min(a.length-1,rank-1)];}
        }
        public boolean ready(){return Double.isFinite(radiusBps)&&categoryN>=MIN_CATEGORY;}
        public double center(){return anchor*Math.exp(estimateBps/10000);}
        public double low(){return anchor*Math.exp((estimateBps-radiusBps)/10000);}
        public double high(){return anchor*Math.exp((estimateBps+radiusBps)/10000);}
    }
    public static final class Outcome {
        public final Forecast forecast;public final long at;public final double actualBps;public final String status;
        Outcome(Forecast f,long at,double actual,String status){forecast=f;this.at=at;actualBps=actual;this.status=status;}
    }
    public static final class Score {
        public final int n,missing,rangeN,hits;public final double modelMae,zeroMae,pooledMae;
        Score(Lane l){n=l.n;missing=l.missing;rangeN=l.rangeN;hits=l.hits;modelMae=n==0?Double.NaN:l.err/n;zeroMae=n==0?Double.NaN:l.zero/n;pooledMae=n==0?Double.NaN:l.poolErr/n;}
    }
    public static final class Frame {
        public final long at;public final Kind kind;public final int sign;public final boolean replay;
        public final List<Forecast> decisions,active;public final List<Outcome> outcomes;public final List<Score> scores;
        Frame(long at,Sample s,boolean replay,List<Forecast>d,List<Forecast>a,List<Outcome>o,List<Score>scores){this.at=at;kind=s==null?null:s.kind;sign=s==null?0:s.sign;this.replay=replay;decisions=Collections.unmodifiableList(d);active=Collections.unmodifiableList(a);outcomes=Collections.unmodifiableList(o);this.scores=Collections.unmodifiableList(scores);}
        public Forecast visible(int h,long now){if(now<at||now-at>MAX_GAP)return null;for(Forecast f:active)if(f.horizon==h&&now<f.target&&f.ready())return f;return null;}
        public Forecast compatible(int h,long now,Sample current){
            return current!=null&&current.at<=now&&now-current.at<=2000&&current.kind==kind&&current.sign==sign?visible(h,now):null;
        }
    }
    private static final class Lane {
        final int h;final EnumMap<Kind,Mean> groups=new EnumMap<>(Kind.class);final Mean pooled=new Mean();final ArrayDeque<Double> residuals=new ArrayDeque<>();
        Forecast pending;boolean visible;int n,missing,rangeN,hits;double err,zero,poolErr;
        Lane(int h){this.h=h;for(Kind k:Kind.values())groups.put(k,new Mean());}
        void abandon(long at,List<Outcome> out,boolean replay,String reason){if(pending!=null){out.add(new Outcome(pending,at,Double.NaN,reason));if(!replay)missing++;}pending=null;visible=false;}
        void observe(Sample s,long at,boolean continuous,boolean replay,List<Forecast> decisions,List<Forecast> active,List<Outcome> out){
            if(!continuous||s==null)abandon(at,out,replay,"GAP_OR_INVALID");
            if(s==null)return;
            if(pending!=null){
                if(at>=pending.target){
                    Forecast f=pending;
                    if(at-f.target>MAX_LATE)abandon(at,out,replay,"LATE");
                    else{
                        double actual=Market.bps(s.mid(),f.anchor);
                        if(!Double.isFinite(actual)){abandon(at,out,replay,"NONFINITE");return;}
                        out.add(new Outcome(f,at,actual,"MATURED"));
                        double error=Math.abs(actual-f.estimateBps);
                        if(!replay){n++;err+=error;zero+=Math.abs(actual);poolErr+=Math.abs(actual-f.pooledBps);if(f.ready()){rangeN++;if(error<=f.radiusBps)hits++;}}
                        // Update only after the outcome; never alter the frozen forecast.
                        groups.get(f.kind).add(actual*f.sign);pooled.add(actual*f.sign);
                        residuals.addLast(error);if(residuals.size()>CAP)residuals.removeFirst();pending=null;visible=false;
                    }
                }else if(s.kind!=pending.kind||s.sign!=pending.sign)visible=false;
            }
            if(pending==null){
                pending=new Forecast(h,s,groups.get(s.kind),pooled,residuals);visible=true;decisions.add(pending);
            }
            if(visible)active.add(pending);
        }
    }
    private final Lane[] lanes={new Lane(15),new Lane(30)};
    private long last=-1;private boolean interrupted;
    public Frame step(long at,Sample sample,boolean replay){
        if(at<=0||at<=last||sample!=null&&sample.at!=at)throw new IllegalArgumentException("Nonmonotonic decision");
        boolean continuous=!interrupted&&last>0&&at-last<=MAX_GAP;last=at;interrupted=false;
        List<Forecast>d=new ArrayList<>(),a=new ArrayList<>();List<Outcome>o=new ArrayList<>();List<Score>scores=new ArrayList<>();
        for(Lane l:lanes){l.observe(sample,at,continuous,replay,d,a,o);scores.add(new Score(l));}
        return new Frame(at,sample,replay,d,a,o,scores);
    }
    /** A replay boundary or new feed generation never bridges pending labels. */
    public void boundary(){last=-1;interrupted=false;for(Lane l:lanes){l.pending=null;l.visible=false;}}
    public void breakContinuity(){interrupted=true;}
}
