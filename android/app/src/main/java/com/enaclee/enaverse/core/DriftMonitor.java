package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Fixed block design, paired errors and input monitoring. Alerts are descriptive, not proof.
 * No 30-observation promotion rules. Missing slots stay in denominators. */
public final class DriftMonitor{
    public static final String VERSION="drift-block-ewma-v2";
    public static final int MIN_PAIRS=100,MIN_BLOCKS=20;
    public static final long BLOCK=6*60*MIN;
    private DriftMonitor(){}
    public static final class Row{
        public final long origin,known;public final double[] features;public final double actual,lo,mid,hi;public final boolean issued,inputObserved;public final String regime;
        public Row(long o,long known,double[] f,boolean issued,double actual,double lo,double mid,double hi){
            this(o,known,f,issued,actual,lo,mid,hi,true,null);
        }
        public Row(long o,long known,double[] f,boolean issued,double actual,double lo,double mid,double hi,boolean observed,String regime){
            if(o<=0||o%MIN!=0||known<0||f!=null&&f.length!=3)throw new IllegalArgumentException("Drift row");origin=o;this.known=known;features=f==null?null:f.clone();this.issued=issued;this.actual=actual;this.lo=lo;this.mid=mid;this.hi=hi;inputObserved=observed;this.regime=regime;
        }
    }
    private static final class Acc{
        int scheduled,inputs,inputObserved,issued,n,covered,regimeN;final Map<String,Integer> regimes=new TreeMap<>();double abs,zero,ewma,actualAbs,width;double[] mean=new double[3],square=new double[3];Map<Long,double[]> blocks=new TreeMap<>();
        void add(Row r,int h,long asOf){
            scheduled++;if(r.inputObserved)inputObserved++;if(r.regime!=null&&!"UNKNOWN".equals(r.regime)){regimeN++;regimes.put(r.regime,regimes.getOrDefault(r.regime,0)+1);}if(r.inputObserved&&r.features!=null){boolean ok=true;for(double v:r.features)ok&=ModelAdapter.bounded(v);if(ok){inputs++;for(int i=0;i<3;i++){double x=r.features[i];mean[i]+=x;square[i]+=x*x;}}}
            if(!r.issued)return;issued++;
            if(r.known<r.origin+h*MIN||r.known>asOf||!ModelAdapter.bounded(r.actual)||!ForecastDecisionGate.quantiles(new double[]{r.lo,r.mid,r.hi}))return;
            double e=Math.abs(r.actual-r.mid),b=Math.abs(r.actual),d=b-e;n++;abs+=e;zero+=b;actualAbs+=Math.abs(r.actual);width+=r.hi-r.lo;if(r.actual>=r.lo&&r.actual<=r.hi)covered++;
            ewma=n==1?d:.05*d+.95*ewma;
            double[] v=blocks.computeIfAbsent(r.origin/BLOCK,k->new double[2]);v[0]++;v[1]+=d;
        }
        double mean(int i){return inputs==0?0:mean[i]/inputs;}
        double sd(int i){return inputs==0?0:Math.sqrt(Math.max(0,square[i]/inputs-mean(i)*mean(i)));}
        double fraction(int a){return scheduled==0?0:a/(double)scheduled;}
        double missing(){return inputObserved==0?Double.NaN:1-inputs/(double)inputObserved;}
        double skill(){return zero>0?1-abs/zero:Double.NaN;}
        boolean enough(){return n>=MIN_PAIRS&&blocks.size()>=MIN_BLOCKS&&fraction(n)>=.5;}
        JSONObject json()throws JSONException{return new JSONObject().put("scheduled",scheduled).put("inputs",inputs).put("input_observed",inputObserved).put("observed_missing_rate",number(missing())).put("regime_observed",regimeN).put("regimes",new JSONObject(regimes)).put("issued",issued).put("scored",n).put("blocks",blocks.size()).put("input_coverage",inputObserved==0?JSONObject.NULL:inputs/(double)inputObserved).put("issued_coverage",scheduled==0?JSONObject.NULL:fraction(issued)).put("scored_coverage",scheduled==0?JSONObject.NULL:fraction(n))
            .put("mae",n==0?JSONObject.NULL:abs/n).put("zero_mae",n==0?JSONObject.NULL:zero/n).put("skill",number(skill())).put("coverage",n==0?JSONObject.NULL:covered/(double)n).put("mean_width",n==0?JSONObject.NULL:width/n).put("mean_absolute_target",n==0?JSONObject.NULL:actualAbs/n).put("ewma_paired_gain",n==0?JSONObject.NULL:ewma).put("enough",enough());}
    }
    private static double draw(List<double[]> blocks,Random rng){
        double sum=0,n=0;for(int i=0;i<blocks.size();i++){double[] b=blocks.get(rng.nextInt(blocks.size()));n+=b[0];sum+=b[1];}return sum/n;
    }
    private static double[] changeInterval(Acc a,Acc b){
        if(!a.enough()||!b.enough())return new double[]{Double.NaN,Double.NaN};
        List<double[]> x=new ArrayList<>(a.blocks.values()),y=new ArrayList<>(b.blocks.values());double[] d=new double[2000];Random r=new Random(12210);
        for(int i=0;i<d.length;i++){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Drift interrupted");d[i]=draw(y,r)-draw(x,r);}
        Arrays.sort(d);return new double[]{d[49],d[1950]};
    }
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    public static JSONObject evaluate(List<Row> rows,int h,long split,long now)throws JSONException{
        if(h<1||h>5||split<=0||now<split||rows.size()>4096)throw new IllegalArgumentException("Drift bounds");
        Acc a=new Acc(),b=new Acc();long last=0;
        for(Row r:rows){if(r.origin<=last||r.origin>now||last>0&&r.origin-last<h*MIN)throw new IllegalArgumentException("Overlap or unordered drift rows");last=r.origin;(r.origin<split?a:b).add(r,h,now);}
        JSONArray warnings=new JSONArray(),shifts=new JSONArray();boolean input=false;
        if(a.scheduled>=MIN_PAIRS&&b.scheduled>=MIN_PAIRS){
            if(a.inputObserved>=MIN_PAIRS&&b.inputObserved>=MIN_PAIRS&&b.missing()-a.missing()>=.2){warnings.put("INPUT_MISSINGNESS");input=true;}
            if(a.fraction(a.issued)-b.fraction(b.issued)>=.2)warnings.put("ISSUANCE_DROP");
            if(a.inputs>=MIN_PAIRS&&b.inputs>=MIN_PAIRS)for(int i=0;i<3;i++){double z=Math.abs(b.mean(i)-a.mean(i))/Math.max(1,a.sd(i));shifts.put(z);if(z>=2){warnings.put("FEATURE_SHIFT_"+i);input=true;}}
        }
        double[] ci=changeInterval(a,b);
        if(a.regimeN>=MIN_PAIRS&&b.regimeN>=MIN_PAIRS){Set<String> keys=new HashSet<>(a.regimes.keySet());keys.addAll(b.regimes.keySet());double tv=0;for(String k:keys)tv+=Math.abs(a.regimes.getOrDefault(k,0)/(double)a.regimeN-b.regimes.getOrDefault(k,0)/(double)b.regimeN);if(tv/2>=.3)warnings.put("REGIME_MIX_WARNING");}
        if(a.enough()&&b.enough()){
            if(Double.isFinite(a.skill())&&Double.isFinite(b.skill())&&a.skill()-b.skill()>=.15&&b.skill()<0&&b.ewma<0)warnings.put(Double.isFinite(ci[1])&&ci[1]<0?"PAIRED_SKILL_WARNING":"SKILL_WATCH_UNCERTAIN");
            if(Math.abs(b.covered/(double)b.n-.8)>.15&&Math.abs(b.covered/(double)b.n-.8)>Math.abs(a.covered/(double)a.n-.8))warnings.put("INTERVAL_COVERAGE_WARNING");
            if(b.actualAbs/b.n>2*Math.max(1,a.actualAbs/a.n))warnings.put("TARGET_SCALE_WARNING");
        }
        return new JSONObject().put("version",VERSION).put("reference",a.json()).put("recent",b.json()).put("feature_mean_shift_z",shifts).put("gain_change_block_ci",new JSONArray().put(number(ci[0])).put(number(ci[1]))).put("warnings",warnings).put("state",warnings.length()>0?"REVIEW_REQUIRED":a.enough()&&b.enough()?"NO_WARNING":"INSUFFICIENT_EVIDENCE").put("input_warning",input)
            .put("min_pairs_each",MIN_PAIRS).put("min_blocks_each",MIN_BLOCKS).put("block_hours",6).put("alpha_ewma",.05).put("calibrated",false).put("promotion_allowed",false).put("limits","Conditional observed blocks; warning not proof. Nominal 95% block resampling sensitivity of recent minus reference paired gain, not proof; blocks may remain dependent. Intervals not certified. Regime mix only from observed state; missing telemetry is not measured missingness.");
    }
}
