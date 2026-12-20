package com.enaclee.enaverse.data;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import org.json.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
/** Read-only diagnostic index for stopped-session export, distinct from full raw databases. */
public final class EvaluationIndex{
    private EvaluationIndex(){}
    public static JSONObject read(Context c)throws JSONException{
        JSONObject versions=new JSONObject().put("replay",ReplayWindow.VERSION).put("event_replay",EventReplay.VERSION)
            .put("walk_forward",WalkForward.VERSION).put("frozen_holdout",FrozenHoldout.VERSION).put("multi_market",MultiMarketStudy.VERSION)
            .put("target_policy",TargetQuotes.POLICY).put("specialists",MinuteSpecialists.VERSION)
            .put("actual_cohort",ActualModelCohort.VERSION).put("statistics",ValidationStatistics.VERSION).put("historical_gate",HistoricalSampleGate.VERSION)
            .put("membership",TrainingMembership.VERSION).put("model_input",ModelInputIdentity.VERSION).put("decision_gate",ForecastDecisionGate.VERSION);
        JSONObject out=new JSONObject().put("schema","evaluation-index-v1").put("source_sha",BuildConfig.SOURCE_SHA).put("captured_ms",System.currentTimeMillis()).put("versions",versions)
            .put("test_evidence","NOT_EMBEDDED: verify exact build CI externally").put("qualification","NO_LIVE_PROMOTION").put("limits","Status rows and unique minute keys are not scheduled slots; raw databases and hashes are preserved in ZIP. No physical or predictive proof.");
        File f=c.getDatabasePath(ModelAttemptJournal.NAME);
        if(!f.isFile())return out.put("attempts",new JSONObject().put("state","MISSING"));
        JSONObject attempts=new JSONObject();JSONArray groups=new JSONArray();long total,slots;boolean truncated=false;
        try(SQLiteDatabase db=SQLiteDatabase.openDatabase(f.getAbsolutePath(),null,SQLiteDatabase.OPEN_READONLY)){
            total=android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM attempts",null);
            slots=android.database.DatabaseUtils.longForQuery(db,"SELECT count(*) FROM (SELECT build,family,m,slot FROM attempts GROUP BY build,family,m,slot)",null);
            try(Cursor rows=db.rawQuery("SELECT build,family,m,model,status,count(*),min(observed),max(observed),sum(CASE WHEN training_sha IS NULL THEN 0 ELSE 1 END),sum(CASE WHEN output_sha IS NULL THEN 0 ELSE 1 END) FROM attempts GROUP BY build,family,m,model,status ORDER BY build,family,m,model,status LIMIT 2049",null)){
                while(rows.moveToNext()){
                    if(groups.length()==2048){truncated=true;break;}
                    groups.put(new JSONObject().put("build",rows.getString(0)).put("family",rows.getString(1)).put("market",rows.getString(2)).put("model",rows.getString(3)).put("status",rows.getString(4)).put("status_rows",rows.getLong(5)).put("first_observed_ms",rows.getLong(6)).put("last_observed_ms",rows.getLong(7)).put("training_hash_rows",rows.getLong(8)).put("output_hash_rows",rows.getLong(9)));
                }
            }
            attempts.put("state","OBSERVED").put("total_status_rows",total).put("unique_observed_build_family_market_minute_keys",slots).put("groups",groups).put("groups_truncated",truncated);
        }catch(RuntimeException ex){attempts=new JSONObject().put("state","READ_FAILED").put("error_type",ex.getClass().getSimpleName());}
        return out.put("attempts",attempts);
    }
}
