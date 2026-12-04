package com.enaclee.enaverse.core;
import android.content.Context;
import com.enaclee.enaverse.data.*;
import java.io.File;

/** One bounded retest on the existing research lane. No extra thread and no automatic initial discovery. */
public final class HypothesisScheduler implements AutoCloseable{
    private static final long POLL=15*Market.MIN;
    private final Context app;private final String marketDb;private final HypothesisJournal journal;
    private final File datasets,multi;private long lastPoll=Long.MIN_VALUE,lastRun=Long.MIN_VALUE;
    private volatile String status="L09 · ожидание задания";private boolean closed,recovered;
    public HypothesisScheduler(Context c,String marketDb,String evidenceDb){
        app=c.getApplicationContext();this.marketDb=marketDb;journal=new HypothesisJournal(app,evidenceDb);
        datasets=new File(app.getFilesDir(),"research-datasets");multi=new File(app.getFilesDir(),"hypothesis-multi");
    }
    public static boolean due(long now,long last,long interval){return now>0&&(last==Long.MIN_VALUE||now>=last&&now-last>=interval);}
    public synchronized void tick(String market,int budget,long now){
        if(closed||budget!=0||market==null||market.isEmpty()||!due(now,lastPoll,POLL)||Thread.currentThread().isInterrupted())return;
        lastPoll=now;
        try{
            if(!recovered){journal.recoverInterrupted();recovered=true;}
            HypothesisJournal.Pending p=journal.pending(market);long end=now/Market.MIN*Market.MIN;
            if(p==null){status="L09 · нет ожидающих повторных заданий";return;}
            if(!HypothesisWorker.ready(p,end,now)||!due(now,lastRun,HypothesisJournal.COOLDOWN)){status="L09 · ожидание нового окна / cooldown";return;}
            lastRun=now;
            try(Store snapshot=new Store(app,marketDb)){
                HypothesisWorker.fresh(app,snapshot,journal,market,p.scope,p.horizon,end,datasets,multi,true);
                status="L09 · повторная проверка завершена; см. архив";
            }
        }catch(Exception e){status="L09 · "+e.getClass().getSimpleName()+": "+e.getMessage();}
    }
    public String report(){return status;}
    @Override public synchronized void close(){closed=true;journal.close();}
}
