package com.enaclee.enaverse.core;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Iterator;
import org.json.*;
/**
 * A signed observation is the realized log return times the trade-flow sign at origin.
 * Orient earlier observations to the current sign. Count moves relative to today's
 * full spread, not the clipped ridge feature. This is a symmetry assumption, not a probability.
 * The robust challenger never selects or moves the displayed center.
 */
public final class FlowOutlook {
    static final int WINDOW=96;
    public final int n,up,down,inside;
    public final double spreadBps,medianBps;
    private FlowOutlook(int n,int up,int down,double spread,double median){
        this.n=n;this.up=up;this.down=down;inside=n-up-down;
        spreadBps=spread;medianBps=median;
    }
    static FlowOutlook learn(ArrayDeque<Double> signed,int sign,double spread){
        if(Math.abs(sign)!=1||!Double.isFinite(spread)||spread<0)throw new IllegalArgumentException("Invalid flow observation");
        int n=Math.min(WINDOW,signed.size()),up=0,down=0;
        double[] outcomes=new double[n];
        Iterator<Double> last=signed.descendingIterator();
        for(int i=0;i<n;i++){
            double move=sign*last.next();
            outcomes[i]=move;
            if(move>spread)up++;
            else if(move< -spread)down++;
        }
        double center=Double.NaN;
        if(n>=AutoScalp.MIN_CATEGORY){
            Arrays.sort(outcomes);
            center=(outcomes[n/2]+outcomes[(n-1)/2])*.5*n/(n+AutoScalp.PRIOR);
        }
        return new FlowOutlook(n,up,down,spread,center);
    }
    public int side(double bps){return bps>spreadBps?1:bps< -spreadBps?-1:0;}
    public JSONObject json()throws JSONException{
        return new JSONObject().put("version","flow-mirror-v1").put("n",n).put("up",up)
            .put("down",down).put("within",inside).put("spread_bps",spreadBps)
            .put("shadow_median_bps",Double.isFinite(medianBps)?medianBps:JSONObject.NULL);
    }
}
