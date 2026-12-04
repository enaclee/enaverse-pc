package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Final-only, fixed-window comparison. All scheduled slots remain in the denominator. */
public final class ProspectiveEvaluation {
    private ProspectiveEvaluation(){}
    public static final String VERSION="prospective-score-v1";
    public static final long GRACE=30*MIN;
    public static final class Commitment {
        public final long origin,decision,recorded,confirmed;
        public final double anchor,prediction;public final String hash;
        public Commitment(long o,long d,long r,long c,double a,double p,String h){origin=o;decision=d;recorded=r;confirmed=c;anchor=a;prediction=p;hash=h;}
        boolean valid(ProspectivePlan plan){
            return plan.window(origin,decision)&&plan.window(origin,recorded)&&plan.window(origin,confirmed)&&decision<=recorded&&recorded<=confirmed
                &&Market.positive(anchor)&&Double.isFinite(prediction)&&hash!=null&&hash.matches("[0-9a-f]{64}");
        }
    }
    public interface Rows { ResearchDataset.Row read(long time); }
    private static Object evidence(ResearchDataset.Row r)throws JSONException{
        if(r==null)return JSONObject.NULL;
        Market.Bar b=r.bar;
        return new JSONObject().put("t",b.t).put("o",b.o).put("h",b.h).put("l",b.l).put("c",b.c).put("v",b.v)
            .put("source",r.source==null?JSONObject.NULL:r.source).put("received",r.received).put("available",r.available).put("conflict",r.conflict);
    }
    private static Object metric(double sum,int count){return count==0?JSONObject.NULL:sum/count;}
    public static JSONObject evaluate(ProspectivePlan p,Map<Long,Commitment> commitments,Rows rows,long sealedAt)throws JSONException{
        long cutoff=p.end+GRACE;
        if(sealedAt<cutoff)throw new IllegalStateException("Эксперимент ещё не завершён: ожидается фиксированный срок получения исходов");
        for(Map.Entry<Long,Commitment> e:commitments.entrySet())
            if(!p.slot(e.getKey())||e.getValue()==null||e.getKey()!=e.getValue().origin)throw new IllegalStateException("Invalid commitment identity");
        JSONArray slots=new JSONArray();Map<String,Integer> counts=new LinkedHashMap<>();
        for(String s:new String[]{"MISSING_COMMITMENT","UNCONFIRMED","INPUT_UNVERIFIED","MISSING_TARGET","TARGET_INVALID","SCORED"})counts.put(s,0);
        int n=0,correct=0,directional=0,flat=0,abstained=0;double base=0,candidate=0,baseSq=0,candidateSq=0,bias=0;
        for(long origin=p.start;origin<p.end;origin+=ProspectivePlan.STEP){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Evaluation interrupted");
            Commitment c=commitments.get(origin);String status;
            JSONObject out=new JSONObject().put("origin",origin);
            if(c==null){status="MISSING_COMMITMENT";}
            else{
                out.put("decision",c.decision).put("recorded",c.recorded).put("confirmed",c.confirmed)
                    .put("anchor",Double.isFinite(c.anchor)?c.anchor:JSONObject.NULL).put("prediction_log_bps",Double.isFinite(c.prediction)?c.prediction:JSONObject.NULL)
                    .put("input_sha256",c.hash==null?JSONObject.NULL:c.hash);
                if(!c.valid(p)){status="UNCONFIRMED";}
                else{
                    ResearchDataset.Row a=rows.read(origin-2*MIN),b=rows.read(origin-MIN);
                    out.put("input_first",evidence(a)).put("input_last",evidence(b));
                    // Current known conflicts are quarantined conservatively; no claim they were known at decision.
                    boolean eligible=a!=null&&b!=null&&a.bar.t==origin-2*MIN&&b.bar.t==origin-MIN&&a.conflict==0&&b.conflict==0
                        &&a.quality(c.decision)==ReplayWindow.Quality.ELIGIBLE&&b.quality(c.decision)==ReplayWindow.Quality.ELIGIBLE;
                    ProspectivePlan.Prediction reproduced=null;
                    if(eligible){
                        ReplayWindow.Builder builder=new ReplayWindow.Builder(p.market,c.decision,ProspectivePlan.LOOKBACK);
                        builder.add(new ReplayWindow.Observation(a.bar,a.source,a.received,a.available),0);
                        builder.add(new ReplayWindow.Observation(b.bar,b.source,b.received,b.available),0);
                        reproduced=p.predict(builder.finish());
                    }
                    if(reproduced==null||!reproduced.hash.equals(c.hash)||Double.compare(reproduced.anchor,c.anchor)!=0||Double.compare(reproduced.logBps,c.prediction)!=0){
                        status="INPUT_UNVERIFIED";
                    }else{
                        long targetTime=origin+(ProspectivePlan.HORIZON-1)*MIN;
                        ResearchDataset.Row target=rows.read(targetTime);
                        out.put("target",evidence(target));
                        if(target==null)status="MISSING_TARGET";
                        else if(target.bar.t!=targetTime||target.conflict!=0||target.quality(cutoff)!=ReplayWindow.Quality.ELIGIBLE
                            ||target.received<=c.confirmed||target.available<=c.confirmed)status="TARGET_INVALID";
                        else{
                            status="SCORED";double actual=(Math.log(target.bar.c)-Math.log(c.anchor))*10000,error=c.prediction-actual;
                            out.put("actual_log_bps",actual).put("baseline_abs_error",Math.abs(actual)).put("candidate_abs_error",Math.abs(error));
                            n++;base+=Math.abs(actual);candidate+=Math.abs(error);baseSq+=actual*actual;candidateSq+=error*error;bias+=error;
                            if(actual==0)flat++;else if(c.prediction==0)abstained++;else{directional++;if(Math.signum(actual)==Math.signum(c.prediction))correct++;}
                        }
                    }
                }
            }
            counts.put(status,counts.get(status)+1);out.put("status",status);slots.put(out);
        }
        JSONObject dispositions=new JSONObject();for(Map.Entry<String,Integer> e:counts.entrySet())dispositions.put(e.getKey(),e.getValue());
        JSONObject metrics=new JSONObject().put("scored",n).put("baseline_mae",metric(base,n)).put("candidate_mae",metric(candidate,n))
            .put("baseline_rmse",n==0?JSONObject.NULL:Math.sqrt(baseSq/n)).put("candidate_rmse",n==0?JSONObject.NULL:Math.sqrt(candidateSq/n))
            .put("mae_improvement",metric(base-candidate,n)).put("bias",metric(bias,n)).put("directional",directional).put("correct",correct).put("flat_actual",flat).put("abstained",abstained);
        return new JSONObject().put("schema",VERSION).put("protocol",ProspectivePlan.VERSION).put("market",p.market).put("prediction_build",p.build)
            .put("registered",p.registered).put("start",p.start).put("end",p.end).put("cutoff",cutoff).put("sealed_at",sealedAt)
            .put("horizon",ProspectivePlan.HORIZON).put("lookback",ProspectivePlan.LOOKBACK).put("slots",slots).put("dispositions",dispositions).put("metrics",metrics)
            .put("limitations","Local clock and storage trust; conflict quarantine as observed at seal; close-to-close log bps, not executable return; one cohort, no significance or promotion claim.");
    }
    private static String fmt(JSONObject m,String k){return m.isNull(k)?"—":String.format(Locale.ROOT,"%.4f",m.optDouble(k));}
    public static String report(JSONObject result)throws JSONException{
        JSONObject m=result.getJSONObject("metrics"),d=result.getJSONObject("dispositions");
        return "PROSPECTIVE_RESEARCH · итог зафиксирован\n"+result.getString("market")+"\nЗапланировано: "+ProspectivePlan.SLOTS+" · оценено: "+m.getInt("scored")+
            "\nНет записи: "+d.getInt("MISSING_COMMITMENT")+" · не подтверждено: "+d.getInt("UNCONFIRMED")+
            "\nВход не проверен: "+d.getInt("INPUT_UNVERIFIED")+" · нет исхода: "+d.getInt("MISSING_TARGET")+" · исход непригоден: "+d.getInt("TARGET_INVALID")+
            "\nMAE база / кандидат: "+fmt(m,"baseline_mae")+" / "+fmt(m,"candidate_mae")+
            "\nRMSE база / кандидат: "+fmt(m,"baseline_rmse")+" / "+fmt(m,"candidate_rmse")+
            "\nПреимущество по MAE: "+fmt(m,"mae_improvement")+" · смещение: "+fmt(m,"bias")+
            "\nНаправление: "+m.getInt("correct")+"/"+m.getInt("directional")+" · нулевых исходов: "+m.getInt("flat_actual")+" · воздержаний: "+m.getInt("abstained")+
            "\nОдна локальная когорта; статистическая значимость и пригодность для торговли не доказаны. Не цены исполнения. Повторный расчёт запрещён.";
    }
}
