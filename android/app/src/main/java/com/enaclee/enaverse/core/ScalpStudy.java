package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Fixed-method nearest historical paths. The holdout is not used to fit neighbors.
 * Research scenarios, not a journaled forecast or trading signal. */
public final class ScalpStudy {
    public static final int H=5,K=32,MAX_BARS=20160;
    private static final class Sample{
        final long t;final double[] f,path;final double scale;
        Sample(long t,double[] f,double scale,double[] path){this.t=t;this.f=f;this.scale=scale;this.path=path;}
    }
    /** Separate historical screen per horizon on the same chronological holdout.
     * Not independent prospective validation, not calibrated direction probability. */
    public static final class HorizonScore{
        public final int minutes,n,directionalN;
        public final double mae,zeroMae,baseMae,coverage,directionalAgreement;
        public final boolean passed;
        HorizonScore(int h,int n,double err,double zero,double base,int hits,int directions,int correct){
            minutes=h;this.n=n;directionalN=directions;mae=err/n;zeroMae=zero/n;baseMae=base/n;coverage=hits/(double)n;
            directionalAgreement=directions>0?correct/(double)directions:Double.NaN;
            passed=n>=60&&Double.isFinite(mae)&&zeroMae>0&&baseMae>0&&mae<.95*Math.min(zeroMae,baseMae)&&coverage>=.65&&coverage<=.95;
        }
        public String report(){
            return String.format(Locale.ROOT,"+%dm n=%d MAE=%.5f zero=%.5f trainMedian=%.5f coverage=%.5f directionN=%d directionAgreement=%.5f screen=%s",minutes,n,mae,zeroMae,baseMae,coverage,directionalN,directionalAgreement,passed?"PASS":"FAIL");
        }
    }
    public static final class Result{
        public final String state;public final long origin;public final double anchor,mae,zeroMae,baseMae,coverage,up,down;
        public final int train,test,neighbors;public final boolean peer,passed;
        public final double[][] paths;public final double[] low,median,high;public final ScalpStructure.Result structure;
        Result(String s,long origin,double anchor,int train,int test,int neighbors,boolean peer,boolean passed,double mae,double zero,double base,double coverage,double up,double down,double[][] paths,double[] low,double[] mid,double[] high,ScalpStructure.Result structure){
            state=s;this.origin=origin;this.anchor=anchor;this.train=train;this.test=test;this.neighbors=neighbors;this.peer=peer;this.passed=passed;this.mae=mae;zeroMae=zero;baseMae=base;this.coverage=coverage;this.up=up;this.down=down;this.paths=paths;this.low=low;median=mid;this.high=high;this.structure=structure;
        }
        private List<HorizonScore> horizonScores=Collections.emptyList();
        public List<HorizonScore> horizonScores(){return horizonScores;}
        public boolean historicalPathPassed(){if(horizonScores.size()!=H)return false;for(HorizonScore score:horizonScores)if(!score.passed)return false;return true;}
        public String horizonReport(){StringBuilder b=new StringBuilder("historical-shared-holdout-v1; log bps; not prospective validation");for(HorizonScore score:horizonScores)b.append('\n').append(score.report());return b.toString();}
        private Result withHorizonScores(List<HorizonScore> scores){horizonScores=Collections.unmodifiableList(new ArrayList<>(scores));return this;}
        private TrainingMembership membership;
        public TrainingMembership membership(){return membership;}
        private Result withMembership(TrainingMembership m){membership=m;return this;}
        public boolean available(){return paths!=null;}
    }
    private static Result none(String s,long t,int tr,int te,boolean peer,ScalpStructure.Result structure){return new Result(s,t,Double.NaN,tr,te,0,peer,false,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,null,null,null,null,structure);}
    private static List<Long> origins(List<Sample> samples){List<Long> out=new ArrayList<>(samples.size());for(Sample x:samples)out.add(x.t);return out;}
    private static TrainingMembership membership(List<Sample> train,List<Sample> test,List<Sample> fit,List<Sample> scored,List<Sample> neighbors){return TrainingMembership.create(origins(train),origins(test),origins(fit),origins(scored),origins(neighbors));}
    private static double clip(double x){return Math.max(-6,Math.min(6,x));}
    private static Sample sample(NavigableMap<Long,Bar> a,NavigableMap<Long,Bar> b,long t,boolean peer,boolean label){
        Bar last=a.get(t),prev=a.get(t-20*MIN);if(last==null||prev==null)return null;
        double high=0,low=Double.POSITIVE_INFINITY,tr=0,vol=0;
        for(int j=19;j>=0;j--){Bar x=a.get(t-j*MIN);if(x==null)return null;high=Math.max(high,x.h);low=Math.min(low,x.l);tr+=Math.max(x.h-x.l,Math.max(Math.abs(x.h-prev.c),Math.abs(x.l-prev.c)));if(j>0)vol+=x.v;prev=x;}
        double scale=tr/20/last.c*10000;if(!Double.isFinite(scale)||scale<.05||high<=low)return null;
        double r3=CrossMarket.ret(a,t,3),r10=CrossMarket.ret(a,t,10);
        if(!Double.isFinite(r3)||!Double.isFinite(r10))return null;
        double rel=vol>0?Math.log1p(last.v/(vol/19)):0;
        double[] f={clip(r3/scale),clip(r10/(scale*2)),(last.c-low)/(high-low)*2-1,clip(rel),clip(Math.log(scale))};
        if(peer){double p=CrossMarket.ret(b,t,3);if(!Double.isFinite(p))return null;f=Arrays.copyOf(f,6);f[5]=clip((r3-p)/scale);}
        double[] path=null;if(label){path=new double[H];for(int j=1;j<=H;j++){Bar x=a.get(t+j*MIN);if(x==null)return null;path[j-1]=bps(x.c,last.c)/scale;}}
        return new Sample(t,f,scale,path);
    }
    private static double[] matrix(List<Sample> samples,int d){double[] v=new double[samples.size()*d];for(int i=0;i<samples.size();i++)System.arraycopy(samples.get(i).f,0,v,i*d,d);return v;}
    private static List<Sample> matched(List<Sample> train,int[] indices,int row){List<Sample> out=new ArrayList<>(K);for(int j=0;j<K;j++)out.add(train.get(indices[row*K+j]));return out;}
    private static double quantile(double[] a,double q){Arrays.sort(a);double pos=q*(a.length-1);int i=(int)pos;return a[i]+(a[Math.min(i+1,a.length-1)]-a[i])*(pos-i);}
    private static double[] column(List<Sample> a,int h){double[] v=new double[a.size()];for(int i=0;i<a.size();i++)v[i]=a.get(i).path[h];return v;}
    public static Result compute(NavigableMap<Long,Bar> own,NavigableMap<Long,Bar> peer,long now){
        return compute(own,peer,now,null);
    }
    static Result compute(NavigableMap<Long,Bar> own,NavigableMap<Long,Bar> peer,long now,HistoricalSampleGate gate){
        ScalpStructure.Result structure=ScalpStructure.compute(own.headMap(now-MIN,true));
        if(gate!=null&&(own.isEmpty()||!gate.current(own.lastKey())))
            return none("MISSING_CONTEXT",now/MIN*MIN,0,0,false,structure);
        if(own.isEmpty())return none("NO_HISTORY",0,0,0,false,structure);
        long end=own.lastKey(),origin=end+MIN;
        if(origin>now||now-origin>120000)return none("STALE_HISTORY",origin,0,0,false,structure);
        boolean usePeer=Double.isFinite(CrossMarket.ret(peer,end,3));
        Sample query=sample(own,peer,end,usePeer,false);if(query==null)return none("MISSING_CONTEXT",origin,0,0,usePeer,structure);
        List<Sample> all=new ArrayList<>();long first=Math.max(own.firstKey()+20*MIN,end-MAX_BARS*MIN);
        long grid=H*MIN;
        for(long t=first+(grid-first%grid)%grid;t+H*MIN<=end;t+=grid){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();if(gate!=null&&(!gate.features(t)||!gate.labels(t)))continue;Sample s=sample(own,peer,t,usePeer,true);if(s!=null)all.add(s);}
        if(all.size()<160)return none("INSUFFICIENT_HISTORY",origin,all.size(),0,usePeer,structure);
        long cut=all.get((int)(all.size()*.7)).t;
        List<Sample> train=new ArrayList<>(),test=new ArrayList<>();
        for(Sample s:all){if(s.t+H*MIN<cut){if(gate==null||gate.fit(s.t,cut))train.add(s);}else if(s.t>=cut+H*MIN)test.add(s);}
        if(train.size()<100||test.size()<40)return none("INSUFFICIENT_HOLDOUT",origin,train.size(),test.size(),usePeer,structure).withMembership(membership(train,test,Collections.emptyList(),Collections.emptyList(),Collections.emptyList()));
        // Bound mobile validation cost; last 180 chronological, nonoverlapping holdout examples.
        test=new ArrayList<>(test.subList(Math.max(0,test.size()-180),test.size()));
        double[] baseline=new double[H],errors=new double[H],zeros=new double[H],bases=new double[H];
        int[] hits=new int[H],directions=new int[H],correct=new int[H];
        for(int h=0;h<H;h++)baseline[h]=quantile(column(train,h),.5);
        int d=query.f.length;List<Sample> queries=new ArrayList<>(test);queries.add(query);
        int[] matches=NativeKnn.batch(matrix(train,d),matrix(queries,d),d,K);
        for(int i=0;i<test.size();i++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            Sample q=test.get(i);List<Sample> neighbors=matched(train,matches,i);
            for(int h=0;h<H;h++){
                double[] col=column(neighbors,h);double m=quantile(col,.5),l=quantile(col,.1),u=quantile(col,.9),actual=q.path[h];
                errors[h]+=Math.abs(actual-m)*q.scale;zeros[h]+=Math.abs(actual)*q.scale;bases[h]+=Math.abs(actual-baseline[h])*q.scale;if(actual>=l&&actual<=u)hits[h]++;
                if(actual!=0){directions[h]++;if(Math.signum(actual)==Math.signum(m))correct[h]++;}
            }
        }
        int count=test.size();List<HorizonScore> scores=new ArrayList<>(H);
        for(int h=0;h<H;h++)scores.add(new HorizonScore(h+1,count,errors[h],zeros[h],bases[h],hits[h],directions[h],correct[h]));
        // Preserve the established +5m fields for legacy research consumers; full path admission is separate.
        HorizonScore lastScore=scores.get(H-1);double err=lastScore.mae,zero=lastScore.zeroMae,base=lastScore.baseMae,cover=lastScore.coverage;boolean passed=lastScore.passed;
        List<Sample> n=matched(train,matches,test.size());TrainingMembership membership=membership(train,test,train,test,n);double anchor=own.get(end).c;double[][] paths=new double[n.size()][H];double[] low=new double[H],mid=new double[H],high=new double[H];int up=0,down=0;
        for(int i=0;i<n.size();i++){Sample s=n.get(i);for(int j=0;j<H;j++){paths[i][j]=anchor*Math.exp(s.path[j]*query.scale/10000);if(!positive(paths[i][j]))return none("NUMERIC_RANGE",origin,train.size(),count,usePeer,structure).withMembership(membership);}if(paths[i][H-1]>anchor)up++;else if(paths[i][H-1]<anchor)down++;}
        for(int j=0;j<H;j++){double[] col=column(n,j);low[j]=anchor*Math.exp(quantile(col,.1)*query.scale/10000);mid[j]=anchor*Math.exp(quantile(col,.5)*query.scale/10000);high[j]=anchor*Math.exp(quantile(col,.9)*query.scale/10000);}
        return new Result(passed?"HISTORICAL_SCREEN_PASSED":"HISTORICAL_REFERENCE_ONLY",origin,anchor,train.size(),count,n.size(),usePeer,passed,err,zero,base,cover,up/(double)n.size(),down/(double)n.size(),paths,low,mid,high,structure).withMembership(membership).withHorizonScores(scores);
    }
}
