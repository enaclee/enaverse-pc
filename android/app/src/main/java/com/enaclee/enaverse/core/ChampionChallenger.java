package com.enaclee.enaverse.core;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;
/** Policy for an explicitly selected research reference, not production publication. */
public final class ChampionChallenger{
    public static final String VERSION="research-champion-v2",FORWARD_VERSION="lifecycle-forward-v1";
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
    public static boolean eligible(JSONObject oos,JSONObject forward,String artifact,String comparator)throws JSONException{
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
        JSONObject drift=forward.optJSONObject("drift");
        double cost=real(forward,"mean_calc_ms"),coverage=real(forward,"coverage");
        if(drift==null||!"NO_WARNING".equals(drift.opt("state"))||!Double.isFinite(cost)||cost<0||cost>500
            ||!Double.isFinite(coverage)||coverage<.70||coverage>.90)return false;
        JSONObject paired=forward.optJSONObject("paired_champion");
        if(paired==null)return false;
        long n=integer(paired,"n");
        if(comparator==null)return revision==0&&n==0;
        if(revision<=0||n<FORWARD_SLOTS/2||n>integer(forward,"scored"))return false;
        double challenger=real(paired,"candidate_mae"),prior=real(paired,"champion_mae");
        JSONObject diag=paired.optJSONObject("diagnostics");
        return Double.isFinite(challenger)&&challenger>=0&&Double.isFinite(prior)&&prior>0&&challenger<.95*prior
            &&diag!=null&&"REPLICATION_REQUIRED".equals(diag.opt("state"))&&Boolean.FALSE.equals(diag.opt("promotion_allowed"))
            &&integer(diag,"scheduled")==FORWARD_SLOTS&&integer(diag,"issued")==n&&integer(diag,"scored")==n;
    }
    public static boolean revisionMatches(long actual,long expected){return actual>=0&&actual<Long.MAX_VALUE&&actual==expected;}
    /** Independent external validation/resource qualification not implemented; refuse all live promotions. */
    public static boolean productionAllowed(){return false;}
}
