package com.enaclee.enaverse.data;

import android.os.SystemClock;
import com.enaclee.enaverse.core.Engine;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.VenueMatrix;
import java.io.File;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Owned by one user-initiated service session. The network never calls the UI or the Bybit writer. */
public final class VenueSession {
    private final Engine engine;
    private final VenueHistory history;
    private final ScheduledThreadPoolExecutor worker=new ScheduledThreadPoolExecutor(1,
        r->new Thread(r,"ENAVERSE-compare"));
    private volatile String requested="";
    private volatile VenueMatrix.Frame latest;
    private volatile String issue="";
    private String current="";
    private VenueFeed feed;
    private VenueMatrix matrix;
    private String segment;
    private long retryAt;
    private String retryMarket="";
    private int failures;
    public VenueSession(Engine engine,File files){
        this.engine=engine;history=new VenueHistory(files);
        worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        worker.scheduleWithFixedDelay(this::step,0,400,TimeUnit.MILLISECONDS);
    }
    public void select(String id){
        if(!requested.equals(id)){latest=null;issue="";requested=id==null?"":id;}
    }
    public String issue(){return issue;}
    public VenueMatrix.Frame get(String id){
        VenueMatrix.Frame f=latest;
        return f!=null&&id.equals(requested)&&id.equals(f.market)?f:null;
    }
    private void disconnect(){
        VenueFeed old=feed;
        current="";matrix=null;feed=null;latest=null;
        if(old!=null)old.stop();
    }
    private void connect(Market m){
        boolean linear=m.category.equals("linear");
        VenueMatrix target=new VenueMatrix(m.id,VenueFeed.names(linear));
        segment=java.util.UUID.randomUUID().toString();
        feed=new VenueFeed(new VenueFeed.Listener(){
            @Override public void status(String name,String why){target.status(name,why);}
            @Override public void trade(String name,double price,long at,long received){
                target.trade(name,price,at,received,SystemClock.elapsedRealtime());
            }
        });
        matrix=target;
        feed.start(m.symbol,linear);
        current=m.id;issue="";
    }
    private void step(){
        try{
            String id=requested;
            if(!retryMarket.equals(id)){retryAt=0;failures=0;retryMarket=id;}
            if(SystemClock.elapsedRealtime()<retryAt)return;
            if(!id.equals(current)){
                disconnect();
                if(id.isEmpty())return;
                for(Market m:Market.activeDefaults())if(id.equals(m.id)){connect(m);break;}
            }
            if(matrix==null)return;
            VenueMatrix.Print ref=engine.latestBybitTrade(id,System.currentTimeMillis(),SystemClock.elapsedRealtime());
            VenueMatrix.Frame f=matrix.sample(ref,System.currentTimeMillis(),SystemClock.elapsedRealtime());
            if(!id.equals(requested))return;
            latest=f;failures=0;retryAt=0;
            if(f.sample&&f.count>0){
                try{history.append(f,segment);issue="";}
                catch(Exception e){issue="Архив сравнения недоступен";}
            }
        }catch(RuntimeException failure){
            int delay=Math.min(60,2<<Math.min(5,failures++));
            retryAt=SystemClock.elapsedRealtime()+delay*1000L;
            latest=null;issue="Сбой сравнения · повтор через "+delay+" с";
            disconnect();
        }
    }
    /** Wait only on the service cleanup lane. All archive writes finish before ZIP export. */
    public boolean close(){
        requested="";
        worker.shutdown();
        try{
            if(!worker.awaitTermination(4,TimeUnit.SECONDS)){
                worker.shutdownNow();
                if(!worker.awaitTermination(2,TimeUnit.SECONDS))return false;
            }
            disconnect();return true;
        }catch(InterruptedException ex){Thread.currentThread().interrupt();worker.shutdownNow();return false;}
    }
}
