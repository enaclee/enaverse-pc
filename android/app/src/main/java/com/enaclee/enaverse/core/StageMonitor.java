package com.enaclee.enaverse.core;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;
/** Registered deterministic workers. Monitoring is passive; never kills a thread or manufactures output. */
public final class StageMonitor {
    public enum Agent { DATA, MARKET, RESEARCH, VALIDATION, MEMORY }
    public enum Task {
        QUALITY(Agent.DATA,"data-quality"), STRUCTURE(Agent.MARKET,"structure"), LEVELS(Agent.MARKET,"level-study"),
        FRAMES(Agent.MARKET,"timeframes"), RETEST(Agent.MARKET,"retest"), ACTIVITY(Agent.MARKET,"price-activity"),
        CROSS(Agent.MARKET,"cross-market"), FLOW(Agent.MARKET,"cross-flow"), REGIME(Agent.RESEARCH,"observed-regime"),
        SCALP(Agent.RESEARCH,"cscalp"), MICRO(Agent.RESEARCH,"micro-research"), LAG(Agent.RESEARCH,"lead-lag-hypothesis"),
        FORECAST(Agent.VALIDATION,"forecast"), EXPERIENCE(Agent.VALIDATION,"experience"), GRAPH(Agent.MEMORY,"evidence-graph"), LEDGER(Agent.MEMORY,"research-ledger");
        final Agent agent;final String key;Task(Agent agent,String key){this.agent=agent;this.key=key;}
    }
    private static class Stat {
        long calls,failed,cancelled,empty,nanos,max,last,consecutive;
        String error="";final Map<Long,Long> active=new HashMap<>();final LatencyWindow latency=new LatencyWindow(256);
    }
    private final Map<String,Stat> stats=new LinkedHashMap<>();
    private long sequence;
    public StageMonitor(){for(Task t:Task.values())stats.put(t.key,new Stat());}
    public <T> T run(Task task,Supplier<T> work){return run(task.key,work);}
    /** Compatibility entry point for test/external workers. Bounded names avoid unbounded diagnostics. */
    public <T> T run(String name,Supplier<T> task){
        long start=System.nanoTime();final long ticket;final Stat stat;
        synchronized(this){String key=stats.containsKey(name)||stats.size()<64?name:"other";stat=stats.computeIfAbsent(key,k->new Stat());ticket=++sequence;stat.active.put(ticket,start);}
        String error=null;boolean cancelled=false,empty=false,completed=false;
        try{T value=task.get();empty=value==null;completed=true;return value;}
        catch(CancellationException e){cancelled=true;return null;}
        catch(RuntimeException e){error=e.getClass().getSimpleName()+": "+e.getMessage();return null;}
        finally{synchronized(this){long elapsed=Math.max(0,System.nanoTime()-start);stat.active.remove(ticket);stat.calls++;stat.latency.add(elapsed);stat.nanos+=elapsed;stat.last=elapsed;stat.max=Math.max(stat.max,elapsed);if(cancelled)stat.cancelled++;else if(error!=null||!completed){stat.failed++;stat.consecutive++;stat.error=error==null?"fatal task exit":error;}else{stat.consecutive=0;if(empty)stat.empty++;}}}
    }
    public static final class Health {
        public final long calls,failed,cancelled,empty,consecutive,activeMs,lastMs,maxMs;
        public final int running;
        Health(Stat s,long now){calls=s.calls;failed=s.failed;cancelled=s.cancelled;empty=s.empty;consecutive=s.consecutive;running=s.active.size();long age=0;for(long start:s.active.values())age=Math.max(age,now-start);activeMs=age/1000000;lastMs=s.last/1000000;maxMs=s.max/1000000;}
    }
    public synchronized Health health(Task task){return new Health(stats.get(task.key),System.nanoTime());}
    public synchronized String report(){StringBuilder b=new StringBuilder();long now=System.nanoTime();
        for(Agent a:Agent.values()){
            long calls=0,fail=0;int active=0;for(Task t:Task.values())if(t.agent==a){Stat s=stats.get(t.key);calls+=s.calls;fail+=s.failed;active+=s.active.size();}
            b.append("\n").append(a).append(" · ").append(calls).append(" задач · ").append(fail).append(" ошибок · активных ").append(active);
            for(Task t:Task.values())if(t.agent==a)append(b,t.key,stats.get(t.key),now);
        }
        for(Map.Entry<String,Stat> e:stats.entrySet()){boolean known=false;for(Task t:Task.values())if(t.key.equals(e.getKey())){known=true;break;}if(!known)append(b,e.getKey(),e.getValue(),now);}
        return b.toString();
    }
    private static void append(StringBuilder b,String key,Stat s,long now){Health h=new Health(s,now);b.append("\n  ").append(key).append(" · ").append(s.calls).append(" задач / ").append(s.failed).append(" ошибок · empty=").append(s.empty).append(" · cancel=").append(s.cancelled).append(" · avg ").append(String.format(Locale.US,"%.2f",s.calls==0?0:s.nanos/1e6/s.calls)).append(" ms · max ").append(h.maxMs).append(" ms");b.append(" · ").append(s.latency.snapshot().report());if(h.running>0)b.append(" · running ").append(h.activeMs).append(" ms");if(h.activeMs>30000)b.append(" · WATCHDOG");if(h.consecutive>=3)b.append(" · повторный отказ x").append(h.consecutive);if(!s.error.isEmpty())b.append(" · last error ").append(s.error);}
}
