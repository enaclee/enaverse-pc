package com.enaclee.enaverse.core;
import org.json.*;
/** Fixed experimental online filters; none can alter the active observed-state baseline. */
public final class RegimeCandidates {
    private RegimeCandidates(){}
    public static final class Result{
        public final int n;public final boolean cusumAvailable,ewmaAvailable,kalmanAvailable,cusumAlert,ewmaAlert;
        public final double cusum,ewmaRatio,kalmanSlope;
        Result(int n,boolean ca,boolean ea,boolean ka,boolean c,boolean e,double cs,double er,double ks){this.n=n;cusumAvailable=ca;ewmaAvailable=ea;kalmanAvailable=ka;cusumAlert=c;ewmaAlert=e;cusum=cs;ewmaRatio=er;kalmanSlope=ks;}
        static Result empty(){return new Result(0,false,false,false,false,false,Double.NaN,Double.NaN,Double.NaN);}
        private static Object num(double x){return Double.isFinite(x)?x:JSONObject.NULL;}
        JSONObject json()throws JSONException{return new JSONObject().put("scope","EXPERIMENTAL_FIXED_FILTERS_NOT_ACTIVE").put("n",n).put("cusum_alert",cusumAvailable?cusumAlert:JSONObject.NULL).put("cusum_score",num(cusum)).put("ewma_alert",ewmaAvailable?ewmaAlert:JSONObject.NULL).put("ewma_ratio",num(ewmaRatio)).put("kalman_slope_bps",num(kalmanSlope));}
        public String report(){return "CUSUM "+(cusumAvailable?(cusumAlert?"alert":"quiet"):"—")+" / EWMA "+(ewmaAvailable?(ewmaAlert?"alert":"quiet"):"—")+" / Kalman "+(kalmanAvailable?String.format(java.util.Locale.ROOT,"%.3g bps",kalmanSlope):"—");}
    }
    /** Initial reference entirely before evaluated tail. No backward smoothing, no label fitting. */
    public static Result evaluate(double[] returns,int tail){
        if(returns==null||tail<12||tail>=returns.length||returns.length>128)return Result.empty();
        double mean=0,m2=0;for(int i=0;i<tail;i++){double x=returns[i];if(!Double.isFinite(x))return Result.empty();double d=x-mean;mean+=d/(i+1);m2+=d*(x-mean);}
        double variance=m2/(tail-1),sigma=Math.sqrt(variance);if(!Double.isFinite(sigma)||sigma<=1e-10)return Result.empty();
        double up=0,down=0,ewma=variance,level=mean,p=variance,q=.05*variance,r=variance;boolean alert=false;
        for(int i=tail;i<returns.length;i++){
            double x=returns[i];if(!Double.isFinite(x))return Result.empty();
            double z=(x-mean)/sigma;up=Math.max(0,up+z-.5);down=Math.max(0,down-z-.5);alert|=Math.max(up,down)>=5;
            double innovation=x-mean;ewma=.94*ewma+.06*innovation*innovation;
            p+=q;double k=p/(p+r);level+=k*(x-level);p=(1-k)*p;
        }
        double er=Math.sqrt(ewma/variance),score=Math.max(up,down);
        if(!Double.isFinite(er)||!Double.isFinite(score)||!Double.isFinite(level))return Result.empty();
        return new Result(returns.length,true,true,true,alert,er>=2,score,er,level);
    }
}
