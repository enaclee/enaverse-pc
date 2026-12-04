package com.enaclee.enaverse.core;
import org.json.*;
/** Policy for an explicitly selected research reference, not production publication. */
public final class ChampionChallenger{
    public static final String VERSION="research-champion-v1";
    private ChampionChallenger(){}
    public static boolean eligible(JSONObject oos,JSONObject forward,String artifact,String comparator)throws JSONException{
        if(oos==null||forward==null||artifact==null||!artifact.matches("[0-9a-f]{64}"))return false;
        if(!artifact.equals(oos.getString("artifact_sha"))||!artifact.equals(forward.getString("artifact_sha"))||
            !"OOS_RESEARCH_ELIGIBLE".equals(oos.getString("state"))||!"RESEARCH_REVIEW_REQUIRED".equals(forward.getString("state"))||
            forward.getLong("start")<oos.getLong("end")||forward.getInt("scored")<336||!"NO_WARNING".equals(forward.getJSONObject("drift").getString("state")))return false;
        double cost=forward.optDouble("mean_calc_ms",Double.NaN);if(!Double.isFinite(cost)||cost<0||cost>500)return false;
        double coverage=forward.optDouble("coverage",Double.NaN);if(!Double.isFinite(coverage)||coverage<.70||coverage>.90)return false;
        if(comparator==null)return forward.isNull("comparator");
        if(!comparator.equals(forward.optString("comparator")))return false;
        JSONObject paired=forward.optJSONObject("paired_champion");if(paired==null||paired.optJSONObject("diagnostics")==null)return false;
        return comparator.equals(forward.getString("comparator"))&&paired.getInt("n")>=336&&paired.getDouble("candidate_mae")<.95*paired.getDouble("champion_mae")&&"REPLICATION_REQUIRED".equals(paired.getJSONObject("diagnostics").getString("state"));
    }
    public static boolean revisionMatches(long actual,long expected){return actual>=0&&actual==expected;}
    /** Independent external validation/resource qualification not implemented; refuse all live promotions. */
    public static boolean productionAllowed(){return false;}
}
