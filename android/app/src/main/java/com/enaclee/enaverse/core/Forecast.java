package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Frozen chronological holdout screen; forecasts are research-only and are not calibrated trading probabilities. */
public final class Forecast {
    public static final int H=5;
    private static class Sample{long t;int key;double[] path;Sample(long t,int k,double[] p){this.t=t;key=k;path=p;}}
    /** All five comparisons use the same frozen examples, with separate
     * per-horizon persistence and unconditional training-median losses. */
    public static final class HorizonScore {
        public final int minutes,n,regimeN;
        public final double mae,zeroMae,baseMae,regimeMae,regimeZeroMae,regimeBaseMae;
        public final boolean baselinePassed,regimePassed,passed;

        private HorizonScore(int h,Loss all,Loss regime){
            minutes=h+1;n=all.n;regimeN=regime.n;
            mae=all.error[h]/n;zeroMae=all.zero[h]/n;baseMae=all.base[h]/n;
            regimeMae=regime.error[h]/regimeN;regimeZeroMae=regime.zero[h]/regimeN;regimeBaseMae=regime.base[h]/regimeN;
            baselinePassed=n>=25&&beats(mae,zeroMae,baseMae);
            regimePassed=regimeN>=12&&beats(regimeMae,regimeZeroMae,regimeBaseMae);
            passed=baselinePassed&&regimePassed;
        }
        private static boolean beats(double error,double zero,double base){
            return Double.isFinite(error)&&Double.isFinite(zero)&&Double.isFinite(base)
                &&zero>0&&base>0&&error<.95*Math.min(zero,base);
        }
    }
    private static final class Loss {
        int n;
        final double[] error=new double[H],zero=new double[H],base=new double[H];
        void add(double[] actual,double[] prediction,double[] unconditional){
            n++;
            for(int j=0;j<H;j++){
                error[j]+=Math.abs(actual[j]-prediction[j]);
                zero[j]+=Math.abs(actual[j]);
                base[j]+=Math.abs(actual[j]-unconditional[j]);
            }
        }
    }
    public static final class Result {
        public final String state;public final int train,test,matched,regimeTrain,regimeTest;public final long origin;public final double mae,zeroMae,baseMae,up,down,touchSupport,touchResistance;public final double[] median,low,high;
        Result(String s,int tr,int te,int m,long o,double e,double z,double b,double up,double down,double ts,double trr,double[] med,double[] lo,double[] hi){this(s,tr,te,m,o,e,z,b,up,down,ts,trr,med,lo,hi,-1,-1);}
        Result(String s,int tr,int te,int m,long o,double e,double z,double b,double up,double down,double ts,double trr,double[] med,double[] lo,double[] hi,int rt,int re){state=s;train=tr;test=te;matched=m;regimeTrain=rt;regimeTest=re;origin=o;mae=e;zeroMae=z;baseMae=b;this.up=up;this.down=down;touchSupport=ts;touchResistance=trr;median=med;low=lo;high=hi;}
        private List<HorizonScore> horizons=Collections.emptyList();
        public List<HorizonScore> horizonScores(){return horizons;}
        public boolean historicalPathPassed(){
            if(horizons.size()!=H)return false;
            for(HorizonScore score:horizons)if(!score.passed)return false;
            return true;
        }
        private Result withScores(List<HorizonScore> scores){
            horizons=Collections.unmodifiableList(new ArrayList<>(scores));return this;
        }
        private TrainingMembership membership;
        public TrainingMembership membership(){return membership;}
        private Result withMembership(TrainingMembership m){membership=m;return this;}
        public boolean available(){return median!=null;}
        public Result withheld(String reason){return new Result(reason,train,test,matched,origin,mae,zeroMae,baseMae,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,regimeTrain,regimeTest).withMembership(membership).withScores(horizons);}
    }
    private static Result none(String s,int tr,int te,int m,double e,double z,double b){return new Result(s,tr,te,m,0,e,z,b,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null);}
    private static List<Long> origins(List<Sample> samples){List<Long> out=new ArrayList<>(samples.size());for(Sample x:samples)out.add(x.t);return out;}
    private static TrainingMembership membership(List<Sample> train,List<Sample> test,List<Sample> fit,List<Sample> scored){return TrainingMembership.create(origins(train),origins(test),origins(fit),origins(scored),Collections.emptyList());}
    private static double quantile(double[] a,double q){Arrays.sort(a);double i=q*(a.length-1);int l=(int)i;return a[l]+(a[Math.min(l+1,a.length-1)]-a[l])*(i-l);}
    private static double[] medians(List<Sample> a){
        double[] out=new double[H],v=new double[a.size()];
        for(int j=0;j<H;j++){
            for(int i=0;i<v.length;i++)v[i]=a.get(i).path[j];
            out[j]=quantile(v,.5);
        }
        return out;
    }
    private static List<Sample> group(List<Sample> a,int k){ArrayList<Sample> out=new ArrayList<>();for(Sample s:a)if(s.key==k)out.add(s);return out;}
    public static Result compute(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> hist,Market m,long now,Structure.Result levels){
        return compute(markets,hist,m,now,levels,new FeatureCache(markets,hist));
    }
    static Result compute(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> hist,Market m,long now,Structure.Result levels,FeatureCache cache){
        return compute(markets,hist,m,now,levels,cache,null);
    }
    static Result compute(Map<String,Market> markets,Map<String,NavigableMap<Long,Bar>> hist,Market m,long now,Structure.Result levels,FeatureCache cache,HistoricalSampleGate gate){
        NavigableMap<Long,Bar> h=hist.get(m.id);if(h==null||h.isEmpty())return none("NO_HISTORY",0,0,0,Double.NaN,Double.NaN,Double.NaN);
        long end=h.lastKey();if(now-end-MIN>120000||end+MIN>now)return none("STALE_HISTORY",0,0,0,Double.NaN,Double.NaN,Double.NaN);
        if(gate!=null&&!gate.current(end))return none("MISSING_ALIGNED_CONTEXT",0,0,0,Double.NaN,Double.NaN,Double.NaN);
        int key=cache.bucket(m,end);if(key<0)return none("MISSING_ALIGNED_CONTEXT",0,0,0,Double.NaN,Double.NaN,Double.NaN);
        ArrayList<Sample> all=new ArrayList<>();
        long first=Math.max(h.firstKey()+3*MIN,end-4000*MIN);
        // Fixed UTC grid; forward windows never overlap. No future-derived features.
        for(long t=first+(H*MIN-first%(H*MIN))%(H*MIN);t+H*MIN<=end;t+=H*MIN){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            if(gate!=null&&(!gate.features(t)||!gate.labels(t)))continue;
            int k=cache.bucket(m,t);if(k<0)continue;
            double[] p=new double[H];boolean ok=true;for(int j=1;j<=H;j++){Bar a=h.get(t),b=h.get(t+j*MIN);if(a==null||b==null){ok=false;break;}p[j-1]=bps(b.c,a.c);if(!Double.isFinite(p[j-1])){ok=false;break;}}
            if(ok)all.add(new Sample(t,k,p));
        }
        if(all.size()<120)return none("INSUFFICIENT_HISTORY",all.size(),0,0,Double.NaN,Double.NaN,Double.NaN);
        long cut=all.get((int)(all.size()*.7)).t;
        ArrayList<Sample> train=new ArrayList<>(),test=new ArrayList<>();
        for(Sample s:all){if(s.t+H*MIN<cut){if(gate==null||gate.fit(s.t,cut))train.add(s);}else if(s.t>=cut+H*MIN)test.add(s);}
        if(train.size()<70||test.size()<30)return none("INSUFFICIENT_HOLDOUT",train.size(),test.size(),0,Double.NaN,Double.NaN,Double.NaN).withMembership(membership(train,test,Collections.emptyList(),Collections.emptyList()));
        Map<Integer,double[]> med=new HashMap<>();
        for(int k=0;k<8;k++){
            List<Sample> members=group(train,k);
            if(members.size()>=12)med.put(k,medians(members));
        }
        double[] baseline=medians(train);
        Loss global=new Loss(),regime=new Loss();
        List<Sample> scored=new ArrayList<>();
        for(Sample sample:test){
            double[] prediction=med.get(sample.key);
            if(prediction==null)continue;
            scored.add(sample);
            global.add(sample.path,prediction,baseline);
            if(sample.key==key)regime.add(sample.path,prediction,baseline);
        }
        List<Sample> g=group(train,key);
        int regimeTest=group(test,key).size(),n=global.n;
        TrainingMembership membership=membership(train,test,g,scored);
        if(n<25||n<.6*test.size()||g.size()<12)return new Result(g.size()<12?"INSUFFICIENT_REGIME_TRAIN":"INSUFFICIENT_MATCHES",train.size(),test.size(),n,0,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,g.size(),regimeTest).withMembership(membership);
        List<HorizonScore> scores=new ArrayList<>(H);
        boolean globalPassed=true,currentPassed=true;
        for(int j=0;j<H;j++){
            HorizonScore score=new HorizonScore(j,global,regime);
            scores.add(score);
            globalPassed&=score.baselinePassed;
            currentPassed&=score.regimePassed;
        }
        // Keep +5m fields for legacy readers. No partial paths enter the UI or journal.
        HorizonScore last=scores.get(H-1);
        double err=last.mae,zero=last.zeroMae,be=last.baseMae;
        if(!globalPassed||!currentPassed)
            return new Result(globalPassed?"CURRENT_REGIME_NOT_VALIDATED":"BASELINE_NOT_BEATEN",
                train.size(),test.size(),n,0,err,zero,be,Double.NaN,Double.NaN,Double.NaN,Double.NaN,
                null,null,null,g.size(),regimeTest).withMembership(membership).withScores(scores);
        double[] mid=new double[H],lo=new double[H],hi=new double[H];double origin=h.lastEntry().getValue().c;int up=0,down=0,ts=0,tr=0;
        for(Sample s:g){if(s.path[H-1]>0)up++;if(s.path[H-1]<0)down++;boolean a=false,b=false;for(double v:s.path){double price=origin*Math.exp(v/10000);if(levels!=null){a|=Double.isFinite(levels.support)&&price<=levels.support;b|=Double.isFinite(levels.resistance)&&price>=levels.resistance;}}if(a)ts++;if(b)tr++;}
        for(int j=0;j<H;j++){double[] v=new double[g.size()];for(int i=0;i<v.length;i++)v[i]=g.get(i).path[j];mid[j]=origin*Math.exp(med.get(key)[j]/10000);lo[j]=origin*Math.exp(quantile(v.clone(),.1)/10000);hi[j]=origin*Math.exp(quantile(v,.9)/10000);}
        for(int j=0;j<H;j++)if(!positive(lo[j])||!positive(mid[j])||!positive(hi[j]))
            return none("NUMERIC_RANGE",train.size(),test.size(),n,err,zero,be).withMembership(membership).withScores(scores);
        return new Result("SHADOW_HISTORICAL_SCREEN",train.size(),test.size(),n,end+MIN,err,zero,be,up/(double)g.size(),down/(double)g.size(),levels!=null&&Double.isFinite(levels.support)?ts/(double)g.size():Double.NaN,levels!=null&&Double.isFinite(levels.resistance)?tr/(double)g.size():Double.NaN,mid,lo,hi,g.size(),regimeTest).withMembership(membership).withScores(scores);
    }
}
