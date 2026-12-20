package com.enaclee.enaverse.core;
import org.json.*;
import java.util.ArrayList;
import java.util.List;
import static com.enaclee.enaverse.core.Market.MIN;
/** Policy for an explicitly selected research reference, not production publication. */
public final class ChampionChallenger{
    public static final String VERSION="research-champion-v3",FORWARD_VERSION="lifecycle-forward-v1";
    public static final long FORWARD_STEP=30*MIN,FORWARD_GRACE=30*MIN;
    public static final int FORWARD_SLOTS=672;
    private ChampionChallenger(){}
    private static long integer(JSONObject x,String key){
        Object v=x.opt(key);return v instanceof Integer||v instanceof Long?((Number)v).longValue():-1;
    }
    private static double real(JSONObject x,String key){
        Object v=x.opt(key);return v instanceof Number?((Number)v).doubleValue():Double.NaN;
    }
    private static boolean sha(String id,int digits){return id!=null&&id.length()==digits&&id.matches("[0-9a-f]+");}
    private static boolean comparatorMatches(JSONObject x,String expected){
        Object value=x.opt("comparator");
        return expected==null?value==JSONObject.NULL:sha(expected,64)&&expected.equals(value);
    }
    private static boolean scope(JSONObject x,String market,int horizon){
        return Market.validId(market)&&horizon>=1&&horizon<=5&&market.equals(x.opt("market"))&&integer(x,"horizon")==horizon;
    }
    private static boolean window(JSONObject x,long step,int slots,long grace,String closed){
        long start=integer(x,"start"),end=integer(x,"end"),cutoff=integer(x,"cutoff");
        return start>0&&start%step==0&&end>start&&end-start==slots*step&&cutoff>end&&cutoff-end==grace&&integer(x,closed)>=cutoff;
    }
    private static boolean counts(JSONObject x,int scheduled,long step,int horizon,boolean shadow){
        long issued=integer(x,"issued"),scored=integer(x,"scored"),start=integer(x,"start"),cutoff=integer(x,"cutoff");
        JSONArray slots=x.optJSONArray("slots");
        if(integer(x,"scheduled")!=scheduled||scored<scheduled/2||scored>issued||issued>scheduled
            ||slots==null||slots.length()!=scheduled)return false;
        int verifiedIssued=0,verifiedScored=0;
        for(int i=0;i<scheduled;i++){
            JSONObject row=slots.optJSONObject(i);long origin=start+i*step;
            if(row==null||integer(row,"origin")!=origin)return false;
            String state=row.optString("state");
            if(state.isEmpty())return false;
            if("TARGET_UNAVAILABLE".equals(state)||!shadow&&"TARGET_RANGE".equals(state))verifiedIssued++;
            if(!"SCORED".equals(state))continue;
            verifiedIssued++;verifiedScored++;
            long close=origin+horizon*MIN,available=integer(row,shadow?"target_available":"available");
            if(available<close||available>cutoff||!Double.isFinite(real(row,"actual")))return false;
            if(shadow){
                long received=integer(row,"target_received"),confirmed=integer(row,"confirmed");
                if(confirmed<origin+5000||confirmed>origin+30000||received<close||received<=confirmed||received>available)return false;
            }
        }
        return verifiedIssued==issued&&verifiedScored==scored;
    }
    /** Bind the sealed report to the exact registered cohort, including its original comparator. */
    public static boolean forwardBinding(JSONObject f,String cohort,String candidate,String market,int horizon,String build,long start,long end,String comparator,long revision){
        return f!=null&&FORWARD_VERSION.equals(f.opt("version"))&&scope(f,market,horizon)
            &&sha(cohort,64)&&cohort.equals(f.opt("cohort"))&&sha(candidate,64)&&candidate.equals(f.opt("candidate"))
            &&sha(build,40)&&build.equals(f.opt("build"))&&integer(f,"start")==start&&integer(f,"end")==end
            &&revision>=0&&integer(f,"reference_revision")==revision&&comparatorMatches(f,comparator)
            &&!candidate.equals(comparator);
    }
    private static double[] triple(JSONArray a)throws JSONException{
        if(a.length()!=3)throw new IllegalArgumentException("Invalid receipt vector");
        double[] x=new double[3];
        for(int i=0;i<3;i++){
            if(!(a.get(i) instanceof Number)||!ModelAdapter.bounded(x[i]=a.getDouble(i)))throw new IllegalArgumentException("Invalid receipt number");
        }
        return x;
    }
    /** Rebuild both baseline losses and the original block diagnostics from the sealed
     * origins. The registry also replays OOS from raw rows and supplies the fitted median. */
    private static boolean reproduces(JSONObject report,boolean shadow,double median,boolean incumbent)throws JSONException{
        int scheduled=shadow?FORWARD_SLOTS:LifecycleQualification.SLOTS;
        JSONArray slots=report.getJSONArray("slots");
        ValidationStatistics stats=new ValidationStatistics(),pairs=new ValidationStatistics();
        List<DriftMonitor.Row> rows=new ArrayList<>();
        double error=0,zero=0,base=0,cost=0,pairedError=0,priorError=0;
        int covered=0,issued=0;
        for(int i=0;i<scheduled;i++){
            JSONObject row=slots.getJSONObject(i);
            long origin=integer(row,"origin"),known=0;
            String state=row.getString("state");
            boolean scored="SCORED".equals(state),valid=scored||"TARGET_UNAVAILABLE".equals(state)||!shadow&&"TARGET_RANGE".equals(state);
            JSONObject o=shadow?row.optJSONObject("observation"):row;
            double[] f=null,q=null;double actual=Double.NaN;String regime=null;boolean observed=false;
            if(shadow){
                if(o==null){
                    if(!"UNOBSERVED".equals(state))return false;
                }else if(!"UNCONFIRMED".equals(state)){
                    long decision=integer(o,"decision"),completed=integer(o,"completed"),confirmed=integer(row,"confirmed");
                    if(decision<origin+5000||completed<decision||confirmed<completed||confirmed>origin+30000)return false;
                    if(valid&&!"ISSUED".equals(o.opt("state")))return false;
                    if(!valid&&!"INPUT_UNVERIFIED".equals(state)&&!state.equals(o.opt("state")))return false;
                    if("INPUT_UNAVAILABLE".equals(state))observed=true;
                    else if(!"INPUT_UNVERIFIED".equals(state)){
                        if(!sha(o.optString("input_sha"),64)||integer(o,"latest")<origin||integer(o,"latest")>decision)return false;
                        f=triple(o.getJSONArray("features"));observed=true;
                    }
                    if((observed||!"ISSUED".equals(o.opt("state")))&&o.has("regime")&&integer(o,"regime_published")>=origin
                            &&integer(o,"regime_published")<=decision&&sha(o.optString("regime_sha"),64))
                        regime=RegimeDetector.State.valueOf(o.getString("regime")).name();
                }
            }
            if(valid){
                if(o==null||!sha(o.optString("input_sha"),64))return false;
                q=triple(o.getJSONArray("prediction"));
                if(!ForecastDecisionGate.quantiles(q))return false;
                issued++;
                if(shadow){
                    long elapsed=integer(o,"elapsed_ms");
                    if(elapsed<0||real(o,"train_median")!=median)return false;
                    cost+=elapsed;
                }
            }
            if(scored){
                actual=real(row,"actual");known=integer(row,shadow?"target_available":"available");
                if(!ModelAdapter.bounded(actual))return false;
                double loss=Math.abs(actual-q[1]);
                error+=loss;zero+=Math.abs(actual);base+=Math.abs(actual-median);
                if(actual>=q[0]&&actual<=q[2])covered++;
                stats.add(origin,actual,q[1]);
                if(incumbent&&"ISSUED".equals(o.opt("comparator_state"))){
                    double prior=real(o,"comparator_median");if(!ModelAdapter.bounded(prior))return false;
                    pairedError+=loss;priorError+=Math.abs(actual-prior);
                    pairs.add(origin,actual-prior,q[1]-prior);
                }
            }
            if(shadow)rows.add(new DriftMonitor.Row(origin,known,f,valid,actual,q==null?Double.NaN:q[0],
                q==null?Double.NaN:q[1],q==null?Double.NaN:q[2],observed,regime));
        }
        int n=stats.count();double coverage=covered/(double)n;
        if(n<scheduled/2||error>=.95*Math.min(zero,base)||coverage<.70||coverage>.90
                ||real(report,"mae")!=error/n||real(report,"zero_mae")!=zero/n||real(report,"median_mae")!=base/n
                ||real(report,"coverage")!=coverage)return false;
        JSONObject evidence=stats.json(scheduled,issued,1);
        if(!"REPLICATION_REQUIRED".equals(evidence.opt("state"))||!SealedQualificationReplay.same(evidence,report.getJSONObject("statistics")))return false;
        if(!shadow){
            double raw=real(report,"raw_interval_score"),expanded=real(report,"expanded_interval_score");
            return Double.isFinite(raw)&&Double.isFinite(expanded)&&raw>=0&&expanded>=0&&expanded<=1.10*raw;
        }
        if(real(report,"mean_calc_ms")!=cost/issued||cost/issued>500)return false;
        long start=integer(report,"start"),end=integer(report,"end");
        JSONObject drift=DriftMonitor.evaluate(rows,(int)integer(report,"horizon"),start+(end-start)/2,integer(report,"cutoff"));
        if(!"NO_WARNING".equals(drift.opt("state"))||!SealedQualificationReplay.same(drift,report.getJSONObject("drift")))return false;
        JSONObject paired=report.getJSONObject("paired_champion");int m=pairs.count();
        if(integer(paired,"n")!=m||!SealedQualificationReplay.same(pairs.json(scheduled,m,1),paired.getJSONObject("diagnostics")))return false;
        if(!incumbent)return m==0&&paired.opt("candidate_mae")==JSONObject.NULL&&paired.opt("champion_mae")==JSONObject.NULL;
        return m>=scheduled/2&&pairedError<.95*priorError&&real(paired,"candidate_mae")==pairedError/m
            &&real(paired,"champion_mae")==priorError/m&&"REPLICATION_REQUIRED".equals(paired.getJSONObject("diagnostics").opt("state"));
    }
    public static boolean eligible(JSONObject oos,JSONObject forward,String artifact,String comparator)throws JSONException{
        if(forward==null||forward.optJSONArray("slots")==null)return false;
        JSONArray slots=forward.optJSONArray("slots");
        if(slots.length()!=FORWARD_SLOTS)return false;
        for(int i=0;i<slots.length();i++){
            JSONObject row=slots.optJSONObject(i);
            if(row==null||!"SCORED".equals(row.opt("state")))continue;
            JSONObject o=row.optJSONObject("observation");
            return o!=null&&eligible(oos,forward,artifact,comparator,real(o,"train_median"));
        }
        return false;
    }
    public static boolean eligible(JSONObject oos,JSONObject forward,String artifact,String comparator,double trainMedian)throws JSONException{
        if(oos==null||forward==null||!sha(artifact,64))return false;
        String market=forward.optString("market",null);
        long horizon=integer(forward,"horizon"),registered=integer(oos,"registered"),revision=integer(forward,"reference_revision");
        if(horizon<1||horizon>5||!scope(forward,market,(int)horizon)||!scope(oos,market,(int)horizon)||revision<0
            ||!LifecycleQualification.VERSION.equals(oos.opt("version"))||!FORWARD_VERSION.equals(forward.opt("version"))
            ||!artifact.equals(oos.opt("artifact_sha"))||!artifact.equals(forward.opt("artifact_sha"))
            ||!"OOS_RESEARCH_ELIGIBLE".equals(oos.opt("state"))||!"RESEARCH_REVIEW_REQUIRED".equals(forward.opt("state"))
            ||!window(oos,LifecycleQualification.STEP,LifecycleQualification.SLOTS,LifecycleQualification.GRACE,"evaluated_at")
            ||!window(forward,FORWARD_STEP,FORWARD_SLOTS,FORWARD_GRACE,"sealed_at")
            ||registered<=0||integer(oos,"start")!=LifecycleQualification.startAfter(registered)
            ||integer(forward,"start")-6*MIN<integer(oos,"end")
            ||!counts(oos,LifecycleQualification.SLOTS,LifecycleQualification.STEP,(int)horizon,false)
            ||!counts(forward,FORWARD_SLOTS,FORWARD_STEP,(int)horizon,true)
            ||!Boolean.FALSE.equals(oos.opt("promotion_allowed"))||!Boolean.FALSE.equals(forward.opt("promotion_allowed"))
            ||!comparatorMatches(forward,comparator))return false;
        if(!ModelAdapter.bounded(trainMedian)||integer(oos,"evaluated_at")>integer(forward,"start")-6*MIN
            ||(comparator==null?revision!=0:revision<=0))return false;
        try{
            JSONObject comparison=ResearchCompetition.audit(forward);
            return (comparator==null?"BASELINE_ONLY":"DESCRIPTIVE_PAIRED").equals(comparison.opt("state"))
                &&reproduces(forward,true,trainMedian,comparator!=null)&&reproduces(oos,false,trainMedian,false);
        }catch(JSONException|IllegalArgumentException invalid){return false;}
    }
    public static boolean revisionMatches(long actual,long expected){return actual>=0&&actual<Long.MAX_VALUE&&actual==expected;}
    /** Independent external validation/resource qualification not implemented; refuse all live promotions. */
    public static boolean productionAllowed(){return false;}
}
