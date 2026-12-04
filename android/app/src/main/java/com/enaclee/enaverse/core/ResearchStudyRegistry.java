package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;

/** Common research DAG registration, separate from the per-model fit/predict ModelAdapter.
 * Only real implemented research callers are registered. No mutable promotion status. */
public final class ResearchStudyRegistry{
    private ResearchStudyRegistry(){}
    public interface Study<D>{
        JSONObject protocol(D d,String hash)throws JSONException;
        JSONObject evaluate(D d,String hash)throws JSONException;
        String report(JSONObject result)throws JSONException;
    }
    private interface Protocol<D>{JSONObject apply(D d,String h)throws JSONException;}
    private interface Render{String apply(JSONObject out)throws JSONException;}
    private static <D> Study<D> bind(Protocol<D> protocol,Protocol<D> evaluate,Render report){
        return new Study<D>(){
            public JSONObject protocol(D d,String h)throws JSONException{return protocol.apply(d,h);}
            public JSONObject evaluate(D d,String h)throws JSONException{return evaluate.apply(d,h);}
            public String report(JSONObject o)throws JSONException{return report.apply(o);}
        };
    }
    public enum Single{
        WALK_FORWARD("L06 · Walk-forward",bind(WalkForward::protocol,WalkForward::evaluate,WalkForward::report)),
        RIDGE("L07 · Ridge",bind(ModelLibraryStudy::protocol,ModelLibraryStudy::evaluate,ModelLibraryStudy::report)),
        REGIME("L07 · Forecast v2",bind(RegimeForecastStudy::protocol,RegimeForecastStudy::evaluate,RegimeForecastStudy::report)),
        REGRESSIONS("L07 · Регрессии / ablation",bind(RegressionFamilyStudy::protocol,RegressionFamilyStudy::evaluate,RegressionFamilyStudy::report)),
        VOL_RANGE("L07 · Волатильность / диапазон",bind(VolatilityRangeStudy::protocol,VolatilityRangeStudy::evaluate,VolatilityRangeStudy::report)),
        CALIBRATION("L08 · Калибровка и неопределённость",bind(CalibrationStudy::protocol,CalibrationStudy::evaluate,CalibrationStudy::report)),
        REGIME_CAL("L08 · Forecast v2 интервалы",bind((d,h)->FamilyIntervalAudit.protocol(d,h,FamilyIntervalAudit.Family.REGIME),(d,h)->FamilyIntervalAudit.evaluate(d,h,FamilyIntervalAudit.Family.REGIME),FamilyIntervalAudit::report)),
        REGRESSION_CAL("L08 · Регрессии интервалы",bind((d,h)->FamilyIntervalAudit.protocol(d,h,FamilyIntervalAudit.Family.REGRESSION),(d,h)->FamilyIntervalAudit.evaluate(d,h,FamilyIntervalAudit.Family.REGRESSION),FamilyIntervalAudit::report));
        public final String title;public final Study<ResearchDataset> study;
        Single(String title,Study<ResearchDataset> study){this.title=title;this.study=study;}
    }
    public static final Study<MultiMarketStudy.Dataset> SCALP=bind(ScalpV2Study::protocol,ScalpV2Study::evaluate,ScalpV2Study::report);
    public static final Study<MultiMarketStudy.Dataset> SCALP_CAL=bind(FamilyIntervalAudit::scalpProtocol,FamilyIntervalAudit::evaluateScalp,FamilyIntervalAudit::report);
    public static Study<ResearchDataset> flow(JSONArray evidence){
        final String frozen=evidence.toString();
        return new Study<ResearchDataset>(){
            public JSONObject protocol(ResearchDataset d,String h)throws JSONException{return FlowAblationStudy.protocol(d,h,new JSONArray(frozen));}
            public JSONObject evaluate(ResearchDataset d,String h)throws JSONException{return FlowAblationStudy.evaluate(d,h,new JSONArray(frozen));}
            public String report(JSONObject o)throws JSONException{return FlowAblationStudy.report(o);}
        };
    }
    public static final class Entry{
        public final String id,task,features,caller,artifact,status;
        Entry(String id,String task,String features,String caller,String artifact,String status){this.id=id;this.task=task;this.features=features;this.caller=caller;this.artifact=artifact;this.status=status;}
    }
    private static Entry research(String id,String task,String features,String caller,String artifact){return new Entry(id,task,features,caller,artifact,"RESEARCH_ONLY / NOT_VALIDATED");}
    public static List<Entry> models(){
        List<Entry> a=new ArrayList<>();
        a.add(new Entry("forecast-legacy","return","legacy bucket","Engine.calculate","legacy journal","LEGACY / PROSPECTIVE_PENDING"));
        a.add(new Entry("cscalp-knn-v1-own/peer","return","legacy analogs","Engine.computeScalp","legacy journal","LEGACY / PROSPECTIVE_PENDING"));
        a.add(research(RidgeReturnModel.ID,"return","M1/M3/M5","RIDGE","ModelAdapter fit/restore"));
        for(String id:new String[]{"cscalp-v2-own-equal","cscalp-v2-own-weighted","cscalp-v2-peer-equal","cscalp-v2-peer-weighted"})a.add(research(id,"return","21 own / 4 peer M1","SCALP","portable ModelAdapter, fit and neighbors"));
        for(String id:new String[]{"forecast-v2-m1","forecast-v2-m15"})a.add(research(id,"return","525 M1, raw L05 state","REGIME","portable ModelAdapter conditional fit"));
        for(String id:new String[]{"ridge-fixed","huber-fixed","quantile-fixed","ridge-plus-volatility"})a.add(research(id,"return","31 M1, return features +/- RMS","REGRESSIONS","portable ModelAdapter optimizer parameters"));
        a.add(research("softmax-direction","direction","31 M1","REGRESSIONS","portable ModelAdapter classifier parameters"));
        a.add(research("price-only","return","2 M1 on matched flow rows","FLOW","portable ModelAdapter ridge parameters"));
        a.add(research("price-plus-flow","return","2 M1 and archived trade imbalance","FLOW","portable ModelAdapter ridge parameters"));
        a.add(research("volatility-ridge","volatility","31 M1","VOL_RANGE","portable ModelAdapter task parameters"));
        a.add(research("range-hit-logistic","range hit","31 M1","VOL_RANGE","portable ModelAdapter task parameters"));
        return Collections.unmodifiableList(a);
    }
    public static String advancedGate(){return "BLOCKED: independent individual model evidence absent. Gradient boosted trees and ensemble fitting disabled; no averaging or promotion.";}
    public static String report(){
        StringBuilder s=new StringBuilder("L07 · Реестр моделей\nГоризонты 1–5 мин; все новые кандидаты только в исследованиях.\n");
        for(Entry e:models())s.append("\n").append(e.id).append(" · ").append(e.task).append("\n").append(e.features).append(" · ").append(e.caller).append("\n").append(e.artifact).append(" · ").append(e.status).append("\n");
        return s.append("\n").append(advancedGate()).append("\nОбщий интерфейс исследования и типизированный fit/predict/restore подключены ко всем новым семействам; артефакты проверяются перед исследовательским прогнозом. Реальные калибровка и OOS не подтверждены.").toString();
    }
}
