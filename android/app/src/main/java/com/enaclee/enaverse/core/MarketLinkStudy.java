package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.*;

/** Fixed BTC reference, bounded chronological next-minute study; never feeds another market's forecast.
 * Every validation prediction is fitted only on outcomes already closed at its origin.
 * Retrospective OHLC study lacks arrival lineage and costs: no production admission. */
public final class MarketLinkStudy {
    public static final String VERSION="btc-link-walk-forward-v1";
    private MarketLinkStudy(){}
    public static final class Result {
        public final long closedAt;public final String leader,state;
        public final int n;public final double correlation,beta,modelMae,zeroMae,momentumMae,own3,leader3;
        Result(long closed,String leader,String state,int n,double corr,double beta,double model,double zero,double momentum,double own,double ref){closedAt=closed;this.leader=leader;this.state=state;this.n=n;correlation=corr;this.beta=beta;modelMae=model;zeroMae=zero;momentumMae=momentum;own3=own;leader3=ref;}
        public boolean supported(){return state.equals("HISTORICAL_SUPPORT");}
        public boolean conflict(){return supported()&&Double.isFinite(own3)&&Double.isFinite(leader3)&&Math.abs(own3)>=1&&Math.abs(beta*leader3)>=1&&own3*beta*leader3<0;}
        public boolean fresh(long now){return now>=closedAt&&now-closedAt<2*MIN;}
        public JSONObject json()throws JSONException{return new JSONObject().put("version",VERSION).put("closed_at",closedAt).put("leader",leader).put("state",state).put("matched_n",n).put("correlation",number(correlation)).put("lag_beta",number(beta)).put("candidate_mae_bps",number(modelMae)).put("zero_mae_bps",number(zeroMae)).put("momentum_mae_bps",number(momentumMae)).put("own_return_3m",number(own3)).put("leader_return_3m",number(leader3)).put("conflict",conflict()).put("scope","retrospective chronological screen, not causal proof or live validation; no forecast override");}
    }
    private static Object number(double n){return Double.isFinite(n)?n:JSONObject.NULL;}
    /** Bounded zero-intercept lag regression with a fixed prior and bounded exposure. */
    private static double fit(NavigableMap<Long,Bar> own,NavigableMap<Long,Bar> leader,long lastOrigin){
        double xx=16,xy=0;int n=0;
        for(int i=0;i<60;i++){long t=lastOrigin-i*MIN;double x=CrossMarket.ret(leader,t,1),y=CrossMarket.ret(own,t+MIN,1);
            if(Double.isFinite(x)&&Double.isFinite(y)){xx+=x*x;xy+=x*y;n++;}}
        return n>=40?Math.max(-3,Math.min(3,xy/xx)):Double.NaN;
    }
    public static Result compute(Market market,NavigableMap<Long,Bar> own,NavigableMap<Long,Bar> leader,long now){
        long end=now/MIN*MIN-MIN,closed=end+MIN;String id=market.category+":BTCUSDT";
        if(market.asset.equals("BTC"))return new Result(closed,id,"SELF_REFERENCE",0,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN);
        if(own==null||leader==null||!own.containsKey(end)||!leader.containsKey(end))return new Result(closed,id,"MISSING_ALIGNED_DATA",0,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN);
        double model=0,zero=0,momentum=0;int n=0;
        for(int i=120;i>=1;i--){long t=end-i*MIN;double beta=fit(own,leader,t-MIN),x=CrossMarket.ret(leader,t,1),y=CrossMarket.ret(own,t+MIN,1),base=CrossMarket.ret(own,t,1);
            if(!Double.isFinite(beta)||!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(base))continue;
            model+=Math.abs(beta*x-y);zero+=Math.abs(y);momentum+=Math.abs(base-y);n++;
        }
        double beta=fit(own,leader,end-MIN),corr=CrossMarket.correlation(own,leader,end,0);
        boolean support=n>=40&&Double.isFinite(beta)&&model<.9*Math.min(zero,momentum);
        return new Result(closed,id,n<40?"WARMING":support?"HISTORICAL_SUPPORT":"NOT_BETTER_THAN_BASELINES",n,corr,beta,n==0?Double.NaN:model/n,n==0?Double.NaN:zero/n,n==0?Double.NaN:momentum/n,CrossMarket.ret(own,end,3),CrossMarket.ret(leader,end,3));
    }
}
