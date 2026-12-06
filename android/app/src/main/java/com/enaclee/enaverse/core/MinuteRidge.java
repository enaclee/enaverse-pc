package com.enaclee.enaverse.core;
import java.util.ArrayDeque;
import java.io.*;
/** Bounded rolling ridge, in basis points. Fixed feature scaling, positive ridge prior,
 * no future observations and no optimizer/tuning against the live evaluation set. */
public final class MinuteRidge {
    public static final String VERSION="minute-ridge-v1";
    public static final int DIM=27,CAP=512,MIN_TRAIN=60;
    private static final double LAMBDA=16;
    private static final class Row{final double[] x;final double y;Row(double[] x,double y){this.x=x.clone();this.y=y;}}
    private final ArrayDeque<Row> rows=new ArrayDeque<>();
    private final double[][] gram=new double[DIM][DIM];
    private final double[] rhs=new double[DIM];
    private double[] weights=new double[DIM];
    public int n(){return rows.size();}
    public boolean ready(){return n()>=MIN_TRAIN;}
    public double predict(double[] x){if(!valid(x))return Double.NaN;double y=0;for(int i=0;i<DIM;i++)y+=weights[i]*x[i];return Double.isFinite(y)?y:Double.NaN;}
    // Grouped additive terms of the frozen linear prediction, not causal attributions.
    // Intercept, trade delta, book/OFI, price changes, cross-market, spread, conflict.
    public static final String[] GROUPS={"База","Delta","Стакан/OFI","Движение цены","Spot/Perp","Спред","Режим потока"};
    public double[] contributions(double[] x){
        if(!valid(x))throw new IllegalArgumentException("Features");
        int[] group={0,1,2,5,6,6,6,6,6,1,1,1,1,2,2,3,3,3,3,3,3,4,4,4,4,2,2};
        double[] out=new double[GROUPS.length];
        for(int i=0;i<DIM;i++)out[group[i]]+=weights[i]*x[i];
        return out;
    }
    private static boolean valid(double[] x){if(x==null||x.length!=DIM)return false;for(double v:x)if(!Double.isFinite(v)||Math.abs(v)>1.000001)return false;return true;}
    private void update(Row r,int sign){for(int i=0;i<DIM;i++){rhs[i]+=sign*r.x[i]*r.y;for(int j=0;j<=i;j++)gram[i][j]+=sign*r.x[i]*r.x[j];}}
    public void learn(double[] x,double y){
        if(!valid(x)||!Double.isFinite(y)||Math.abs(y)>10000)return;
        Row r=new Row(x,y);rows.addLast(r);update(r,1);if(rows.size()>CAP)update(rows.removeFirst(),-1);
        // Cholesky solve of (X'X + lambda I) w = X'y. Positive regularization.
        double[][] l=new double[DIM][DIM];
        for(int i=0;i<DIM;i++)for(int j=0;j<=i;j++){
            double v=gram[i][j]+(i==j?LAMBDA:0);for(int k=0;k<j;k++)v-=l[i][k]*l[j][k];
            if(i==j){if(!(v>0)||!Double.isFinite(v))throw new IllegalStateException("Ridge Gram");l[i][j]=Math.sqrt(v);}else l[i][j]=v/l[j][j];
        }
        double[] a=new double[DIM],w=new double[DIM];for(int i=0;i<DIM;i++){double v=rhs[i];for(int j=0;j<i;j++)v-=l[i][j]*a[j];a[i]=v/l[i][i];}
        for(int i=DIM-1;i>=0;i--){double v=a[i];for(int j=i+1;j<DIM;j++)v-=l[j][i]*w[j];w[i]=v/l[i][i];}weights=w;
    }
    void write(DataOutput out)throws IOException{
        out.writeInt(rows.size());for(Row r:rows){for(double v:r.x)out.writeDouble(v);out.writeDouble(r.y);}
    }
    void read(DataInput in)throws IOException{
        if(!rows.isEmpty())throw new IOException("Nonempty ridge");
        int n=AutoScalp.count(in,CAP);for(int i=0;i<n;i++){double[] x=new double[DIM];for(int j=0;j<DIM;j++)x[j]=in.readDouble();double y=AutoScalp.number(in,false);if(!valid(x)||Math.abs(y)>10000)throw new IOException("Ridge checkpoint row");learn(x,y);}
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
