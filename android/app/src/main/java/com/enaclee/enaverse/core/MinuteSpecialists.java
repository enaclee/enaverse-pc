package com.enaclee.enaverse.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumMap;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One research instance per AutoScalp primary lane. Only live, non-overlapping
 * 60 s origins enter this experiment. Nothing here changes the working forecast.
 * All inputs to stacking, loss estimation and calibration freeze before feedback.
 */
public final class MinuteSpecialists {
    public static final String VERSION="minute-specialists-v1";
    static final int MIN_TRAIN=40,WINDOW=96;
    static final long AGE=24*60*Market.MIN;
    public enum Model {
        PRICE(6), ORDER_FLOW(8), LIQUIDITY(6), CROSS_MARKET(4),
        SPOT_PERPETUAL(4), REGIME(9), ERROR(6), META(16);
        final int dimension;
        Model(int dimension){this.dimension=dimension;}
    }
    private static double clip(double x,double limit){return Math.max(-limit,Math.min(limit,x));}
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}

    private static final class Loss {
        final long at;
        final double model,current,flat;
        Loss(long at,double model,double current,double flat){
            this.at=at;this.model=model;this.current=current;this.flat=flat;
        }
    }

    /** Normalized least-mean-squares with fixed shrinkage and bounded influence.
     * Clipping applies to the update only. Evaluation uses the actual return. */
    private static final class Learner {
        final double[] weights;
        final ArrayDeque<Loss> scores=new ArrayDeque<>();
        int trained;
        long last;
        Learner(Model m){weights=new double[m.dimension];}
        double predict(double[] x){
            double y=0;
            for(int i=0;i<weights.length;i++)y+=weights[i]*x[i];
            return clip(y,10000);
        }
        void fit(double[] x,double label,long at){
            double norm=1;
            for(double v:x)norm+=v*v;
            double step=.18*clip(label-predict(x),50)/norm;
            for(int i=0;i<weights.length;i++)weights[i]=clip(.999*weights[i]+step*x[i],1000);
            if(trained<Integer.MAX_VALUE)trained++;
            last=at;
        }
        void expire(long at){
            if(last>0&&at-last>AGE){trained=0;last=0;Arrays.fill(weights,0);}
            while(!scores.isEmpty()&&at-scores.peekFirst().at>AGE)scores.removeFirst();
        }
        void write(DataOutput out)throws IOException{
            out.writeLong(last);out.writeInt(trained);
            for(double w:weights)out.writeDouble(w);
            out.writeInt(scores.size());
            for(Loss l:scores){
                out.writeLong(l.at);out.writeDouble(l.model);out.writeDouble(l.current);out.writeDouble(l.flat);
            }
        }
        void read(DataInput in,long through,long before)throws IOException{
            last=in.readLong();trained=AutoScalp.count(in,Integer.MAX_VALUE);
            if(last<0||last>through||(trained==0)!=(last==0)||trained>last/Market.MIN)
                throw new IOException("Specialist clock");
            for(int i=0;i<weights.length;i++){
                double w=AutoScalp.number(in,false);
                if(Math.abs(w)>1000||trained==0&&w!=0)throw new IOException("Specialist coefficients");
                weights[i]=w;
            }
            int n=AutoScalp.count(in,Math.min(WINDOW,Math.max(0,trained-MIN_TRAIN)));
            long prev=0;
            for(int i=0;i<n;i++){
                long at=in.readLong();
                if(at<=prev||at-prev<Market.MIN||at>last)throw new IOException("Specialist score clock");
                scores.addLast(new Loss(at,AutoScalp.number(in,true),AutoScalp.number(in,true),AutoScalp.number(in,true)));
                prev=at;
            }
            expire(before);
        }
    }

    /** MAEs are paired on origins where this specialist and the primary were ready. */
    public static final class Projection {
        private final double[] x;
        public final int trained,matched;
        public final double estimateBps,mae,currentMae,flatMae,expectedExcessBps;
        public final boolean degraded;
        private Projection(Model model,Learner learner,double[] features,double current){
            x=features;trained=learner.trained;matched=learner.scores.size();
            double a=0,b=0,c=0;
            for(Loss l:learner.scores){a+=l.model;b+=l.current;c+=l.flat;}
            mae=matched==0?Double.NaN:a/matched;
            currentMae=matched==0?Double.NaN:b/matched;
            flatMae=matched==0?Double.NaN:c/matched;
            degraded=matched>=AutoScalp.MIN_CAL&&mae>Math.min(flatMae,currentMae)*1.10+.05;
            double estimate=x==null||trained<MIN_TRAIN?Double.NaN:learner.predict(x);
            expectedExcessBps=model==Model.ERROR?estimate:Double.NaN;
            // ERROR predicts MAE(current) - MAE(flat). Score its frozen fallback policy.
            estimateBps=Double.isFinite(expectedExcessBps)?(expectedExcessBps>.05?0:current):estimate;
        }
        public String state(){
            if(x==null)return "NO_INPUT";
            if(!Double.isFinite(estimateBps))return "COLLECTING";
            return degraded?"DEGRADED":"SHADOW";
        }
        private JSONObject json()throws JSONException{
            JSONObject j=new JSONObject().put("state",state()).put("train_n",trained)
                .put("estimate_bps",number(estimateBps)).put("matched_n",matched)
                .put("mae_bps",number(mae)).put("matched_current_mae_bps",number(currentMae))
                .put("matched_flat_mae_bps",number(flatMae));
            if(Double.isFinite(expectedExcessBps))j.put("expected_current_minus_flat_mae_bps",expectedExcessBps);
            return j;
        }
    }
    public static final class Ticket {
        public final long at,target;
        public final double currentBps,spreadBps;
        private final EnumMap<Model,Projection> projections;
        private final MinuteCalibration.Fit calibration;
        private Ticket(AutoScalp.Forecast f,double current,EnumMap<Model,Projection> forecasts,MinuteCalibration.Fit fit){
            at=f.at;target=f.target;currentBps=current;spreadBps=f.outlook.spreadBps;
            projections=forecasts;calibration=fit;
        }
        public Projection get(Model model){return projections.get(model);}
        /** Down, within the full spread, up. Null until the bin has support. */
        public double[] probabilities(){return calibration.probabilities();}
        public JSONObject json()throws JSONException{
            JSONObject models=new JSONObject();
            for(Model m:Model.values())models.put(m.name(),get(m).json());
            return new JSONObject().put("version",VERSION).put("scope","SHADOW_LIVE_60S")
                .put("origin",at).put("target",target).put("current_bps",number(currentBps))
                .put("spread_bps",spreadBps).put("models",models).put("calibration",calibration.json());
        }
    }

    private final EnumMap<Model,Learner> learners=new EnumMap<>(Model.class);
    private final MinuteCalibration calibration=new MinuteCalibration();
    private Ticket pending;
    private long observed;
    MinuteSpecialists(){for(Model m:Model.values())learners.put(m,new Learner(m));}

    /** MinuteRidge slots contain bounded values followed by individual availability
     * bits for optional features. Market breadth excludes the selected asset. */
    private static double[] inputs(Model m,double[] x,MinuteContest.Regime regime,
                                   LiveCrossContext.Snapshot cross,double current,double radius,
                                   EnumMap<Model,Projection> issued){
        switch(m){
            case PRICE:return x[16]==0?null:new double[]{1,x[15],x[17],x[18],x[19],x[20]};
            case ORDER_FLOW:return new double[]{1,x[1],x[9],x[10],x[11],x[12],x[13],x[14]};
            case LIQUIDITY:return new double[]{1,x[2],x[3],x[2]*x[3],x[25],x[26]};
            case CROSS_MARKET:
                if(cross==null||!Double.isFinite(cross.breadth)||cross.breadthExpected<cross.breadthObserved||
                        cross.breadthObserved<4||cross.up<0||cross.down<0||cross.flat<0||
                        cross.up+cross.down+cross.flat!=cross.breadthObserved)return null;
                return new double[]{1,cross.breadth,cross.flat/(double)cross.breadthObserved,
                        cross.breadthObserved/(double)cross.breadthExpected};
            case SPOT_PERPETUAL:
                if(cross==null||cross.pair==null||cross.pair.status!=LiveCrossContext.PairStatus.AVAILABLE||
                        !Double.isFinite(cross.pair.basisBps)||!Double.isFinite(cross.pair.spotReturn3)||
                        !Double.isFinite(cross.pair.perpetualReturn3)||
                        cross.pair.quoteSkewMs<0||cross.pair.quoteSkewMs>2000||x[22]==0||x[24]==0)return null;
                return new double[]{1,x[21],x[23],x[21]*x[23]};
            case REGIME:
                if(regime==MinuteContest.Regime.UNKNOWN)return null;
                double[] r=new double[m.dimension];
                r[0]=1;r[1+regime.ordinal()]=1;r[5+regime.ordinal()]=x[15];
                return r;
            case ERROR:
                if(!Double.isFinite(current))return null;
                return new double[]{1,clip(Math.abs(current)/10,1),clip(radius/20,1),x[3],
                        Math.abs(x[1]-x[2])*.5,x[5]+x[6]};
            case META:
                if(!Double.isFinite(current))return null;
                double[] stack=new double[m.dimension];
                stack[0]=1;stack[1]=clip(current/10,1);
                int active=0;
                for(Model source:issued.keySet()){
                    Projection p=issued.get(source);
                    if(p.degraded||!Double.isFinite(p.estimateBps))continue;
                    int slot=2+2*source.ordinal();
                    stack[slot]=clip((source==Model.ERROR?p.expectedExcessBps:p.estimateBps)/10,1);
                    stack[slot+1]=1;
                    if(source!=Model.ERROR)active++;
                }
                return active>=2?stack:null;
            default:throw new AssertionError(m);
        }
    }

    Ticket issue(AutoScalp.Forecast f,AutoScalp.Sample s,LiveCrossContext.Snapshot cross){
        if(f==null||s==null||f.rolling||f.horizon!=AutoScalp.PRIMARY||s.at!=f.at||f.at<observed||
                pending!=null&&f.at<=pending.at)return null;
        if(cross!=null&&(cross.at!=f.at||!cross.currentClose(f.at)))cross=null;
        double current=f.ready()&&Math.abs(f.estimateBps)<=10000?f.estimateBps:Double.NaN;
        double[] x=f.features();
        EnumMap<Model,Projection> issued=new EnumMap<>(Model.class);
        // META is deliberately last. It sees only out-of-sample, frozen outputs.
        for(Model m:Model.values()){
            Learner learner=learners.get(m);
            learner.expire(f.at);
            double[] features=inputs(m,x,s.regime,cross,current,f.radiusBps,issued);
            issued.put(m,new Projection(m,learner,features,current));
        }
        MinuteCalibration.Fit fit=calibration.issue(f.at,issued.get(Model.META).estimateBps,f.outlook.spreadBps);
        pending=new Ticket(f,current,issued,fit);
        return pending;
    }

    void observe(Ticket ticket,long at,double actual){
        if(ticket==null||ticket!=pending||ticket.at<observed||at<ticket.target||
                at-ticket.target>AutoScalp.MAX_LATE||!Double.isFinite(actual)||Math.abs(actual)>10000)return;
        pending=null;observed=at;
        double flat=Math.abs(actual),current=Math.abs(actual-ticket.currentBps);
        for(Model m:Model.values()){
            Projection p=ticket.get(m);
            if(p.x==null)continue;
            Learner learner=learners.get(m);
            if(Double.isFinite(p.estimateBps)&&Double.isFinite(current)){
                learner.scores.addLast(new Loss(at,Math.abs(actual-p.estimateBps),current,flat));
                if(learner.scores.size()>WINDOW)learner.scores.removeFirst();
            }
            learner.fit(p.x,m==Model.ERROR?current-flat:actual,at);
        }
        calibration.observe(ticket.calibration,at,actual);
    }

    void write(DataOutput out)throws IOException{
        out.writeUTF(VERSION);out.writeLong(observed);
        for(Model m:Model.values()){out.writeUTF(m.name());learners.get(m).write(out);}
        calibration.write(out);
    }
    void read(DataInput in,long through,long before)throws IOException{
        if(!VERSION.equals(in.readUTF())||observed!=0||pending!=null)throw new IOException("Specialist policy");
        observed=in.readLong();
        if(observed<0||observed>through||through>=before)throw new IOException("Specialist checkpoint clock");
        for(Model m:Model.values()){
            if(!m.name().equals(in.readUTF()))throw new IOException("Specialist identity");
            learners.get(m).read(in,observed,before);
        }
        calibration.read(in,observed,before);
    }
}
