package com.enaclee.enaverse.core;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
/** Two bounded periodic lanes; no task fan-out per market, no unbounded submitted work. */
public final class AgentCoordinator implements AutoCloseable {
    private final ScheduledThreadPoolExecutor live=lane("ena-live",Thread.NORM_PRIORITY),research=lane("ena-research",Thread.NORM_PRIORITY-1);
    private final AtomicLong deferrals=new AtomicLong(),failures=new AtomicLong(),resourcePauses=new AtomicLong();
    private final LatencyWindow liveLatency=new LatencyWindow(256),researchLatency=new LatencyWindow(256);
    
    private boolean started=false,closed=false;
    private int consecutiveDeferrals=0;private volatile int budgetMode;
    private final AtomicLong liveStart=new AtomicLong(),researchStart=new AtomicLong(),liveMax=new AtomicLong(),researchMax=new AtomicLong();
    private static ScheduledThreadPoolExecutor lane(String name,int priority){ScheduledThreadPoolExecutor e=new ScheduledThreadPoolExecutor(1,r->{Thread t=new Thread(r,name);t.setDaemon(true);t.setPriority(priority);return t;});e.setRemoveOnCancelPolicy(true);e.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);e.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);return e;}
    private void timed(Runnable task,AtomicLong start,AtomicLong max){
        long at=System.nanoTime();start.set(at);
        try{if(!Thread.currentThread().isInterrupted())task.run();}
        catch(RuntimeException e){failures.incrementAndGet();}
        finally{long ns=System.nanoTime()-at;max.accumulateAndGet(ns,Math::max);(start==liveStart?liveLatency:researchLatency).add(ns);start.set(0);}
    }
    public synchronized void start(Runnable market,Runnable scalp,Runnable flow){start(market,scalp,flow,()->0);}
    public synchronized void start(Runnable market,Runnable scalp,Runnable flow,java.util.function.IntSupplier budget){if(started||closed)throw new IllegalStateException("coordinator lifecycle");started=true;live.scheduleWithFixedDelay(()->timed(market,liveStart,liveMax),0,5,TimeUnit.SECONDS);live.scheduleWithFixedDelay(()->timed(flow,liveStart,liveMax),15,15,TimeUnit.SECONDS);research.scheduleWithFixedDelay(()->{int mode;try{mode=budget.getAsInt();}catch(RuntimeException e){failures.incrementAndGet();mode=1;}budgetMode=mode;if(mode>=2){resourcePauses.incrementAndGet();consecutiveDeferrals=0;return;}if(age(liveStart)>2000&&consecutiveDeferrals<3){consecutiveDeferrals++;deferrals.incrementAndGet();return;}consecutiveDeferrals=0;timed(scalp,researchStart,researchMax);},2,2,TimeUnit.SECONDS);}
    private static long age(AtomicLong a){long t=a.get();return t==0?0:Math.max(0,(System.nanoTime()-t)/1000000);}
    public String report(){long l=age(liveStart),r=age(researchStart);return "Агенты: market/data/flow · research/validation · live "+l+" ms (max "+liveMax.get()/1000000+") · research "+r+" ms (max "+researchMax.get()/1000000+")"+" · отложено="+deferrals.get()+" · resource pauses="+resourcePauses.get()+" · budget="+budgetMode+" · errors="+failures.get()+" · live "+liveLatency.snapshot().report()+" · research "+researchLatency.snapshot().report()+(l>30000||r>30000?" · долгий расчёт":"");}
    public boolean terminated(){return live.isTerminated()&&research.isTerminated();}
    public void close(){synchronized(this){if(closed)return;closed=true;live.shutdownNow();research.shutdownNow();}
        try{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);live.awaitTermination(5,TimeUnit.SECONDS);research.awaitTermination(Math.max(0,end-System.nanoTime()),TimeUnit.NANOSECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}

}
