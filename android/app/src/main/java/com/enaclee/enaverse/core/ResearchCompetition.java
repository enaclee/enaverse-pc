package com.enaclee.enaverse.core;

import java.util.EnumMap;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static com.enaclee.enaverse.core.Market.MIN;

/** L07 descriptive audit over a digest-verified local shadow seal. No fit, picker or live change.
 * All contestants use the same origin, horizon, input, and verified target in each scored comparison. */
public final class ResearchCompetition {
    public static final String VERSION="same-origin-research-competition-v1";
    private static final long STEP=30*MIN;
    private static final int SLOTS=672;
    private ResearchCompetition(){}

    private static final class Counts {
        int scheduled,unobserved,unconfirmed,unverified,abstained,unknown,missingTarget,unpaired,scored,matched,disagreements;
        double challenger,incumbent,persistence;
        JSONObject report(boolean hasIncumbent)throws JSONException{
            need(scheduled==unobserved+unconfirmed+unverified+abstained+unknown+missingTarget+unpaired+matched,"denominator");
            return new JSONObject().put("scheduled",scheduled).put("unobserved",unobserved)
                .put("unconfirmed",unconfirmed).put("input_unverified",unverified).put("challenger_abstained",abstained)
                .put("unknown",unknown).put("target_unavailable",missingTarget).put("incumbent_unpaired",unpaired)
                .put("challenger_scored",scored).put("compared",matched)
                .put("incumbent_direction_disagreements",hasIncumbent?disagreements:JSONObject.NULL)
                .put("challenger_mae_bps",mean(challenger,matched)).put("incumbent_mae_bps",hasIncumbent?mean(incumbent,matched):JSONObject.NULL)
                .put("persistence_mae_bps",mean(persistence,matched));
        }
    }

    private static Object mean(double sum,int count){return count==0?JSONObject.NULL:sum/count;}
    private static void need(boolean ok,String field){if(!ok)throw new IllegalArgumentException("Research competition: "+field);}
    private static String identity(JSONObject j,String key)throws JSONException{
        String value=j.getString(key);need(value.matches("[0-9a-f]{64}"),key);return value;
    }
    private static double number(JSONObject j,String key)throws JSONException{
        need(j.opt(key) instanceof Number,key);
        double value=j.getDouble(key);need(ModelAdapter.bounded(value),key);return value;
    }
    private static double number(JSONArray j,int key)throws JSONException{
        need(j.opt(key) instanceof Number,"prediction");
        double value=j.getDouble(key);need(ModelAdapter.bounded(value),"prediction");return value;
    }
    private static RegimeDetector.State regime(JSONObject observed,long origin,long decision){
        long published=observed.optLong("regime_published",-1);
        if(published<origin||published>decision||!observed.optString("regime_sha").matches("[0-9a-f]{64}"))
            return RegimeDetector.State.UNKNOWN;
        try{return RegimeDetector.State.valueOf(observed.optString("regime"));}
        catch(IllegalArgumentException notRecorded){return RegimeDetector.State.UNKNOWN;}
    }
    private static boolean sameLoss(JSONObject existing,String key,double sum,int count)throws JSONException{
        if(count==0)return existing.has(key)&&existing.isNull(key);
        if(!(existing.opt(key) instanceof Number))return false;
        double expected=sum/count,reported=existing.getDouble(key);
        return reported>=0&&Double.isFinite(reported)&&Math.abs(expected-reported)<=1e-10*Math.max(1,expected);
    }

    /** Verification of the enclosing seal's digest and provenance is the registry caller's responsibility. */
    public static JSONObject audit(JSONObject seal)throws JSONException {
        JSONObject out=new JSONObject().put("version",VERSION).put("promotion_allowed",false)
            .put("limits","Local research diagnostics; no independent replication, regime ranking, model selection or live promotion.");
        if(!"lifecycle-forward-v1".equals(seal.optString("version"))||seal.optJSONArray("slots")==null||!seal.has("comparator"))
            return out.put("state","UNAVAILABLE_FORMAT");
        String market=seal.getString("market"),build=seal.getString("build"),cohort=identity(seal,"cohort"),
            candidate=identity(seal,"candidate"),artifact=identity(seal,"artifact_sha");
        String incumbentId=seal.isNull("comparator")?null:identity(seal,"comparator"),incumbentArtifact=null;
        int horizon=seal.getInt("horizon");long revision=seal.getLong("reference_revision");
        need(Market.validId(market)&&horizon>=1&&horizon<=5,"scope");
        need(build.matches("[0-9a-f]{40}")||"UNKNOWN".equals(build),"build");
        need(revision>=0&&(incumbentId==null?revision==0:revision>0&&!incumbentId.equals(candidate)),"reference");
        long start=seal.getLong("start"),end=seal.getLong("end"),cutoff=seal.getLong("cutoff");
        JSONArray slots=seal.getJSONArray("slots");
        need(start>0&&start%STEP==0&&start<=Long.MAX_VALUE-(SLOTS+1L)*STEP&&end==start+SLOTS*STEP&&
            cutoff==end+STEP&&seal.getLong("sealed_at")>=cutoff&&slots.length()==SLOTS&&seal.getInt("scheduled")==SLOTS,"schedule/seal");
        boolean incompleteIncumbent=false;
        double allCandidateLoss=0,allPersistenceLoss=0;
        Counts all=new Counts();EnumMap<RegimeDetector.State,Counts> groups=new EnumMap<>(RegimeDetector.State.class);
        for(RegimeDetector.State state:RegimeDetector.State.values())groups.put(state,new Counts());
        for(int i=0;i<SLOTS;i++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Competition interrupted");
            JSONObject slot=slots.getJSONObject(i);
            long origin=slot.getLong("origin");need(origin==start+i*STEP,"slot origin");
            String state=slot.getString("state");boolean scored="SCORED".equals(state);JSONObject o=slot.optJSONObject("observation");
            long decision=0,confirmed=0;boolean confirmedObservation=false;
            if(o!=null){
                need(cohort.equals(o.getString("cohort"))&&origin==o.getLong("origin")&&artifact.equals(o.getString("artifact_sha")),"slot artifact");
                decision=o.getLong("decision");long completed=o.getLong("completed");confirmed=slot.getLong("confirmed");
                confirmedObservation=decision>=origin+5000&&completed>=decision&&confirmed>=completed&&confirmed<=origin+30000;
            }
            Counts group=groups.get(confirmedObservation?regime(o,origin,decision):RegimeDetector.State.UNKNOWN);
            all.scheduled++;group.scheduled++;
            if(o==null){need(!scored,"scored without observation");all.unobserved++;group.unobserved++;continue;}
            if(!confirmedObservation){need(!scored,"scored without confirmation");all.unconfirmed++;group.unconfirmed++;continue;}
            // Bind the incumbent even when one side's outcome is not usable. Old absent metadata stays unknown.
            if(incumbentId!=null&&o.has("comparator_sha")){
                String sha=identity(o,"comparator_sha");
                need(!sha.equals(artifact)&&(incumbentArtifact==null||incumbentArtifact.equals(sha)),"incumbent artifact changed");
                incumbentArtifact=sha;
            }
            if(!scored){
                if("INPUT_UNVERIFIED".equals(state)){all.unverified++;group.unverified++;}
                else if("TARGET_UNAVAILABLE".equals(state)){all.missingTarget++;group.missingTarget++;}
                else if("INPUT_UNAVAILABLE".equals(state)||"INVALID_EXPANDED".equals(state)||"OOD".equals(state)||"INCOMPATIBLE_SNAPSHOT".equals(state)){
                    all.abstained++;group.abstained++;
                }else{all.unknown++;group.unknown++;}
                continue;
            }
            need("ISSUED".equals(o.getString("state")),"scored without issued prediction");
            identity(o,"input_sha");
            long targetEnd=origin+horizon*MIN,received=slot.getLong("target_received"),available=slot.getLong("target_available");
            need(received>=targetEnd&&received>confirmed&&available>=received&&available<=cutoff,"target clocks");
            JSONArray prediction=o.getJSONArray("prediction");need(prediction.length()==3,"prediction shape");
            double lo=number(prediction,0),mid=number(prediction,1),hi=number(prediction,2),actual=number(slot,"actual");
            need(lo<=mid&&mid<=hi,"prediction quantiles");
            all.scored++;group.scored++;
            allCandidateLoss+=Math.abs(actual-mid);allPersistenceLoss+=Math.abs(actual);
            double prior=0;
            if(incumbentId!=null){
                boolean priorIssued="ISSUED".equals(o.optString("comparator_state"));
                if(!o.has("comparator_state")||!o.has("comparator_sha")||priorIssued&&!o.has("comparator_median"))incompleteIncumbent=true;
                if(!priorIssued||!o.has("comparator_sha")||!o.has("comparator_median")){
                    all.unpaired++;group.unpaired++;continue;
                }
                prior=number(o,"comparator_median");
                if(ValidationStatistics.direction(prior)!=ValidationStatistics.direction(mid)){all.disagreements++;group.disagreements++;}
            }
            all.matched++;group.matched++;
            double loss=Math.abs(actual-mid),base=Math.abs(actual),reference=Math.abs(actual-prior);
            all.challenger+=loss;group.challenger+=loss;all.persistence+=base;group.persistence+=base;
            if(incumbentId!=null){all.incumbent+=reference;group.incumbent+=reference;}
        }
        need(seal.getInt("scored")==all.scored,"challenger scored mismatch");
        // Historical descriptive-only receipts may omit aggregates. If present, both
        // must agree with every scored origin, even without an incumbent.
        if(seal.has("mae")||seal.has("zero_mae"))
            need(sameLoss(seal,"mae",allCandidateLoss,all.scored)&&sameLoss(seal,"zero_mae",allPersistenceLoss,all.scored),
                "challenger aggregate mismatch");
        if(incumbentId!=null){
            JSONObject historical=seal.optJSONObject("paired_champion");
            if(historical==null||incompleteIncumbent)
                return out.put("state","UNAVAILABLE_FORMAT");
            need(historical.getInt("n")==all.matched&&sameLoss(historical,"candidate_mae",all.challenger,all.matched)&&
                sameLoss(historical,"champion_mae",all.incumbent,all.matched),"incumbent aggregate mismatch");
        }
        JSONArray byRegime=new JSONArray();
        for(RegimeDetector.State state:RegimeDetector.State.values())
            byRegime.put(groups.get(state).report(incumbentId!=null).put("regime",state.name()).put("ranking_allowed",false));
        return out.put("state",all.matched==0?"NO_MATCHED_OUTCOMES":incumbentId==null?"BASELINE_ONLY":"DESCRIPTIVE_PAIRED")
            .put("market",market).put("horizon",horizon).put("build",build).put("cohort",cohort).put("candidate",candidate)
            .put("challenger_artifact_sha",artifact).put("reference_revision",revision)
            .put("incumbent",incumbentId==null?JSONObject.NULL:incumbentId)
            .put("incumbent_artifact_sha",incumbentArtifact==null?JSONObject.NULL:incumbentArtifact)
            .put("start",start).put("end",end).put("sealed_at",seal.getLong("sealed_at"))
            .put("overall",all.report(incumbentId!=null)).put("by_regime",byRegime);
    }

    private static String display(JSONObject row,String key)throws JSONException {
        return row.isNull(key)?"нет данных":String.format(java.util.Locale.ROOT,"%.2f",row.getDouble(key));
    }

    public static String summary(JSONObject report)throws JSONException {
        JSONObject overall=report.optJSONObject("overall");String label="L07 · Сравнение моделей";
        if(overall==null)return label+": формат закрытого отчёта не позволяет сравнить модели.";
        StringBuilder text=new StringBuilder(label).append(" · ").append(overall.getInt("compared")).append(" / ")
            .append(overall.getInt("scheduled")).append(" сопоставимых окон");
        if(report.isNull("incumbent"))text.append(" · без исследовательской опорной модели");
        text.append("\nMAE, б.п.: кандидат ").append(display(overall,"challenger_mae_bps"))
            .append(" · опорная модель ").append(display(overall,"incumbent_mae_bps"))
            .append(" · «без изменения» ").append(display(overall,"persistence_mae_bps"));
        text.append("\nПо режимам: сопоставимые / все окна; MAE кандидата, опорной модели и «без изменения».");
        JSONArray groups=report.getJSONArray("by_regime");
        for(int i=0;i<groups.length();i++){
            JSONObject row=groups.getJSONObject(i);if(row.getInt("scheduled")==0)continue;
            text.append("\n").append(row.getString("regime")).append(" ").append(row.getInt("compared"))
                .append(" / ").append(row.getInt("scheduled"));
            if(row.getInt("compared")>0)text.append(" · ").append(display(row,"challenger_mae_bps"))
                .append(" / ").append(display(row,"incumbent_mae_bps"))
                .append(" / ").append(display(row,"persistence_mae_bps"));
        }
        return text.append("\nТолько исследовательское сравнение на общих окнах. Рабочие прогнозы не меняются.").toString();
    }
}
