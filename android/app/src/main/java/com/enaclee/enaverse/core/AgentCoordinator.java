package com.enaclee.enaverse.core;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
/** Fixed single-owner lanes. Live sampling is not queued behind cross-market or research jobs. */
public final class AgentCoordinator implements AutoCloseable {
    private static final class Lane {
        final ScheduledThreadPoolExecutor executor;
        final AtomicLong start=new AtomicLong(),max=new AtomicLong(),runs=new AtomicLong(),failures=new AtomicLong();
        final LatencyWindow latency=new LatencyWindow(256);
        volatile String lastFailureType="";
        Lane(String name,int priority){executor=new ScheduledThreadPoolExecutor(1,r->{Thread t=new Thread(r,name);t.setDaemon(true);t.setPriority(priority);return t;});executor.setRemoveOnCancelPolicy(true);executor.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);}
        void run(Runnable task){long at=System.nanoTime();start.set(at);try{if(!Thread.currentThread().isInterrupted())task.run();}catch(RuntimeException e){lastFailureType=e.getClass().getName();failures.incrementAndGet();}finally{long ns=System.nanoTime()-at;max.accumulateAndGet(ns,Math::max);latency.add(ns);runs.incrementAndGet();start.set(0);}}
        long age(){long t=start.get();return t==0?0:Math.max(0,(System.nanoTime()-t)/1000000);}
        String report(){return "age="+age()+" ms · max="+max.get()/1000000+" · runs="+runs.get()+" · failures="+failures.get()+" · "+latency.snapshot().report()+(lastFailureType.isEmpty()?"":" · last failure="+lastFailureType);}
        org.json.JSONObject json()throws org.json.JSONException{return new org.json.JSONObject().put("running_ms",age()).put("runs",runs.get()).put("failures",failures.get()).put("last_failure_type",lastFailureType).put("max_ns",max.get()).put("latency",latency.snapshot().json()).put("terminated",executor.isTerminated());}
    }
    private final Lane live=new Lane("ena-live",Thread.NORM_PRIORITY),analytics=new Lane("ena-analytics",Thread.NORM_PRIORITY-1),research=new Lane("ena-research",Thread.NORM_PRIORITY-2);
    private final AtomicLong deferrals=new AtomicLong(),resourcePauses=new AtomicLong(),policyErrors=new AtomicLong();
    private boolean started,closed;private int consecutiveDeferrals;private volatile int budgetMode;
    public synchronized void start(Runnable market,Runnable scalp,Runnable flow){start(market,()->{},scalp,flow,()->0);}
    public synchronized void start(Runnable market,Runnable scalp,Runnable flow,java.util.function.IntSupplier budget){start(market,()->{},scalp,flow,budget);}
    public synchronized void start(Runnable capture,Runnable compute,Runnable laboratory,Runnable maintenance,java.util.function.IntSupplier budget){
        if(started||closed)throw new IllegalStateException("coordinator lifecycle");started=true;
        live.executor.scheduleWithFixedDelay(()->live.run(capture),0,50,TimeUnit.MILLISECONDS);
        analytics.executor.scheduleWithFixedDelay(()->analytics.run(compute),0,5,TimeUnit.SECONDS);
        analytics.executor.scheduleWithFixedDelay(()->analytics.run(maintenance),15,15,TimeUnit.SECONDS);
        research.executor.scheduleWithFixedDelay(()->{
            int mode;try{mode=budget.getAsInt();if(mode<0||mode>2)throw new IllegalStateException("Resource mode");}catch(RuntimeException e){policyErrors.incrementAndGet();mode=2;}
            budgetMode=mode;if(mode>=2){resourcePauses.incrementAndGet();consecutiveDeferrals=0;return;}
            if((live.age()>2000||analytics.age()>2000)&&consecutiveDeferrals<3){consecutiveDeferrals++;deferrals.incrementAndGet();return;}
            consecutiveDeferrals=0;research.run(laboratory);
        },2,2,TimeUnit.SECONDS);
    }
    /** Only one outstanding job, shared executor, bounded queue independent of market count. */
    public synchronized void scheduleMinutes(Runnable work,java.util.function.IntSupplier budget){
        if(!started||closed||minutesScheduled)throw new IllegalStateException("minute worker lifecycle");
        minutesScheduled=true;
        analytics.executor.scheduleWithFixedDelay(()->analytics.run(()->{
            int mode=budget.getAsInt();
            if(mode<0||mode>=2){minutePauses.incrementAndGet();return;}
            if(live.age()>1000){minuteDeferrals.incrementAndGet();return;}
            work.run();
        }),500,350,TimeUnit.MILLISECONDS);
    }
    private boolean minutesScheduled;
    private final AtomicLong minutePauses=new AtomicLong(),minuteDeferrals=new AtomicLong();
    public String report(){return "Агенты: AutoScalp · "+live.report()+"\nАналитика/архив · "+analytics.report()+"\nИсследования · "+research.report()+" · deferrals="+deferrals.get()+" · resource pauses="+resourcePauses.get()+" · policy errors="+policyErrors.get()+" · budget="+budgetMode;}
    public org.json.JSONObject json()throws org.json.JSONException{return new org.json.JSONObject().put("minute_pauses",minutePauses.get()).put("minute_deferrals",minuteDeferrals.get()).put("live",live.json()).put("analytics",analytics.json()).put("research",research.json()).put("deferrals",deferrals.get()).put("resource_pauses",resourcePauses.get()).put("policy_errors",policyErrors.get()).put("resource_mode",budgetMode);}
    public boolean terminated(){return live.executor.isTerminated()&&analytics.executor.isTerminated()&&research.executor.isTerminated();}
    public void close(){
        synchronized(this){if(!closed){closed=true;live.executor.shutdownNow();analytics.executor.shutdownNow();research.executor.shutdownNow();}}
        try{long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);for(Lane l:new Lane[]{live,analytics,research})l.executor.awaitTermination(Math.max(0,end-System.nanoTime()),TimeUnit.NANOSECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
