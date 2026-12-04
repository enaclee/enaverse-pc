package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Fixed block design, paired errors and input monitoring. Alerts are descriptive, not proof.
 * No 30-observation promotion rules. Missing slots stay in denominators. */
public final class DriftMonitor{
    public static final String VERSION="drift-block-ewma-v1";
    public static final int MIN_PAIRS=100,MIN_BLOCKS=20;
    public static final long BLOCK=6*60*MIN;
    private DriftMonitor(){}
    public static final class Row{
        public final long origin,known;public final double[] features;public final double actual,lo,mid,hi;public final boolean issued;
        public Row(long o,long known,double[] f,boolean issued,double actual,double lo,double mid,double hi){
            if(o<=0||o%MIN!=0||known<0||f!=null&&f.length!=3)throw new IllegalArgumentException("Drift row");origin=o;this.known=known;features=f==null?null:f.clone();this.issued=issued;this.actual=actual;this.lo=lo;this.mid=mid;this.hi=hi;
        }
    }
    private static final class Acc{
        int scheduled,inputs,issued,n,covered;double abs,zero,ewma,actualAbs,width;double[] mean=new double[3],square=new double[3];Map<Long,double[]> blocks=new TreeMap<>();
        void add(Row r,int h,long asOf){
            scheduled++;if(r.features!=null){boolean ok=true;for(double v:r.features)ok&=ModelAdapter.bounded(v);if(ok){inputs++;for(int i=0;i<3;i++){double x=r.features[i];mean[i]+=x;square[i]+=x*x;}}}
            if(!r.issued)return;issued++;
            if(r.known<r.origin+h*MIN||r.known>asOf||!ModelAdapter.bounded(r.actual)||!ForecastDecisionGate.quantiles(new double[]{r.lo,r.mid,r.hi}))return;
            double e=Math.abs(r.actual-r.mid),b=Math.abs(r.actual),d=b-e;n++;abs+=e;zero+=b;actualAbs+=Math.abs(r.actual);width+=r.hi-r.lo;if(r.actual>=r.lo&&r.actual<=r.hi)covered++;
            ewma=n==1?d:.05*d+.95*ewma;
            double[] v=blocks.computeIfAbsent(r.origin/BLOCK,k->new double[2]);v[0]++;v[1]+=d;
        }
        double mean(int i){return inputs==0?0:mean[i]/inputs;}
        double sd(int i){return inputs==0?0:Math.sqrt(Math.max(0,square[i]/inputs-mean(i)*mean(i)));}
        double fraction(int a){return scheduled==0?0:a/(double)scheduled;}
        double skill(){return zero>0?1-abs/zero:Double.NaN;}
        boolean enough(){return n>=MIN_PAIRS&&blocks.size()>=MIN_BLOCKS&&fraction(n)>=.5;}
        JSONObject json()throws JSONException{return new JSONObject().put("scheduled",scheduled).put("inputs",inputs).put("issued",issued).put("scored",n).put("blocks",blocks.size()).put("input_coverage",scheduled==0?JSONObject.NULL:fraction(inputs)).put("issued_coverage",scheduled==0?JSONObject.NULL:fraction(issued)).put("scored_coverage",scheduled==0?JSONObject.NULL:fraction(n))
            .put("mae",n==0?JSONObject.NULL:abs/n).put("zero_mae",n==0?JSONObject.NULL:zero/n).put("skill",number(skill())).put("coverage",n==0?JSONObject.NULL:covered/(double)n).put("mean_width",n==0?JSONObject.NULL:width/n).put("mean_absolute_target",n==0?JSONObject.NULL:actualAbs/n).put("ewma_paired_gain",n==0?JSONObject.NULL:ewma).put("enough",enough());}
    }
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    public static JSONObject evaluate(List<Row> rows,int h,long split,long now)throws JSONException{
        if(h<1||h>5||split<=0||now<split||rows.size()>4096)throw new IllegalArgumentException("Drift bounds");
        Acc a=new Acc(),b=new Acc();long last=0;
        for(Row r:rows){if(r.origin<=last||r.origin>now||last>0&&r.origin-last<h*MIN)throw new IllegalArgumentException("Overlap or unordered drift rows");last=r.origin;(r.origin<split?a:b).add(r,h,now);}
        JSONArray warnings=new JSONArray(),shifts=new JSONArray();boolean input=false;
        if(a.scheduled>=MIN_PAIRS&&b.scheduled>=MIN_PAIRS){
            if(a.fraction(a.inputs)-b.fraction(b.inputs)>=.2){warnings.put("INPUT_MISSINGNESS");input=true;}
            if(a.fraction(a.issued)-b.fraction(b.issued)>=.2)warnings.put("ISSUANCE_DROP");
            if(a.inputs>=MIN_PAIRS&&b.inputs>=MIN_PAIRS)for(int i=0;i<3;i++){double z=Math.abs(b.mean(i)-a.mean(i))/Math.max(1,a.sd(i));shifts.put(z);if(z>=2){warnings.put("FEATURE_SHIFT_"+i);input=true;}}
        }
        if(a.enough()&&b.enough()){
            if(Double.isFinite(a.skill())&&Double.isFinite(b.skill())&&a.skill()-b.skill()>=.15&&b.skill()<0&&b.ewma<0)warnings.put("PAIRED_SKILL_WARNING");
            if(Math.abs(b.covered/(double)b.n-.8)>.15&&Math.abs(b.covered/(double)b.n-.8)>Math.abs(a.covered/(double)a.n-.8))warnings.put("INTERVAL_COVERAGE_WARNING");
            if(b.actualAbs/b.n>2*Math.max(1,a.actualAbs/a.n))warnings.put("TARGET_SCALE_WARNING");
        }
        return new JSONObject().put("version",VERSION).put("reference",a.json()).put("recent",b.json()).put("feature_mean_shift_z",shifts).put("warnings",warnings).put("state",warnings.length()>0?"REVIEW_REQUIRED":a.enough()&&b.enough()?"NO_WARNING":"INSUFFICIENT_EVIDENCE").put("input_warning",input)
            .put("min_pairs_each",MIN_PAIRS).put("min_blocks_each",MIN_BLOCKS).put("block_hours",6).put("alpha_ewma",.05).put("calibrated",false).put("promotion_allowed",false).put("limits","Conditional observed blocks; warning not proof. Raw intervals not certified. No inferred regime or missing feature values.");
    }
}
