package com.enaclee.enaverse.data;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import java.io.File;
import java.util.List;
import org.json.*;
/** Existing entrypoints delegate to shared immutable registered research runner. */
public final class WalkForwardArchive {
    private WalkForwardArchive(){}
    private static final long LIMIT=8L*1024*1024,TOTAL=64L*1024*1024;
    public static String run(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.WALK_FORWARD.study,false);}
    public static String runModels(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.RIDGE.study,true);}
    public static String runForecastV2(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.REGIME.study,true);}
    public static String runRegressions(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.REGRESSIONS.study,true);}
    public static String runVolatilityRange(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.VOL_RANGE.study,true);}
    public static String runCalibration(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.CALIBRATION.study,true);}
    public static String runRegimeCalibration(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.REGIME_CAL.study,true);}
    public static String runRegressionCalibration(File dir,DatasetArchive.Verified v)throws Exception{return run(dir,v,ResearchStudyRegistry.Single.REGRESSION_CAL.study,true);}
    public static String runFlow(File dir,DatasetArchive.Verified v,List<FlowResearch.Observation> rows)throws Exception{
        return run(dir,v,ResearchStudyRegistry.flow(FlowAblationStudy.evidence(v.dataset,rows)),true);
    }
    private static String run(File dir,DatasetArchive.Verified v,ResearchStudyRegistry.Study<ResearchDataset> study,boolean bind)throws Exception{
        JSONObject manifest=study.protocol(v.dataset,v.sha256).put("build",BuildConfig.SOURCE_SHA);
        return ResearchExperimentArchive.run(dir,manifest,bind,LIMIT,TOTAL,()->study.evaluate(v.dataset,v.sha256),study::report);
    }
}
