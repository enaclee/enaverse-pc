package com.enaclee.enaverse.data;
import android.content.Context;
import com.enaclee.enaverse.core.*;
import java.io.File;

/** Caller owns stopped maintenance or bounded research lane. */
public final class HypothesisWorker{
    private HypothesisWorker(){}
    public static final long WINDOW=4320*Market.MIN;
    public static long validationStart(long end){return end-WINDOW+4320L*3/5*Market.MIN;}
    private static void guard(Context c,String market,long start,long end,String peer){
        try(HoldoutRegistry held=new HoldoutRegistry(c,HoldoutRegistry.NAME)){held.requireUnused(market,start,end);if(peer!=null)held.requireUnused(peer,start,end);}
    }
    public static String saved(Context c,HypothesisJournal jobs,DatasetArchive.Verified v,boolean retest)throws Exception{
        guard(c,v.dataset.market,v.dataset.start,v.dataset.validationEnd,null);return jobs.run(HypothesisEngine.Input.single(v.dataset,v.sha256),retest);
    }
    public static String fresh(Context c,Store store,HypothesisJournal jobs,String market,String scope,int horizon,long end,File datasets,File multi,boolean retest)throws Exception{
        long start=end-WINDOW,train=validationStart(end),val=start+4320L*4/5*Market.MIN;
        if(!"SINGLE".equals(scope)&&!"MULTI".equals(scope)&&!"FLOW".equals(scope))throw new IllegalArgumentException("Unknown job scope");
        if("MULTI".equals(scope)){
            MultiMarketStudy.Dataset d=store.freezeMultiMarket(market,start,end);
            MultiMarketArchive.Verified v=MultiMarketArchive.saveVerified(multi,d);
            HypothesisEngine.Input in=HypothesisEngine.Input.multi(v.dataset,v.sha,horizon);
            guard(c,market,start,val,in.peerId);if(in.factorId!=null)guard(c,in.factorId,start,val,null);return jobs.run(in,retest);
        }
        guard(c,market,start,val,null);
        if("FLOW".equals(scope))return store.freezeFlowStudy(market,start,end,horizon,datasets,multi,jobs,retest);
        ResearchDataset d=store.freezeDataset(market,start,end,train,val,HypothesisEngine.LOOKBACK,horizon,horizon,30000);
        File f=DatasetArchive.save(datasets,d);return saved(c,jobs,DatasetArchive.open(datasets,f.getName()),retest);
    }
    public static boolean ready(HypothesisJournal.Pending p,long end,long now){
        return p!=null&&now>=p.created&&now-p.created>=HypothesisJournal.COOLDOWN&&validationStart(end)>=p.afterEnd;
    }
}
