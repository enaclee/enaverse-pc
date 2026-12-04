package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Frozen chronological holdout screen; forecasts are research-only and are not calibrated trading probabilities. */
public final class Forecast {
    public static final int H=5;
    private static class Sample{long t;int key;double[] path;Sample(long t,int k,double[] p){this.t=t;key=k;path=p;}}
    public static final class Result {
        public final String state;public final int train,test,matched,regimeTrain,regimeTest;public final long origin;public final double mae,zeroMae,baseMae,up,down,touchSupport,touchResistance;public final double[] median,low,high;
        Result(String s,int tr,int te,int m,long o,double e,double z,double b,double up,double down,double ts,double trr,double[] med,double[] lo,double[] hi){this(s,tr,te,m,o,e,z,b,up,down,ts,trr,med,lo,hi,-1,-1);}
        Result(String s,int tr,int te,int m,long o,double e,double z,double b,double up,double down,double ts,double trr,double[] med,double[] lo,double[] hi,int rt,int re){state=s;train=tr;test=te;matched=m;regimeTrain=rt;regimeTest=re;origin=o;mae=e;zeroMae=z;baseMae=b;this.up=up;this.down=down;touchSupport=ts;touchResistance=trr;median=med;low=lo;high=hi;}
        private TrainingMembership membership;
        public TrainingMembership membership(){return membership;}
        private Result withMembership(TrainingMembership m){membership=m;return this;}
        public boolean available(){return median!=null;}
        public Result withheld(String reason){return new Result(reason,train,test,matched,origin,mae,zeroMae,baseMae,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,regimeTrain,regimeTest).withMembership(membership);}
    }
    private static Result none(String s,int tr,int te,int m,double e,double z,double b){return new Result(s,tr,te,m,0,e,z,b,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null);}
    private static List<Long> origins(List<Sample> samples){List<Long> out=new ArrayList<>(samples.size());for(Sample x:samples)out.add(x.t);return out;}
    private static TrainingMembership membership(List<Sample> train,List<Sample> test,List<Sample> fit,List<Sample> scored){return TrainingMembership.create(origins(train),origins(test),origins(fit),origins(scored),Collections.emptyList());}
    private static double quantile(double[] a,double q){Arrays.sort(a);double i=q*(a.length-1);int l=(int)i;return a[l]+(a[Math.min(l+1,a.length-1)]-a[l])*(i-l);}
    private static double terminal(List<Sample> a){double[] v=new double[a.size()];for(int i=0;i<v.length;i++)v[i]=a.get(i).path[H-1];return quantile(v,.5);}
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
        int key=cache.bucket(m,end);if(key<0)return none("MISSING_ALIGNED_CONTEXT",0,0,0,Double.NaN,Double.NaN,Double.NaN);
        ArrayList<Sample> all=new ArrayList<>();
        long first=Math.max(h.firstKey()+3*MIN,end-4000*MIN);
        // Fixed UTC grid; forward windows never overlap. No future-derived features.
        for(long t=first+(H*MIN-first%(H*MIN))%(H*MIN);t+H*MIN<=end;t+=H*MIN){
            if(gate!=null&&(!gate.features(t)||!gate.labels(t)))continue;
            int k=cache.bucket(m,t);if(k<0)continue;
            double[] p=new double[H];boolean ok=true;for(int j=1;j<=H;j++){Bar a=h.get(t),b=h.get(t+j*MIN);if(a==null||b==null){ok=false;break;}p[j-1]=bps(b.c,a.c);}
            if(ok)all.add(new Sample(t,k,p));
        }
        if(all.size()<120)return none("INSUFFICIENT_HISTORY",all.size(),0,0,Double.NaN,Double.NaN,Double.NaN);
        long cut=all.get((int)(all.size()*.7)).t;
        ArrayList<Sample> train=new ArrayList<>(),test=new ArrayList<>();
        for(Sample s:all){if(s.t+H*MIN<cut){if(gate==null||gate.fit(s.t,cut))train.add(s);}else if(s.t>=cut+H*MIN)test.add(s);}
        if(train.size()<70||test.size()<30)return none("INSUFFICIENT_HOLDOUT",train.size(),test.size(),0,Double.NaN,Double.NaN,Double.NaN).withMembership(membership(train,test,Collections.emptyList(),Collections.emptyList()));
        Map<Integer,Double> med=new HashMap<>();for(int k=0;k<8;k++){List<Sample> g=group(train,k);if(g.size()>=12)med.put(k,terminal(g));}
        double base=terminal(train),err=0,zero=0,be=0,ke=0,kz=0,kb=0;int n=0,kn=0;
        List<Sample> scored=new ArrayList<>();for(Sample s:test){Double pred=med.get(s.key);if(pred==null)continue;scored.add(s);double y=s.path[H-1];n++;err+=Math.abs(y-pred);zero+=Math.abs(y);be+=Math.abs(y-base);if(s.key==key){kn++;ke+=Math.abs(y-pred);kz+=Math.abs(y);kb+=Math.abs(y-base);}}
        List<Sample> g=group(train,key);int regimeTest=group(test,key).size();TrainingMembership membership=membership(train,test,g,scored);
        if(n<25||n<.6*test.size()||g.size()<12)return new Result(g.size()<12?"INSUFFICIENT_REGIME_TRAIN":"INSUFFICIENT_MATCHES",train.size(),test.size(),n,0,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,g.size(),regimeTest).withMembership(membership);
        err/=n;zero/=n;be/=n;
        if(zero<=0||be<=0||err>=.95*Math.min(zero,be))return new Result("BASELINE_NOT_BEATEN",train.size(),test.size(),n,0,err,zero,be,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,g.size(),regimeTest).withMembership(membership);
        if(kn<12||kz<=0||kb<=0||ke>=.95*Math.min(kz,kb))return new Result("CURRENT_REGIME_NOT_VALIDATED",train.size(),test.size(),n,0,err,zero,be,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,g.size(),regimeTest).withMembership(membership);
        double[] mid=new double[H],lo=new double[H],hi=new double[H];double origin=h.lastEntry().getValue().c;int up=0,down=0,ts=0,tr=0;
        for(Sample s:g){if(s.path[H-1]>0)up++;if(s.path[H-1]<0)down++;boolean a=false,b=false;for(double v:s.path){double price=origin*Math.exp(v/10000);if(levels!=null){a|=Double.isFinite(levels.support)&&price<=levels.support;b|=Double.isFinite(levels.resistance)&&price>=levels.resistance;}}if(a)ts++;if(b)tr++;}
        for(int j=0;j<H;j++){double[] v=new double[g.size()];for(int i=0;i<v.length;i++)v[i]=g.get(i).path[j];mid[j]=origin*Math.exp(quantile(v.clone(),.5)/10000);lo[j]=origin*Math.exp(quantile(v.clone(),.1)/10000);hi[j]=origin*Math.exp(quantile(v,.9)/10000);}
        return new Result("SHADOW_HISTORICAL_SCREEN",train.size(),test.size(),n,end+MIN,err,zero,be,up/(double)g.size(),down/(double)g.size(),levels!=null&&Double.isFinite(levels.support)?ts/(double)g.size():Double.NaN,levels!=null&&Double.isFinite(levels.resistance)?tr/(double)g.size():Double.NaN,mid,lo,hi,g.size(),regimeTest).withMembership(membership);
    }
}
