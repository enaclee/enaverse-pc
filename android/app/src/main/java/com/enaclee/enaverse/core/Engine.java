package com.enaclee.enaverse.core;
import android.content.Context;
import java.util.*;
import java.util.concurrent.*;
import com.enaclee.enaverse.data.Store;
import static com.enaclee.enaverse.core.Market.*;
/** Single synchronized writer for market state. Expensive snapshot computation off the socket and UI threads. */
public final class Engine implements AutoCloseable {
    private static final int CAP=4500;
    private static class Feed{
        final Market market;final Book book=new Book();final VolumeProfile profile=new VolumeProfile();final NavigableMap<Long,Bar> bars;
        Quote quote;Bar forming;String error="Ожидание данных",rest="Ожидание REST",ack="Ожидание подписки";double mark=Double.NaN,index=Double.NaN,funding=Double.NaN,oi=Double.NaN;long derivTime=0;
        Feed(Market m,NavigableMap<Long,Bar> b){market=m;bars=b;}
    }
    public static final class View {
        public final Market market;public final Quote quote;public final List<Bar> bars;public final Bar forming;public final String error,rest,ack;public final double mark,index,funding,oi;public final long derivTime;public final Structure.Result structure;public final VolumeProfile.Result profile;public final Forecast.Result forecast;public final Map<String,Double> cross;public final String score;
        View(Feed f,long now,Structure.Result s,Forecast.Result fc,Map<String,Double> cross,String score){market=f.market;quote=f.quote!=null&&f.quote.fresh(now)?f.quote:null;bars=Structure.tail(f.bars,180);forming=f.forming!=null&&f.forming.t+MIN>now?f.forming:null;error=f.error;rest=f.rest;ack=f.ack;mark=f.mark;index=f.index;funding=f.funding;oi=f.oi;derivTime=f.derivTime;structure=s;profile=f.profile.result(now);forecast=fc;this.cross=cross;this.score=score;}
        public boolean barsFresh(long now){return !bars.isEmpty()&&now-bars.get(bars.size()-1).t-MIN<=120000&&now>=bars.get(bars.size()-1).t+MIN;}
    }
    private final Map<String,Feed> feeds=new LinkedHashMap<>();
    private final Store store;
    private final ScheduledExecutorService compute=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,Structure.Result> structures=new HashMap<>();
    private final Map<String,Forecast.Result> forecasts=new HashMap<>();
    private final Map<String,Map<String,Double>> correlations=new HashMap<>();
    private final Map<String,String> scores=new HashMap<>();
    private final Map<String,Long> published=new HashMap<>();
    private final Paper paper;
    private long revision=0,computed=-1;private boolean closed=false;private String computeError="",discovery="Ожидание списка срочных контрактов";
    private Runnable listener=()->{};
    public Engine(Context c){
        store=new Store(c.getApplicationContext());paper=new Paper(store);
        for(Market m:Market.defaults())add(m);
        compute.scheduleWithFixedDelay(()->{try{calculate();}catch(Exception e){synchronized(this){computeError=e.getClass().getSimpleName()+": "+e.getMessage();}changed();}},0,2,TimeUnit.SECONDS);
    }
    public synchronized void listen(Runnable r){listener=r==null?()->{}:r;}
    private void changed(){Runnable r;synchronized(this){r=listener;}r.run();}
    public synchronized boolean add(Market m){if(closed||feeds.containsKey(m.id)||feeds.size()>=32)return false;feeds.put(m.id,new Feed(m,store.load(m.id)));revision++;return true;}
    public synchronized List<Market> markets(){List<Market> list=new ArrayList<>();for(Feed f:feeds.values())list.add(f.market);return list;}
    public synchronized List<String> targets(){List<String> r=new ArrayList<>();for(Feed f:feeds.values())if(f.market.target)r.add(f.market.id);return r;}
    public synchronized void discovery(String s){discovery=s;changed();}
    public synchronized String discovery(){return discovery;}
    public synchronized String computeError(){return computeError;}
    public synchronized void connection(String category,String reason){
        for(Feed f:feeds.values())if(f.market.category.equals(category)){f.quote=null;f.forming=null;f.book.reset();f.profile.reset();f.derivTime=0;f.error=reason;f.ack=reason;}changed();
    }
    public synchronized void ack(String id,String state){Feed f=feeds.get(id);if(f!=null){f.ack=state;changed();}}
    public synchronized void error(String id,String state){Feed f=feeds.get(id);if(f!=null){f.error=state;changed();}}
    public synchronized void rest(String id,String state){Feed f=feeds.get(id);if(f!=null){f.rest=state;changed();}}
    public synchronized void book(String id,boolean snapshot,long u,long event,long now,double[][] b,double[][] a){
        Feed f=feeds.get(id);if(closed||f==null)return;
        try{Quote q=f.book.apply(snapshot,u,event,now,b,a);if(q!=null){f.quote=q;f.error=q.fresh(now)?"":"Устаревшая котировка";if(q.fresh(now)&&f.market.target)paper.quote(id,q,now);}}catch(IllegalArgumentException e){f.quote=null;f.error="Некорректный стакан: "+e.getMessage();}
        changed();
    }
    public synchronized void trades(String id,long t,double price,double size,boolean buy,String tradeId,long now){Feed f=feeds.get(id);if(!closed&&f!=null)f.profile.add(t,price,size,buy,tradeId,now);}
    public synchronized void ticker(String id,long t,Double mark,Double index,Double funding,Double oi){
        Feed f=feeds.get(id);if(closed||f==null||t<f.derivTime)return;
        if(mark!=null&&positive(mark))f.mark=mark;if(index!=null&&positive(index))f.index=index;if(funding!=null&&Double.isFinite(funding))f.funding=funding;if(oi!=null&&Double.isFinite(oi)&&oi>=0)f.oi=oi;f.derivTime=t;
    }
    public synchronized void candle(String id,Bar b,boolean confirmed,long now){
        Feed f=feeds.get(id);if(closed||f==null)return;
        if(!confirmed){if(b.t<=now&&b.t+MIN>now&&(f.bars.isEmpty()||b.t>f.bars.lastKey()))f.forming=b;}
        else if(b.t+MIN<=now+2000){insert(f,Collections.singletonList(b));if(f.forming!=null&&f.forming.t<=b.t)f.forming=null;}
        changed();
    }
    public synchronized void backfill(String id,List<Bar> bars){Feed f=feeds.get(id);if(!closed&&f!=null){insert(f,bars);f.rest="REST: "+bars.size()+" закрытых свечей";changed();}}
    private void insert(Feed f,Collection<Bar> bars){
        List<Bar> added=new ArrayList<>();for(Bar b:bars)if(!f.bars.containsKey(b.t))added.add(b);
        if(added.isEmpty())return;
        store.write(f.market.id,added);
        for(Bar b:added)f.bars.put(b.t,b);while(f.bars.size()>CAP)f.bars.pollFirstEntry();revision++;
    }
    public synchronized View view(String id,long now){
        Feed f=feeds.get(id);if(f==null)return null;Forecast.Result fc=forecasts.get(id);
        if(fc!=null&&fc.available()&&(!Objects.equals(published.get(id),fc.origin)||now>=fc.origin+Forecast.H*MIN||f.quote==null||!f.quote.fresh(now)))fc=null;
        return new View(f,now,structures.get(id),fc,correlations.getOrDefault(id,Collections.emptyMap()),scores.getOrDefault(id,"Ожидание"));
    }
    public synchronized String overview(long now){
        int q=0,b=0;for(Feed f:feeds.values()){if(f.quote!=null&&f.quote.fresh(now))q++;if(!f.bars.isEmpty()&&now-f.bars.lastKey()-MIN<=120000&&now>=f.bars.lastKey()+MIN)b++;}
        return "Свежие котировки "+q+"/"+feeds.size()+" · закрытые свечи "+b+"/"+feeds.size()+"\nCFD XAUUSD.s: не подключён (Android)\n"+discovery+(computeError.isEmpty()?"":"\nВычисления: "+computeError);
    }
    public synchronized String diagnostics(long now){
        StringBuilder s=new StringBuilder(overview(now));for(Feed f:feeds.values()){s.append("\n\n").append(f.market.id).append(" | ").append(f.ack).append(" | ").append(f.rest).append(" | ").append(f.error).append(" | bars=").append(f.bars.size()).append(" | quoteAge=").append(f.quote==null?"—":now-f.quote.event);}
        return s.toString();
    }
    private void calculate(){
        final Map<String,Market> ms=new LinkedHashMap<>();final Map<String,NavigableMap<Long,Bar>> hist=new LinkedHashMap<>();final long rev;
        synchronized(this){if(closed||computed==revision)return;rev=revision;for(Feed f:feeds.values()){ms.put(f.market.id,f.market);hist.put(f.market.id,new TreeMap<>(f.bars));}}
        long now=System.currentTimeMillis();Map<String,Structure.Result> ss=new HashMap<>();Map<String,Forecast.Result> ff=new HashMap<>();Map<String,Map<String,Double>> cc=new HashMap<>();
        for(Market m:ms.values()){
            NavigableMap<Long,Bar> h=hist.get(m.id);Structure.Result s=Structure.analyze(Structure.tail(h,600));if(s!=null)ss.put(m.id,s);
            if(!m.target||h.isEmpty())continue;
            Map<String,Double> edges=new LinkedHashMap<>();for(Market other:ms.values()){if(m.id.equals(other.id))continue;double r=CrossMarket.correlation(h,hist.get(other.id),h.lastKey(),0);if(Double.isFinite(r))edges.put(other.id,r);}
            cc.put(m.id,Collections.unmodifiableMap(edges));ff.put(m.id,Forecast.compute(ms,hist,m,now,s));
        }
        synchronized(this){
            if(closed)return;structures.clear();structures.putAll(ss);forecasts.clear();forecasts.putAll(ff);correlations.clear();correlations.putAll(cc);computed=rev;computeError="";
            for(Map.Entry<String,Forecast.Result> x:ff.entrySet()){
                Feed f=feeds.get(x.getKey());Forecast.Result r=x.getValue();long at=System.currentTimeMillis();
                // Do not publish a prospective observation unless it was recorded before its outcome.
                if(r.available()&&f!=null&&f.quote!=null&&f.quote.fresh(at)&&!f.bars.isEmpty()&&f.bars.lastKey()+MIN==r.origin&&store.forecast(x.getKey(),r,at)){published.put(x.getKey(),r.origin);paper.signal(x.getKey(),r,f.quote,at);}
                else if(r.available())forecasts.remove(x.getKey()); // no replacement of immutable logged curve
                scores.put(x.getKey(),store.score(x.getKey()));
            }
        }changed();
    }
    public synchronized void paperEnabled(boolean on){paper.enabled=on;changed();}
    public synchronized boolean paperEnabled(){return paper.enabled;}
    public synchronized String paperStatus(){return paper.status();}
    @Override public void close(){
        synchronized(this){closed=true;listener=()->{};}compute.shutdownNow();
        synchronized(this){store.close();}
    }
}
