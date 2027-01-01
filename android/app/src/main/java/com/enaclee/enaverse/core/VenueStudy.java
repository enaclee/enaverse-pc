package com.enaclee.enaverse.core;

import java.util.Arrays;

/**
 * Shadow experiment for a single session. No model output enters production forecasts.
 * Compare a Bybit-only AR(1) with the same model plus the median external return.
 * At slot k resolve the forecast frozen at k-1 BEFORE learning and issuing k.
 * Only consecutive 5 s pairs count. No price interpolation, replacement or replay.
 */
public final class VenueStudy {
    static final int WINDOW=120, WARM=24, MIN=36;
    private static final double DECAY=.98, RIDGE=16.0;
    public static final class Link {
        public final int pairs;
        /** Paired correlations on the same centres. "before" is external(t) vs Bybit(t+1). */
        public final double same,before,after;
        Link(int n,double s,double b,double a){pairs=n;same=s;before=b;after=a;}
    }
    public static final class Score {
        public final int trained,tests,contradictions,comparisons;
        public final double bybitMae,extendedMae,flatMae;
        public final boolean degraded;
        Score(int trained,int n,int disagree,int compared,double a,double b,double c,boolean worse){
            this.trained=trained;tests=n;contradictions=disagree;comparisons=compared;
            bybitMae=a;extendedMae=b;flatMae=c;degraded=worse;
        }
    }
    private static final class Pairs {
        double mx,my,xx,yy,xy;
        int n;
        void add(double x,double y){
            double dx=x-mx,dy=y-my;
            ++n;mx+=dx/n;my+=dy/n;xx+=dx*(x-mx);yy+=dy*(y-my);xy+=dx*(y-my);
        }
        double correlation(){
            if(n<MIN||xx<=1e-8||yy<=1e-8)return Double.NaN;
            return Math.min(1,Math.max(-1,xy/Math.sqrt(xx*yy)));
        }
    }
    private static final Link EMPTY=new Link(0,Double.NaN,Double.NaN,Double.NaN);
    private final int size;
    private final double[][] change;
    private final long[] slot=new long[WINDOW];
    private final Link[] links;
    private final double[] errorsBase=new double[WINDOW], errorsPlus=new double[WINDOW],errorsZero=new double[WINDOW];
    private final int[] disagreement=new int[WINDOW];
    private final double[] previous;
    private final long[] generation;
    private double lastRef;
    private long lastTime,step,lastUpdate;
    private boolean pending;
    private double x,z,base,plus,xx,zz,xz,xy,zy;
    private int trained;
    private Score score;
    VenueStudy(int n){
        size=n;previous=new double[n];generation=new long[n];
        change=new double[n+1][WINDOW];links=new Link[n];reset();
    }
    void reset(){
        Arrays.fill(slot,-1);Arrays.fill(links,EMPTY);
        Arrays.fill(errorsBase,Double.NaN);Arrays.fill(disagreement,-1);
        for(double[] row:change)Arrays.fill(row,Double.NaN);
        step=-1;resetModel();
        lastRef=Double.NaN;
        score=new Score(0,0,0,0,Double.NaN,Double.NaN,Double.NaN,false);
    }
    private void resetModel(){
        pending=false;xx=zz=xz=xy=zy=0;trained=0;lastUpdate=-1;
    }
    void interruptReference(){
        pending=false;
        lastRef=Double.NaN;
    }
    Link link(int i){return links[i];}
    Score score(){return score;}
    private static double logReturn(double now,double old){
        if(!Market.positive(now)||!Market.positive(old))return Double.NaN;
        double r=Market.bps(now,old);
        return Double.isFinite(r)?r:Double.NaN;
    }
    private void update(double y,double ext,int cell,long t){
        errorsBase[cell]=Double.NaN;disagreement[cell]=-1;
        // A missing feature now is not grounds for dropping a measurable earlier prediction.
        if(pending&&Double.isFinite(y)){
            if(trained>=WARM){
                errorsBase[cell]=Math.abs(y-base);errorsPlus[cell]=Math.abs(y-plus);
                errorsZero[cell]=Math.abs(y);
            }
            double d=Math.pow(DECAY,lastUpdate<0?1:t-lastUpdate);
            xx=d*xx+x*x;zz=d*zz+z*z;xz=d*xz+x*z;xy=d*xy+x*y;zy=d*zy+z*y;
            lastUpdate=t;trained++;
        }
        // A missing quorum ages the fit, not the independent links or measured
        // errors. Always settle the last admissible forecast before expiring it.
        if(lastUpdate>=0&&t-lastUpdate>12)resetModel();
        pending=Double.isFinite(y)&&Double.isFinite(ext);
        if(!pending)return;
        if(y!=0&&ext!=0)disagreement[cell]=Math.signum(y)==Math.signum(ext)?0:1;
        x=y;z=ext;
        double a=xx+RIDGE,b=zz+RIDGE,den=a*b-xz*xz;
        base=x*xy/a;
        plus=((xy*b-zy*xz)*x+(zy*a-xy*xz)*z)/den;
        pending=den>0&&Double.isFinite(base)&&Double.isFinite(plus);
    }
    void observe(long t,long elapsed,double bybit,double[] prices,long[] generations){
        if(t<=step)return;
        if(step>=0&&(t-step>2||elapsed<=lastTime))reset();
        boolean next=step>=0&&t==step+1&&Math.abs(elapsed-lastTime-VenueMatrix.STEP_MS)<=1000;
        if(!next)pending=false;
        step=t;lastTime=elapsed;
        int k=(int)(t%WINDOW);
        double r=next?logReturn(bybit,lastRef):Double.NaN;
        slot[k]=t;change[size][k]=r;
        int count=0;double[] ext=new double[size];
        for(int i=0;i<size;i++){
            boolean continuous=next&&generation[i]==generations[i];
            double v=continuous?logReturn(prices[i],previous[i]):Double.NaN;
            change[i][k]=v;
            if(Double.isFinite(v))ext[count++]=v;
            previous[i]=prices[i];generation[i]=generations[i];
        }
        lastRef=bybit;
        Arrays.sort(ext,0,count);
        double median=count<3?Double.NaN:(ext[(count-1)/2]+ext[count/2])*.5;
        update(r,median,k,t);
        for(int i=0;i<size;i++)links[i]=linkFor(i,t);
        int n=0,compared=0,disagree=0;
        double a=0,b=0,c=0,recent=0,prior=0;
        for(int j=0;j<WINDOW;j++){
            int cell=(k+WINDOW-j)%WINDOW;
            if(slot[cell]<0||t-slot[cell]>=WINDOW)continue;
            if(disagreement[cell]>=0){disagree+=disagreement[cell];compared++;}
            if(!Double.isFinite(errorsBase[cell]))continue;
            a+=errorsBase[cell];b+=errorsPlus[cell];c+=errorsZero[cell];
            if(n<18)recent+=errorsPlus[cell]-errorsBase[cell];
            else if(n<36)prior+=errorsPlus[cell]-errorsBase[cell];
            n++;
        }
        score=new Score(trained,n,disagree,compared,n>=MIN?a/n:Double.NaN,n>=MIN?b/n:Double.NaN,
                n>=MIN?c/n:Double.NaN,n>=MIN&&recent>0&&recent>prior);
    }
    private Link linkFor(int i,long t){
        Pairs same=new Pairs(),before=new Pairs(),after=new Pairs();
        for(int j=0;j<WINDOW;j++){
            long stamp=slot[j];
            if(stamp<1||stamp<=t-WINDOW+1||stamp>=t)continue;
            int lo=(j+WINDOW-1)%WINDOW,hi=(j+1)%WINDOW;
            if(slot[lo]!=stamp-1||slot[hi]!=stamp+1)continue;
            double v=change[i][j],a=change[size][lo],b=change[size][j],c=change[size][hi];
            if(Double.isFinite(v)&&Double.isFinite(a)&&Double.isFinite(b)&&Double.isFinite(c)){
                same.add(v,b);before.add(v,c);after.add(v,a);
            }
        }
        return new Link(same.n,same.correlation(),before.correlation(),after.correlation());
    }
}
