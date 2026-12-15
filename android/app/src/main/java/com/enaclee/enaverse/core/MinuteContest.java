package com.enaclee.enaverse.core;

import java.io.*;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumMap;
import org.json.*;

/**
 * An isolated prospective experiment. Only live, ready, non-overlapping 60 s outcomes
 * enter the history. The primary projection, weights and interval never consume it.
 * A new ticket is frozen before its label, including the decision to keep the primary.
 */
public final class MinuteContest {
    public static final String VERSION="regime-mae-v1";
    public static final int HALF=20,REQUIRED=2*HALF;
    static final int CAP=64,MIN_BIAS=12;
    static final long AGE=24L*60*60*1000;
    public enum Regime { RANGE,DRIFT,IMPULSE,REVERSAL,UNKNOWN }
    public enum Choice { CURRENT,FLAT,MEDIAN,CORRECTION }
    public enum State { NOT_READY,NO_CONTEXT,COLLECTING,NO_EDGE,NOT_REPEATED,RECENT_LOSS,SHADOW }
    private final EnumMap<Regime,ArrayDeque<Observation>> history=new EnumMap<>(Regime.class);

    /** Price movement only. The older 15 s excludes the last 15 s of the 30 s lookback. */
    static Regime regime(double c5,double c15,double c30,double spread){
        if(!Double.isFinite(c5)||!Double.isFinite(c15)||!Double.isFinite(c30)
                ||!Double.isFinite(spread)||spread<0)return Regime.UNKNOWN;
        double noise=Math.max(.25,spread),older=c30-c15;
        if(Math.abs(c15)>noise&&Math.abs(older)>noise&&Math.signum(c15)!=Math.signum(older))return Regime.REVERSAL;
        if(Math.abs(c5)>2*noise&&Math.abs(c5)>Math.abs(c30-c5))return Regime.IMPULSE;
        if(Math.abs(c30)>2*noise&&Math.abs(c15)>noise&&Math.signum(c15)==Math.signum(c30))return Regime.DRIFT;
        return Regime.RANGE;
    }
    private static final class Observation {
        final long at;
        final double residual,zero,median,correction;
        final boolean ridge;
        Observation(long time,boolean ridge,double residual,double zero,double median,double correction){
            this.at=time;this.ridge=ridge;this.residual=residual;this.zero=zero;
            this.median=median;this.correction=correction;
        }
        boolean matched(){return Double.isFinite(median)&&Double.isFinite(correction);}
        double loss(Choice choice){
            switch(choice){
                case FLAT:return zero;
                case MEDIAN:return median;
                case CORRECTION:return correction;
                default:return Math.abs(residual);
            }
        }
    }

    /** Evidence counts refer to prior records for this specific market, regime and primary model. */
    public static final class Ticket {
        public final Regime regime;
        public final Choice selected;
        public final State state;
        public final int prior,matched;
        public final double estimateBps,correctionBps;
        Ticket(Regime regime,Choice selected,State state,int prior,int matched,double estimate,double correction){
            this.regime=regime;this.selected=selected;this.state=state;this.prior=prior;this.matched=matched;
            estimateBps=estimate;correctionBps=correction;
        }
        public JSONObject json()throws JSONException{
            return new JSONObject().put("version",VERSION).put("regime",regime.name())
                .put("selected",selected.name()).put("state",state.name()).put("prior_n",prior)
                .put("matched_n",matched).put("estimate_bps",estimateBps)
                .put("correction_bps",Double.isFinite(correctionBps)?correctionBps:JSONObject.NULL);
        }
    }

    private static double mae(Observation[] data,int start,int end,Choice choice){
        double sum=0;
        for(int i=start;i<end;i++)sum+=data[i].loss(choice);
        return sum/(end-start);
    }
    private static boolean wins(Observation[] data,int start,int end,Choice choice){
        double loss=mae(data,start,end,choice),current=mae(data,start,end,Choice.CURRENT);
        double comparison=choice==Choice.FLAT?current:Math.min(current,mae(data,start,end,Choice.FLAT));
        return loss+.02<comparison*.97;
    }

    Ticket issue(AutoScalp.Forecast f,Regime regime){
        double primary=f.estimateBps;
        if(!f.ready()||regime==Regime.UNKNOWN)
            return new Ticket(regime,Choice.CURRENT,f.ready()?State.NO_CONTEXT:State.NOT_READY,0,0,primary,Double.NaN);
        ArrayDeque<Observation> rows=history.get(regime);
        boolean ridge=MinuteRidge.VERSION.equals(f.model);
        double[] residuals=new double[CAP];
        Observation[] paired=new Observation[CAP];
        int n=0,k=0;
        if(rows!=null)for(Observation row:rows){
            if(row.at>f.at||row.at<f.at-AGE||row.ridge!=ridge)continue;
            residuals[n++]=row.residual;
            if(row.matched())paired[k++]=row;
        }
        double corrected=Double.NaN;
        if(n>=MIN_BIAS){
            Arrays.sort(residuals,0,n);
            double bias=(residuals[n/2]+residuals[(n-1)/2])*.5*n/(n+AutoScalp.PRIOR);
            double limit=f.radiusBps*.5;
            corrected=primary+f.sign*Math.max(-limit,Math.min(limit,bias));
        }
        State state=State.COLLECTING;
        Choice choice=Choice.CURRENT;
        double estimate=primary;
        if(k>=REQUIRED&&Double.isFinite(f.outlook.medianBps)&&Double.isFinite(corrected)){
            // Choose on the older half. Test that same choice on the newer half, never re-rank it there.
            int first=k-REQUIRED,mid=k-HALF;
            Choice candidate=Choice.CURRENT;
            for(Choice contender:Choice.values()){
                if(mae(paired,first,mid,contender)<mae(paired,first,mid,candidate))candidate=contender;
            }
            if(candidate==Choice.CURRENT||!wins(paired,first,mid,candidate))state=State.NO_EDGE;
            else if(!wins(paired,mid,k,candidate))state=State.NOT_REPEATED;
            else if(mae(paired,k-8,k,candidate)>=mae(paired,k-8,k,Choice.CURRENT))state=State.RECENT_LOSS;
            else{
                choice=candidate;state=State.SHADOW;
                estimate=choice==Choice.FLAT?0:choice==Choice.MEDIAN?f.outlook.medianBps:corrected;
            }
        }
        return new Ticket(regime,choice,state,n,k,estimate,corrected);
    }

    void observe(AutoScalp.Forecast f,long observedAt,double actual){
        Ticket t=f.adaptive;
        if(t==null||!f.ready()||t.regime==Regime.UNKNOWN||f.rolling||f.horizon!=60
                ||observedAt<f.target||observedAt-f.target>AutoScalp.MAX_LATE||!Double.isFinite(actual))return;
        ArrayDeque<Observation> rows=history.computeIfAbsent(t.regime,k->new ArrayDeque<>());
        if(!rows.isEmpty()&&rows.peekLast().at>f.at)return;
        Observation o=new Observation(observedAt,MinuteRidge.VERSION.equals(f.model),f.sign*(actual-f.estimateBps),
            Math.abs(actual),Math.abs(actual-f.outlook.medianBps),Math.abs(actual-t.correctionBps));
        if(!valid(o))return;
        rows.addLast(o);
        while(rows.size()>CAP||rows.peekFirst().at<observedAt-AGE)rows.removeFirst();
    }
    private static boolean optionalLoss(double x){return Double.isNaN(x)||x>=0&&x<=20000;}
    private static boolean valid(Observation o){
        return o.at>0&&Math.abs(o.residual)<=20000&&o.zero>=0&&o.zero<=20000
            &&optionalLoss(o.median)&&optionalLoss(o.correction);
    }
    void write(DataOutput out)throws IOException{
        out.writeUTF(VERSION);
        for(Regime regime:Regime.values()){
            ArrayDeque<Observation> rows=history.get(regime);
            out.writeUTF(regime.name());out.writeInt(rows==null?0:rows.size());
            if(rows!=null)for(Observation r:rows){
                out.writeLong(r.at);out.writeBoolean(r.ridge);out.writeDouble(r.residual);
                out.writeDouble(r.zero);out.writeDouble(r.median);out.writeDouble(r.correction);
            }
        }
    }
    void read(DataInput in,long through,long before)throws IOException{
        if(!VERSION.equals(in.readUTF()))throw new IOException("Unknown comparison policy");
        for(Regime regime:Regime.values()){
            if(!regime.name().equals(in.readUTF()))throw new IOException("Unknown price regime");
            int n=AutoScalp.count(in,CAP);long last=0;
            for(int i=0;i<n;i++){
                Observation r=new Observation(in.readLong(),in.readBoolean(),in.readDouble(),in.readDouble(),in.readDouble(),in.readDouble());
                if(!valid(r)||r.at>through||r.at<=last||regime==Regime.UNKNOWN)throw new IOException("Invalid comparison record");
                last=r.at;
                if(before-r.at<=AGE)history.computeIfAbsent(regime,k->new ArrayDeque<>()).addLast(r);
            }
        }
    }
}
