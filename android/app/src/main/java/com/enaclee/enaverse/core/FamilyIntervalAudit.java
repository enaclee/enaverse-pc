package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** L08 rolling-protocol calibration audit. Base predictions are made by actual L07 studies.
 * Early VALIDATION residuals calibrate the policy; later VALIDATION is never used to fit expansion.
 * Unlike the fixed Ridge split, base models can refit on matured labels per L07 policy.
 * No claim of fixed-model exchangeability, sealed OOS, or production calibration. */
public final class FamilyIntervalAudit{
    public static final String VERSION="family-interval-audit-v1";
    private FamilyIntervalAudit(){}
    public enum Family{REGIME,REGRESSION,SCALP}
    private static String[] names(Family f){
        switch(f){
            case REGIME:return new String[]{"forecast-v2-m1","forecast-v2-m15"};
            case REGRESSION:return new String[]{"ridge-fixed","huber-fixed","quantile-fixed","ridge-plus-volatility"};
            default:return new String[]{"cscalp-v2-own-equal","cscalp-v2-own-weighted","cscalp-v2-peer-equal","cscalp-v2-peer-weighted"};
        }
    }
    private static long boundary(long a,long b){return a+((b-a)/MIN/2)*MIN;}
    private static JSONObject protocol0(Family f,JSONObject base,long start,long end,int embargo)throws JSONException{
        return new JSONObject().put("version",VERSION).put("family",f.name()).put("base_protocol",base).put("calibration_end",boundary(start,end)).put("embargo",embargo)
            .put("models",new JSONArray(Arrays.asList(names(f)))).put("selection","fixed first half of VALIDATION for calibration; second half for evaluation, purge target overlap and embargo; all models/horizons, no outer tuning")
            .put("min_rows",IntervalCalibration.MIN).put("min_hour_blocks",6).put("min_calibration_coverage",.5).put("max_expansion_over_mean_width",4)
            .put("target_pointwise",.8).put("promotion_allowed",false);
    }
    public static JSONObject protocol(ResearchDataset d,String hash,Family f)throws JSONException{
        if(f==Family.SCALP)throw new IllegalArgumentException("Multi-market input required");
        return protocol0(f,f==Family.REGIME?RegimeForecastStudy.protocol(d,hash):RegressionFamilyStudy.protocol(d,hash),d.trainEnd,d.validationEnd,d.embargo);
    }
    public static JSONObject scalpProtocol(MultiMarketStudy.Dataset d,String hash)throws JSONException{return protocol0(Family.SCALP,ScalpV2Study.protocol(d,hash),d.trainEnd,d.validationEnd,MultiMarketStudy.EMBARGO);}
    private static double[] quantiles(JSONArray a)throws JSONException{
        if(a==null||a.length()!=3)return null;double[] q={a.getDouble(0),a.getDouble(1),a.getDouble(2)};return ForecastDecisionGate.quantiles(q)?q:null;
    }
    private static JSONArray arr(double[] q)throws JSONException{return new JSONArray().put(q[0]).put(q[1]).put(q[2]);}
    private static final class Point{
        final long origin,available;final double actual;final double[] raw;final String reason,artifact;final JSONObject evidence;
        Point(long o,long a,double y,double[] q,String reason,String artifact,JSONObject evidence){origin=o;available=a;actual=y;raw=q;this.reason=reason;this.artifact=artifact;this.evidence=evidence;}
    }
    private static Point point(JSONObject slot,Family f,int model,int h)throws JSONException{
        long o=slot.getLong("origin"),available=0;double y=Double.NaN;double[] q=null;String reason=slot.getString("state"),artifact="";JSONObject e=new JSONObject();
        if(f==Family.REGRESSION){
            if(slot.has("predictions")){q=quantiles(slot.getJSONArray("predictions").getJSONArray(model+2));artifact=slot.getString("fit_sha");if(slot.has("explanation"))e.put("explanation",slot.getJSONObject("explanation"));}
            if("SCORED".equals(reason)){available=slot.getLong("target_available");y=slot.getDouble("actual");}
        }else if(slot.has("candidates")){
            JSONObject c=slot.getJSONArray("candidates").getJSONObject(f==Family.REGIME?model+2:model);reason=c.getString("state");
            if(f==Family.REGIME){
                artifact=slot.getString("fit_sha");e.put("raw_m1",slot.getString("m1")).put("raw_m15",slot.getString("m15")).put("input_sha",slot.getString("input_sha")).put("training_n",c.optInt("training_n",0));
                if("ISSUED".equals(reason))q=quantiles(c.getJSONArray("quantiles"));
                if("SCORED".equals(slot.getString("state"))){available=slot.getLong("target_available");y=slot.getDouble("actual");}
            }else{
                artifact=c.getString("artifact_sha");e.put("features",slot.getJSONArray("features")).put("kth_distance",c.get("kth_distance"));
                if("ISSUED".equals(reason)){q=quantiles(c.getJSONArray("quantiles").getJSONArray(h-1));e.put("neighbors",c.getJSONArray("neighbors"));}
                JSONObject target=slot.getJSONArray("targets").getJSONObject(h-1);if("OBSERVED".equals(target.getString("state"))){available=target.getLong("available");y=target.getDouble("actual");}
            }
        }
        return new Point(o,available,y,q,reason,artifact,e);
    }
    private static final class Score{
        int n,covered;double width,score;double[] pin=new double[3];
        void add(double y,double[] q){
            n++;if(y>=q[0]&&y<=q[2])covered++;width+=q[2]-q[0];score+=q[2]-q[0]+10*Math.max(0,q[0]-y)+10*Math.max(0,y-q[2]);
            double[] p={.1,.5,.9};for(int i=0;i<3;i++){double r=y-q[i];pin[i]+=r>=0?p[i]*r:(p[i]-1)*r;}
        }
        Object avg(double x){return n==0?JSONObject.NULL:x/n;}
        JSONObject json()throws JSONException{return new JSONObject().put("n",n).put("coverage",avg(covered)).put("mean_width_bps",avg(width)).put("interval_score",avg(score)).put("pinball",new JSONArray().put(avg(pin[0])).put(avg(pin[1])).put(avg(pin[2])));}
    }
    private static JSONObject audit(List<Point> points,long begin,long split,long end,int h,int embargo)throws JSONException{
        int scheduledCal=0;double calWidth=0;List<IntervalCalibration.Row> cal=new ArrayList<>();JSONArray records=new JSONArray();
        for(Point p:points){
            if(p.origin<begin||p.origin+(h+(long)embargo)*MIN>split)continue;scheduledCal++;
            if(p.raw!=null&&ModelAdapter.bounded(p.actual)&&p.available>=p.origin+h*MIN&&p.available<=split){
                cal.add(new IntervalCalibration.Row(p.origin,p.available,p.actual,p.raw));calWidth+=p.raw[2]-p.raw[0];
            }
        }
        IntervalCalibration fit=null;
        if(cal.size()>=IntervalCalibration.MIN)try{fit=IntervalCalibration.fit(cal,begin,split,h,embargo);}catch(IllegalArgumentException ex){if(!"Insufficient calibration time blocks".equals(ex.getMessage()))throw ex;}
        boolean healthy=fit!=null&&scheduledCal>0&&cal.size()>=.5*scheduledCal&&fit.expansion<=4*Math.max(1,calWidth/Math.max(1,cal.size()));
        int scheduled=0,issued=0,rawIssued=0,excluded=0;Score rawScore=new Score(),corrected=new Score(),allRaw=new Score();
        for(Point p:points){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Interval audit interrupted");
            if(p.origin<split+embargo*MIN||p.origin+h*MIN>end){excluded++;continue;}
            scheduled++;JSONObject row=new JSONObject().put("origin",p.origin).put("base_state",p.reason).put("fit_sha",p.artifact).put("base_evidence",p.evidence);
            boolean target=ModelAdapter.bounded(p.actual)&&p.available>=p.origin+h*MIN;
            if(p.raw==null){records.put(row.put("state","BASE_ABSTAIN"));continue;}
            rawIssued++;row.put("raw",arr(p.raw));if(target){allRaw.add(p.actual,p.raw);row.put("actual",p.actual).put("available",p.available);}
            if(!healthy){records.put(row.put("state","CALIBRATION_UNAVAILABLE"));continue;}
            double[] q=fit.apply(p.raw);if(q==null){records.put(row.put("state","INVALID_EXPANDED_QUANTILES"));continue;}
            issued++;row.put("expanded",arr(q));if(target){rawScore.add(p.actual,p.raw);corrected.add(p.actual,q);records.put(row.put("state","SCORED"));}else records.put(row.put("state","TARGET_UNAVAILABLE"));
        }
        return new JSONObject().put("horizon",h).put("calibration_scheduled",scheduledCal).put("calibration_scored",cal.size()).put("calibration",fit==null?JSONObject.NULL:fit.json()).put("calibration_healthy",healthy)
            .put("scheduled",scheduled).put("excluded_before_evaluation",excluded).put("raw_issued",rawIssued).put("issued",issued).put("scored",corrected.n)
            .put("raw_all",allRaw.json()).put("raw_paired",rawScore.json()).put("expanded_paired",corrected.json()).put("decisions",records).put("promotion_allowed",false);
    }
    static JSONObject evaluateBase(JSONObject protocol,JSONObject base,Family f,int h0,int h1,long begin,long end)throws JSONException{
        if(!protocol.getJSONObject("base_protocol").toString().equals(base.getJSONObject("protocol").toString()))throw new IllegalArgumentException("Base protocol mismatch");
        JSONArray slots=base.getJSONArray("slots");if(slots.length()!=base.getInt("scheduled")||slots.length()>512)throw new IllegalArgumentException("Base denominator");
        long split=protocol.getLong("calibration_end"),prev=0;int embargo=protocol.getInt("embargo");
        for(int i=0;i<slots.length();i++){long o=slots.getJSONObject(i).getLong("origin");if(o<=prev||o<begin||o>=end||o%MIN!=0)throw new IllegalArgumentException("Base slot order");prev=o;}
        JSONObject results=new JSONObject();String[] names=names(f);
        for(int m=0;m<names.length;m++){
            JSONArray horizons=new JSONArray();for(int h=h0;h<=h1;h++){
                List<Point> points=new ArrayList<>();for(int i=0;i<slots.length();i++)points.add(point(slots.getJSONObject(i),f,m,h));
                horizons.put(audit(points,begin,split,end,h,embargo));
            }results.put(names[m],horizons);
        }
        // Top-level denominator represents base windows; per-family/horizon denominators are separate.
        // Keep full original result so artifact and analog evidence can be checked without recomputing.
        return new JSONObject().put("protocol",protocol).put("scheduled",slots.length()).put("slots",slots).put("base_result",base)
            .put("base_result_sha",RidgeReturnModel.sha(base.toString())).put("audits",results)
            .put("limits","Development only. Calibration scores from actual earlier L07 predictions, base refit policy may change later. No TEST or production status, no distribution-free guarantee. CScalp at most 32 base windows cannot meet minimum calibration n; explicit abstention, not imputed intervals. Evidence is not causal attribution.");
    }
    public static JSONObject evaluate(ResearchDataset d,String hash,Family f)throws JSONException{
        JSONObject p=protocol(d,hash,f),base=f==Family.REGIME?RegimeForecastStudy.evaluate(d,hash):RegressionFamilyStudy.evaluate(d,hash);
        return evaluateBase(p,base,f,d.horizon,d.horizon,d.trainEnd,d.validationEnd);
    }
    public static JSONObject evaluateScalp(MultiMarketStudy.Dataset d,String hash)throws JSONException{return evaluateBase(scalpProtocol(d,hash),ScalpV2Study.evaluate(d,hash),Family.SCALP,1,5,d.trainEnd,d.validationEnd);}
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L08 · Проверка интервалов семейств\nЦель 80% на отдельном горизонте; не подтверждённая вероятность.\nБазовых окон ").append(out.getInt("scheduled"));
        JSONObject audits=out.getJSONObject("audits");Iterator<String> names=audits.keys();
        while(names.hasNext()){String name=names.next();s.append("\n\n").append(name);JSONArray h=audits.getJSONArray(name);
            for(int i=0;i<h.length();i++){JSONObject a=h.getJSONObject(i),r=a.getJSONObject("raw_paired"),e=a.getJSONObject("expanded_paired");s.append("\n+").append(a.getInt("horizon")).append("м · калибровка ").append(a.getInt("calibration_scored")).append("/").append(a.getInt("calibration_scheduled"))
                .append(" · выдано ").append(a.getInt("issued")).append("/").append(a.getInt("scheduled")).append(" · ").append(a.getBoolean("calibration_healthy")?"исследовательский интервал":"НЕДОСТАТОЧНО КАЛИБРОВКИ")
                .append("\nПокрытие ").append(r.get("coverage")).append(" → ").append(e.get("coverage")).append(" · ширина ").append(r.get("mean_width_bps")).append(" → ").append(e.get("mean_width_bps"));}
        }return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
