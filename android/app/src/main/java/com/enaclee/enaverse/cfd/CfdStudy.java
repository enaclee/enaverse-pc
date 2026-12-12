package com.enaclee.enaverse.cfd;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Session-local XAUUSD.s midpoint study v1. One immutable 15s observation at a time.
 * Processing time is monotonic. Only an observed later quote may score a prediction.
 * These are screening rules for an experiment, not evidence of predictive skill.
 */
public final class CfdStudy {
    static final long HORIZON=15_000, MAX_GAP=2000, LATE=1000;
    static final int MIN=20, LIMIT=40;
    private final ArrayDeque<CfdQuote> trail=new ArrayDeque<>();
    private final ArrayDeque<double[]> errors=new ArrayDeque<>();
    private Trial pending;
    private long issued, missed, resolved;
    private double movement, spread;
    private int changes;
    private static double mid(CfdQuote q){return (q.bid+q.ask)*.5;}

    static final class Trial {
        final long at,due,broker;
        final double start,delta,estimate,radius;
        final boolean shown;
        Trial(CfdQuote q,double delta,double radius,boolean shown) {
            at=q.receivedElapsed;due=at+HORIZON;broker=q.brokerMillis;
            start=mid(q);this.delta=delta;estimate=start+.5*delta;
            this.radius=radius;this.shown=shown;
        }
    }
    public static final class View {
        public final long issued,missed,resolved;
        public final int count,changes;
        public final double error,flat,continuation,delta,spread;
        public final String reason;
        public final long at,due;
        public final double start,estimate,radius;
        public final boolean visible;
        private View(CfdStudy s,boolean fresh,long now) {
            issued=s.issued;missed=s.missed;resolved=s.resolved;count=s.errors.size();
            changes=s.changes;delta=s.movement;spread=s.spread;
            error=s.mean(0);flat=s.mean(1);continuation=s.mean(2);
            Trial t=s.pending;
            if(!fresh)reason="Ждём свежую котировку";
            else if(t==null)reason="Собираем 15 с непрерывных цен";
            else if(now>=t.due)reason="Проверяем исход";
            else if(count<MIN)reason="Проверка модели · "+count+" из "+MIN;
            else if(!s.better())reason="Нет преимущества по средней ошибке";
            else if(!t.shown||Math.abs(t.estimate-t.start)<=spread)reason="Движение в пределах спреда или ошибки";
            else reason="Эксперимент · до оценки "+((t.due-now+999)/1000)+" с";
            visible=fresh&&t!=null&&now<t.due&&t.shown&&Math.abs(t.estimate-t.start)>spread;
            start=visible?t.start:Double.NaN;estimate=visible?t.estimate:Double.NaN;
            radius=visible?t.radius:Double.NaN;at=visible?t.at:0;due=visible?t.due:0;
        }
    }
    View view(boolean fresh,long now){return new View(this,fresh,now);}
    private double mean(int index){
        if(errors.isEmpty())return Double.NaN;
        double total=0;for(double[] row:errors)total+=row[index];return total/errors.size();
    }
    private boolean better(){return mean(0)<mean(1)&&mean(0)<mean(2);}
    private double radius(){
        if(errors.isEmpty())return Double.NaN;
        double[] a=new double[errors.size()];int i=0;
        for(double[] row:errors)a[i++]=row[0];
        Arrays.sort(a);return a[(int)Math.ceil(a.length*.8)-1];
    }
    void interrupt(){
        if(pending!=null)missed++;
        pending=null;trail.clear();errors.clear();movement=0;spread=0;changes=0;
    }
    void observe(CfdQuote q){
        long now=q.receivedElapsed;
        if(!q.fresh(now)){interrupt();return;}
        CfdQuote prev=trail.peekLast();
        if(prev!=null){
            if(q.sameTick(prev))return;
            if(now<=prev.receivedElapsed||now-prev.receivedElapsed>MAX_GAP||
                    q.brokerMillis<prev.brokerMillis||q.brokerMillis-prev.brokerMillis>MAX_GAP+LATE)interrupt();
        }
        // Keep only the newest quote at or before the lookback boundary plus newer samples.
        trail.addLast(q);
        while(trail.size()>1){
            CfdQuote first=trail.removeFirst();
            if(trail.getFirst().receivedElapsed>now-HORIZON){trail.addFirst(first);break;}
        }
        spread=q.ask-q.bid;
        CfdQuote first=trail.getFirst();
        changes=trail.size()-1;
        movement=mid(q)-mid(first);
        if(pending!=null&&now>=pending.due){
            long brokerDelta=q.brokerMillis-pending.broker;
            if(now-pending.due>LATE||brokerDelta<HORIZON-MAX_GAP||brokerDelta>HORIZON+MAX_GAP+LATE){
                missed++;
            } else {
                double actual=mid(q);
                errors.addLast(new double[]{Math.abs(actual-pending.estimate),
                        Math.abs(actual-pending.start),Math.abs(actual-(pending.start+pending.delta))});
                if(errors.size()>LIMIT)errors.removeFirst();
                resolved++;
            }
            pending=null;
        }
        if(pending==null&&now-first.receivedElapsed>=HORIZON&&changes>=10){
            double radius=radius();
            boolean eligible=errors.size()>=MIN&&better()&&Math.abs(.5*movement)>Math.max(spread,radius)
                    &&mid(q)+.5*movement>radius;
            pending=new Trial(q,movement,radius,eligible);
            issued++;
        }
    }
}
