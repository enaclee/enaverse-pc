package com.enaclee.enaverse.core;
import java.util.*;
import java.util.function.IntSupplier;
/** Fixed DAG on the existing research lane. No new threads, dynamic submissions or retries of side effects.
 * Each cycle invokes each eligible node at most once; worker-level identity/dedup remains authoritative. */
public final class ResearchTaskGraph{
    public enum Node{VALIDATOR,MARKET_STATE,SHADOW,RESEARCH,MEMORY}
    public enum State{NOT_RUN,NO_PLAN,WAITING_WINDOW,DATA_UNAVAILABLE,RECORDED,ALREADY_RECORDED,COMPLETED,FAILED,DEPENDENCY,RESOURCE_DEFERRED,CANCELLED}
    public interface ShadowWork{State run()throws Exception;}
    public interface Work{void run()throws Exception;}
    private final EnumMap<Node,State> last=new EnumMap<>(Node.class);
    private final EnumMap<Node,Long> count=new EnumMap<>(Node.class);
    private final EnumMap<Node,String> reason=new EnumMap<>(Node.class);
    private final EnumMap<Node,LatencyWindow> latency=new EnumMap<>(Node.class);
    private long cycles;
    // Resource modes: 0 normal, 1 economy, 2 hard pause. Unknown policy is fail-closed.
    private static int mode(IntSupplier budget){int value=budget.getAsInt();if(value<0||value>2)throw new IllegalStateException("unknown resource mode");return value;}
    public ResearchTaskGraph(){for(Node n:Node.values()){last.put(n,State.NOT_RUN);count.put(n,0L);latency.put(n,new LatencyWindow(128));}}
    private synchronized void record(Node n,State s,String r,long elapsed){last.put(n,s);reason.put(n,r);count.put(n,count.get(n)+1);if(elapsed>=0)latency.get(n).add(elapsed);}
    public void run(IntSupplier budget,Work validator,Work market,Work shadow,Work research,Work memory){
        runObserved(budget,validator,market,()->{shadow.run();return State.COMPLETED;},research,memory);
    }
    public void runObserved(IntSupplier budget,Work validator,Work market,ShadowWork shadow,Work research,Work memory){
        Work[] tasks={validator,market,null,research,memory};EnumMap<Node,State> states=new EnumMap<>(Node.class);synchronized(this){cycles++;}
        boolean cancelled=false;
        for(Node n:Node.values()){
            State state;String why="";long elapsed=-1;
            if(cancelled||Thread.currentThread().isInterrupted()){state=State.CANCELLED;why=cancelled?"previous node cancelled":"interrupted";}
            else{
                int resource=-1;
                try{resource=mode(budget);}catch(RuntimeException e){why="resource policy unavailable: "+e.getClass().getSimpleName();}
                if(Thread.currentThread().isInterrupted()){state=State.CANCELLED;why="interrupted";}
                else if(resource<0||resource==2){state=State.RESOURCE_DEFERRED;if(why.isEmpty())why="hard resource pause";}
                else if(n==Node.MEMORY&&states.get(Node.RESEARCH)!=State.COMPLETED){state=State.DEPENDENCY;why="research node not completed";}
                else if(n.ordinal()>=Node.RESEARCH.ordinal()&&resource==1){state=State.RESOURCE_DEFERRED;why="optional work";}
                else{
                    long start=System.nanoTime();try{
                        if(n==Node.SHADOW)state=Objects.requireNonNull(shadow.run(),"Missing shadow outcome");
                        else {tasks[n.ordinal()].run();state=State.COMPLETED;}
                        if(Thread.currentThread().isInterrupted()){state=State.CANCELLED;why="interrupted";}
                    }
                    catch(InterruptedException e){Thread.currentThread().interrupt();state=State.CANCELLED;why="interrupted";}
                    catch(java.util.concurrent.CancellationException e){state=State.CANCELLED;why="cooperative cancellation";}
                    catch(Exception e){state=State.FAILED;why=e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage());if(why.length()>160)why=why.substring(0,160);}
                    finally{elapsed=System.nanoTime()-start;}
                }
            }
            if(state==State.CANCELLED)cancelled=true;
            states.put(n,state);record(n,state,why,elapsed);
        }
    }
    public synchronized State state(Node n){return last.get(n);}
    public synchronized String report(){StringBuilder s=new StringBuilder("Research task graph · cycles=").append(cycles);for(Node n:Node.values())s.append("\n").append(n).append(" · ").append(last.get(n)).append(" · cycles=").append(count.get(n)).append(" · ").append(latency.get(n).snapshot().report()).append(" · ").append(reason.getOrDefault(n,""));return s.toString();}
}
