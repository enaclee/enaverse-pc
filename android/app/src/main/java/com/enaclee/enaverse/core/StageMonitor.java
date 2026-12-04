package com.enaclee.enaverse.core;
import java.util.*;
import java.util.function.Supplier;
/** Deterministic supervised tasks, not autonomous LLM agents. No per-market threads. */
public final class StageMonitor {
    private static class Stat{long calls,failed,nanos;String error="";}
    private final Map<String,Stat> stats=new LinkedHashMap<>();
    public <T> T run(String name,Supplier<T> task){
        long start=System.nanoTime();String error=null;
        try{return task.get();}catch(RuntimeException e){error=e.getClass().getSimpleName()+": "+e.getMessage();return null;}
        finally{synchronized(this){Stat s=stats.computeIfAbsent(name,k->new Stat());s.calls++;s.nanos+=System.nanoTime()-start;if(error!=null){s.failed++;s.error=error;}}}
    }
    public synchronized String report(){StringBuilder b=new StringBuilder();for(Map.Entry<String,Stat> e:stats.entrySet()){Stat s=e.getValue();b.append("\n").append(e.getKey()).append(" · ").append(s.calls).append(" задач / ").append(s.failed).append(" ошибок · avg ").append(String.format(Locale.US,"%.2f",s.nanos/1e6/s.calls)).append(" ms");if(!s.error.isEmpty())b.append(" · last error ").append(s.error);}return b.toString();}
}
