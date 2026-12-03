package com.enaclee.enaverse.core;
import java.util.*;
import java.io.*;
import java.security.*;
import static com.enaclee.enaverse.core.FeatureFrame.*;
import static com.enaclee.enaverse.core.Market.*;
/** Strict point-in-time cross-market research. Each economic asset gets one vote.
 * Lag screen is descriptive and uses the same complete timestamps for every tested lag. */
public final class CrossFeatures {
    private CrossFeatures(){}
    public static final class Live {
        public final Market market;public final Market.Quote quote;public final InstrumentRegistry.View instrument;
        public Live(Market m,Market.Quote q,InstrumentRegistry.View i){market=m;quote=q;instrument=i;}
    }
    public static String inputHash(Map<String,ReplayWindow> frames){
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(DataOutputStream d=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},hash))){
                d.writeUTF(FeatureFrame.VERSION);for(Map.Entry<String,ReplayWindow> e:new TreeMap<>(frames).entrySet()){d.writeUTF(e.getKey());d.writeUTF(e.getValue().inputSha256);}
            }
            StringBuilder s=new StringBuilder();for(byte b:hash.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
        }catch(IOException|GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static double ret(Map<String,NavigableMap<Long,Bar>> a,String id,long t,int h){return CrossMarket.ret(a.get(id),t,h);}
    private static void v(Builder b,String id,String unit,String formula,String src,String window,Role role,double x,int n,int min,long event,long available){
        b.add(id,unit,formula,src,window,role,n<min?Quality.MISSING:Double.isFinite(x)?Quality.AVAILABLE:Quality.INVALID,x,n,min,event,available);
    }
    private static double[] ranks(double[] x){
        Integer[] order=new Integer[x.length];for(int i=0;i<x.length;i++)order[i]=i;
        Arrays.sort(order,Comparator.comparingDouble(i->x[i]));double[] r=new double[x.length];
        for(int i=0;i<x.length;){int j=i+1;while(j<x.length&&Double.compare(x[order[i]],x[order[j]])==0)j++;double rank=(i+j-1)/2d;for(int k=i;k<j;k++)r[order[k]]=rank;i=j;}return r;
    }
    private static double corr(double[] x,double[] y){
        if(x.length<2||x.length!=y.length)return Double.NaN;
        double mx=0,my=0;for(int i=0;i<x.length;i++){mx+=x[i];my+=y[i];}mx/=x.length;my/=x.length;
        double xx=0,yy=0,xy=0;for(int i=0;i<x.length;i++){double a=x[i]-mx,b=y[i]-my;xx+=a*a;yy+=b*b;xy+=a*b;}
        double den=Math.sqrt(xx*yy);return den>0&&Double.isFinite(den)?Math.max(-1,Math.min(1,xy/den)):Double.NaN;
    }
    private static double spearman(List<double[]> rows,int k,int from,int to){
        double[] x=new double[to-from],y=new double[to-from];for(int i=from;i<to;i++){x[i-from]=rows.get(i)[2*k];y[i-from]=rows.get(i)[2*k+1];}
        return corr(ranks(x),ranks(y));
    }
    private static InstrumentRegistry.Spec spec(Live l,long now,long elapsed){
        return l!=null&&l.instrument!=null&&l.instrument.fetch==InstrumentRegistry.Fetch.FOUND&&l.instrument.spec!=null&&l.market.id.equals(l.instrument.spec.id())&&l.instrument.spec.fresh(now,elapsed)&&l.instrument.spec.trading(now)?l.instrument.spec:null;
    }
    private static boolean aligned(Live a,Live b,long now,long elapsed){
        return a!=null&&b!=null&&a.quote!=null&&b.quote!=null&&a.quote.publishedAt<=now&&b.quote.publishedAt<=now&&a.quote.fresh(now,elapsed)&&b.quote.fresh(now,elapsed)&&Math.abs(a.quote.publishedAt-b.quote.publishedAt)<=2000;
    }
    private static boolean comparable(InstrumentRegistry.Spec a,InstrumentRegistry.Spec b){return a!=null&&b!=null&&a.base.equals(b.base)&&a.quote.equals(b.quote);}
    public static void add(Builder b,Market selected,Map<String,ReplayWindow> frames,Map<String,Live> live,long now,long elapsed){
        ReplayWindow own=frames.get(selected.id);if(own==null)throw new IllegalArgumentException("Missing selected frame");
        long t=own.end-MIN,known=0;Map<String,NavigableMap<Long,Bar>> maps=new HashMap<>();
        for(Map.Entry<String,ReplayWindow> e:frames.entrySet()){if(e.getValue().decision!=now||e.getValue().end!=own.end)throw new IllegalArgumentException("Mixed cross-market frame");maps.put(e.getKey(),e.getValue().eligible());known=Math.max(known,e.getValue().latestAvailability());}
        // One configured target per asset, exclude own economic group; gold is never multiple independent votes.
        TreeMap<String,String> groups=new TreeMap<>();for(Live l:live.values())if(l.market.target&&!l.market.asset.equals(selected.asset)&&frames.containsKey(l.market.id))groups.merge(l.market.asset,l.market.id,(a,z)->a.compareTo(z)<=0?a:z);
        int n=0,sign=0;List<String> votes=new ArrayList<>();
        for(Map.Entry<String,String> e:groups.entrySet()){double x=ret(maps,e.getValue(),t,3);if(Double.isFinite(x)){sign+=Double.compare(x,0);n++;votes.add(e.getKey()+"="+e.getValue());}}
        v(b,"cross.breadth3","ratio","mean sign of 3m returns; one configured target per other asset group","strict M1 "+votes,"3m",Role.CANDIDATE,n>0?sign/(double)n:Double.NaN,n,4,own.end,known);
        // Gold proxy is explicitly equal-weight observed spot instruments, not independent gold votes or physical gold.
        double ref=0;int refN=0;List<String> refs=new ArrayList<>();
        for(Live l:new TreeMap<>(live).values())if(l.market.asset.equals("GOLD")&&l.market.category.equals("spot")&&!l.market.id.equals(selected.id)){
            double x=ret(maps,l.market.id,t,3);if(Double.isFinite(x)){ref+=x;refN++;refs.add(l.market.id);}
        }
        v(b,"cross.gold_proxy3","bps","equal-weight observed XAUT/PAXG spot proxy returns; not physical gold","strict M1 "+refs,"3m",Role.DESCRIPTIVE,refN>0?ref/refN:Double.NaN,refN,2,own.end,known);
        // Fixed peer, never select by the best historical correlation.
        String peer=selected.asset.equals("GOLD")?(selected.id.equals("spot:XAUTUSDT")?"spot:PAXGUSDT":"spot:XAUTUSDT"):(selected.category.equals("spot")?"linear:":"spot:")+selected.symbol;
        List<double[]> rows=new ArrayList<>();
        for(int i=119;i>=0;i--){
            long at=t-i*MIN;double[] row=new double[14];boolean ok=true;
            for(int lag=-3;lag<=3;lag++){double x=ret(maps,selected.id,at-Math.max(0,lag)*MIN,1),y=ret(maps,peer,at+Math.min(0,lag)*MIN,1);if(!Double.isFinite(x)||!Double.isFinite(y)){ok=false;break;}row[2*(lag+3)]=x;row[2*(lag+3)+1]=y;}
            if(ok)rows.add(row);
        }
        int count=rows.size(),bestLag=0;double zero=Double.NaN,best=Double.NaN,stability=Double.NaN;
        if(count>=40){
            zero=spearman(rows,3,0,count);best=zero;
            if(Double.isFinite(zero))for(int lag=-3;lag<=3;lag++){double x=spearman(rows,lag+3,0,count);if(Double.isFinite(x)&&Math.abs(x)>Math.abs(best)+1e-10){best=x;bestLag=lag;}}
            double early=spearman(rows,3,0,count/2),late=spearman(rows,3,count/2,count);stability=Math.abs(early-late);
        }
        String src=selected.id+" / "+peer+"; exact strict M1 timestamp joins";
        v(b,"cross.spearman.zero","ratio","Spearman rank correlation of aligned 1m returns",src,"120 minutes; same samples across all lags",Role.DESCRIPTIVE,zero,count,40,own.end,known);
        v(b,"cross.spearman.best","ratio","max absolute Spearman among -3..3 lags; discovery only",src,"same 120-minute sample",Role.DESCRIPTIVE,best,count,40,own.end,known);
        v(b,"cross.spearman.lag","minutes","positive means selected earlier than peer; no predictive proof",src,"same 120-minute sample",Role.DESCRIPTIVE,Double.isFinite(best)?bestLag:Double.NaN,count,40,own.end,known);
        v(b,"cross.spearman.instability","ratio","abs(first half zero-lag rho - second half rho)",src,"two chronological halves",Role.DESCRIPTIVE,stability,count,40,own.end,known);
        double relative=ret(maps,selected.id,t,3)-ret(maps,peer,t,3);
        v(b,"cross.relative_return3","bps","selected minus fixed-peer 3m log return",src,"3m",Role.CANDIDATE,relative,Double.isFinite(relative)?2:0,2,own.end,known);
        // Current spread standardized using previous paired one-minute return spreads, not price level units.
        double mean=0,m2=0;int spreads=0;
        for(int i=1;i<=120;i++){double x=ret(maps,selected.id,t-i*MIN,1)-ret(maps,peer,t-i*MIN,1);if(Double.isFinite(x)){spreads++;double d=x-mean;mean+=d/spreads;m2+=d*(x-mean);}}
        double latest=ret(maps,selected.id,t,1)-ret(maps,peer,t,1);
        double spreadZ=spreads>=40&&m2>0&&Double.isFinite(latest)?(latest-mean)/Math.sqrt(m2/(spreads-1)):Double.NaN;
        v(b,"cross.return_spread_z","z","current paired return spread minus prior mean, divided by prior sample SD",src,"120 previous paired minutes; current excluded",Role.CANDIDATE,spreadZ,spreads,40,own.end,known);
        // Factor residual: OLS fit only earlier observations, current return excluded from fit.
        String btc="linear:BTCUSDT";double sx=0,sy=0,sxx=0,sxy=0;int pairs=0;
        if(!selected.asset.equals("BTC"))for(int i=1;i<=120;i++){double x=ret(maps,btc,t-i*MIN,1),y=ret(maps,selected.id,t-i*MIN,1);if(Double.isFinite(x)&&Double.isFinite(y)){pairs++;sx+=x;sy+=y;sxx+=x*x;sxy+=x*y;}}
        double denom=pairs*sxx-sx*sx,rx=ret(maps,btc,t,1),ry=ret(maps,selected.id,t,1),residual=Double.NaN;
        if(pairs>=40&&denom>0&&Double.isFinite(rx)&&Double.isFinite(ry)){double beta=(pairs*sxy-sx*sy)/denom;residual=ry-((sy-beta*sx)/pairs+beta*rx);}
        v(b,"cross.btc_residual","bps","current return minus prior-window OLS intercept+beta*BTC return","strict M1 "+selected.id+" / "+btc,"120 earlier minutes; current excluded from fit",Role.CANDIDATE,residual,pairs,40,own.end,known);
        // Observed basis only with fresh, exact comparable instrument metadata and aligned quotes.
        Live a=live.get(selected.id);InstrumentRegistry.Spec sa=spec(a,now,elapsed);Live spot=null,perp=null,dated=null;long earliest=Long.MAX_VALUE;
        if(sa!=null)for(Live l:new TreeMap<>(live).values()){
            InstrumentRegistry.Spec z=spec(l,now,elapsed);if(!comparable(sa,z))continue;
            if("spot".equals(z.category))spot=l;
            else if("LinearPerpetual".equals(z.contract))perp=l;
            else if("LinearFutures".equals(z.contract)&&z.delivery>now&&z.delivery<earliest){dated=l;earliest=z.delivery;}
        }
        boolean basis=aligned(spot,perp,now,elapsed);
        String basisSource=basis?spot.market.id+" / "+perp.market.id+"; exact same base and quote":"same-base spot/perp metadata + aligned quotes required";
        v(b,"cross.spot_perp_basis","bps","10000*(perpetual_mid/spot_mid-1); <=2s publication difference",basisSource,"fresh snapshot",Role.CANDIDATE,basis?(perp.quote.mid()/spot.quote.mid()-1)*10000:Double.NaN,basis?2:0,2,basis?Math.max(spot.quote.publishedAt,perp.quote.publishedAt):0,basis?now:0);
        boolean term=selected.asset.equals("GOLD")&&aligned(dated,perp,now,elapsed);
        v(b,"cross.gold_term_basis","bps","10000*(nearest dated_mid/perpetual_mid-1); same base/quote, <=2s publication difference",term?dated.market.id+" / "+perp.market.id:"comparable dated gold/perp unavailable","fresh snapshot; not annualized",Role.DESCRIPTIVE,term?(dated.quote.mid()/perp.quote.mid()-1)*10000:Double.NaN,term?2:0,2,term?Math.max(dated.quote.publishedAt,perp.quote.publishedAt):0,term?now:0);
        v(b,"cross.gold_term_days","days","(nearest dated delivery UTC - snapshot UTC)/86400000",term?dated.market.id:"comparable dated gold unavailable","fresh snapshot",Role.DESCRIPTIVE,term?(earliest-now)/86400000d:Double.NaN,term?1:0,1,0,term?now:0);
    }
}
