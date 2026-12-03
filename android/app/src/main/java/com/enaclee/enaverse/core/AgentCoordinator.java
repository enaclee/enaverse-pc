package com.enaclee.enaverse.core;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
/** Two bounded periodic lanes; no task fan-out per market, no unbounded submitted work. */
public final class AgentCoordinator implements AutoCloseable {
    private final ScheduledThreadPoolExecutor live=lane("ena-live"),research=lane("ena-research");
    private final AtomicLong liveStart=new AtomicLong(),researchStart=new AtomicLong(),liveMax=new AtomicLong(),researchMax=new AtomicLong();
    private static ScheduledThreadPoolExecutor lane(String name){ScheduledThreadPoolExecutor e=new ScheduledThreadPoolExecutor(1,r->{Thread t=new Thread(r,name);t.setDaemon(true);return t;});e.setRemoveOnCancelPolicy(true);e.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);e.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);return e;}
    private static void timed(Runnable task,AtomicLong start,AtomicLong max){long at=System.nanoTime();start.set(at);try{task.run();}finally{max.accumulateAndGet(System.nanoTime()-at,Math::max);start.set(0);}}
    public void start(Runnable market,Runnable scalp,Runnable flow){live.scheduleWithFixedDelay(()->timed(market,liveStart,liveMax),0,5,TimeUnit.SECONDS);live.scheduleWithFixedDelay(()->timed(flow,liveStart,liveMax),15,15,TimeUnit.SECONDS);research.scheduleWithFixedDelay(()->timed(scalp,researchStart,researchMax),2,2,TimeUnit.SECONDS);}
    private static long age(AtomicLong a){long t=a.get();return t==0?0:Math.max(0,(System.nanoTime()-t)/1000000);}
    public String report(){long l=age(liveStart),r=age(researchStart);return "Агенты: market/data/flow · research/validation · live "+l+" ms (max "+liveMax.get()/1000000+") · research "+r+" ms (max "+researchMax.get()/1000000+")"+(l>30000||r>30000?" · долгий расчёт":"");}
    public void close(){live.shutdownNow();research.shutdownNow();}
}
