package com.enaclee.enaverse.core;
import java.io.*;
import java.security.*;
import java.util.*;
import org.json.*;
/** Immutable bounded closed-M1 replay frame, separate from live state and model journals.
 * Historical coverage diagnostics are retrospective; only eligible() is a model input. */
public final class ReplayWindow {
    public static final int MAX_MINUTES=20160;
    public static final String VERSION="m1-observed-v1";
    public enum Quality { ELIGIBLE, MISSING, UNKNOWN_LINEAGE, INVALID_LINEAGE, LATE, CONFLICT_KNOWN }
    public static final class Observation {
        public final Market.Bar bar;
        public final String source;
        public final long received,available;
        public Observation(Market.Bar b,String source,long received,long available){this.bar=Objects.requireNonNull(b);this.source=source;this.received=received;this.available=available;}
        public Quality quality(long decision,long firstConflictReceipt){
            if(source==null||received==0||available==0)return Quality.UNKNOWN_LINEAGE;
            if(!Arrays.asList("WS_CONFIRMED","REST_HISTORY","REST_RESEARCH").contains(source)||received<bar.t+Market.MIN||available<received)return Quality.INVALID_LINEAGE;
            if(available>decision)return Quality.LATE;
            if(firstConflictReceipt>0&&firstConflictReceipt<=decision)return Quality.CONFLICT_KNOWN;
            return Quality.ELIGIBLE;
        }
    }
    public static final class Builder {
        private final String market;private final long decision,start,end;
        private final int minutes;
        private final NavigableMap<Long,Observation> eligible=new TreeMap<>();
        private final EnumMap<Quality,Integer> counts=new EnumMap<>(Quality.class);
        private final Set<Long> seen=new HashSet<>();
        public Builder(String market,long decision,int minutes){
            if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||minutes<1||minutes>MAX_MINUTES||decision<=0)throw new IllegalArgumentException("Invalid replay bounds");
            this.market=market;this.decision=decision;this.minutes=minutes;end=decision/Market.MIN*Market.MIN;start=end-minutes*Market.MIN;
            if(start<=0)throw new IllegalArgumentException("Replay starts before data epoch");
            for(Quality q:Quality.values())counts.put(q,0);
        }
        public long start(){return start;}public long end(){return end;}
        public void add(Observation o,long firstConflictReceipt){
            long t=o.bar.t;if(t<start||t>=end||!seen.add(t))throw new IllegalArgumentException("Invalid or duplicate replay observation");
            Quality q=o.quality(decision,firstConflictReceipt);counts.put(q,counts.get(q)+1);if(q==Quality.ELIGIBLE)eligible.put(t,o);
        }
        public ReplayWindow finish(){
            EnumMap<Quality,Integer> c=new EnumMap<>(counts);c.put(Quality.MISSING,minutes-seen.size());
            return new ReplayWindow(market,decision,start,end,minutes,eligible,c);
        }
    }
    public final String market,inputSha256;
    public final long decision,start,end;
    public final int minutes;
    private final NavigableMap<Long,Observation> observations;
    private final Map<Quality,Integer> retrospective;
    private ReplayWindow(String market,long decision,long start,long end,int minutes,NavigableMap<Long,Observation> obs,Map<Quality,Integer> counts){
        this.market=market;this.decision=decision;this.start=start;this.end=end;this.minutes=minutes;
        observations=Collections.unmodifiableNavigableMap(new TreeMap<>(obs));retrospective=Collections.unmodifiableMap(new EnumMap<>(counts));inputSha256=hash();
    }
    public NavigableMap<Long,Market.Bar> eligible(){NavigableMap<Long,Market.Bar> out=new TreeMap<>();for(Observation o:observations.values())out.put(o.bar.t,o.bar);return Collections.unmodifiableNavigableMap(out);}
    /** Latest recorded availability over the exact eligible contiguous suffix. */
    public long availabilitySince(long from){
        if(from<start||from>=end||from%Market.MIN!=0)return 0;
        long latest=0;for(long t=from;t<end;t+=Market.MIN){Observation o=observations.get(t);if(o==null)return 0;latest=Math.max(latest,o.available);}return latest;
    }
    public long latestAvailability(){long t=0;for(Observation o:observations.values())t=Math.max(t,o.available);return t;}
    public int count(Quality q){return retrospective.get(q);}
    public int contiguousTail(){int n=0;for(long t=end-Market.MIN;t>=start&&observations.containsKey(t);t-=Market.MIN)n++;return n;}
    private String hash(){
        try{
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(DataOutputStream d=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},digest))){
                d.writeUTF(VERSION);d.writeUTF(market);d.writeLong(decision);d.writeLong(start);d.writeLong(end);d.writeInt(observations.size());
                for(Observation o:observations.values()){Market.Bar b=o.bar;d.writeLong(b.t);d.writeDouble(b.o);d.writeDouble(b.h);d.writeDouble(b.l);d.writeDouble(b.c);d.writeDouble(b.v);d.writeUTF(o.source);d.writeLong(o.received);d.writeLong(o.available);}
            }
            StringBuilder s=new StringBuilder();for(byte b:digest.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
        }catch(IOException|GeneralSecurityException e){throw new IllegalStateException("Replay hash failed",e);}
    }
    public JSONObject json(boolean rows)throws JSONException{
        JSONObject coverage=new JSONObject();for(Quality q:Quality.values())coverage.put(q.name(),count(q));
        JSONObject out=new JSONObject().put("version",VERSION).put("market",market).put("decision_ms",decision).put("start_ms",start).put("end_exclusive_ms",end).put("expected_minutes",minutes).put("eligible_minutes",observations.size()).put("contiguous_tail_minutes",contiguousTail()).put("input_sha256",inputSha256)
            .put("retrospective_coverage",coverage).put("coverage_scope","Current archive diagnosis only; not decision-time model input. Missing, unknown and late observations were not available as model inputs.")
            .put("limitations","Closed M1 only; local recorded store availability; conflict exclusion uses first recorded receipt, not exact durable commit. No book, trades or live feature replay. No accuracy claim.");
        if(rows){if(minutes>180)throw new IllegalArgumentException("Replay row output limited to 180 minutes");JSONArray a=new JSONArray();for(Observation o:observations.values()){Market.Bar b=o.bar;a.put(new JSONArray().put(b.t).put(b.o).put(b.h).put(b.l).put(b.c).put(b.v).put(o.source).put(o.received).put(o.available));}out.put("columns",new JSONArray(Arrays.asList("open_ms","open","high","low","close","volume","source","received_at_ms","available_at_ms"))).put("eligible_rows",a);}
        return out;
    }
}
