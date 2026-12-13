package com.enaclee.enaverse.core;
import java.util.ArrayDeque;
import java.util.Iterator;

/** Prequential comparison. The label store holds y * sign, so its magnitude is exactly
 * the flat error. Both queues end at the most recently matured non-overlapping label.
 * No pending or rolling labels are included. Reusable from the 70043 checkpoint. */
public final class FlowGuard {
    public static final int WINDOW=96;
    public static final double REDUCED=.25;
    public final int count;
    public final double error,flat,weight;
    public final boolean supported;
    private FlowGuard(int n,double err,double base,boolean ok){
        count=n;error=n==0?Double.NaN:err/n;flat=n==0?Double.NaN:base/n;
        supported=ok;weight=ok||n<AutoScalp.MIN_CAL?1:REDUCED;
    }
    static FlowGuard assess(ArrayDeque<Double> errors,ArrayDeque<Double> signedTargets){
        int n=Math.min(WINDOW,Math.min(errors.size(),signedTargets.size()));
        Iterator<Double> a=errors.descendingIterator(),b=signedTargets.descendingIterator();
        double err=0,base=0,recent=0,reference=0;
        for(int i=0;i<n;i++){
            double e=a.next(),z=Math.abs(b.next());
            err+=e;base+=z;
            if(i<n/2){recent+=e;reference+=z;}
        }
        // Require consistency in both halves. This is a conservative heuristic, not significance.
        boolean ok=n>=AutoScalp.MIN_CAL&&err+.02*n<base*.97&&recent<reference&&err-recent<base-reference;
        return new FlowGuard(n,err,base,ok);
    }
}
