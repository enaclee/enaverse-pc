package com.enaclee.enaverse.core;
import java.util.*;
/** Two known channels, bounded FIFO; overflow poisons the generation until recovery.
 * No disk, Engine monitor, network, or blocking capacity wait in offer. */
public final class IngressQueue implements AutoCloseable{
    public static final class Frame{
        public final String channel,raw;public final int generation;public final long utc,elapsed;public final boolean gap;
        Frame(String c,int g,String r,long u,long e,boolean gap){channel=c;generation=g;raw=r;utc=u;elapsed=e;this.gap=gap;}
    }
    private final int limit,charsLimit,frameLimit;
    private final ArrayDeque<Frame> queue=new ArrayDeque<>();
    private final LinkedHashMap<String,Frame> gaps=new LinkedHashMap<>();
    private final Map<String,Integer> poisoned=new HashMap<>(),generations=new HashMap<>();
    private int chars,peak;private long offered,accepted,lost,processed,stale,failed,gapCount,closedDrops;private boolean closed;
    private long rejectedClosed,rejectedStale,rejectedPoison,rejectedOverflow,evictedGap,evictedGeneration,evictedShutdown,taken,inFlight,completedApplied,completedIgnored,completedError,unexpectedDone;
    public IngressQueue(int limit,int charsLimit,int frameLimit){if(limit<1||limit>4096||frameLimit<1||charsLimit<frameLimit)throw new IllegalArgumentException("Ingress bounds");this.limit=limit;this.charsLimit=charsLimit;this.frameLimit=frameLimit;}
    private static void channel(String c){if(!"spot".equals(c)&&!"linear".equals(c))throw new IllegalArgumentException("Unknown channel");}
    /** Connection transition consumes queued old-generation frames, never newer ones. */
    public synchronized void advance(String c,int g){
        channel(c);if(g<generations.getOrDefault(c,-1))return;generations.put(c,g);
        for(Iterator<Frame> it=queue.iterator();it.hasNext();){Frame f=it.next();if(c.equals(f.channel)&&f.generation<g){chars-=f.raw.length();it.remove();stale++;evictedGeneration++;}}
        Frame gap=gaps.get(c);if(gap!=null&&gap.generation<g)gaps.remove(c);
    }
    public synchronized boolean offer(String c,int g,String raw,long utc,long elapsed){return offer(c,g,raw,utc,elapsed,()->{});}
    public synchronized boolean offer(String c,int g,String raw,long utc,long elapsed,Runnable onGap){
        channel(c);offered++;
        if(closed){closedDrops++;rejectedClosed++;return false;}
        if(g<generations.getOrDefault(c,-1)){stale++;rejectedStale++;return false;}
        if(poisoned.getOrDefault(c,-1)>=g){lost++;rejectedPoison++;return false;}
        if(raw==null||raw.length()>frameLimit||queue.size()>=limit||raw.length()>charsLimit-chars){
            lost++;rejectedOverflow++;gapCount++;poisoned.put(c,g);
            for(Iterator<Frame> it=queue.iterator();it.hasNext();){Frame f=it.next();if(c.equals(f.channel)){chars-=f.raw.length();it.remove();lost++;evictedGap++;}}
            gaps.put(c,new Frame(c,g,"",utc,elapsed,true));onGap.run();notifyAll();return false;
        }
        queue.addLast(new Frame(c,g,raw,utc,elapsed,false));chars+=raw.length();accepted++;peak=Math.max(peak,queue.size());notifyAll();return true;
    }
    public synchronized Frame take()throws InterruptedException{
        while(!closed&&gaps.isEmpty()&&queue.isEmpty())wait();
        if(closed)return null;
        if(!gaps.isEmpty()){Iterator<Frame> i=gaps.values().iterator();Frame f=i.next();i.remove();return f;}
        Frame f=queue.removeFirst();chars-=f.raw.length();taken++;inFlight++;return f;
    }
    public synchronized boolean poisoned(Frame f){return poisoned.getOrDefault(f.channel,-1)>=f.generation||generations.getOrDefault(f.channel,-1)>f.generation;}
    public synchronized void done(boolean applied,boolean error){if(inFlight==0){unexpectedDone++;return;}inFlight--;if(error){failed++;completedError++;}else if(applied){processed++;completedApplied++;}else{stale++;completedIgnored++;}}
    public synchronized long lost(){return lost;}
    public synchronized int depth(){return queue.size();}
    public synchronized org.json.JSONObject accounting()throws org.json.JSONException{
        long rejected=rejectedClosed+rejectedStale+rejectedPoison+rejectedOverflow;
        long evicted=evictedGap+evictedGeneration+evictedShutdown;
        long completed=completedApplied+completedIgnored+completedError;
        return new org.json.JSONObject().put("offered",offered).put("accepted",accepted).put("rejected_closed",rejectedClosed)
            .put("rejected_stale",rejectedStale).put("rejected_poisoned",rejectedPoison).put("rejected_overflow",rejectedOverflow)
            .put("evicted_gap",evictedGap).put("evicted_generation",evictedGeneration).put("evicted_shutdown",evictedShutdown)
            .put("queued",queue.size()).put("taken",taken).put("in_flight",inFlight)
            .put("applied",completedApplied).put("ignored",completedIgnored).put("processing_error",completedError)
            .put("unexpected_done",unexpectedDone).put("offered_balanced",offered==accepted+rejected)
            .put("accepted_balanced",accepted==evicted+queue.size()+inFlight+completed)
            .put("taken_balanced",taken==inFlight+completed)
            .put("scope","Disjoint raw-frame lifecycle; synthetic gap notifications excluded.");
    }
    public synchronized org.json.JSONObject json()throws org.json.JSONException{return new org.json.JSONObject().put("offered",offered).put("accepted",accepted).put("processed",processed).put("stale",stale).put("failed",failed).put("loss",lost).put("shutdown_drops",closedDrops).put("gap_count",gapCount).put("queue_depth",queue.size()).put("queue_capacity",limit).put("peak_depth",peak).put("queued_chars",chars).put("char_capacity",charsLimit).put("closed",closed).put("accounting",accounting()).put("scope","Counters overlap (loss includes previously accepted evicted frames); not an exclusive denominator");}
    public synchronized String report(){return "Ingress · offered="+offered+" · accepted="+accepted+" · processed="+processed+" · stale="+stale+" · failed="+failed+" · loss="+lost+" · shutdown="+closedDrops+" · gaps="+gapCount+" · queue="+queue.size()+"/"+limit+" · peak="+peak+" · chars="+chars+"/"+charsLimit;}
    @Override public synchronized void close(){if(closed)return;closed=true;closedDrops+=queue.size();evictedShutdown+=queue.size();queue.clear();gaps.clear();chars=0;notifyAll();}
}
