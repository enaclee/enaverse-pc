package com.enaclee.enaverse.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Two bounded ridge fits in basis points. The slow rolling fit can warm up from
 * history. The faster, exponentially weighted fit and paired comparison are
 * confined to one uninterrupted live stream. All policy constants are fixed.
 */
public final class MinuteRidge {
    public static final String VERSION="minute-ridge-live-v2";
    public static final int DIM=27,CAP=512,MIN_TRAIN=60;
    private static final double LAMBDA=16,FAST_LAMBDA=4;
    // At most 1/(1-.94) equivalent rows of mass. Discount data, never the prior.
    private static final double DECAY=.94,FAST_SHARE=.25;
    private static final int HALF=12,REQUIRED=2*HALF,RECENT=6;
    private static final class Row {
        final double[] x;
        final double y;
        Row(double[] x,double y){this.x=x.clone();this.y=y;}
    }

    private static final class Fit {
        final double[][] gram=new double[DIM][DIM];
        final double[] rhs=new double[DIM],weights=new double[DIM];

        void update(Row r,int sign,double retention){
            for(int i=0;i<DIM;i++){
                double xi=sign*r.x[i];
                rhs[i]=retention*rhs[i]+xi*r.y;
                for(int j=0;j<=i;j++)gram[i][j]=retention*gram[i][j]+xi*r.x[j];
            }
        }

        // Cholesky solve of (X'WX + lambda I) w = X'Wy. Both fits share scratch only.
        void solve(double lambda,double[][] l){
            for(int i=0;i<DIM;i++)for(int j=0;j<=i;j++){
                double v=gram[i][j]+(i==j?lambda:0);
                for(int k=0;k<j;k++)v-=l[i][k]*l[j][k];
                if(i==j){
                    if(!(v>0)||!Double.isFinite(v))throw new IllegalStateException("Ridge Gram");
                    l[i][j]=Math.sqrt(v);
                }else l[i][j]=v/l[j][j];
            }
            for(int i=0;i<DIM;i++){
                double v=rhs[i];
                for(int j=0;j<i;j++)v-=l[i][j]*weights[j];
                weights[i]=v/l[i][i];
            }
            for(int i=DIM-1;i>=0;i--){
                double v=weights[i];
                for(int j=i+1;j<DIM;j++)v-=l[j][i]*weights[j];
                weights[i]=v/l[i][i];
            }
        }

        void clear(){
            for(double[] row:gram)Arrays.fill(row,0);
            Arrays.fill(rhs,0);
            Arrays.fill(weights,0);
        }
    }

    /** A single label shared by the same four pre-update estimates. */
    private static final class Loss {
        final double slow,fast,flat,blend;
        Loss(double actual,double baseline,double candidate,double mixed){
            slow=Math.abs(actual-baseline);
            fast=Math.abs(actual-candidate);
            flat=Math.abs(actual);
            blend=Math.abs(actual-mixed);
        }
    }

    private static final class Errors {
        double slow,fast,flat,blend;
        int n;
        void add(Loss l){
            slow+=l.slow;
            fast+=l.fast;
            flat+=l.flat;
            blend+=l.blend;
            n++;
        }
        // Both the challenger and the proposed fixed blend must beat both controls.
        boolean wins(){
            return Math.max(fast,blend)+.02*n < .97*Math.min(slow,flat);
        }
        boolean recentLoss(){
            return Math.max(fast,blend)>=Math.min(slow,flat);
        }
    }

    /** Paired raw estimates, including warm-up. These are not published forecast errors. */
    public static final class Adaptation {
        public final int checked,required,updates,switches;
        public final double slowMae,fastMae,flatMae,blendMae,fastWeight;
        public final long lastUpdate;
        public final String state;

        private Adaptation(Errors all,String state,int updates,int switches,long lastUpdate){
            checked=all.n;
            required=REQUIRED;
            slowMae=checked==0?Double.NaN:all.slow/checked;
            fastMae=checked==0?Double.NaN:all.fast/checked;
            flatMae=checked==0?Double.NaN:all.flat/checked;
            blendMae=checked==0?Double.NaN:all.blend/checked;
            fastWeight="BLENDED".equals(state)?FAST_SHARE:0;
            this.state=state;
            this.updates=updates;
            this.switches=switches;
            this.lastUpdate=lastUpdate;
        }
    }

    private static final Adaptation EMPTY=new Adaptation(new Errors(),"COLLECTING",0,0,0);
    private final ArrayDeque<Row> rows=new ArrayDeque<>();
    private final ArrayDeque<Loss> paired=new ArrayDeque<>();
    private final Fit slow=new Fit(),fast=new Fit();
    private final double[][] scratch=new double[DIM][DIM];
    private Adaptation current=EMPTY;

    public int n(){return rows.size();}
    public boolean ready(){return n()>=MIN_TRAIN;}
    public Adaptation adaptation(){return current;}

    /** Call on a feed break or a stale learner, when no live ticket can cross the boundary. */
    public void resetAdaptation(){
        if(current==EMPTY)return;
        paired.clear();
        fast.clear();
        current=EMPTY;
    }

    private double coefficient(int i,double share){
        return slow.weights[i]*(1-share)+fast.weights[i]*share;
    }
    private double estimate(double[] x,double share){
        double y=0;
        for(int i=0;i<DIM;i++)y+=coefficient(i,share)*x[i];
        return Double.isFinite(y)?y:Double.NaN;
    }
    double baseline(double[] x){
        return valid(x)?estimate(x,0):Double.NaN;
    }
    public double predict(double[] x){
        return valid(x)?estimate(x,current.fastWeight):Double.NaN;
    }

    // Grouped additive terms of the frozen linear prediction, not causal attributions.
    // Intercept, trade delta, book/OFI, price changes, cross-market, spread, conflict.
    public static final String[] GROUPS={"База","Delta","Стакан/OFI","Движение цены","Spot/Perp","Спред","Режим потока"};
    private static final int[] GROUP={0,1,2,5,6,6,6,6,6,1,1,1,1,2,2,3,3,3,3,3,3,4,4,4,4,2,2};
    public double[] contributions(double[] x){
        if(!valid(x))throw new IllegalArgumentException("Features");
        double[] out=new double[GROUPS.length];
        for(int i=0;i<DIM;i++)out[GROUP[i]]+=coefficient(i,current.fastWeight)*x[i];
        return out;
    }
    private static boolean valid(double[] x){
        if(x==null||x.length!=DIM)return false;
        for(double v:x)if(!Double.isFinite(v)||Math.abs(v)>1.000001)return false;
        return true;
    }

    private void append(Row r){
        rows.addLast(r);
        slow.update(r,1,1);
        if(rows.size()>CAP)slow.update(rows.removeFirst(),-1,1);
    }

    /** Untimed rows may train the baseline only. */
    public void learn(double[] x,double y){learn(x,y,true,0);}

    /** One resolved non-overlapping primary ticket. Nothing else updates these
     * fits between issue and resolution, so the three estimates below use
     * exactly the issue-time coefficients, including the fixed candidate blend.
     * The new decision applies only to subsequent predictions. */
    public void learn(double[] x,double y,boolean replay,long observedAt){
        if(!valid(x)||!Double.isFinite(y)||Math.abs(y)>10000)return;
        if(!replay&&(observedAt<=0||current.updates>0&&observedAt-current.lastUpdate<Market.MIN))return;
        Row r=new Row(x,y);
        if(replay)resetAdaptation();
        else{
            // The first live label seeds fast. Its pre-fit zero is not a forecast.
            if(current.updates>0){
                paired.addLast(new Loss(y,estimate(r.x,0),estimate(r.x,1),estimate(r.x,FAST_SHARE)));
                if(paired.size()>REQUIRED)paired.removeFirst();
            }
            current=compare(observedAt);
            fast.update(r,1,DECAY);
            fast.solve(FAST_LAMBDA,scratch);
        }
        append(r);
        slow.solve(LAMBDA,scratch);
    }

    private Adaptation compare(long observedAt){
        Errors all=new Errors(),older=new Errors(),newer=new Errors(),recent=new Errors();
        for(Loss loss:paired){
            if(all.n<HALF)older.add(loss);
            else newer.add(loss);
            if(all.n>=REQUIRED-RECENT)recent.add(loss);
            all.add(loss);
        }
        String state="COLLECTING";
        if(all.n==REQUIRED){
            if(recent.recentLoss())state="RECENT_LOSS";
            else if(!older.wins()||!newer.wins())state="NO_EDGE";
            else state="BLENDED";
        }
        boolean changed=(current.fastWeight>0)!="BLENDED".equals(state);
        int switches=current.switches;
        if(changed&&switches<Integer.MAX_VALUE)switches++;
        int updates=current.updates<Integer.MAX_VALUE?current.updates+1:current.updates;
        return new Adaptation(all,state,updates,switches,observedAt);
    }

    // Checkpoints retain only the original bounded rows, never live selection evidence.
    void write(DataOutput out)throws IOException{
        out.writeInt(rows.size());for(Row r:rows){for(double v:r.x)out.writeDouble(v);out.writeDouble(r.y);}
    }
    void read(DataInput in)throws IOException{
        if(!rows.isEmpty())throw new IOException("Nonempty ridge");
        int n=AutoScalp.count(in,CAP);
        for(int i=0;i<n;i++){
            double[] x=new double[DIM];
            for(int j=0;j<DIM;j++)x[j]=in.readDouble();
            double y=AutoScalp.number(in,false);
            if(!valid(x)||Math.abs(y)>10000)throw new IOException("Ridge checkpoint row");
            append(new Row(x,y));
        }
        // Only the final fit is observed on restore.
        if(n>0)slow.solve(LAMBDA,scratch);
    }
    private static double clip(double x,double scale){return Math.max(-1,Math.min(1,x/scale));}
    private static int optional(double[] x,int i,double v,double scale){if(Double.isFinite(v)){x[i]=clip(v,scale);x[i+1]=1;}return i+2;}
    /** Missing fields have explicit availability indicators; zero is not silently treated as an observation. */
    public static double[] features(AutoScalp.Sample s,double delta15,double delta30,double ofi,double change5,double change15,double change30,double basis,double peerDifference,double bookImbalance){
        double[] x=new double[DIM];x[0]=1;x[1]=s.delta;x[2]=s.queue;x[3]=clip((s.ask-s.bid)/s.mid()*10000,5);x[4+s.kind.ordinal()]=1;
        int i=9;i=optional(x,i,delta15,1);i=optional(x,i,delta30,1);i=optional(x,i,ofi,1);i=optional(x,i,change5,20);i=optional(x,i,change15,30);i=optional(x,i,change30,50);
        i=optional(x,i,basis,25);i=optional(x,i,peerDifference,50);optional(x,i,bookImbalance,1);
        return x;
    }
}
