package com.enaclee.enaverse.core;
import java.util.*;
import java.io.*;
/** R14: bounded, delayed-feedback research. No trade execution or publication authorization.
 * Nonoverlap training lanes plus rolling display evidence; cancelled forecasts remain scored. */
public final class AutoScalp {
    public static final String VERSION="autoscalp-minute-memory-v5";
    public static final String POLICY="matched-live-v6";
    public static final int PRIMARY=60;
    public static final int[] HORIZONS={15,30,PRIMARY};
    public static final long MAX_GAP=7500,MAX_LATE=6500;
    public static final int PRIOR=20,MIN_CATEGORY=12,MIN_CAL=40,CAP=512;
    public enum Kind { ALIGNED, BOOK_TRADE_CONFLICT, PRICE_CONFLICT, BUILDING, MIXED }
    public static final class Sample {
        public final long at;public final double bid,ask,delta,queue;
        public final LiveMarketState.Direction priceDirection;public final Kind kind;public final int sign;
        private final double[] features;
        public final MinuteContest.Regime regime;
        private final LiveCrossContext.Snapshot cross;
        public double[] features(){return features.clone();}
        public Sample(long at,double bid,double ask,double delta,double queue,LiveMarketState.Direction direction){this(at,bid,ask,delta,queue,direction,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN);}
        public Sample(long at,double bid,double ask,double delta,double queue,LiveMarketState.Direction direction,double d15,double d30,double ofi,double c5,double c15,double c30,double basis,double peer,double imbalance){
            this(at,bid,ask,delta,queue,direction,d15,d30,ofi,c5,c15,c30,basis,peer,imbalance,null);
        }
        private Sample(long at,double bid,double ask,double delta,double queue,LiveMarketState.Direction direction,double d15,double d30,double ofi,double c5,double c15,double c30,double basis,double peer,double imbalance,LiveCrossContext.Snapshot cross){
            this.cross=cross;
            if(at<=0||!Market.positive(bid)||!Market.positive(ask)||ask<=bid||!Double.isFinite(delta)||Math.abs(delta)>1.000001||!Double.isFinite(queue)||Math.abs(queue)>1.000001||direction==null||direction==LiveMarketState.Direction.UNAVAILABLE)throw new IllegalArgumentException("Invalid pressure sample");
            this.at=at;this.bid=bid;this.ask=ask;this.delta=delta;this.queue=queue;priceDirection=direction;sign=delta>=0?1:-1;
            if(Math.abs(delta)<.20||Math.abs(queue)<.10)kind=Kind.MIXED;
            else if(delta*queue<0)kind=Kind.BOOK_TRADE_CONFLICT;
            else if(direction==LiveMarketState.Direction.UP&&delta<0||direction==LiveMarketState.Direction.DOWN&&delta>0)kind=Kind.PRICE_CONFLICT;
            else if(direction==LiveMarketState.Direction.WITHIN_SPREAD)kind=Kind.BUILDING;
            else kind=Kind.ALIGNED;
            regime=MinuteContest.regime(c5,c15,c30,(ask-bid)/mid()*10000);
            features=MinuteRidge.features(this,d15,d30,ofi,c5,c15,c30,basis,peer,imbalance);
        }
        public double mid(){return bid+(ask-bid)/2;}
        public static Sample from(LivePressure.Result r,Market.Quote q,LiveMarketState.Snapshot s){return from(r,q,s,null);}
        public static Sample from(LivePressure.Result r,Market.Quote q,LiveMarketState.Snapshot s,LiveCrossContext.Snapshot cross){
            if(r==null||q==null||s==null||q.publishedAt>q.received||q.received>r.at||r.at!=s.at||!s.freshQuote||r.quoteAgeMs<0||r.quoteAgeMs>2000||r.l1AgeMs<0||r.l1AgeMs>2000||r.trades5<5||r.state==LivePressure.State.NO_DATA||r.state==LivePressure.State.WARMING)return null;
            try{LiveCrossContext.Pair pair=cross!=null&&cross.at==r.at&&cross.pair!=null&&cross.pair.status==LiveCrossContext.PairStatus.AVAILABLE?cross.pair:null;
                return new Sample(r.at,q.bid,q.ask,r.delta5,r.queue,s.window(5).direction,r.delta15,r.delta30,r.ofiPartial?Double.NaN:r.ofi,s.window(5).changeBps,s.window(15).changeBps,s.window(30).changeBps,pair==null?Double.NaN:pair.basisBps,pair==null?Double.NaN:pair.perpetualReturn3-pair.spotReturn3,q.depth==50?q.imbalance:Double.NaN,cross!=null&&cross.at==r.at?cross:null);}catch(IllegalArgumentException ex){return null;}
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
        public final double anchor,estimateBps,pooledBps,radiusBps,categoryBps,ridgeBps,rawEstimateBps;
        public final FlowGuard guard;
        public final FlowOutlook outlook;
        public final MinuteContest.Ticket adaptive;
        public final MinuteSpecialists.Ticket specialists;
        /** Share actually used in the raw issued estimate, before the existing confidence guard. */
        public final boolean fastUsed;
        public final double fastWeight,slowGuardedBps;
        public final int ridgeN;public final String model,qualityState,intervalScope;public final boolean rolling;private final double[] features,contributions;
        public double[] contributions(){return contributions.clone();}
        public double[] features(){return features.clone();}
        Forecast(int h,Sample s,Mean category,Mean pooled,ArrayDeque<Double> residuals,MinuteRidge ridge,ArrayDeque<Double> ridgeResiduals,MinuteQuality quality,boolean rolling,MinuteContest contest,MinuteSpecialists researchers){
            this.rolling=rolling;horizon=h;at=s.at;target=at+h*1000L;kind=s.kind;sign=s.sign;anchor=s.mid();
            outlook=FlowOutlook.learn(category.window,sign,(s.ask-s.bid)/anchor*10000);
            features=s.features();categoryN=category.n();categoryBps=category.value()*sign;pooledBps=pooled.value()*sign;
            ridgeN=ridge==null?0:ridge.n();ridgeBps=ridge!=null&&ridge.ready()?ridge.predict(features):Double.NaN;
            qualityState=quality==null?"AUXILIARY":quality.state(kind);
            boolean useRidge=h==PRIMARY&&Double.isFinite(ridgeBps)&&ridgeResiduals.size()>=MIN_CAL&&!qualityState.equals("CATEGORY_FALLBACK");
            fastWeight=useRidge?ridge.adaptation().fastWeight:0;
            fastUsed=fastWeight>0;
            model=useRidge?MinuteRidge.VERSION:"category-shrink-v1";
            ArrayDeque<Double> global=useRidge?ridgeResiduals:residuals;
            guard=FlowGuard.assess(global,pooled.window);
            rawEstimateBps=useRidge?ridgeBps:categoryBps;
            estimateBps=rawEstimateBps*guard.weight;
            // Matched estimate without the fast fit under the exact same issue-time guard.
            slowGuardedBps=fastUsed?ridge.baseline(features)*guard.weight:Double.NaN;
            contributions=useRidge?ridge.contributions(features):new double[0];
            for(int i=0;i<contributions.length;i++)contributions[i]*=guard.weight;
            ArrayDeque<Double> errors=quality==null?global:quality.interval(kind,useRidge,global);intervalScope=errors==global?"GLOBAL":"FLOW_KIND";calibrationN=errors.size();
            if(calibrationN<MIN_CAL||!useRidge&&categoryN<MIN_CATEGORY)radiusBps=Double.NaN;
            else{double[] a=new double[calibrationN];int i=0;for(double v:errors)a[i++]=v;Arrays.sort(a);int rank=(int)Math.ceil(.8*(a.length+1));// Enclose the original calibrated interval after moving the center.
                radiusBps=a[Math.min(a.length-1,rank-1)]+Math.abs(rawEstimateBps-estimateBps);}
            adaptive=rolling||contest==null?null:contest.issue(this,s.regime);
            specialists=rolling||researchers==null?null:researchers.issue(this,s,s.cross);
        }
        public boolean ready(){return !qualityState.equals("DEGRADED_PAUSE")&&Double.isFinite(radiusBps)&&Market.positive(center())&&Market.positive(low())&&Market.positive(high());}
        public int direction(){
            return ready()&&guard.supported?outlook.side(estimateBps):0;
        }
        boolean conflicts(Sample s){if(s==null)return true;if(horizon!=PRIMARY)return s.kind!=kind||s.sign!=sign;
            if(!ready())return false;double spread=s.ask-s.bid;
            if(s.bid>Math.max(anchor,high())+spread||s.ask<Math.min(anchor,low())-spread)return true;
            return s.kind==Kind.ALIGNED&&Math.abs(s.delta)>=.4&&Math.abs(s.queue)>=.2&&s.sign*estimateBps<0&&Math.abs(estimateBps)>spread/s.mid()*10000;
        }
        public double center(){return anchor*Math.exp(estimateBps/10000);}
        public double low(){return anchor*Math.exp((estimateBps-radiusBps)/10000);}
        public double high(){return anchor*Math.exp((estimateBps+radiusBps)/10000);}
    }
    public static final class Outcome {
        public final Forecast forecast;public final long at;public final double actualBps;public final String status;
        public final Market.Quote targetQuote;
        private Outcome(Forecast f,long at,String status){
            forecast=f;this.at=at;this.status=status;targetQuote=null;actualBps=Double.NaN;
        }
        private Outcome(Forecast f,long at,Market.Quote quote){
            if(!TargetQuotes.eligible(quote,f.target,at))throw new IllegalArgumentException("Invalid target quote");
            forecast=f;this.at=at;status="MATURED";targetQuote=quote;actualBps=Market.bps(quote.mid(),f.anchor);
        }
        public boolean matured(){return targetQuote!=null&&Double.isFinite(actualBps);}
        /** Null means the inclusive reception window is still open. */
        static Outcome resolve(Forecast f,long at,TargetQuotes.Batch quotes){
            Market.Quote q=quotes.first(f);
            if(TargetQuotes.eligible(q,f.target,at)){
                Outcome o=new Outcome(f,at,q);
                return o.matured()?o:new Outcome(f,at,"NONFINITE");
            }
            return at-f.target>MAX_LATE?new Outcome(f,at,"NO_ELIGIBLE_TARGET_QUOTE"):null;
        }
    }
    public static final class Score {
        public final double eligibleMae,eligibleFlatMae,eligibleRawMae,adaptiveMae;
        public final int adaptiveChanges;
        public final int n,missing,rangeN,hits,ridgeMatchedN,ridgeTrainN,ridgeCalN;public final double modelMae,zeroMae,pooledMae,ridgeMae,ridgeCategoryMae,ridgeZeroMae;
        Score(Lane l){
            adaptiveMae=l.h==PRIMARY&&l.rangeN>0?l.adaptiveError/l.rangeN:Double.NaN;
            adaptiveChanges=l.adaptiveChanges;
            eligibleMae=l.rangeN==0?Double.NaN:l.readyErr/l.rangeN;
            eligibleFlatMae=l.rangeN==0?Double.NaN:l.readyFlat/l.rangeN;
            eligibleRawMae=l.rangeN==0?Double.NaN:l.readyRaw/l.rangeN;
            n=l.n;missing=l.missing;rangeN=l.rangeN;hits=l.hits;modelMae=n==0?Double.NaN:l.err/n;zeroMae=n==0?Double.NaN:l.zero/n;pooledMae=n==0?Double.NaN:l.poolErr/n;ridgeTrainN=l.ridge==null?0:l.ridge.n();ridgeCalN=l.ridgeResiduals.size();ridgeMatchedN=l.ridgeMatched;ridgeMae=ridgeMatchedN==0?Double.NaN:l.ridgeErr/ridgeMatchedN;ridgeCategoryMae=ridgeMatchedN==0?Double.NaN:l.ridgeCategoryErr/ridgeMatchedN;ridgeZeroMae=ridgeMatchedN==0?Double.NaN:l.ridgeZeroErr/ridgeMatchedN;}
    }
    public static final class Frame {
        public final long at;public final Kind kind;public final int sign;public final boolean replay;
        public final MinuteRidge.Adaptation adaptation;
        public final int rollingMatured,rollingMissing;public final double rollingMae;
        public final String qualityState;public final double kindRidgeMae,kindCategoryMae,kindZeroMae;public final int recentN,recentKindN,recentIntervalN,recentHits;public final double recentRidgeMae,recentCategoryMae,recentZeroMae;
        public final List<Forecast> decisions,active;public final List<Outcome> outcomes;public final List<Score> scores;
        public final List<ScalpTimeline.Event> events,newEvents;
        Frame(long at,Sample s,boolean replay,List<Forecast>d,List<Forecast>a,List<Outcome>o,List<Score>scores,int rollingMatured,int rollingMissing,double rollingError,MinuteQuality quality,List<ScalpTimeline.Event> events,List<ScalpTimeline.Event> newEvents,MinuteRidge.Adaptation adaptation){
            this.adaptation=adaptation;
            this.events=events;this.newEvents=newEvents;this.rollingMatured=rollingMatured;this.rollingMissing=rollingMissing;this.rollingMae=rollingMatured==0?Double.NaN:rollingError/rollingMatured;this.at=at;kind=s==null?null:s.kind;sign=s==null?0:s.sign;this.replay=replay;
            MinuteQuality.Stats q=quality.global(),k=s==null?null:quality.kind(s.kind);qualityState=s==null?"NO_INPUT":quality.state(s.kind);kindRidgeMae=k==null?Double.NaN:k.ridge;kindCategoryMae=k==null?Double.NaN:k.category;kindZeroMae=k==null?Double.NaN:k.zero;recentN=q.n;recentKindN=k==null?0:k.n;recentRidgeMae=q.ridge;recentCategoryMae=q.category;recentZeroMae=q.zero;recentIntervalN=q.intervalN;recentHits=q.hits;decisions=Collections.unmodifiableList(d);active=Collections.unmodifiableList(a);outcomes=Collections.unmodifiableList(o);this.scores=Collections.unmodifiableList(scores);}
        public Forecast visible(int h,long now){if(now<at||now-at>MAX_GAP)return null;for(Forecast f:active)if(f.horizon==h&&(h!=PRIMARY||f.rolling)&&now<f.target&&f.ready())return f;return null;}
        public Forecast compatible(int h,long now,Sample current){
            Forecast f=visible(h,now);return f!=null&&current!=null&&current.at<=now&&now-current.at<=2000&&!f.conflicts(current)?f:null;
        }
    }
    private static final class Lane {
        final int h;final EnumMap<Kind,Mean> groups=new EnumMap<>(Kind.class);final Mean pooled=new Mean();final ArrayDeque<Double> residuals=new ArrayDeque<>();
        final MinuteRidge ridge;final MinuteQuality quality;final MinuteContest contest;final MinuteSpecialists specialists;final ArrayDeque<Double> ridgeResiduals=new ArrayDeque<>();
        double adaptiveError;int adaptiveChanges;
        double readyErr,readyFlat,readyRaw;Forecast pending;boolean visible;int n,missing,rangeN,hits,ridgeMatched;double err,zero,poolErr,ridgeErr,ridgeCategoryErr,ridgeZeroErr;
        Lane(int h){this.h=h;specialists=h==PRIMARY?new MinuteSpecialists():null;contest=h==PRIMARY?new MinuteContest():null;ridge=h==PRIMARY?new MinuteRidge():null;quality=h==PRIMARY?new MinuteQuality():null;for(Kind k:Kind.values())groups.put(k,new Mean());}
        Forecast forecast(Sample s,boolean rolling,boolean replay){return new Forecast(h,s,groups.get(s.kind),pooled,residuals,ridge,ridgeResiduals,quality,rolling,contest,replay?null:specialists);}
        void abandon(long at,List<Outcome> out,boolean replay,String reason){if(pending!=null){out.add(new Outcome(pending,at,reason));if(!replay)missing++;}pending=null;visible=false;}
        void observe(Sample s,TargetQuotes.Batch quotes,long at,boolean continuous,boolean replay,List<Forecast> decisions,List<Forecast> active,List<Outcome> out){
            if(!continuous)abandon(at,out,replay,"GAP_OR_INVALID");
            if(pending!=null){
                if(at>=pending.target){
                    Forecast f=pending;
                    Outcome result=Outcome.resolve(f,at,quotes);
                    if(result==null){visible=false;return;}
                    if(!result.matured()){
                        abandon(at,out,replay,result.status);
                        if(ridge!=null)ridge.resetAdaptation();
                    }
                    else{
                        out.add(result);
                        double actual=result.actualBps;
                        double error=Math.abs(actual-f.estimateBps);
                        if(!replay){n++;err+=error;zero+=Math.abs(actual);poolErr+=Math.abs(actual-f.pooledBps);if(f.ready()){
                            rangeN++;readyErr+=error;readyFlat+=Math.abs(actual);readyRaw+=Math.abs(actual-f.rawEstimateBps);
                            if(f.adaptive!=null){
                                adaptiveError+=Math.abs(actual-f.adaptive.estimateBps);
                                if(f.adaptive.selected!=MinuteContest.Choice.CURRENT)adaptiveChanges++;
                            }
                            if(error<=f.radiusBps)hits++;
                        }if(Double.isFinite(f.ridgeBps)){ridgeMatched++;ridgeErr+=Math.abs(actual-f.ridgeBps);ridgeCategoryErr+=Math.abs(actual-f.categoryBps);ridgeZeroErr+=Math.abs(actual);}}
                        // Update only after the outcome; never alter the frozen forecast.
                        groups.get(f.kind).add(actual*f.sign);pooled.add(actual*f.sign);
                        residuals.addLast(Math.abs(actual-f.categoryBps));if(residuals.size()>CAP)residuals.removeFirst();
                        if(!replay&&contest!=null)contest.observe(f,result.targetQuote.received,actual);
                        if(!replay&&f.specialists!=null)specialists.observe(f.specialists,result.targetQuote.received,actual);
                        if(ridge!=null){quality.observe(f,actual,replay);if(Double.isFinite(f.ridgeBps)){ridgeResiduals.addLast(Math.abs(actual-f.ridgeBps));if(ridgeResiduals.size()>CAP)ridgeResiduals.removeFirst();}ridge.learn(f.features,actual,replay,result.targetQuote.received);}
                        pending=null;visible=false;
                    }
                }else if(pending.conflicts(s))visible=false;
            }
            // Even with regular polls a quiet market can stop yielding valid features.
            // Expire the short fit between tickets only, never while scoring an issued one.
            if(ridge!=null&&pending==null&&ridge.adaptation().updates>0
                &&at-ridge.adaptation().lastUpdate>PRIMARY*1000L+MAX_LATE+MAX_GAP)ridge.resetAdaptation();
            if(pending==null&&s!=null&&quotes.issued(h)){
                pending=forecast(s,false,replay);visible=true;decisions.add(pending);
            }
            if(visible)active.add(pending);
        }
    }
    private final Lane[] lanes={new Lane(15),new Lane(30),new Lane(PRIMARY)};
    private long last=-1;private boolean interrupted,lastReplay;
    private final ScalpTimeline timeline=new ScalpTimeline();
    private long restoredThrough=-1;
    private String memoryStatus="COLD_OR_REPLAY";
    public long restoredThrough(){return restoredThrough;}
    public String memoryStatus(){return memoryStatus;}
    public void memoryRejected(){memoryStatus="REJECTED_REPLAY_FALLBACK";}
    public void memoryReplayIncomplete(){memoryStatus="HOT_REPLAY_INCOMPLETE";}
    private final ArrayDeque<Forecast> rollingPending=new ArrayDeque<>();private int rollingMatured,rollingMissing;private double rollingError;
    private void rollingMissing(Forecast f,long at,List<Outcome> out,String reason){rollingMissing++;out.add(new Outcome(f,at,reason));}
    private void matureRolling(long at,TargetQuotes.Batch quotes,boolean continuous,List<Outcome> out){
        if(!continuous){while(!rollingPending.isEmpty())rollingMissing(rollingPending.removeFirst(),at,out,"GAP_OR_INVALID");return;}
        Iterator<Forecast> it=rollingPending.iterator();
        while(it.hasNext()){
            Forecast f=it.next();
            if(f.target>at)break;
            Outcome o=Outcome.resolve(f,at,quotes);
            if(o==null)continue;
            it.remove();out.add(o);
            if(!o.matured())rollingMissing++;
            else{rollingMatured++;rollingError+=Math.abs(o.actualBps-f.estimateBps);}
        }
    }
    // Untimed prices can update the display, never supply a training label.
    public Frame step(long at,Sample sample,boolean replay){return step(at,sample,sample==null?Double.NaN:sample.mid(),replay);}
    public Frame step(long at,Sample sample,double labelMid,boolean replay){return step(at,sample,labelMid,replay,null);}
    public Frame step(long at,Sample sample,double labelMid,boolean replay,LivePressure.Liquidity liquidity){
        return step(at,sample,labelMid,replay,liquidity,TargetQuotes.EMPTY);
    }
    public Frame step(long at,Sample sample,double labelMid,boolean replay,LivePressure.Liquidity liquidity,TargetQuotes.Batch quotes){
        if(at<=0||at<=last||at<=restoredThrough||sample!=null&&(sample.at!=at||!Market.positive(labelMid)||Math.abs(Market.bps(labelMid,sample.mid()))>1e-6))throw new IllegalArgumentException("Nonmonotonic decision");
        // Do not match a historical prediction to a live quote, including on an implicit transition.
        if(last>0&&lastReplay!=replay)boundary();
        boolean continuous=!interrupted&&last>0&&at-last<=MAX_GAP;
        if(!continuous)lanes[2].ridge.resetAdaptation();
        last=at;lastReplay=replay;interrupted=false;
        List<Forecast>d=new ArrayList<>(),a=new ArrayList<>();List<Outcome>o=new ArrayList<>();List<Score>scores=new ArrayList<>();
        if(!replay)matureRolling(at,quotes,continuous,o);
        for(Lane l:lanes){l.observe(sample,quotes,at,continuous,replay,d,a,o);scores.add(new Score(l));}
        Forecast rolling=null;
        if(!replay&&sample!=null&&Market.positive(labelMid)){
            Forecast f=lanes[2].forecast(sample,true,false);rolling=f;if(rollingPending.size()>=16)rollingMissing(rollingPending.removeFirst(),at,o,"ROLLING_CAP");
            rollingPending.addLast(f);d.add(f);a.add(f);
        }
        List<ScalpTimeline.Event> newEvents=replay?Collections.emptyList():timeline.capture(at,sample,labelMid,rolling,sample==null?"NO_INPUT":lanes[2].quality.state(sample.kind),continuous,liquidity);
        return new Frame(at,sample,replay,d,a,o,scores,rollingMatured,rollingMissing,rollingError,lanes[2].quality,timeline.snapshot(),newEvents,lanes[2].ridge.adaptation());
    }
    /** A replay boundary or new feed generation never bridges pending labels. */
    public void boundary(){lanes[2].ridge.resetAdaptation();last=-1;interrupted=false;timeline.clear();rollingPending.clear();for(Lane l:lanes){l.pending=null;l.visible=false;}}
    public void breakContinuity(){interrupted=true;}
    // Persist only matured learning state, never pending predictions or session counters.
    public static final int MEMORY_VERSION=4;
    public void writeMemory(DataOutput out,long through)throws IOException{
        if(through<=0||through<restoredThrough||last>through)throw new IOException("Checkpoint clock");
        out.writeInt(MEMORY_VERSION);out.writeUTF(VERSION);out.writeUTF(POLICY);out.writeUTF(TargetQuotes.POLICY);out.writeLong(through);
        for(Lane lane:lanes){
            out.writeInt(lane.h);for(Kind k:Kind.values())writeValues(out,lane.groups.get(k).window);
            writeValues(out,lane.pooled.window);writeValues(out,lane.residuals);writeValues(out,lane.ridgeResiduals);
            if(lane.ridge!=null){lane.ridge.write(out);lane.quality.write(out);}
        }
        lanes[2].contest.write(out);lanes[2].specialists.write(out);
    }
    public static AutoScalp readMemory(DataInput in,long before)throws IOException{
        int format=in.readInt();
        if(format!=MEMORY_VERSION||!VERSION.equals(in.readUTF())||!POLICY.equals(in.readUTF())||!TargetQuotes.POLICY.equals(in.readUTF()))throw new IOException("Checkpoint version");
        long through=in.readLong();if(through<=0||through>=before)throw new IOException("Checkpoint future / clock");
        boolean stale=before-through>7L*24*60*60*1000;
        AutoScalp model=new AutoScalp();model.restoredThrough=through;model.memoryStatus="RESTORED";
        for(Lane lane:model.lanes){
            if(in.readInt()!=lane.h)throw new IOException("Horizon");
            for(Kind k:Kind.values())readMean(in,lane.groups.get(k));readMean(in,lane.pooled);
            readValues(in,lane.residuals,true);readValues(in,lane.ridgeResiduals,true);
            if(lane.ridge!=null){lane.ridge.read(in);lane.quality.read(in);}
        }
        model.lanes[2].contest.read(in,through,before);
        model.lanes[2].specialists.read(in,through,before);
        if(stale){
            // Old fitted rows are a warm start only. Require new calibration and recent quality evidence.
            for(Lane lane:model.lanes){lane.residuals.clear();lane.ridgeResiduals.clear();if(lane.quality!=null)lane.quality.clear();}
            model.memoryStatus="RESTORED_RECALIBRATION_REQUIRED";
        }
        return model;
    }
    static int count(DataInput in,int cap)throws IOException{int n=in.readInt();if(n<0||n>cap)throw new IOException("Window size");return n;}
    static double number(DataInput in,boolean nonnegative)throws IOException{double v=in.readDouble();if(!Double.isFinite(v)||Math.abs(v)>20000||nonnegative&&v<0)throw new IOException("Checkpoint value");return v;}
    static void writeValues(DataOutput out,ArrayDeque<Double> a)throws IOException{out.writeInt(a.size());for(double v:a)out.writeDouble(v);}
    static void readValues(DataInput in,ArrayDeque<Double> a,boolean nonnegative)throws IOException{int n=count(in,CAP);for(int i=0;i<n;i++)a.add(number(in,nonnegative));}
    private static void readMean(DataInput in,Mean m)throws IOException{int n=count(in,CAP);for(int i=0;i<n;i++)m.add(number(in,false));}

}
