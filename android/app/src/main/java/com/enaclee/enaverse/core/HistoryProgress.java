package com.enaclee.enaverse.core;
import java.util.*;
/** Immutable per-instrument progress. Counts describe each completed page at inspection time,
 * not a guarantee of current completeness, exchange coverage or historical availability. */
public final class HistoryProgress{
    public static final int DAYS=14,BUDGET=4;
    public final HistoryPlan plan;
    public final int storedSlots,requests,cachedPages,emptyResponses;
    public HistoryProgress(HistoryPlan p,int slots,int requests,int cached,int empty){
        if(p==null||p.totalMinutes()>DAYS*1440||slots<0||slots>p.attemptedMinutes()||requests<0||cached<0||empty<0||empty>requests
            ||requests>21||cached>21||requests+cached!=(p.attemptedMinutes()+HistoryPlan.PAGE_MINUTES-1)/HistoryPlan.PAGE_MINUTES)throw new IllegalArgumentException("Invalid history progress");
        this.plan=p;storedSlots=slots;this.requests=requests;cachedPages=cached;emptyResponses=empty;
    }
    public static HistoryProgress start(long now,long launch,long delivery){
        HistoryPlan p=HistoryPlan.startDays(now,launch,delivery,DAYS);
        return p==null?null:new HistoryProgress(p,0,0,0,0);
    }
    /** Called only after the actual DB transaction/inspection succeeds. */
    public HistoryProgress advance(int actualStoredSlots,boolean cached,int returned){
        if(plan.done())throw new IllegalStateException("History complete");
        int size=(int)((plan.cursor-plan.pageStart())/Market.MIN);
        if(actualStoredSlots<0||actualStoredSlots>size||returned<0||returned>size||cached&&(actualStoredSlots!=size||returned!=0))throw new IllegalArgumentException("History page counters");
        return new HistoryProgress(plan.advance(),storedSlots+actualStoredSlots,requests+(cached?0:1),cachedPages+(cached?1:0),emptyResponses+(!cached&&returned==0?1:0));
    }
    public boolean compatible(long now,long launch,long delivery){
        if(now<plan.end)return false;
        long lower=launch==0?0:((launch-1)/Market.MIN+1)*Market.MIN;
        long upper=delivery==0?Long.MAX_VALUE:delivery/Market.MIN*Market.MIN;
        return plan.floor>=lower&&plan.end<=upper;
    }
    /** Deterministic sorted rotation after the persisted last attempted key, even if it was removed. */
    public static List<String> rotate(List<String> active,String after){
        if(active.size()>32||new HashSet<>(active).size()!=active.size())throw new IllegalArgumentException("History market bounds");
        List<String> sorted=new ArrayList<>(active);Collections.sort(sorted);
        int start=0;if(after!=null){while(start<sorted.size()&&sorted.get(start).compareTo(after)<=0)start++;}
        List<String> out=new ArrayList<>(sorted.size());for(int i=0;i<sorted.size();i++)out.add(sorted.get((start+i)%sorted.size()));
        return Collections.unmodifiableList(out);
    }
    public String summary(){return (plan.done()?"Диапазон просмотрен":"Загрузка продолжается")+" · проверено "+plan.attemptedMinutes()+"/"+plan.totalMinutes()+" M1 · найдено в обработанных окнах "+storedSlots+" · запросы "+requests+" · уже в БД "+cachedPages+" · пустые ответы "+emptyResponses;}
}
