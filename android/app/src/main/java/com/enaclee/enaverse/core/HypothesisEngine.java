package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;
import com.enaclee.enaverse.core.CandidateGenerator.Template;

/** Deterministic bounded research worker. The outer window is not a sealed independent TEST.
 * Every registered template receives a result, including missing sources and negative evidence. */
public final class HypothesisEngine{
    public static final String VERSION="hypothesis-engine-v4";
    public static final int LOOKBACK=31,MAX_ORIGINS=768,MAX_TRAIN=2048,MIN_OUTER=100;
    private static final double LAMBDA=.1,REDUNDANT=.95;
    private HypothesisEngine(){}
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Hypothesis interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double a,double b){return (StrictMath.log(a)-StrictMath.log(b))*10000;}
    private static Object num(double x){return Double.isFinite(x)?x:JSONObject.NULL;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static JSONArray arr(double[] x)throws JSONException{JSONArray a=new JSONArray();for(double v:x)a.put(num(v));return a;}
    public static final class Input{
        public final ResearchDataset own;public final String hash,peerId,factorId,sourceHash;public final boolean basisCompatible;
        private final TreeMap<Long,ResearchDataset.Row> peer=new TreeMap<>(),factor=new TreeMap<>();
        private final TreeMap<Long,FlowResearch.Observation> flow=new TreeMap<>();
        private final JSONArray flowEvidence;private final boolean flowRequested;
        public Input(ResearchDataset own,String hash,String peerId,Collection<ResearchDataset.Row> peerRows,boolean basisCompatible,JSONArray evidence)throws JSONException{
            this(own,hash,peerId,peerRows,null,null,basisCompatible,evidence);
        }
        private Input(ResearchDataset own,String hash,String peerId,Collection<ResearchDataset.Row> peerRows,String factorId,Collection<ResearchDataset.Row> factorRows,boolean basisCompatible,JSONArray evidence)throws JSONException{
            if(own.lookback<LOOKBACK||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Hypothesis requires verified lookback >=31");
            this.own=own;this.hash=hash;this.peerId=peerId;this.factorId=factorId;this.basisCompatible=basisCompatible;
            if(peerRows!=null)for(ResearchDataset.Row r:peerRows){if(r.bar.t<own.start||r.bar.t>=own.validationEnd)continue;if(peer.put(r.bar.t,r)!=null)throw new IllegalArgumentException("Duplicate peer row");}
            if(factorRows!=null)for(ResearchDataset.Row r:factorRows){if(r.bar.t<own.start||r.bar.t>=own.validationEnd)continue;if(factor.put(r.bar.t,r)!=null)throw new IllegalArgumentException("Duplicate factor row");}
            if(peer.size()>ResearchDataset.MAX_MINUTES||factor.size()>ResearchDataset.MAX_MINUTES)throw new IllegalArgumentException("Peer/factor quota");
            flowRequested=evidence!=null;flowEvidence=evidence==null?new JSONArray():new JSONArray(evidence.toString());
            if(flowEvidence.length()>FlowAblationStudy.MAX_FLOW)throw new IllegalArgumentException("Flow quota");
            long prev=0;for(int i=0;i<flowEvidence.length();i++){
                JSONArray a=flowEvidence.getJSONArray(i);if(a.length()!=4)throw new IllegalArgumentException("Flow row shape");
                FlowResearch.Observation r=new FlowResearch.Observation(a.getLong(0),a.getLong(1),a.getDouble(2),a.getDouble(3));long base=FlowResearch.origin(r);
                if(base<0||r.minute<=prev||r.minute<own.start||r.minute>=own.validationEnd||r.availableAt>own.frozen||!Double.isFinite(r.buy+r.sell))throw new IllegalArgumentException("Flow evidence");
                prev=r.minute;long known=base+MIN;FlowResearch.Observation old=flow.get(known);if(old==null||old.minute<r.minute)flow.put(known,r);
            }
            sourceHash=RidgeReturnModel.sha(flowEvidence.toString());
        }
        public boolean hasFlow(){return flowRequested;}
        public static Input single(ResearchDataset d,String hash)throws JSONException{return new Input(d,hash,null,null,false,null);}
        public static Input multi(MultiMarketStudy.Dataset ds,String hash,int horizon)throws JSONException{
            Market a=ds.catalog.get(ds.selected);String id=Engine.researchPeer(a);Market b=ds.catalog.get(id);
            boolean compatible=b!=null&&a.symbol.equals(b.symbol)&&!a.category.equals(b.category)&&a.deliveryAt==0&&b.deliveryAt==0;
            ResearchDataset own=new ResearchDataset(ds.selected,ds.start,ds.end,ds.frozen,ds.trainEnd,ds.validationEnd,LOOKBACK,horizon,Math.max(horizon,MultiMarketStudy.EMBARGO),MultiMarketStudy.DELAY,ds.rows(ds.selected));
            String factor="BTC".equals(a.asset)?"spot:ETHUSDT":"spot:BTCUSDT";
            return new Input(own,hash,id,b==null?null:ds.rows(id),factor,ds.catalog.containsKey(factor)?ds.rows(factor):null,compatible,null);
        }
    }
    public static JSONObject protocol(Input in)throws JSONException{
        ResearchDataset d=in.own;
        return new JSONObject().put("version",VERSION).put("catalog_version",CandidateGenerator.VERSION).put("dataset_sha",in.hash).put("market",d.market).put("peer",in.peerId==null?JSONObject.NULL:in.peerId)
            .put("factor_proxy",in.factorId==null?JSONObject.NULL:in.factorId).put("factor_method","Peer/basis only: TRAIN linear projection of own return, candidate and label on latest closed factor return; same proxy and matched rows for all lags").put("flow_requested",in.hasFlow()).put("flow_sha",in.sourceHash).put("flow_rows",in.flowEvidence).put("basis_compatible",in.basisCompatible).put("horizon",d.horizon).put("start",d.start).put("train_end",d.trainEnd).put("validation_end",d.validationEnd).put("frozen",d.frozen)
            .put("lookback",d.lookback).put("delay_ms",d.decisionDelayMs).put("embargo",d.embargo).put("templates",CandidateGenerator.catalog()).put("lambda",LAMBDA).put("max_train",MAX_TRAIN).put("max_outer",MAX_ORIGINS)
            .put("minimum_train",100).put("minimum_outer",MIN_OUTER).put("minimum_blocks",6).put("redundancy_abs_r",REDUNDANT)
            .put("selection","fixed 13 trials, TRAIN-only variance/support/coefficient sign/redundancy; no outer selection, all trials retained")
            .put("comparison","same timestamps: persistence, TRAIN median, own-return or past-RMS one-feature ridge, augmented ridge; peer zero vs all lags on matched peer rows, one descriptive TRAIN-only lag choice, outer block stability")
            .put("statistics",ValidationStatistics.VERSION).put("multiplicity","13 registered templates; adjusted block diagnostics, no cross-run FDR or promotion")
            .put("acceptance","development evidence only; positive results require new nonoverlapping replication; no TEST, no arbitrary code or orders");
    }
    private static final class Frame{
        long o,latest;double anchor,base,vol,factor=Double.NaN;double[] f=new double[Template.values().length];String hash;
        Frame(){Arrays.fill(f,Double.NaN);}
    }
    private static RegimeDetector.State regime(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,long o,JSONArray identity)throws JSONException{
        ReplayWindow.Builder b=new ReplayWindow.Builder(d.market,o+d.decisionDelayMs,525);
        for(long t=o-525*MIN;t<o;t+=MIN){ResearchDataset.Row r=rows.get(t);if(!eligible(r,o+d.decisionDelayMs))return RegimeDetector.State.UNKNOWN;b.add(new ReplayWindow.Observation(r.bar,r.source,r.received,r.available),0);}
        ReplayWindow w=b.finish();identity.put(new JSONArray().put("regime").put(o).put(w.inputSha256));return RegimeDetector.observe(w,Double.NaN,false).readings.get(0).raw;
    }
    private static int direction(RegimeDetector.State s){return s==RegimeDetector.State.TREND_UP?1:s==RegimeDetector.State.TREND_DOWN?-1:0;}
    private static boolean usable(RegimeDetector.State s){return s!=RegimeDetector.State.UNKNOWN&&s!=RegimeDetector.State.ILLQ_OR_DATA_GAP;}
    private static Frame frame(Input in,Map<Long,ResearchDataset.Row> rows,long o)throws JSONException{
        ResearchDataset d=in.own;long at=o+d.decisionDelayMs;Frame f=new Frame();f.o=o;Market.Bar[] b=new Market.Bar[LOOKBACK];JSONArray identity=new JSONArray();
        for(int i=0;i<LOOKBACK;i++){
            ResearchDataset.Row r=rows.get(o-(i+1L)*MIN);if(!eligible(r,at))return null;b[i]=r.bar;f.latest=Math.max(f.latest,r.available);
            identity.put(new JSONArray().put(r.bar.t).put(r.bar.o).put(r.bar.h).put(r.bar.l).put(r.bar.c).put(r.bar.v).put(r.source).put(r.received).put(r.available));
        }
        f.anchor=b[0].c;f.base=log(b[0].c,b[1].c);double hi=0,lo=Double.POSITIVE_INFINITY,volume=0,v5=0,v25=0;
        for(int i=1;i<=20;i++){hi=Math.max(hi,b[i].h);lo=Math.min(lo,b[i].l);volume+=b[i].v/20;}
        double breakBps=f.anchor>hi?log(f.anchor,hi):f.anchor<lo?log(f.anchor,lo):0;
        f.f[Template.BREAK_CONT.ordinal()]=breakBps;f.f[Template.BREAK_REV.ordinal()]=breakBps;
        for(int i=0;i<30;i++){double r=log(b[i].c,b[i+1].c);if(i<5)v5+=r*r;else v25+=r*r;}
        f.vol=Math.sqrt((v5+v25)/30);f.f[Template.VOL_EXP.ordinal()]=Math.sqrt(v5/5)-Math.sqrt(v25/25);
        if(volume>0)f.f[Template.VOLUME.ordinal()]=Math.signum(f.base)*Math.log1p(b[0].v/volume);
        f.f[Template.RESIDUAL.ordinal()]=log(b[0].c,b[3].c)-f.base;
        long regimeStart=d.partition(o)==ResearchDataset.Partition.TRAIN?d.start:d.trainEnd+d.embargo*MIN;
        if(d.lookback>=530&&o-530*MIN>=regimeStart){
            RegimeDetector.State a=regime(d,rows,o,identity),z=regime(d,rows,o-5*MIN,identity);
            if(usable(a)&&usable(z))f.f[Template.REGIME_TRANS.ordinal()]=direction(a)-direction(z);
        }
        // All lag candidates use precisely the same peer rows, not independent pair selection.
        boolean peerGood=true;ResearchDataset.Row[] peer=new ResearchDataset.Row[5];
        for(int i=0;i<5;i++){peer[i]=in.peer.get(o-(i+1L)*MIN);if(!eligible(peer[i],at))peerGood=false;}
        ResearchDataset.Row fa=in.factor.get(o-MIN),fb=in.factor.get(o-2*MIN);
        if(eligible(fa,at)&&eligible(fb,at)){
            f.factor=log(fa.bar.c,fb.bar.c);
            if(!ModelAdapter.bounded(f.factor))f.factor=Double.NaN;
            for(ResearchDataset.Row r:new ResearchDataset.Row[]{fa,fb}){f.latest=Math.max(f.latest,r.available);identity.put(new JSONArray().put(in.factorId).put(r.bar.t).put(r.bar.c).put(r.source).put(r.received).put(r.available));}
        }
        if(peerGood&&Double.isFinite(f.factor)){
            for(int i=0;i<4;i++){f.f[Template.PEER_ZERO.ordinal()+i]=log(peer[i].bar.c,peer[i+1].bar.c);}
            for(ResearchDataset.Row r:peer){f.latest=Math.max(f.latest,r.available);identity.put(new JSONArray().put(in.peerId).put(r.bar.t).put(r.bar.c).put(r.source).put(r.received).put(r.available));}
            // Sign is divergence of the selected market relative to its same-symbol counterpart.
            if(in.basisCompatible)f.f[Template.BASIS.ordinal()]=log(f.anchor,peer[0].bar.c);
        }
        Map.Entry<Long,FlowResearch.Observation> entry=in.flow.floorEntry(o);
        if(entry!=null&&at-entry.getValue().availableAt<=3*MIN){
            FlowResearch.Observation a=entry.getValue();f.f[Template.FLOW.ordinal()]=(a.buy-a.sell)/(a.buy+a.sell);
            f.latest=Math.max(f.latest,a.availableAt);identity.put(new JSONArray().put("flow").put(a.minute).put(a.availableAt).put(a.buy).put(a.sell));
        }
        for(int i=0;i<f.f.length;i++)if(!ModelAdapter.bounded(f.f[i]))f.f[i]=Double.NaN;
        if(!ModelAdapter.bounded(f.base)||!ModelAdapter.bounded(f.vol))return null;
        f.hash=RidgeReturnModel.sha(identity.toString());return f;
    }
    private static final class Y{
        double ret,vol;long available;
    }
    private static Y target(ResearchDataset d,Map<Long,ResearchDataset.Row> rows,Frame f,long at){
        Y y=new Y();double last=f.anchor,sum=0;
        for(int i=0;i<d.horizon;i++){ResearchDataset.Row r=rows.get(f.o+i*MIN);if(!eligible(r,at))return null;double x=log(r.bar.c,last);sum+=x*x;last=r.bar.c;y.available=Math.max(y.available,r.available);}
        y.ret=log(last,f.anchor);y.vol=Math.sqrt(sum/d.horizon);return ModelAdapter.bounded(y.ret)&&ModelAdapter.bounded(y.vol)?y:null;
    }
    private static final class Sample{
        final Frame f;final Y y;Sample(Frame f,Y y){this.f=f;this.y=y;}
        double x(Template t){return f.f[t.ordinal()];}
        double base(Template t){return t.target==CandidateGenerator.Target.VOLATILITY?f.vol:f.base;}
        double factor(Template t){return t.source==CandidateGenerator.Source.PEER?f.factor:0;}
        double label(Template t){return t.target==CandidateGenerator.Target.VOLATILITY?y.vol:y.ret;}
    }
    private static double median(double[] a){Arrays.sort(a);return a[(a.length-1)/2]/2+a[a.length/2]/2;}
    private static final class Corr{
        int n;double mx,my,xx,yy,xy;
        void add(double x,double y){n++;double a=x-mx,b=y-my;mx+=a/n;my+=b/n;xx+=a*(x-mx);yy+=b*(y-my);xy+=a*(y-my);}
        double r(){return n<100||xx<=1e-10||yy<=1e-10?Double.NaN:Math.max(-1,Math.min(1,xy/Math.sqrt(xx*yy)));}
    }
    private static final class Fit{
        final Template t;final int n;final String state,hash;final double mx,mz,sx,sz,my,baseBeta,beta,betaZ,median,corr,residualCorr;
        final double mf,sf,factorBase,factorFeature,factorLabel;final JSONArray members;
        Fit(Template t,List<Sample> pool)throws JSONException{
            this.t=t;List<Sample> train=new ArrayList<>();for(Sample s:pool)if(Double.isFinite(s.x(t))&&Double.isFinite(s.factor(t)))train.add(s);
            n=train.size();double x=0,z=0,y=0,f=0;Set<Long> blocks=new HashSet<>();int active=0;double[] labels=new double[n];members=new JSONArray();
            for(int i=0;i<n;i++){Sample s=train.get(i);double a=s.base(t),b=s.x(t),v=s.label(t),k=s.factor(t);x+=a/n;z+=b/n;y+=v/n;f+=k/n;labels[i]=v;if(Math.abs(b)>1e-9)active++;blocks.add(s.f.o/(60*MIN));
                members.put(new JSONArray().put(s.f.o).put(s.f.hash).put(s.y.available).put(a).put(b).put(v).put(k));}
            mx=x;mz=z;my=y;mf=f;median=n==0?0:median(labels);
            double vv=0,vx=0,vz=0,vy=0;for(Sample s:train){double k=s.factor(t)-mf;vv+=k*k/Math.max(1,n);vx+=k*(s.base(t)-mx)/Math.max(1,n);vz+=k*(s.x(t)-mz)/Math.max(1,n);vy+=k*(s.label(t)-my)/Math.max(1,n);}
            sf=Math.max(1e-3,Math.sqrt(vv));factorBase=vv>1e-10?vx/vv:0;factorFeature=vv>1e-10?vz/vv:0;factorLabel=vv>1e-10?vy/vv:0;
            Corr c=new Corr();double xx=0,zz=0;for(Sample s:train){double k=s.factor(t)-mf,a=s.base(t)-mx-factorBase*k,b=s.x(t)-mz-factorFeature*k;xx+=a*a/Math.max(1,n);zz+=b*b/Math.max(1,n);c.add(a,b);}
            corr=c.r();sx=Math.max(1e-3,Math.sqrt(xx));sz=Math.max(1e-3,Math.sqrt(zz));
            double a=LAMBDA,b=0,d=LAMBDA,u=0,v=0;
            for(Sample s:train){double k=s.factor(t)-mf,p=(s.base(t)-mx-factorBase*k)/sx,q=(s.x(t)-mz-factorFeature*k)/sz,r=s.label(t)-my-factorLabel*k;a+=p*p/n;b+=p*q/n;d+=q*q/n;u+=p*r/n;v+=q*r/n;}
            double det=a*d-b*b;baseBeta=u/a;beta=(d*u-b*v)/det;betaZ=(a*v-b*u)/det;
            Corr residual=new Corr();for(Sample s:train){double k=s.factor(t)-mf;residual.add(s.x(t)-mz-factorFeature*k,s.label(t)-(my+factorLabel*k+baseBeta*(s.base(t)-mx-factorBase*k)/sx));}residualCorr=residual.r();
            String st=CandidateGenerator.select(t,n,active,blocks.size(),zz);
            if(n==0&&t.source!=CandidateGenerator.Source.PRICE)st="SOURCE_BLOCKED";
            if("FIT".equals(st)&&t.source==CandidateGenerator.Source.PEER&&vv<=1e-10)st="FACTOR_NO_VARIATION";
            if("FIT".equals(st)&&Double.isFinite(corr)&&Math.abs(corr)>=REDUNDANT)st="REDUNDANT_WITH_BASE";
            if("FIT".equals(st)&&t.sign!=0&&betaZ*t.sign<=0)st="TRAIN_SIGN_NOT_SUPPORTED";
            state=st;hash=RidgeReturnModel.sha(members.toString());
        }
        double[] predict(Frame f){
            double x=t.target==CandidateGenerator.Target.VOLATILITY?f.vol:f.base,z=f.f[t.ordinal()],k=(t.source==CandidateGenerator.Source.PEER?f.factor:0)-mf;
            if(!"FIT".equals(state)||!Double.isFinite(z)||!Double.isFinite(k))return null;
            double a=(x-mx-factorBase*k)/sx,b=(z-mz-factorFeature*k)/sz;if(Math.abs(a)>8||Math.abs(b)>8||Math.abs(k/sf)>8)return null;
            double intercept=my+factorLabel*k;
            double[] p={t.target==CandidateGenerator.Target.VOLATILITY?f.vol:0,median,intercept+baseBeta*a,intercept+beta*a+betaZ*b};
            for(int i=0;i<p.length;i++){if(t.target==CandidateGenerator.Target.VOLATILITY)p[i]=Math.max(0,p[i]);if(!ModelAdapter.bounded(p[i]))return null;}return p;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("state",state).put("n",n).put("training_sha",hash).put("training_members",members).put("base_mean",mx).put("feature_mean",mz).put("base_scale",sx).put("feature_scale",sz)
                .put("intercept",my).put("base_beta",baseBeta).put("augmented_base_beta",beta).put("feature_beta",betaZ).put("train_median",median).put("feature_base_r",num(corr)).put("feature_residual_r",num(residualCorr))
                .put("factor_mean",mf).put("factor_scale",sf).put("factor_base_beta",factorBase).put("factor_feature_beta",factorFeature).put("factor_label_beta",factorLabel);
        }
    }
    private static final class Loss{
        int issued,n;double[] abs=new double[4];final ValidationStatistics stats=new ValidationStatistics();final Map<Long,double[]> blocks=new TreeMap<>();
        void add(long o,double y,double[] p){
            n++;for(int i=0;i<4;i++)abs[i]+=Math.abs(y-p[i]);stats.add(o,y,p[3]);
            double[] b=blocks.computeIfAbsent(o/(180*MIN),k->new double[2]);b[0]++;b[1]+=Math.abs(y-p[2])-Math.abs(y-p[3]);
        }
        JSONObject json(Template t,int scheduled,String fitState)throws JSONException{
            int positive=0;JSONArray b=new JSONArray();for(Map.Entry<Long,double[]> e:blocks.entrySet()){double[] v=e.getValue();if(v[1]>0)positive++;b.put(new JSONObject().put("utc_3h_block",e.getKey()).put("n",(int)v[0]).put("incremental_mae_bps",v[1]/v[0]));}
            JSONObject evidence=t.target==CandidateGenerator.Target.RETURN?stats.json(scheduled,issued,Template.values().length):new JSONObject().put("state","VOLATILITY_DESCRIPTIVE_ONLY");
            String state=!"FIT".equals(fitState)?fitState:n<MIN_OUTER||blocks.size()<6||scheduled==0||n/(double)scheduled<.5?"INSUFFICIENT_OUTER":
                abs[2]<=0||abs[3]>=.95*Math.min(abs[2],Math.min(abs[0],abs[1]))||positive<.6*blocks.size()?"NOT_REPLICATED":"NEEDS_RETEST";
            // This is a conservative development screen, not inference. Every positive requires fresh validation.
            return new JSONObject().put("state",state).put("scheduled",scheduled).put("issued",issued).put("scored",n).put("mae_persistence_or_past_rms",avg(abs[0],n)).put("mae_train_median",avg(abs[1],n))
                .put("mae_base",avg(abs[2],n)).put("mae_augmented",avg(abs[3],n)).put("incremental_skill",abs[2]>0?1-abs[3]/abs[2]:JSONObject.NULL)
                .put("blocks",b).put("positive_blocks",positive).put("baseline_diagnostics",evidence).put("promotion_allowed",false);
        }
    }
    private static long grid(long o,long step){return o+(step-o%step)%step;}
    public static JSONObject evaluate(Input in)throws JSONException{
        JSONObject protocol=protocol(in);ResearchDataset d=in.own;TreeMap<Long,ResearchDataset.Row> rows=new TreeMap<>();for(ResearchDataset.Row r:d.rows())if(r.bar.t<d.validationEnd)rows.put(r.bar.t,r);
        long step=d.horizon*MIN,trainStride=step*Math.max(1,(d.trainEnd-d.start+MAX_TRAIN*step-1)/(MAX_TRAIN*step));
        long stride=step*Math.max(1,(d.validationEnd-d.trainEnd+MAX_ORIGINS*step-1)/(MAX_ORIGINS*step));
        List<Sample> train=new ArrayList<>();
        for(long o=grid(d.start,trainStride);o<d.trainEnd;o+=trainStride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.TRAIN||o+(d.horizon+(long)d.embargo)*MIN>d.trainEnd)continue;
            Frame f=frame(in,rows,o);if(f==null)continue;Y y=target(d,rows,f,d.trainEnd);if(y!=null)train.add(new Sample(f,y));
        }
        Template[] ts=Template.values();Fit[] fits=new Fit[ts.length];Loss[] losses=new Loss[ts.length];JSONArray artifacts=new JSONArray();for(int i=0;i<ts.length;i++){cancel();fits[i]=new Fit(ts[i],train);losses[i]=new Loss();JSONObject payload=fits[i].json().put("template",ts[i].id()).put("dataset_sha",in.hash).put("horizon",d.horizon).put("cutoff",d.trainEnd);artifacts.put(ModelArtifactCodec.seal(payload));}
        // Novelty matrix uses matched TRAIN rows only. Redundant templates are not separate promoted models.
        JSONArray novelty=new JSONArray();for(int i=0;i<ts.length;i++)for(int j=i+1;j<ts.length;j++){Corr c=new Corr();for(Sample s:train)if(Double.isFinite(s.x(ts[i]))&&Double.isFinite(s.x(ts[j])))c.add(s.x(ts[i]),s.x(ts[j]));double r=c.r();if(Double.isFinite(r))novelty.put(new JSONObject().put("a",ts[i].id()).put("b",ts[j].id()).put("n",c.n).put("r",r).put("redundant",Math.abs(r)>=REDUNDANT));}
        double[] trainLagAbs=new double[4];int trainMatched=0,selectedLag=-1;
        for(Sample sample:train){
            double[][] p=new double[4][];boolean all=true;for(int i=0;i<4;i++){p[i]=fits[Template.PEER_ZERO.ordinal()+i].predict(sample.f);all&=p[i]!=null;}
            if(all){trainMatched++;for(int i=0;i<4;i++)trainLagAbs[i]+=Math.abs(sample.y.ret-p[i][3]);}
        }
        if(trainMatched>=100){selectedLag=0;for(int i=1;i<4;i++)if(trainLagAbs[i]<trainLagAbs[selectedLag])selectedLag=i;}
        JSONArray slots=new JSONArray();int scheduled=0;int[] matchedLagN=new int[4];double[] matchedLagAbs=new double[4];int matched=0;Map<Long,double[]> lagBlocks=new TreeMap<>();
        for(long o=grid(d.trainEnd,stride);o<d.validationEnd;o+=stride){
            cancel();if(d.partition(o)!=ResearchDataset.Partition.VALIDATION)continue;scheduled++;
            JSONObject slot=new JSONObject().put("origin",o);Frame f=frame(in,rows,o);if(f==null){slots.put(slot.put("state","INPUT_UNAVAILABLE"));continue;}
            JSONArray decisions=new JSONArray();double[][] predictions=new double[ts.length][];
            for(int i=0;i<ts.length;i++){Fit fit=fits[i];double[] p=fit.predict(f);predictions[i]=p;JSONObject q=new JSONObject().put("id",ts[i].id()).put("state",p!=null?"ISSUED":!"FIT".equals(fit.state)?fit.state:!Double.isFinite(f.f[i])?"SOURCE_UNAVAILABLE":"OOD_OR_NUMERIC").put("feature",num(f.f[i])).put("fit_sha",artifacts.getJSONObject(i).getString("sha256"));
                if(p!=null){losses[i].issued++;q.put("predictions",arr(p));}decisions.put(q);}
            slot.put("input_sha",f.hash).put("latest_available",f.latest).put("anchor",f.anchor).put("base_return",f.base).put("past_rms",f.vol).put("factor_return",num(f.factor)).put("decisions",decisions);
            Y y=target(d,rows,f,d.frozen);if(y==null){slots.put(slot.put("state","TARGET_UNAVAILABLE"));continue;}
            for(int i=0;i<ts.length;i++)if(predictions[i]!=null)losses[i].add(o,ts[i].target==CandidateGenerator.Target.VOLATILITY?y.vol:y.ret,predictions[i]);
            boolean all=true;for(int i=0;i<4;i++)all&=predictions[Template.PEER_ZERO.ordinal()+i]!=null;
            if(all){matched++;double[] block=lagBlocks.computeIfAbsent(o/(180*MIN),k->new double[5]);block[4]++;
                for(int i=0;i<4;i++){double loss=Math.abs(y.ret-predictions[Template.PEER_ZERO.ordinal()+i][3]);matchedLagN[i]++;matchedLagAbs[i]+=loss;block[i]+=loss;}}
            slots.put(slot.put("state","SCORED").put("return_bps",y.ret).put("volatility_bps",y.vol).put("target_available",y.available));
        }
        JSONObject results=new JSONObject();JSONArray lags=new JSONArray();for(int i=0;i<ts.length;i++)results.put(ts[i].id(),losses[i].json(ts[i],scheduled,fits[i].state));
        for(int i=0;i<4;i++){
            int wins=0;JSONArray stability=new JSONArray();for(Map.Entry<Long,double[]> e:lagBlocks.entrySet()){double[] v=e.getValue();double delta=(v[0]-v[i])/v[4];if(delta>0)wins++;stability.put(new JSONObject().put("utc_3h_block",e.getKey()).put("n",(int)v[4]).put("mae_improvement_vs_zero_lag",delta));}
            lags.put(new JSONObject().put("lag_minutes_before_latest",i).put("train_matched_n",trainMatched).put("train_in_sample_mae",avg(trainLagAbs[i],trainMatched)).put("selected_on_train",selectedLag==i)
                .put("matched_n",matchedLagN[i]).put("mae",avg(matchedLagAbs[i],matched)).put("positive_outer_blocks_vs_zero_lag",wins).put("outer_block_stability",stability));
        }
        return new JSONObject().put("protocol",protocol).put("scheduled",scheduled).put("slots",slots).put("train_stride_minutes",trainStride/MIN).put("outer_stride_minutes",stride/MIN)
            .put("artifacts",artifacts).put("results",results).put("novelty_train",novelty).put("matched_lead_lag",lags).put("selected_lag_train_only",selectedLag<0?JSONObject.NULL:selectedLag)
            .put("limits","All outputs are development evidence. No causal inference or model promotion. Peer is fixed, lag orientation peer-past to selected-future; own return and one predeclared contemporaneous market proxy conditioned by TRAIN projections; not a full market-factor model. Flow timestamp plus one-minute safety margin is not proven durable. Regime uses raw states only on a registered lookback >=530 and eligible in-partition M1 bars; no simulated confirmed state. No book history substitution; no TEST.");
    }
    public static String report(JSONObject out)throws JSONException{
        StringBuilder s=new StringBuilder("L09 · Поиск закономерностей\nОкон: ").append(out.getInt("scheduled")).append(" · 13 фиксированных гипотез");
        JSONObject r=out.getJSONObject("results");for(Template t:Template.values()){JSONObject x=r.getJSONObject(t.id());s.append("\n\n").append(t.id()).append(" · ").append(x.getString("state")).append("\nОценено ").append(x.getInt("scored")).append(" · MAE база ").append(x.get("mae_base")).append(" / с признаком ").append(x.get("mae_augmented"));}
        return s.append("\n\n").append(out.getString("limits")).toString();
    }
}
