package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.*;
/** Fixed, interpretable observed-state baseline. No labels, probabilities or trained parameters.
 * Time scales use completed aligned bins; all inputs must be eligible at the given decision. */
public final class RegimeDetector {
    private RegimeDetector(){}
    public static final String VERSION="observed-regime-v1";
    public static final int LOOKBACK=2880;
    public enum State { TREND_UP,TREND_DOWN,RANGE,TRANSITION,VOLATILITY_SHOCK,ILLQ_OR_DATA_GAP,UNKNOWN }
    public enum Liquidity { OBSERVED_NORMAL,WIDE_SPREAD,NOT_OBSERVED }
    public static final class Reading {
        public final int minutes,n,volN;
        public final long close,available;
        public final State raw;
        public final double slope,consistency,efficiency,volatility,percentile,expansion,volRatio,agreement;
        public final String reason;
        public final RegimeCandidates.Result alternatives;
        Reading(int h,int n,int vn,long close,long available,State raw,double slope,double consistency,double efficiency,double vol,double rank,double expansion,double ratio,double agreement,String reason,RegimeCandidates.Result alt){
            minutes=h;this.n=n;volN=vn;this.close=close;this.available=available;this.raw=raw;this.slope=slope;this.consistency=consistency;this.efficiency=efficiency;volatility=vol;percentile=rank;this.expansion=expansion;volRatio=ratio;this.agreement=agreement;this.reason=reason;alternatives=alt;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("minutes",minutes).put("raw",raw.name()).put("close_ms",close).put("source_available_ms",available>0?available:JSONObject.NULL).put("returns_n",n).put("vol_reference_n",volN).put("normalized_median_slope",num(slope)).put("directional_consistency",num(consistency)).put("efficiency",num(efficiency)).put("rms_bps",num(volatility)).put("vol_percentile",num(percentile)).put("range_expansion",num(expansion)).put("vol_ratio",num(volRatio)).put("rule_agreement",num(agreement)).put("reason",reason).put("challengers",alternatives.json());
        }
    }
    private static Object num(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    public static final class Track {
        public final Reading reading;
        public final State state,confirmed,pending;
        public final long knownAt,confirmedAt,pendingAt,confirmedClose;
        public final int dwell,pendingCount;
        public final boolean changed;
        Track(Reading r,State state,State confirmed,State pending,long known,long confirmedAt,long pendingAt,long confirmedClose,int dwell,int count,boolean changed){
            reading=r;this.state=state;this.confirmed=confirmed;this.pending=pending;knownAt=known;this.confirmedAt=confirmedAt;this.pendingAt=pendingAt;this.confirmedClose=confirmedClose;this.dwell=dwell;pendingCount=count;this.changed=changed;
        }
        JSONObject json()throws JSONException{return reading.json().put("state",state.name()).put("confirmed",confirmed.name()).put("pending",pending.name()).put("known_at_ms",knownAt>0?knownAt:JSONObject.NULL).put("confirmed_at_ms",confirmedAt>0?confirmedAt:JSONObject.NULL).put("pending_known_at_ms",pendingAt>0?pendingAt:JSONObject.NULL).put("confirmed_close_ms",confirmedClose>0?confirmedClose:JSONObject.NULL).put("dwell_observations",dwell).put("pending_observations",pendingCount).put("changed",changed);}
    }
    public static final class Observation {
        public final String market,inputHash;public final long decision,origin;public final Liquidity liquidity;public final double spreadBps;
        public final List<Reading> readings;
        Observation(ReplayWindow w,Liquidity l,double spread,List<Reading> r){market=w.market;inputHash=w.inputSha256;decision=w.decision;origin=w.end;liquidity=l;spreadBps=spread;readings=Collections.unmodifiableList(new ArrayList<>(r));}
    }
    public static final class Snapshot {
        public final String market,scope,inputHash;public final long decision,origin,publishedAt;public final Liquidity liquidity;public final double spreadBps;
        public final List<Track> tracks;
        Snapshot(Observation o,String scope,long at,List<Track> tracks){market=o.market;inputHash=o.inputHash;decision=o.decision;origin=o.origin;publishedAt=at;liquidity=o.liquidity;spreadBps=o.spreadBps;this.scope=scope;this.tracks=Collections.unmodifiableList(new ArrayList<>(tracks));}
        public Track at(int minutes){for(Track t:tracks)if(t.reading.minutes==minutes)return t;throw new IllegalArgumentException("Invalid regime scale");}
        public JSONObject json()throws JSONException{
            JSONArray a=new JSONArray();for(Track t:tracks)a.put(t.json());
            return new JSONObject().put("version",VERSION).put("status","OBSERVED_STATE").put("scope",scope).put("market",market).put("input_sha256",inputHash).put("decision_ms",decision).put("origin_ms",origin).put("published_at_ms",publishedAt).put("liquidity",liquidity.name()).put("spread_bps",num(spreadBps)).put("scales",a).put("limitations","Fixed untrained rules; agreement is not a probability. Replay known_at is simulated decision time, not historical publication. Challengers are not active. No forecast lift or market truth established.");
        }
        public String compact(long now){
            if(now<publishedAt||now-publishedAt>2*MIN)return "OBSERVED_STATE · последнее наблюдение устарело";
            StringBuilder s=new StringBuilder("OBSERVED_STATE · ").append(java.time.Instant.ofEpochMilli(publishedAt));
            for(Track t:tracks)s.append("\n").append(scale(t.reading.minutes)).append(": ").append(label(t.state)).append(t.state==State.TRANSITION?" → "+label(t.pending):"").append(" · ").append(t.reading.reason);
            return s.append("\nЛиквидность: ").append(liquidity).toString();
        }
        public String report(){
            StringBuilder s=new StringBuilder("OBSERVED_STATE · ").append(scope).append(" · ").append(market).append("\n").append(VERSION).append("\nГраница решения UTC: ").append(java.time.Instant.ofEpochMilli(decision)).append("\nНаблюдение опубликовано UTC: ").append(java.time.Instant.ofEpochMilli(publishedAt)).append("\nЛиквидность: ").append(liquidity).append(" · spread ").append(fmt(spreadBps)).append(" bps");
            for(Track t:tracks){Reading r=t.reading;s.append("\n\n").append(scale(r.minutes)).append(": ").append(label(t.state)).append(" · подтверждено ").append(label(t.confirmed)).append("\n").append(r.reason).append("\nНаклон/TR: ").append(fmt(r.slope)).append(" · согласованность ").append(fmt(r.consistency)).append(" · efficiency ").append(fmt(r.efficiency)).append("\nRMS ").append(fmt(r.volatility)).append(" bps · percentile ").append(fmt(r.percentile)).append(" · расширение ").append(fmt(r.expansion)).append(" · n=").append(r.n).append("/").append(r.volN).append("\nСогласие правил (не вероятность): ").append(fmt(r.agreement)).append(" · dwell ").append(t.dwell).append(" · pending ").append(t.pendingCount);
                if(t.pendingAt>0)s.append("\nНачало наблюдения UTC: ").append(java.time.Instant.ofEpochMilli(t.pendingAt));
                if(t.confirmedAt>0)s.append("\nПодтверждение UTC: ").append(java.time.Instant.ofEpochMilli(t.confirmedAt));
                s.append("\nЭкспериментальные методы: ").append(r.alternatives.report());}
            return s.append("\n\nSHA-256 входов: ").append(inputHash).append("\nОписание состояния, не прогноз. Пороги фиксированы до проверки.").toString();
        }
    }
    public static String scale(int h){return h==1?"M1":h==15?"M15":"H1";}
    public static String label(State s){switch(s){case TREND_UP:return "рост";case TREND_DOWN:return "снижение";case RANGE:return "диапазон";case TRANSITION:return "переход";case VOLATILITY_SHOCK:return "скачок волатильности";case ILLQ_OR_DATA_GAP:return "спред / пропуск данных";default:return "не определено";}}
    private static String fmt(double x){return Double.isFinite(x)?String.format(Locale.ROOT,"%.4g",x):"—";}
    private static double median(double[] a){double[] v=a.clone();Arrays.sort(v);return v.length%2==1?v[v.length/2]:v[v.length/2-1]/2+v[v.length/2]/2;}
    private static double bpsLog(double a,double b){return (Math.log(a)-Math.log(b))*10000;}
    private static double rms(double[] x,int start,int n){double sum=0;for(int i=start;i<start+n;i++)sum+=x[i]*x[i];return Math.sqrt(sum/n);}
    private static final class Bin{double high=0,low=Double.POSITIVE_INFINITY,close;}
    private static Reading missing(int h,long close,State state,String reason){return new Reading(h,0,0,close,0,state,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,Double.NaN,reason,RegimeCandidates.Result.empty());}
    private static Reading read(ReplayWindow w,NavigableMap<Long,Bar> map,int h,Liquidity liquidity,boolean live){
        int n=h==1?20:8;long width=h*MIN,end=w.end/width*width;
        if(h==1&&live&&liquidity!=Liquidity.OBSERVED_NORMAL)return missing(h,end,State.ILLQ_OR_DATA_GAP,liquidity==Liquidity.WIDE_SPREAD?"spread > 20 bps (fixed diagnostic threshold)":"fresh quote unavailable");
        long needed=(n+1L)*width;
        if(end-w.start<needed)return missing(h,end,State.UNKNOWN,"history window too short");
        ArrayList<Bin> reverse=new ArrayList<>();
        for(int i=1;i<=n+25;i++){
            long start=end-i*width;if(start<w.start)break;
            Bin b=new Bin();boolean complete=true;
            for(long t=start;t<start+width;t+=MIN){
                Bar x=map.get(t);if(x==null){complete=false;break;}b.high=Math.max(b.high,x.h);b.low=Math.min(b.low,x.l);b.close=x.c;
            }
            if(!complete)break;
            reverse.add(b);
        }
        if(reverse.size()<n+1)return missing(h,end,State.ILLQ_OR_DATA_GAP,"missing / late / conflicted M1 inside completed bin");
        Collections.reverse(reverse);int count=reverse.size()-1;double[] ret=new double[count],tr=new double[count];
        for(int i=0;i<count;i++){
            Bin p=reverse.get(i),b=reverse.get(i+1);ret[i]=bpsLog(b.close,p.close);
            tr[i]=Math.max(bpsLog(b.high,b.low),Math.max(Math.abs(bpsLog(b.high,p.close)),Math.abs(bpsLog(b.low,p.close))));
        }
        int first=count-n,sign=0;double sum=0,abs=0,trSum=0;
        for(int i=first;i<count;i++){sum+=ret[i];abs+=Math.abs(ret[i]);trSum+=tr[i];sign+=Double.compare(ret[i],0);}
        double norm=trSum>0?median(Arrays.copyOfRange(ret,first,count))/(trSum/n):0;
        double consistency=sign/(double)n,efficiency=abs>0?Math.abs(sum)/abs:0,vol=rms(ret,first,n);
        // Current volatility is excluded from reference; prior rolling windows end strictly before current close.
        int refN=Math.min(24,first);double rank=Double.NaN,ratio=Double.NaN;boolean flatReference=false;
        if(refN>=12){double[] ref=new double[refN];int less=0,equal=0;for(int j=0;j<refN;j++){ref[j]=rms(ret,first-1-j,n);if(ref[j]<vol)less++;else if(ref[j]==vol)equal++;}
            rank=(less+.5*equal)/refN;double base=median(ref);flatReference=base==0;ratio=base>0?vol/base:vol==0?1:Double.NaN;
        }
        double typical=median(Arrays.copyOfRange(tr,first,count-1));double expansion=typical>0?tr[count-1]/typical:tr[count-1]==0?1:Double.NaN;
        boolean shock=(Double.isFinite(rank)&&rank>=.95&&(Double.isFinite(ratio)&&ratio>=2.5||flatReference&&vol>=5))||(Double.isFinite(expansion)&&expansion>=3&&Math.abs(ret[count-1])>=2*Math.max(1e-12,medianAbs(ret,first,count-1)));
        boolean up=norm>=.25,down=norm<=-.25,pos=consistency>=.5,neg=consistency<=-.5,efficient=efficiency>=.55;
        State raw;String reason;double agreement;
        if(shock){raw=State.VOLATILITY_SHOCK;reason="volatility / last-range expansion rule";agreement=1;}
        else if(up&&pos&&efficient){raw=State.TREND_UP;reason="positive median slope, directional consistency and efficiency";agreement=1;}
        else if(down&&neg&&efficient){raw=State.TREND_DOWN;reason="negative median slope, directional consistency and efficiency";agreement=1;}
        else if(efficiency<=.35&&Math.abs(consistency)<=.35){raw=State.RANGE;reason="low directional efficiency and consistency";agreement=1;}
        else{raw=State.TRANSITION;reason="directional rules disagree";agreement=Math.max((up?1:0)+(pos?1:0),(down?1:0)+(neg?1:0))/3d+(efficient?1/3d:0);}
        // Exact conservative availability for all bins used, including earlier reference windows.
        long maxKnown=w.latestAvailability();
        RegimeCandidates.Result alternatives=RegimeCandidates.evaluate(ret,first);
        return new Reading(h,n,refN,end,maxKnown,raw,norm,consistency,efficiency,vol,rank,expansion,ratio,agreement,reason,alternatives);
    }
    private static double medianAbs(double[] a,int start,int end){double[] out=new double[end-start];for(int i=start;i<end;i++)out[i-start]=Math.abs(a[i]);return median(out);}
    public static Observation observe(ReplayWindow w,double spreadBps,boolean live){
        Liquidity l=!Double.isFinite(spreadBps)||spreadBps<0?Liquidity.NOT_OBSERVED:spreadBps>20?Liquidity.WIDE_SPREAD:Liquidity.OBSERVED_NORMAL;
        NavigableMap<Long,Bar> map=w.eligible();List<Reading> list=new ArrayList<>();
        for(int h:new int[]{1,15,60})list.add(read(w,map,h,l,live));
        return new Observation(w,l,spreadBps,list);
    }
    private static boolean immediate(State s){return s==State.UNKNOWN||s==State.ILLQ_OR_DATA_GAP||s==State.VOLATILITY_SHOCK;}
    /** State transition is pure and can be committed atomically by the caller.
     * Two new completed bins confirm directional/range states, minimum dwell two.
     * No additional confirmation on duplicate higher-timeframe close. Gaps reset persistence. */
    public static Snapshot advance(Snapshot previous,Observation o,long at,String scope){
        if(at<o.decision||scope==null||scope.isEmpty())throw new IllegalArgumentException("Invalid observation publication");
        if(previous!=null&&(!previous.market.equals(o.market)||!previous.scope.equals(scope)||o.origin<=previous.origin||at<previous.publishedAt))throw new IllegalArgumentException("Unordered regime observation");
        boolean continuous=previous!=null&&o.origin==previous.origin+MIN;
        List<Track> tracks=new ArrayList<>();
        for(Reading r:o.readings){
            Track p=continuous?previous.at(r.minutes):null;
            State raw=r.raw;
            if(immediate(raw)){
                boolean changed=p==null||p.confirmed!=raw;
                tracks.add(new Track(r,raw,raw,State.UNKNOWN,changed?at:p.knownAt,changed?at:p.confirmedAt,0,changed?r.close:p.confirmedClose,changed?1:p.dwell+(r.close>p.reading.close?1:0),0,changed));continue;
            }
            if(p!=null&&r.close==p.reading.close){
                // No second confirmation from the same closed bin. If availability changed,
                // hold a transition until a genuinely new completed bin can confirm it.
                if(r.raw!=p.reading.raw)tracks.add(new Track(r,State.TRANSITION,p.confirmed,r.raw,p.knownAt,p.confirmedAt,at,p.confirmedClose,p.dwell,0,false));
                else tracks.add(new Track(r,p.state,p.confirmed,p.pending,p.knownAt,p.confirmedAt,p.pendingAt,p.confirmedClose,p.dwell,p.pendingCount,false));
                continue;
            }
            if(p!=null&&r.close!=p.reading.close+r.minutes*MIN)p=null;
            State confirmed=p==null?State.UNKNOWN:p.confirmed;
            int dwell=p==null?0:p.dwell+1;
            long confirmedAt=p==null?0:p.confirmedAt,confirmedClose=p==null?0:p.confirmedClose,known=p==null?0:p.knownAt;
            if(raw==confirmed&&raw!=State.TRANSITION){tracks.add(new Track(r,raw,confirmed,State.UNKNOWN,known,confirmedAt,0,confirmedClose,dwell,0,false));continue;}
            if(raw==State.TRANSITION){tracks.add(new Track(r,State.TRANSITION,confirmed,State.TRANSITION,known,confirmedAt,p!=null&&p.pending==raw?p.pendingAt:at,confirmedClose,dwell,0,false));continue;}
            int pending=p!=null&&p.pending==raw?p.pendingCount+1:1;
            long since=p!=null&&p.pending==raw?p.pendingAt:at;
            if(pending>=2&&(confirmed==State.UNKNOWN||dwell>=2)){tracks.add(new Track(r,raw,raw,State.UNKNOWN,since,at,0,r.close,1,0,true));}
            else tracks.add(new Track(r,State.TRANSITION,confirmed,raw,known,confirmedAt,since,confirmedClose,dwell,pending,false));
        }
        return new Snapshot(o,scope,at,tracks);
    }
}
