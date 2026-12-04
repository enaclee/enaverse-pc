package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Single fixed challenger, trained before the TEST boundary. Local historical diagnostic only:
 * existing archived TEST is accessible elsewhere and is not certified blind. */
public final class FrozenHoldout {
    public static final String VERSION="frozen-historical-holdout-v1";
    public static final int MAX_SLOTS=1024,MIN_FIT=60,MIN_TUNE=30;
    private static final double[] W={-1,0,1},Q={.1,.5,.9};
    private FrozenHoldout(){}
    private static final class Sample{
        final long o,available;final double x,y;
        Sample(long o,long available,double x,double y){this.o=o;this.available=available;this.x=x;this.y=y;}
    }
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (Math.log(a)-Math.log(b))*10000;}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Holdout interrupted");}
    private static double quantile(double[] sorted,double q){double i=q*(sorted.length-1);int l=(int)i;return sorted[l]+(sorted[Math.min(l+1,sorted.length-1)]-sorted[l])*(i-l);}
    private static double[] fit(List<Sample> s,double weight){
        double[] a=new double[s.size()];for(int i=0;i<a.length;i++)a[i]=s.get(i).y-weight*s.get(i).x;Arrays.sort(a);
        return new double[]{quantile(a,.1),quantile(a,.5),quantile(a,.9)};
    }
    private static JSONArray arr(double[] a)throws JSONException{JSONArray j=new JSONArray();for(double x:a)j.put(x);return j;}
    private static JSONArray ids(List<Sample> a)throws JSONException{JSONArray j=new JSONArray();for(Sample x:a)j.put(x.o);return j;}
    private static List<Sample> samples(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,ResearchDataset.Partition part,long cutoff){
        List<Sample> out=new ArrayList<>();long step=d.horizon*MIN;
        for(long o=d.start+(step-d.start%step)%step;o<cutoff;o+=step){
            cancel();if(d.partition(o)!=part||o+(d.horizon+d.embargo)*MIN>cutoff)continue;
            ResearchDataset.Row a=rows.get(o-MIN),b=rows.get(o-2*MIN),y=rows.get(o+(d.horizon-1)*MIN);
            if(eligible(a,o+d.decisionDelayMs)&&eligible(b,o+d.decisionDelayMs)&&eligible(y,cutoff))out.add(new Sample(o,y.available,d.horizon*log(a.bar.c,b.bar.c),log(y.bar.c,a.bar.c)));
        }return out;
    }
    /** Does not read TEST candle prices. Selection uses TRAIN fit, VALIDATION tuning only. */
    public static JSONObject freeze(ResearchDataset d,String hash)throws JSONException{
        if(d.lookback<2||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid dataset");
        Map<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        List<Sample> train=samples(d,rows,ResearchDataset.Partition.TRAIN,d.trainEnd),tune=samples(d,rows,ResearchDataset.Partition.VALIDATION,d.validationEnd);
        if(train.size()<MIN_FIT||tune.size()<MIN_TUNE)throw new IllegalStateException("INSUFFICIENT_EVIDENCE: train/tune below 60/30; TEST not evaluated");
        int selected=0;double best=Double.POSITIVE_INFINITY;JSONArray trials=new JSONArray();
        for(int i=0;i<W.length;i++){
            double[] p=fit(train,W[i]);double loss=0;for(Sample x:tune)loss+=Math.abs(p[1]+W[i]*x.x-x.y);
            trials.put(new JSONObject().put("weight",W[i]).put("validation_mae",loss/tune.size()));
            if(loss<best){best=loss;selected=i;}
        }
        List<Sample> all=new ArrayList<>(train);all.addAll(tune);
        return new JSONObject().put("version",VERSION).put("dataset_sha",hash).put("market",d.market).put("test_start",d.validationEnd).put("test_end",d.end)
            .put("horizon",d.horizon).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo).put("label","close-to-close log bps")
            .put("train_origins",ids(train)).put("tune_origins",ids(tune)).put("all_selection_trials",trials).put("selected_weight",W[selected])
            .put("fixed_residual_quantiles",arr(fit(all,W[selected]))).put("fixed_train_median_quantiles",arr(fit(all,0)))
            .put("statistics",ValidationStatistics.VERSION).put("max_slots",MAX_SLOTS).put("selection","TRAIN fit, VALIDATION MAE, earliest tie; refit once before TEST, never update in TEST")
            .put("acceptance","historical diagnostic only; TEST was accessible elsewhere; no promotion");
    }
    private static class Metrics{
        int n,covered;double abs,sq,bias,width,interval;double[] pin=new double[3];final ValidationStatistics stats=new ValidationStatistics();
        void add(long o,double y,double[] p){
            stats.add(o,y,p[1]);double e=p[1]-y;n++;abs+=Math.abs(e);sq+=e*e;bias+=e;width+=p[2]-p[0];if(y>=p[0]&&y<=p[2])covered++;
            interval+=p[2]-p[0]+10*Math.max(0,p[0]-y)+10*Math.max(0,y-p[2]);
            for(int i=0;i<3;i++){double r=y-p[i];pin[i]+=r>=0?Q[i]*r:(Q[i]-1)*r;}
        }
        Object avg(double x){return n==0?JSONObject.NULL:x/n;}
        JSONObject json(int scheduled,int issued)throws JSONException{
            JSONArray p=new JSONArray();for(double x:pin)p.put(avg(x));
            return new JSONObject().put("evidence",stats.json(scheduled,issued,3)).put("mae",avg(abs)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n))
                .put("bias",avg(bias)).put("pinball",p).put("coverage",avg(covered)).put("width",avg(width)).put("interval_score",avg(interval));
        }
    }
    /** Caller must have consumed the test period in the registry BEFORE invoking this method. */
    public static JSONObject evaluate(ResearchDataset d,String hash,JSONObject frozen)throws JSONException{
        // Recreate only development fit; reject altered or mismatched coefficients.
        if(!freeze(d,hash).toString().equals(frozen.toString()))throw new IllegalArgumentException("Frozen model mismatch");
        Map<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t>=d.validationEnd)rows.put(r.bar.t,r);
        JSONArray q=frozen.getJSONArray("fixed_residual_quantiles"),median=frozen.getJSONArray("fixed_train_median_quantiles");
        double w=frozen.getDouble("selected_weight");
        long step=d.horizon*MIN,span=d.end-d.validationEnd,stride=step*Math.max(1,(span+MAX_SLOTS*step-1)/(MAX_SLOTS*step));
        int scheduled=0,issued=0;Metrics[] m={new Metrics(),new Metrics(),new Metrics()};JSONArray slots=new JSONArray();
        for(long o=d.validationEnd+(stride-d.validationEnd%stride)%stride;o<d.end;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TEST)continue;scheduled++;
            JSONObject slot=new JSONObject().put("origin",o);
            ResearchDataset.Row a=rows.get(o-MIN),b=rows.get(o-2*MIN);
            if(!eligible(a,o+d.decisionDelayMs)||!eligible(b,o+d.decisionDelayMs)){slots.put(slot.put("state","INPUT_UNAVAILABLE"));continue;}
            issued++;double x=d.horizon*log(a.bar.c,b.bar.c);double[][] p={new double[3],new double[3],new double[3]};
            for(int i=0;i<3;i++){p[1][i]=median.getDouble(i);p[2][i]=q.getDouble(i)+w*x;}
            JSONArray predictions=new JSONArray();for(double[] v:p)predictions.put(arr(v));slot.put("predictions",predictions).put("anchor",a.bar.c);
            ResearchDataset.Row y=rows.get(o+(d.horizon-1)*MIN);
            if(!eligible(y,d.frozen)){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            double actual=log(y.bar.c,a.bar.c);for(int i=0;i<3;i++)m[i].add(o,actual,p[i]);slots.put(slot.put("state","SCORED").put("actual",actual).put("target_available",y.available));
        }
        return new JSONObject().put("version",VERSION).put("frozen",frozen).put("scheduled",scheduled).put("issued",issued).put("stride_minutes",stride/MIN).put("slots",slots)
            .put("metrics",new JSONObject().put("persistence",m[0].json(scheduled,issued)).put("train_median",m[1].json(scheduled,issued)).put("fixed_challenger",m[2].json(scheduled,issued)))
            .put("limits","LOCAL HISTORICAL HOLDOUT ONLY. Existing TEST was accessible; no external blinding, no genuine future commitments. No selection using TEST, no refit during TEST, no promotion.");
    }
    /** Recalculate stored aggregates from the sealed per-slot returns without reading the market DB
     * or fitting the candidate again. This verifies numerical consistency, not source authenticity. */
    public static void verifyStoredMetrics(JSONObject out)throws JSONException{
        JSONObject fixed=out.getJSONObject("frozen");
        if(!VERSION.equals(out.getString("version"))||!VERSION.equals(fixed.getString("version"))||!ValidationStatistics.VERSION.equals(fixed.getString("statistics")))throw new IllegalArgumentException("Unsupported holdout metric version");
        int scheduled=out.getInt("scheduled"),issued=0;
        long start=fixed.getLong("test_start"),end=fixed.getLong("test_end");
        int horizon=fixed.getInt("horizon"),embargo=fixed.getInt("embargo");
        long stride=out.getLong("stride_minutes");
        if(horizon<1||horizon>5||embargo<horizon||embargo>120||stride<horizon||stride%horizon!=0||stride>ResearchDataset.MAX_MINUTES||start<=0||end<=start||end-start>ResearchDataset.MAX_MINUTES*MIN)throw new IllegalArgumentException("Invalid stored holdout bounds");
        JSONArray slots=out.getJSONArray("slots"),median=fixed.getJSONArray("fixed_train_median_quantiles"),residual=fixed.getJSONArray("fixed_residual_quantiles");
        if(scheduled<0||scheduled>MAX_SLOTS||scheduled!=slots.length()||median.length()!=3||residual.length()!=3)throw new IllegalArgumentException("Invalid stored holdout shape");
        double weight=fixed.getDouble("selected_weight");if(weight!=-1&&weight!=0&&weight!=1)throw new IllegalArgumentException("Invalid weight");
        Metrics[] computed={new Metrics(),new Metrics(),new Metrics()};long previous=0;
        for(int i=0;i<slots.length();i++){
            cancel();JSONObject slot=slots.getJSONObject(i);long o=slot.getLong("origin");String state=slot.getString("state");
            if(o<=previous||o%(stride*MIN)!=0||o<start+(embargo+2L)*MIN||o+horizon*MIN>end)throw new IllegalArgumentException("Stored slot outside schedule");previous=o;
            if("INPUT_UNAVAILABLE".equals(state)){
                if(slot.has("predictions")||slot.has("actual"))throw new IllegalArgumentException("Unavailable input carries forecast");
                continue;
            }
            if(!"SCORED".equals(state)&&!"TARGET_UNAVAILABLE".equals(state))throw new IllegalArgumentException("Unknown stored state");
            issued++;if(!Market.positive(slot.getDouble("anchor")))throw new IllegalArgumentException("Invalid stored anchor");
            JSONArray predictions=slot.getJSONArray("predictions");if(predictions.length()!=3)throw new IllegalArgumentException("Invalid stored models");
            double[][] values=new double[3][3];
            for(int j=0;j<3;j++){
                JSONArray q=predictions.getJSONArray(j);if(q.length()!=3)throw new IllegalArgumentException("Invalid stored quantiles");
                for(int k=0;k<3;k++){
                    double x=q.getDouble(k);if(!Double.isFinite(x)||k>0&&x<values[j][k-1])throw new IllegalArgumentException("Invalid stored quantile");values[j][k]=x;
                }
            }
            double shift=values[2][1]-residual.getDouble(1);
            for(int k=0;k<3;k++){
                if(values[0][k]!=0||values[1][k]!=median.getDouble(k))throw new IllegalArgumentException("Baseline differs from frozen specification");
                double expected=residual.getDouble(k)+shift;
                if(!Double.isFinite(expected)||Math.abs(expected-values[2][k])>1e-10*Math.max(1,Math.abs(expected)))throw new IllegalArgumentException("Challenger quantile shift mismatch");
                if(weight==0&&values[2][k]!=residual.getDouble(k))throw new IllegalArgumentException("Frozen zero-weight challenger changed");
            }
            if("SCORED".equals(state)){
                double actual=slot.getDouble("actual");
                if(!Double.isFinite(actual)||slot.getLong("target_available")<o+horizon*MIN)throw new IllegalArgumentException("Invalid stored outcome");
                for(int j=0;j<3;j++)computed[j].add(o,actual,values[j]);
            }else if(slot.has("actual"))throw new IllegalArgumentException("Unavailable target carries outcome");
        }
        if(issued!=out.getInt("issued"))throw new IllegalArgumentException("Stored issued count mismatch");
        String[] names={"persistence","train_median","fixed_challenger"};JSONObject metrics=out.getJSONObject("metrics");
        for(int j=0;j<3;j++)if(!computed[j].json(scheduled,issued).toString().equals(metrics.getJSONObject(names[j]).toString()))throw new IllegalArgumentException("Stored metrics mismatch: "+names[j]);
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("ОДНОКРАТНЫЙ ИСТОРИЧЕСКИЙ HOLDOUT\nЗапланировано ").append(out.getInt("scheduled")).append(" · выдано ").append(out.getInt("issued"));
        JSONObject metrics=out.getJSONObject("metrics");for(String name:new String[]{"persistence","train_median","fixed_challenger"}){
            JSONObject m=metrics.getJSONObject(name),e=m.getJSONObject("evidence");s.append("\n\n").append(name).append(" · n=").append(e.getInt("scored")).append(" · MAE ").append(m.get("mae")).append(" · skill ").append(e.get("skill")).append("\n").append(e.getString("state"));
        }return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
