package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
import static com.enaclee.enaverse.core.FeatureFrame.*;
/** Bounded content-addressed closed-bar feature cache. No labels, no implicit imputation.
 * The legacy Forecast FeatureCache remains unchanged until independent validation. */
public final class FeatureStore {
    private static final String SOURCE="M1 canonical OHLCV + recorded store lineage";
    private final LinkedHashMap<String,FeatureFrame> cache=new LinkedHashMap<>(16,.75f,true);
    public synchronized FeatureFrame bars(ReplayWindow w){
        String key=FeatureFrame.VERSION+":"+w.inputSha256;FeatureFrame old=cache.get(key);if(old!=null)return old;
        FeatureFrame frame=compute(w);
        cache.put(key,frame);while(cache.size()>16)cache.remove(cache.keySet().iterator().next());
        return frame;
    }
    public synchronized int size(){return cache.size();}
    private static double logBps(double a,double b){return positive(a)&&positive(b)?(Math.log(a)-Math.log(b))*10000:Double.NaN;}
    private static void add(Builder b,ReplayWindow w,String id,String unit,String formula,int bars,int n,double x,Role role){
        long known=n>=bars?w.availabilitySince(w.end-bars*MIN):0;
        Quality q=n<bars?Quality.MISSING:Double.isFinite(x)&&known>0?Quality.AVAILABLE:Quality.INVALID;
        b.add(id,unit,formula,SOURCE,bars+" closed M1",role,q,x,Math.min(n,bars),bars,w.end,known);
    }
    private static void optional(Builder b,ReplayWindow w,String id,String unit,String formula,int bars,int n,double x){
        long known=n>=bars?w.availabilitySince(w.end-bars*MIN):0;
        b.add(id,unit,formula,SOURCE,bars+" closed M1",Role.DESCRIPTIVE,n<bars||Double.isNaN(x)?Quality.MISSING:Double.isFinite(x)&&known>0?Quality.AVAILABLE:Quality.INVALID,x,Math.min(n,bars),bars,w.end,known);
    }
    private static double median(double[] a){Arrays.sort(a);return a.length%2==1?a[a.length/2]:a[a.length/2-1]/2+a[a.length/2]/2;}
    public static FeatureFrame compute(ReplayWindow w){
        Builder b=new Builder(w.market,"STRICT_M1",w.decision,w.inputSha256);
        NavigableMap<Long,Bar> map=w.eligible();int n=w.contiguousTail();List<Bar> a=n==0?Collections.emptyList():Structure.tail(map,n);
        Bar last=n>0?a.get(n-1):null;
        for(int h:new int[]{1,3,5,15,30,60,240}){
            double x=n>h?logBps(last.c,a.get(n-1-h).c):Double.NaN;
            add(b,w,"return."+h,"bps","10000 * ln(close_t / close_t-h)",h+1,n,x,Role.CANDIDATE);
        }
        double slope=Double.NaN,rv=Double.NaN,atr=Double.NaN,pos=Double.NaN,anomaly=Double.NaN,disp=Double.NaN,consistency=Double.NaN;
        if(n>=31){
            double[] returns=new double[30],vol=new double[30];double sum=0,tr=0,hi=0,lo=Double.POSITIVE_INFINITY;int sign=0;
            for(int i=0;i<30;i++){Bar x=a.get(n-30+i),p=a.get(n-31+i);double r=logBps(x.c,p.c);returns[i]=r;sum+=r*r;sign+=Double.compare(r,0);tr+=Math.max(x.h-x.l,Math.max(Math.abs(x.h-p.c),Math.abs(x.l-p.c)));hi=Math.max(hi,x.h);lo=Math.min(lo,x.l);vol[i]=p.v;}
            slope=median(returns);rv=Math.sqrt(sum);atr=tr/30;pos=hi>lo?(last.c-lo)/(hi-lo):Double.NaN;double base=median(vol);anomaly=base>0?last.v/base:Double.NaN;
            disp=atr>0?(last.c-a.get(n-6).c)/atr:Double.NaN;consistency=sign/30d;
        }
        add(b,w,"slope.robust30","bps/min","median of 30 consecutive log returns",31,n,slope,Role.CANDIDATE);
        add(b,w,"vol.realized30","bps","sqrt(sum of 30 squared log returns)",31,n,rv,Role.CANDIDATE);
        add(b,w,"atr.30","price","mean true range, previous close required",31,n,atr,Role.DESCRIPTIVE);
        add(b,w,"range.position30","ratio","(close-low30)/(high30-low30)",31,n,pos,Role.CANDIDATE);
        add(b,w,"volume.relative30","ratio","last volume / median previous 30 volumes",31,n,anomaly,Role.CANDIDATE);
        add(b,w,"displacement.5atr","ratio","(close-close5)/ATR30",31,n,disp,Role.CANDIDATE);
        add(b,w,"direction.consistency30","ratio","sum(sign(log returns))/30",31,n,consistency,Role.CANDIDATE);
        // Existing structure algorithms, only a contiguous point-in-time suffix.
        int k=Math.min(600,n);List<Bar> tail=k==0?Collections.emptyList():a.subList(n-k,n);Structure.Result s=Structure.analyze(tail);
        optional(b,w,"structure.support","price","nearest confirmed swing low <= close; two right bars; excludes last confirmation",Math.max(31,k),n,s==null?Double.NaN:s.support);
        optional(b,w,"structure.resistance","price","nearest confirmed swing high >= close; two right bars; excludes last confirmation",Math.max(31,k),n,s==null?Double.NaN:s.resistance);
        MarketContext.Retest r=MarketContext.retest(tail);
        optional(b,w,"retest.level","price","existing causal 30m breakout/retest level, <=15 bars after trigger",Math.max(31,k),n,r==null?Double.NaN:r.level);
        optional(b,w,"retest.direction","sign","existing causal retest direction (-1/+1)",Math.max(31,k),n,r==null?Double.NaN:r.direction);
        optional(b,w,"retest.known_close","utc_ms","trigger open + (age+1)*minute; confirmation close not receipt",Math.max(31,k),n,r==null?Double.NaN:r.trigger+(r.age+1L)*MIN);
        LevelStudy ls=LevelStudy.compute(tail);
        add(b,w,"level.support.events","count","existing nonoverlapping prior-range touch study, resolved only within input",Math.max(36,k),n,ls.supportN,Role.DESCRIPTIVE);
        add(b,w,"level.resistance.events","count","existing nonoverlapping prior-range touch study, resolved only within input",Math.max(36,k),n,ls.resistanceN,Role.DESCRIPTIVE);
        NavigableMap<Long,Bar> suffix=n==0?new TreeMap<>():map.tailMap(w.end-n*MIN,true);
        ScalpStructure.Result scalp=ScalpStructure.compute(suffix);
        optional(b,w,"scalp.balance.low","price","existing confirmed swing/balance algorithm",Math.max(21,Math.min(n,160)),n,scalp.balance()?scalp.low:Double.NaN);
        optional(b,w,"scalp.balance.high","price","existing confirmed swing/balance algorithm",Math.max(21,Math.min(n,160)),n,scalp.balance()?scalp.high:Double.NaN);
        Map<Integer,MarketContext.Frame> frames=new HashMap<>();
        boolean contextInvalid=false;
        try{for(MarketContext.Frame f:MarketContext.frames(a))frames.put(f.minutes,f);}catch(IllegalArgumentException ex){contextInvalid=true;}
        for(int h:new int[]{5,15,60,240}){
            MarketContext.Frame f=frames.get(h);int required=f==null?h:f.count*h;
            // availability over the entire suffix is conservative (never earlier than actual input).
            if(contextInvalid)b.add("context."+h+".change","bps","existing complete UTC-aligned context change",SOURCE,n+" contiguous M1",Role.DESCRIPTIVE,Quality.INVALID,Double.NaN,n,h,w.end,0);
            else optional(b,w,"context."+h+".change","bps","existing complete UTC-aligned context change from first open to last close",Math.max(required,n),n,f==null?Double.NaN:f.change);
        }
        long day=1440*MIN,dayEnd=w.end/day*day,dayStart=dayEnd-day;Bar first=map.get(dayStart),end=map.get(dayEnd-MIN);
        boolean daily=dayStart>=w.start&&first!=null&&end!=null&&map.subMap(dayStart,true,dayEnd,false).size()==1440;
        b.add("context.1440.change","bps","10000*ln(last complete UTC day close/open)",SOURCE,"one complete UTC D1",Role.DESCRIPTIVE,daily?Quality.AVAILABLE:Quality.MISSING,daily?logBps(end.c,first.o):Double.NaN,daily?1440:0,1440,daily?dayEnd:0,daily?w.latestAvailability():0);
        return b.finish();
    }
}
