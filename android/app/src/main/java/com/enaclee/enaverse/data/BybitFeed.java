package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import android.os.SystemClock;
import android.content.Context;
import android.content.SharedPreferences;
import okhttp3.*;
import org.json.*;
import java.util.*;
import java.io.IOException;
import java.util.concurrent.*;
import static com.enaclee.enaverse.core.Market.*;
import com.enaclee.enaverse.core.FeedTelemetry.Topic;
import com.enaclee.enaverse.core.FeedTelemetry.Ack;
import com.enaclee.enaverse.core.FeedTelemetry.Outcome;
/** Two public WebSockets; no authentication, no private/trading endpoints. REST limited to history and discovery. */
public final class BybitFeed implements AutoCloseable {
    private final Engine core;private final EventRecorder recorder;
    private final Context archiveContext;private final String archiveMarket;private final SharedPreferences checkpoints;
    private volatile String archiveStatus="Расширенная история не запрошена";
    private volatile String autoArchiveStatus="Автоархив M1: ожидает REST";
    public String archiveReport(){return archiveStatus+"\n"+autoArchiveStatus;}private final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).build();
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(),rest=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,Channel> channels=new HashMap<>();private volatile boolean closed=false;
    private final IngressPartitions ingress=new IngressPartitions(1024,8*1024*1024,256*1024);
    private final LatencyWindow queueLatency=new LatencyWindow(1024),applyLatency=new LatencyWindow(1024);
    private boolean started;
    private final RestPause restPause=new RestPause();
    private final ScheduledExecutorService repairRest=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,Long> repairedAt=new ConcurrentHashMap<>();
    private final Set<String> scheduled=ConcurrentHashMap.newKeySet();
    private volatile String priorityMarket;
    /** Set the first market before start, without racing a second network request. */
    public void prioritizeMarket(String market){
        if(Market.validId(market))priorityMarket=market;
    }
    static List<Market> prioritized(List<Market> markets,String first){
        List<Market> ordered=new ArrayList<>(markets);
        for(int i=1;i<ordered.size();i++)if(ordered.get(i).id.equals(first)){
            ordered.add(0,ordered.remove(i));break;
        }
        return ordered;
    }
    /** Never request the forming candle. The response is also checked against exchange time. */
    static HistoryPlan closedWindow(long now,int minutes){
        if(minutes<1||minutes>HistoryPlan.PAGE_MINUTES)throw new IllegalArgumentException("Invalid M1 page size");
        long end=now/MIN*MIN;
        return new HistoryPlan(Math.max(MIN,end-minutes*MIN),end,end);
    }
    /** A request can straddle a minute boundary, or the latest closed row can lag.
     * Keep valid older data, but retry the missing right edge once on the repair lane. */
    static boolean currentPage(HistoryPage page,long now){
        return !page.bars.isEmpty()&&page.bars.get(page.bars.size()-1).t==now/MIN*MIN-MIN;
    }
    private HistoryPage recentPage(Market m,HistoryPlan window)throws Exception{
        Map<String,String> p=new HashMap<>();
        p.put("category",m.category);p.put("symbol",m.symbol);p.put("interval","1");
        p.put("start",Long.toString(window.pageStart()));p.put("end",Long.toString(window.pageEndInclusive()));
        p.put("limit",Long.toString((window.cursor-window.pageStart())/MIN));
        return HistoryPage.parse(m.category,m.symbol,window,get("/v5/market/kline",p),System.currentTimeMillis());
    }
    /** One recent history request per market, coalesced and rate limited.
     * Never fabricate volume sides or seconds from a recovered M1 candle. */
    public void resumeMarket(String market){
        if(closed||market==null)return;
        priorityMarket=market;
        try{
            timer.execute(()->{
                for(Channel c:channels.values()){
                    if(c.opened&&SystemClock.elapsedRealtime()-c.last>12000)c.retry(c.generation,"WS stale after resume");
                }
                for(Market m:core.markets())if(m.id.equals(market))queueRecent(m,0);
            });
        }catch(RejectedExecutionException ignored){}
    }
    private void queueRecent(Market m,long delay){
        if(closed||!scheduled.add(m.id))return;
        try{repairRest.schedule(()->{
            try{
                long clock=SystemClock.elapsedRealtime();
                if(closed||restPause.active(clock)||clock-repairedAt.getOrDefault(m.id,-60000L)<15000)return;
                repairedAt.put(m.id,clock);
                InstrumentRegistry.View meta=core.instrument(m.id);
                if(meta==null)return;
                if(meta.fetch==InstrumentRegistry.Fetch.ERROR)refreshInstrument(m);
                if(closed||Thread.currentThread().isInterrupted())return;
                int size=core.contiguousCount(m.id)<MinuteLab.MIN_BARS?HistoryPlan.PAGE_MINUTES:360;
                HistoryPage page=recentPage(m,closedWindow(System.currentTimeMillis(),size));
                if(!closed&&!page.bars.isEmpty())core.backfill(m.id,page.bars,page.received,page.published);
                else if(!closed)core.rest(m.id,"M1 · нет закрытых свечей в ответе");
            }catch(HttpError e){if(!closed)core.rest(m.id,"Восстановление M1 · "+e.getMessage()+(e.pausesRest()?" · пауза REST 15 мин":""));}
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            catch(Exception e){if(!closed)core.rest(m.id,"Восстановление M1 · "+e.getClass().getSimpleName());}
            finally{scheduled.remove(m.id);}
        },delay,TimeUnit.MILLISECONDS);}catch(RejectedExecutionException ex){scheduled.remove(m.id);}
    }
    public org.json.JSONObject performanceJson()throws org.json.JSONException{org.json.JSONObject parts=new org.json.JSONObject();for(Channel c:channels.values())parts.put(c.category,new org.json.JSONObject().put("queue_wait",c.waitLatency.snapshot().json()).put("apply",c.workLatency.snapshot().json()).put("worker_alive",c.worker!=null&&c.worker.isAlive()));return new org.json.JSONObject().put("captured_ms",System.currentTimeMillis()).put("queue_wait",queueLatency.snapshot().json()).put("apply",applyLatency.snapshot().json()).put("ingress",ingress.json()).put("channel_latency",parts).put("producers_terminated",terminated()).put("rest_terminated",rest.isTerminated()).put("timer_terminated",timer.isTerminated()).put("recorder_terminated",recorder==null||recorder.terminated());}
    public String performanceReport(){return ingress.report()+"\nQueue "+queueLatency.snapshot().report()+"\nApply "+applyLatency.snapshot().report();}
    private final class Channel{
        final String category;volatile WebSocket ws;volatile long last=0;volatile int generation=0;int attempt=0;boolean pending=false,opened=false;long openedAt=0;final FeedRepairPolicy repair=new FeedRepairPolicy();final SubscriptionTracker subscriptions=new SubscriptionTracker();final Set<String> initialRequests=new HashSet<>();
        final IngressQueue queue;final LatencyWindow waitLatency=new LatencyWindow(1024),workLatency=new LatencyWindow(1024);volatile Thread worker;
        Channel(String c){category=c;queue=ingress.queue(c);}
        synchronized boolean current(int g){return !closed&&g==generation;}
        boolean everOpened;
        synchronized void connect(){
            if(closed||ws!=null)return;pending=false;opened=false;subscriptions.reset();initialRequests.clear();int g=++generation;queue.advance(category,g);last=SystemClock.elapsedRealtime();captureControl("CONNECT");core.connection(category,"Соединение…");
            ws=client.newWebSocket(new Request.Builder().url("wss://stream.bybit.com/v5/public/"+category).build(),new WebSocketListener(){
                @Override public void onOpen(WebSocket s,Response r){
                    synchronized(Channel.this){if(!current(g)){s.cancel();return;}attempt=0;opened=true;openedAt=SystemClock.elapsedRealtime();repair.reset();captureControl("OPEN");
                        long delay=1100;
                        for(Market m:core.markets())if(m.category.equals(category)){
                            subscribe(s,m);
                            if(everOpened)queueRecent(m,m.id.equals(priorityMarket)?300:(delay+=500));
                        }
                        everOpened=true;
                    }
                }
                @Override public void onMessage(WebSocket s,String raw){
                    long utc=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
                    if(closed||g!=generation)return;last=elapsed;queue.offer(category,g,raw,utc,elapsed,()->core.markIngressGap(category));
                }
                @Override public void onFailure(WebSocket s,Throwable e,Response r){if(current(g))retry(g,"WS "+(r!=null?"HTTP "+r.code():e.getClass().getSimpleName()+": "+e.getMessage()),r!=null&&(r.code()==403||r.code()==429||r.code()==451)?900000:0);}
                @Override public void onClosed(WebSocket s,int code,String reason){if(current(g))retry(g,"WS closed "+code);}
                @Override public void onClosing(WebSocket s,int code,String reason){s.close(code,reason);}
            });
        }
        synchronized boolean apply(IngressQueue.Frame f)throws Exception{
            if(!current(f.generation))return false;
            if(f.gap){captureControl("INGRESS_GAP");retry(f.generation,"WS ingress overflow · session invalidated");return true;}
            if(queue.poisoned(f))return false;
            JSONObject event=new JSONObject(f.raw);long frame=recorder!=null&&recorder.matches(category,event.optString("topic"))?recorder.offer(f.utc,f.elapsed,f.generation,"FRAME",f.raw):0;
            if("subscribe".equals(event.optString("op"))&&event.optString("topic").isEmpty())handleAck(event,f.utc,f.elapsed);
            else{
                FeedTelemetry.Batch outcome=message(category,event,f.utc,f.elapsed);
                if(frame>0&&outcome!=null)recorder.offer(System.currentTimeMillis(),SystemClock.elapsedRealtime(),f.generation,"APPLY_RESULT",frame+" "+outcome.applied+" "+outcome.ignored+" "+outcome.rejected+" "+(outcome.malformed?1:0)+" "+(outcome.processingFailure?1:0));
                String topic=event.optString("topic","");if(requiresSnapshotRecovery(topic,outcome)){core.markIngressGap(category);throw new IOException("Stateful book message rejected");}
            }
            return true;
        }
        void captureControl(String kind){if(recorder!=null&&recorder.category(category))recorder.offer(System.currentTimeMillis(),SystemClock.elapsedRealtime(),generation,kind,"");}
        List<Topic> mainTopics(){List<Topic> a=new ArrayList<>(Arrays.asList(Topic.L1,Topic.L50,Topic.TRADES,Topic.M1));if(category.equals("linear"))a.add(Topic.TICKER);return a;}
        JSONArray topics(Market m,List<Topic> list){JSONArray a=new JSONArray();for(Topic t:list)a.put(t.prefix+m.symbol);return a;}
        boolean sendSubscription(WebSocket socket,Market m,List<Topic> list){
            long now=SystemClock.elapsedRealtime();SubscriptionTracker.Request r=subscriptions.begin(m.id,list,now);core.subscriptionRequested(m.id,list,now);
            if(recorder!=null&&recorder.market().equals(m.id))recorder.offer(System.currentTimeMillis(),now,generation,"SUB_REQUEST",list.toString());
            boolean sent=false;try{sent=socket.send(new JSONObject().put("op","subscribe").put("req_id",r.id).put("args",topics(m,list)).toString());return sent;}
            catch(JSONException ignored){return false;}finally{if(!sent){subscriptions.finish(r.id);complete(r,Ack.SEND_FAILED,System.currentTimeMillis(),SystemClock.elapsedRealtime(),"send failed");}}
        }
        void complete(SubscriptionTracker.Request r,Ack result,long utc,long elapsed,String reason){
            if(recorder!=null&&recorder.market().equals(r.market))recorder.offer(utc,elapsed,generation,"SUB_RESULT",r.topics.toString()+" "+result.name());
            core.subscriptionResult(r.market,r.topics,result,elapsed);
            if(r.topics.contains(Topic.LIQUIDATIONS)){if(result==Ack.CONFIRMED)core.liquidationReady(r.market,utc);else if(result==Ack.REFUSED||result==Ack.SEND_FAILED)core.liquidationError(r.market,"Liquidation: "+result);else core.liquidationStatus(r.market,"Liquidation: "+result+" (данные и ACK независимы)");}
            else if(r.topics.size()>1)core.ack(r.market,result==Ack.CONFIRMED?"Подписка подтверждена":"Подписка: "+result+" "+reason);
            else if(result!=Ack.CONFIRMED)core.error(r.market,"Подписка "+r.topics.get(0)+": "+result+" "+reason);
        }
        void handleAck(JSONObject event,long utc,long elapsed){
            for(SubscriptionTracker.Request expired:subscriptions.expire(elapsed))complete(expired,Ack.TIMEOUT,utc,elapsed,"");
            Object success=event.opt("success");SubscriptionTracker.Request r=subscriptions.acknowledge(event.optString("req_id"),success,elapsed);if(r==null){core.wsNotice(category,"ACK без действующего запроса или без корректного success");return;}
            Ack result=Boolean.TRUE.equals(success)?Ack.CONFIRMED:Ack.REFUSED;
            complete(r,result,utc,elapsed,event.optString("ret_msg"));
        }
        void subscribe(WebSocket s,Market m){
            if(!initialRequests.add(m.id))return;
            sendSubscription(s,m,mainTopics());
            if(category.equals("linear"))sendSubscription(s,m,Collections.singletonList(Topic.LIQUIDATIONS));
        }
        synchronized void add(Market m){if(opened&&ws!=null&&!closed)subscribe(ws,m);}
        synchronized void remove(Market m){
            subscriptions.remove(m.id);initialRequests.remove(m.id);if(recorder!=null&&recorder.market().equals(m.id))recorder.offer(System.currentTimeMillis(),SystemClock.elapsedRealtime(),generation,"MARKET_REMOVED","");if(!opened||ws==null||closed)return;
            try{List<Topic> list=mainTopics();if(category.equals("linear"))list.add(Topic.LIQUIDATIONS);ws.send(new JSONObject().put("op","unsubscribe").put("args",topics(m,list)).toString());}catch(JSONException ignored){}
        }
        private void repairBooks(long now,long elapsed){
            if(!opened||elapsed-openedAt<30000||ws==null)return;
            List<String> active=new ArrayList<>();Set<String> eligible=new HashSet<>();Map<String,Market> marketByKey=new HashMap<>();
            for(Market m:core.markets())if(m.category.equals(category))for(int depth:new int[]{1,50}){
                String key=m.id+":"+depth;Topic topic=depth==1?Topic.L1:Topic.L50;
                active.add(key);marketByKey.put(key,m);
                if(!subscriptions.pending(m.id,topic)&&core.quoteAge(m.id,depth,now,elapsed)>30000)eligible.add(key);
            }
            for(String key:repair.select(active,eligible,elapsed,2)){
                Market m=marketByKey.get(key);int depth=key.endsWith(":1")?1:50;Topic topic=depth==1?Topic.L1:Topic.L50;
                JSONArray topics=new JSONArray().put(topic.prefix+m.symbol);
                try{if(recorder!=null&&recorder.market().equals(m.id))recorder.offer(now,elapsed,generation,"BOOK_RESET",Integer.toString(depth));core.resetBook(m.id,depth);
                    if(!ws.send(new JSONObject().put("op","unsubscribe").put("args",topics).toString())||!sendSubscription(ws,m,Collections.singletonList(topic))){retry(generation,"WS repair send failed");return;}
                }catch(JSONException ex){core.error(m.id,"Ошибка повторной подписки L"+depth);}
            }
        }
        synchronized void retry(int g,String why){retry(g,why,0);}
        synchronized void retry(int g,String why,long minimumDelayMs){
            if(!current(g)||pending)return;captureControl("DISCONNECT");generation++;queue.advance(category,generation);opened=false;subscriptions.reset();WebSocket old=ws;ws=null;if(old!=null)old.cancel();core.connection(category,why);pending=true;long delay=Math.min(60000,(1000L<<Math.min(6,attempt++))+ThreadLocalRandom.current().nextLong(250,1001));timer.schedule(this::connect,Math.max(delay,minimumDelayMs),TimeUnit.MILLISECONDS);
        }
        synchronized void pulse(){if(closed)return;long elapsed=SystemClock.elapsedRealtime();for(SubscriptionTracker.Request expired:subscriptions.expire(elapsed))complete(expired,Ack.TIMEOUT,System.currentTimeMillis(),elapsed,"");if(category.equals("linear"))for(Market m:core.expireDated(System.currentTimeMillis()))remove(m);if(ws!=null){if(SystemClock.elapsedRealtime()-last>45000)retry(generation,"WS timeout");else if(!ws.send("{\"op\":\"ping\"}"))retry(generation,"WS ping failed");else repairBooks(System.currentTimeMillis(),SystemClock.elapsedRealtime());}}
        synchronized void refresh(){if(closed)return;captureControl("REFRESH");generation++;queue.advance(category,generation);if(ws!=null)ws.cancel();ws=null;connect();}
        synchronized void stop(){captureControl("STOP_CHANNEL");generation++;queue.advance(category,generation);opened=false;subscriptions.reset();if(ws!=null)ws.cancel();ws=null;}
    }
    public BybitFeed(Engine core){this(core,null);}
    public BybitFeed(Engine core,EventRecorder recorder){this(core,recorder,null,null);}
    public BybitFeed(Engine core,EventRecorder recorder,Context context,String archiveMarket){
        this.core=core;this.recorder=recorder;archiveContext=context;this.archiveMarket=archiveMarket;
        checkpoints=context==null?null:context.getSharedPreferences("history-checkpoints-v1",Context.MODE_PRIVATE);
        if(archiveMarket!=null)archiveStatus="Расширенная история: "+archiveMarket+" · ожидает REST";
        channels.put("spot",new Channel("spot"));channels.put("linear",new Channel("linear"));
    }
    private void drainIngress(Channel c){
        try{
            for(IngressQueue.Frame f;(f=c.queue.take())!=null;){
                long began=System.nanoTime(),wait=Math.max(0,SystemClock.elapsedRealtime()-f.elapsed)*1000000;
                queueLatency.add(wait);c.waitLatency.add(wait);
                try{boolean applied=c.apply(f);if(!f.gap)c.queue.done(applied,false);}
                catch(Exception e){if(!f.gap)c.queue.done(false,true);c.retry(f.generation,"WS ingress processing failure: "+e.getClass().getSimpleName());}
                finally{long ns=System.nanoTime()-began;applyLatency.add(ns);c.workLatency.add(ns);}
            }
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    public synchronized void start(){
        if(closed||started)throw new IllegalStateException("Feed lifecycle");started=true;
        for(Channel c:channels.values()){c.worker=new Thread(()->drainIngress(c),"ena-ingress-"+c.category);c.worker.setDaemon(true);c.worker.start();}
        for(Channel c:channels.values())c.connect();
        timer.scheduleWithFixedDelay(()->{for(Channel c:channels.values())c.pulse();},20,20,TimeUnit.SECONDS);
        rest.execute(this::runRestCycle);
    }
    private void runRestCycle(){
        if(closed)return;
        long delay=restPause.runWhenReady(SystemClock.elapsedRealtime(),this::backfill);
        synchronized(this){
            if(!closed)rest.schedule(this::runRestCycle,delay,TimeUnit.MILLISECONDS);
        }
    }
    /** L50 deltas cannot safely continue after a malformed, rejected or partially applied update. */
    static boolean requiresSnapshotRecovery(String topic,FeedTelemetry.Batch b){
        return topic.startsWith("orderbook.50.")&&b!=null&&(b.malformed||b.processingFailure||b.rejected>0);
    }
    private static double d(JSONObject o,String key)throws JSONException{return Double.parseDouble(o.getString(key));}
    private static Double optional(JSONObject o,String key){if(!o.has(key))return null;try{double x=d(o,key);return Double.isFinite(x)?x:Double.NaN;}catch(Exception e){return Double.NaN;}}
    private static double[][] levels(JSONArray a)throws JSONException{double[][] out=new double[a.length()][2];for(int i=0;i<a.length();i++){JSONArray r=a.getJSONArray(i);out[i][0]=Double.parseDouble(r.getString(0));out[i][1]=Double.parseDouble(r.getString(1));}return out;}
    private FeedTelemetry.Batch message(String category,JSONObject j,long now,long elapsed)throws JSONException{
        String topic=j.optString("topic","");if(topic.isEmpty())return null;
        String symbol=topic.substring(topic.lastIndexOf('.')+1),id=category+":"+symbol;
        Topic kind=Topic.parse(topic,symbol);if(kind==null){core.wsNotice(category,"Неизвестный тип публичного сообщения");return null;}
        FeedTelemetry.Batch batch=new FeedTelemetry.Batch();long published=j.optLong("ts",0);
        try{
            switch(kind){
                case L1:{JSONObject a=j.getJSONObject("data");if(!"snapshot".equals(j.optString("type"))||!symbol.equals(a.getString("s")))throw new JSONException("Invalid L1 envelope");
                    batch.add(core.topBook(id,a.getLong("u"),a.optLong("seq",0),j.getLong("ts"),j.optLong("cts",0),now,elapsed,levels(a.getJSONArray("b")),levels(a.getJSONArray("a"))));break;}
                case L50:{JSONObject a=j.getJSONObject("data");String type=j.getString("type");if(!symbol.equals(a.getString("s"))||!("snapshot".equals(type)||"delta".equals(type)))throw new JSONException("Invalid L50 envelope");
                    batch.add(core.book(id,"snapshot".equals(type),a.getLong("u"),a.optLong("seq",0),j.getLong("ts"),j.optLong("cts",0),now,elapsed,levels(a.getJSONArray("b")),levels(a.getJSONArray("a"))));break;}
                case M1:{JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){try{JSONObject x=a.getJSONObject(i);batch.add(core.candle(id,new Bar(x.getLong("start"),d(x,"open"),d(x,"high"),d(x,"low"),d(x,"close"),d(x,"volume")),x.getBoolean("confirm"),now,published,x.optLong("timestamp",published)));}catch(JSONException|IllegalArgumentException ex){batch.add(Outcome.REJECTED);}}break;}
                case TRADES:{JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){try{JSONObject x=a.getJSONObject(i);String side=x.getString("S");if(symbol.equals(x.getString("s"))&&("Buy".equals(side)||"Sell".equals(side)))batch.add(core.trades(id,x.getLong("T"),d(x,"p"),d(x,"v"),"Buy".equals(side),x.getString("i"),x.optBoolean("BT",false),now));else batch.add(Outcome.REJECTED);}catch(JSONException|IllegalArgumentException ex){batch.add(Outcome.REJECTED);}}break;}
                case LIQUIDATIONS:{JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){try{JSONObject x=a.getJSONObject(i);if(symbol.equals(x.getString("s")))batch.add(core.liquidation(id,x.getLong("T"),x.getString("S"),d(x,"v"),d(x,"p"),now));else batch.add(Outcome.REJECTED);}catch(JSONException|IllegalArgumentException ex){batch.add(Outcome.REJECTED);}}break;}
                case TICKER:{JSONObject x=j.getJSONObject("data");String type=j.getString("type");if(!("snapshot".equals(type)||"delta".equals(type))||("snapshot".equals(type)||x.has("symbol"))&&!symbol.equals(x.optString("symbol")))throw new JSONException("Invalid ticker envelope");
                    batch.add(core.ticker(id,"snapshot".equals(type),j.getLong("ts"),now,j.optLong("cs",0),optional(x,"markPrice"),optional(x,"indexPrice"),optional(x,"fundingRate"),optional(x,"openInterest")));break;}
            }
        }catch(JSONException|IllegalArgumentException e){batch.malformed=true;core.error(id,"Ошибка формата "+kind+": "+e.getClass().getSimpleName());}
        catch(RuntimeException e){batch.processingFailure=true;core.error(id,"Ошибка обработки "+kind+": "+e.getClass().getSimpleName());}
        finally{core.feedMessage(id,kind,published,now,elapsed,SystemClock.elapsedRealtime(),batch);}
        return batch;
    }
    /** Keep the exchange retCode distinct from the HTTP status, including during cooldown. */
    static final class HttpError extends Exception {
        final int code;
        final boolean bybit;
        HttpError(int status){this(status,false);}
        private HttpError(int value,boolean bybit){
            super((bybit?"retCode ":"HTTP ")+value);
            this.code=value;
            this.bybit=bybit;
        }
        boolean pausesRest(){
            return bybit ? code==10006||code==10009||code==10024 : code==403||code==429||code==451;
        }
        static void checkRetCode(int code,String detail)throws HttpError{
            if(code==0)return;
            HttpError error=new HttpError(code,true);
            if(error.pausesRest())throw error;
            throw new IllegalStateException(error.getMessage()+" "+detail);
        }
        String progressCode(){return (bybit?"RETCODE_":"HTTP_")+code;}
    }
    /** Both history workers share one monotonic deadline. A local refusal never extends it. */
    static final class RestPause {
        static final long DURATION_MS=15*60_000L;
        private long until;
        private HttpError reason;
        synchronized boolean active(long now){return reason!=null&&now<until;}
        /** A repair request can trigger a pause between two regular cycles. In that case
         * recheck the deadline when it expires, without skipping a whole additional cycle. */
        long runWhenReady(long now,Runnable cycle){
            synchronized(this){
                if(active(now))return until-now;
            }
            cycle.run();
            return TimeUnit.MINUTES.toMillis(15);
        }
        synchronized void check(long now)throws HttpError{
            if(active(now))throw reason;
        }
        synchronized void record(HttpError error,long now){
            if(!error.pausesRest())return;
            if(!active(now))reason=error;
            until=Math.max(until,now+DURATION_MS);
        }
    }
    private JSONObject get(String path,Map<String,String> params)throws Exception{
        restPause.check(SystemClock.elapsedRealtime());
        try{return request(path,params);}
        catch(HttpError ex){
            restPause.record(ex,SystemClock.elapsedRealtime());
            throw ex;
        }
    }
    private JSONObject request(String path,Map<String,String> params)throws Exception{
        HttpUrl.Builder u=Objects.requireNonNull(HttpUrl.parse("https://api.bybit.com"+path)).newBuilder();for(Map.Entry<String,String> p:params.entrySet())u.addQueryParameter(p.getKey(),p.getValue());
        try(Response r=client.newCall(new Request.Builder().url(u.build()).build()).execute()){
            if(!r.isSuccessful())throw new HttpError(r.code());if(r.body()==null)throw new IllegalStateException("empty body");
            JSONObject j=new JSONObject(r.body().string());
            HttpError.checkRetCode(j.getInt("retCode"),j.optString("retMsg"));
            return j;
        }
    }
    /** Exact symbol lookup: empty list does not imply delisting, failure retains last spec. */
    private void refreshInstrument(Market m)throws InterruptedException,HttpError{
            if(closed||Thread.currentThread().isInterrupted())return;
            Map<String,String> p=new HashMap<>();p.put("category",m.category);p.put("symbol",m.symbol);
            try{
                JSONObject result=get("/v5/market/instruments-info",p).getJSONObject("result");
                long utc=System.currentTimeMillis();InstrumentRegistry.Spec spec=InstrumentRegistry.parseExact(m.category,m.symbol,result,utc,SystemClock.elapsedRealtime());
                core.instrumentResult(m.id,spec,spec==null?InstrumentRegistry.Fetch.NOT_RETURNED:InstrumentRegistry.Fetch.FOUND,utc);
            }catch(HttpError ex){core.instrumentResult(m.id,null,InstrumentRegistry.Fetch.ERROR,System.currentTimeMillis());if(ex.pausesRest())throw ex;}
            catch(Exception ex){core.instrumentResult(m.id,null,InstrumentRegistry.Fetch.ERROR,System.currentTimeMillis());}
            Thread.sleep(250);
    }
    private int gapCursor;
    private void backfill(){
        if(closed)return;
        core.discovery("6 криптоактивов · 12 потоков");
        // First pass: each market gets its own specification and latest full M1 page
        // before any market consumes the budget for deeper history. Continue older
        // windows in round-robin order. Empty or failed pages never advance a cursor.
        List<Market> order=prioritized(core.markets(),priorityMarket);
        Map<String,Long> cursors=new HashMap<>();
        Map<String,Integer> totals=new HashMap<>();
        for(int pass=0;pass<5;pass++)for(Market m:order){
            if(closed||Thread.currentThread().isInterrupted())return;
            if(pass>0&&!cursors.containsKey(m.id))continue;
            try{
                if(pass==0)refreshInstrument(m);
                if(closed||Thread.currentThread().isInterrupted())return;
                long end=pass==0?System.currentTimeMillis():cursors.remove(m.id);
                HistoryPlan page=closedWindow(end,HistoryPlan.PAGE_MINUTES);
                HistoryPage data=recentPage(m,page);
                if(closed)return;
                if(!data.bars.isEmpty()){
                    core.backfill(m.id,data.bars,data.received,data.published);
                    int total=totals.getOrDefault(m.id,0)+data.bars.size();
                    totals.put(m.id,total);
                    int retained=core.contiguousCount(m.id);
                    if(data.bars.get(0).t==page.pageStart()&&retained<MinuteLab.MAX_BARS)
                        cursors.put(m.id,page.pageStart());
                    core.rest(m.id,"REST M1 · получено "+total+" · непрерывно "+retained);
                }else if(pass==0){
                    core.rest(m.id,"M1 · нет закрытых свечей в ответе");
                }
                if(pass==0){
                    InstrumentRegistry.View meta=core.instrument(m.id);
                    if(meta!=null&&(!currentPage(data,System.currentTimeMillis())||meta.fetch==InstrumentRegistry.Fetch.ERROR))
                        queueRecent(m,15000);
                }
                Thread.sleep(250);
            }catch(HttpError e){
                core.rest(m.id,e.getMessage());
                if(e.pausesRest()){for(Market x:core.markets())core.rest(x.id,e.getMessage()+" · пауза REST 15 мин");return;}
                if(pass==0&&!closed&&e.code>=500&&e.code<600)queueRecent(m,15000);
            }
            catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){core.rest(m.id,"M1 · "+e.getClass().getSimpleName());if(pass==0&&!closed)queueRecent(m,15000);}
        }
        try{
            historyWork("M1 gaps",this::repairInteriorGaps);
            historyWork("All-market archive",this::extendAllMarketHistory);
            historyWork("CScalp history",this::extendResearch);
            historyWork("Selected archive",this::extendArchive);
        }catch(HttpError e){
            for(Market m:core.markets())core.rest(m.id,e.getMessage()+" · пауза REST 15 мин");
            autoArchiveStatus="Автоархив M1: "+e.getMessage()+" · пауза REST 15 мин";
            if(archiveMarket!=null)archiveStatus="История: "+e.getMessage()+" · курсор сохранён";
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    private interface HistoryWork {void run()throws Exception;}
    /** A local/malformed page must not starve other archive jobs. Access and rate restrictions still stop the entire REST cycle. */
    private void historyWork(String name,HistoryWork task)throws HttpError,InterruptedException{
        if(closed||Thread.currentThread().isInterrupted())throw new InterruptedException();
        try{task.run();}
        catch(InterruptedException e){throw e;}
        catch(HttpError e){if(e.pausesRest())throw e;historyWorkError(name,e);}
        catch(Exception e){historyWorkError(name,e);}
    }
    private void historyWorkError(String name,Exception e){
        String error=name+": "+e.getClass().getSimpleName()+" · курсор не сбрасывается";
        core.discovery(error);
        if("Selected archive".equals(name))archiveStatus=error;
        if("All-market archive".equals(name))autoArchiveStatus=error;
    }
    /** At most two exact observed holes per REST cycle, rotating across active instruments.
     * Empty responses never manufacture candles or assert that coverage was restored. */
    private void repairInteriorGaps()throws Exception{
        List<Market> markets=core.markets();if(markets.isEmpty())return;
        int attempts=0;
        for(int visited=0;visited<markets.size()&&attempts<2&&!closed;visited++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            gapCursor=Math.floorMod(gapCursor,markets.size());Market m=markets.get(gapCursor);gapCursor=(gapCursor+1)%markets.size();
            HistoryPlan plan=core.historyGap(m.id,System.currentTimeMillis());if(plan==null)continue;attempts++;
            Map<String,String> p=new HashMap<>();p.put("category",m.category);p.put("symbol",m.symbol);p.put("interval","1");p.put("limit","1000");p.put("start",Long.toString(plan.pageStart()));p.put("end",Long.toString(plan.pageEndInclusive()));
            try{
                JSONObject response=get("/v5/market/kline",p);
                HistoryPage data=HistoryPage.parse(m.category,m.symbol,plan,response,System.currentTimeMillis());
                if(closed)return;
                core.backfill(m.id,data.bars,data.received,data.published);
                core.rest(m.id,"M1 gap repair: "+data.bars.size()+" / "+plan.totalMinutes()+" received; remaining gap checked next cycle");
            }catch(HttpError e){if(e.pausesRest())throw e;core.rest(m.id,"M1 gap repair: "+e.getMessage());}
            catch(InterruptedException e){throw e;}
            catch(Exception e){core.rest(m.id,"M1 gap repair: "+e.getClass().getSimpleName());}
            Thread.sleep(250);
        }
    }
    /** One additional historical page per selected source per REST cycle, bounded to 14 days. */
    private void extendResearch()throws Exception{
        for(Market m:core.researchMarkets()){
            if(closed)return;long now=System.currentTimeMillis(),oldest=core.oldestStored(m.id);
            long floor=Math.max(MIN,((now-ScalpStudy.MAX_BARS*MIN+MIN-1)/MIN)*MIN);
            InstrumentRegistry.View metadata=core.instrument(m.id);
            if(metadata!=null&&metadata.spec!=null&&metadata.spec.launch>0)floor=Math.max(floor,((metadata.spec.launch-1)/MIN+1)*MIN);
            if(oldest<=floor||oldest>now/MIN*MIN)continue;
            HistoryPlan page=new HistoryPlan(Math.max(floor,oldest-HistoryPlan.PAGE_MINUTES*MIN),oldest,oldest);
            Map<String,String> p=new HashMap<>();p.put("category",m.category);p.put("symbol",m.symbol);p.put("interval","1");p.put("limit","1000");p.put("start",Long.toString(page.pageStart()));p.put("end",Long.toString(page.pageEndInclusive()));
            try{
                HistoryPage data=HistoryPage.parse(m.category,m.symbol,page,get("/v5/market/kline",p),System.currentTimeMillis());
                if(closed||!core.archiveHistoryPage(m.id,data.bars,data.received,data.published))return;
            }catch(HttpError e){if(e.pausesRest())throw e;core.rest(m.id,"CScalp history: "+e.getMessage());}
            catch(InterruptedException e){throw e;}
            catch(Exception e){core.rest(m.id,"CScalp history: "+e.getClass().getSimpleName());}
            Thread.sleep(250);
        }
    }
    /** Initial fixed 14-day M1 archive for each active market. Four bounded pages per cycle,
     * one per market per cycle, persisted round-robin key and independent checkpoints. */
    private static final String AUTO_PREFIX="auto14:",AUTO_AFTER="auto14-last-attempt";
    private HistoryProgress readAutoProgress(String id)throws JSONException{
        String raw=checkpoints.getString(AUTO_PREFIX+id,null);if(raw==null)return null;
        JSONObject j=new JSONObject(raw);return new HistoryProgress(new HistoryPlan(j.getLong("floor"),j.getLong("end"),j.getLong("cursor")),j.getInt("stored"),j.getInt("requests"),j.getInt("cached"),j.getInt("empty"));
    }
    private void saveAutoProgress(String id,HistoryProgress p)throws IOException,JSONException{
        String raw=new JSONObject().put("floor",p.plan.floor).put("end",p.plan.end).put("cursor",p.plan.cursor).put("stored",p.storedSlots).put("requests",p.requests).put("cached",p.cachedPages).put("empty",p.emptyResponses).toString();
        if(!checkpoints.edit().putString(AUTO_PREFIX+id,raw).commit())throw new IOException("Auto archive checkpoint unavailable");
    }
    private boolean autoStorageAvailable(){
        java.io.File db=archiveContext.getDatabasePath("enacore7.db");
        return DeviceBudget.hasSpace(DeviceBudget.databaseDirectory(archiveContext,"enacore7.db"),512L*1024*1024,0)
            &&db.length()+new java.io.File(db.getPath()+"-wal").length()<256L*1024*1024;
    }
    private void extendAllMarketHistory()throws Exception{
        if(checkpoints==null||archiveContext==null||closed)return;
        List<String> active=new ArrayList<>();Map<String,Market> byId=new HashMap<>();
        for(Market m:core.markets()){active.add(m.id);byId.put(m.id,m);}
        int attempted=0,advanced=0,done=0;boolean limited=false;
        for(String id:HistoryProgress.rotate(active,checkpoints.getString(AUTO_AFTER,""))){
            if(closed||Thread.currentThread().isInterrupted())throw new InterruptedException();
            Market m=byId.get(id);HistoryProgress p;
            try{p=readAutoProgress(id);}catch(Exception e){core.historyProgress(id,null,"CHECKPOINT_INVALID");continue;}
            if(p!=null)core.historyProgress(id,p,p.plan.done()?"RANGE_INSPECTED":"RESUMABLE");
            if(p!=null&&p.plan.done()){done++;continue;}
            long now=System.currentTimeMillis();InstrumentRegistry.View meta=core.instrument(id);
            if(meta==null||meta.spec==null||meta.fetch!=InstrumentRegistry.Fetch.FOUND||!meta.spec.fresh(now,SystemClock.elapsedRealtime())||!meta.spec.trading(now)){
                core.historyProgress(id,p,"METADATA_NOT_CONFIRMED");continue;
            }
            if(p==null){p=HistoryProgress.start(now,meta.spec.launch,meta.spec.delivery);if(p==null){core.historyProgress(id,null,"NO_COMPLETE_MINUTE");continue;}saveAutoProgress(id,p);core.historyProgress(id,p,"RESUMABLE");}
            if(!p.compatible(now,meta.spec.launch,meta.spec.delivery)){core.historyProgress(id,p,"CHECKPOINT_RANGE_CHANGED");continue;}
            if(attempted>=HistoryProgress.BUDGET)continue;
            if(!autoStorageAvailable()){core.historyProgress(id,p,"STORAGE_LIMIT");limited=true;continue;}
            // Rotate even on malformed/empty responses; never advance the page cursor on failure.
            if(!checkpoints.edit().putString(AUTO_AFTER,id).commit())throw new IOException("Auto archive rotation unavailable");
            attempted++;
            try{
                HistoryPlan page=p.plan;long start=page.pageStart(),end=page.cursor;
                int size=(int)((end-start)/MIN),before=core.historySlotCount(id,start,end);
                HistoryProgress next;
                if(before==size)next=p.advance(before,true,0);
                else{
                    Map<String,String> params=new HashMap<>();params.put("category",m.category);params.put("symbol",m.symbol);params.put("interval","1");params.put("limit","1000");params.put("start",Long.toString(start));params.put("end",Long.toString(page.pageEndInclusive()));
                    HistoryPage data=HistoryPage.parse(m.category,m.symbol,page,get("/v5/market/kline",params),System.currentTimeMillis());
                    if(closed||!core.archiveHistoryPage(id,data.bars,data.received,data.published))return;
                    int stored=core.historySlotCount(id,start,end);next=p.advance(stored,false,data.bars.size());
                }
                saveAutoProgress(id,next);core.historyProgress(id,next,next.plan.done()?"RANGE_INSPECTED":"RESUMABLE");advanced++;if(next.plan.done())done++;
            }catch(HttpError e){core.historyProgress(id,p,e.progressCode());if(e.pausesRest()){autoArchiveStatus="Автоархив M1: "+e.getMessage()+" · пауза REST 15 мин";throw e;}}
            catch(InterruptedException e){throw e;}
            catch(Exception e){core.historyProgress(id,p,"RETRY_"+e.getClass().getSimpleName());}
            Thread.sleep(250);
        }
        autoArchiveStatus="Автоархив M1 · диапазон до 14 дней на рынок · просмотрено "+done+"/"+active.size()+" рынков · страниц за цикл "+advanced+"/"+attempted+(limited?" · ограничение свободного места/БД":"")+" · не равнозначно полноте истории";
    }
    /** Opt-in one-market 90-day archive. At most six fixed calendar windows per REST cycle.
     * Successful empty windows are attempted, not complete. Checkpoint is not market data. */
    private void extendArchive()throws Exception{
        if(archiveMarket==null||checkpoints==null||closed)return;
        Market m=null;for(Market x:core.markets())if(x.id.equals(archiveMarket))m=x;
        if(m==null){archiveStatus="История: инструмент не активен";return;}
        InstrumentRegistry.View metadata=core.instrument(m.id);
        long now=System.currentTimeMillis();
        if(metadata==null||metadata.spec==null||metadata.fetch!=InstrumentRegistry.Fetch.FOUND||!metadata.spec.fresh(now,SystemClock.elapsedRealtime())){
            archiveStatus="История: ожидается актуальная спецификация инструмента";return;
        }
        String key="plan:"+m.id;String saved=checkpoints.getString(key,null);HistoryPlan plan;
        if(saved==null){
            plan=HistoryPlan.start(now,metadata.spec.launch,metadata.spec.delivery);
            if(!savePlan(key,plan))throw new IOException("Checkpoint unavailable");
        }else{
            JSONObject j=new JSONObject(saved);plan=new HistoryPlan(j.getLong("floor"),j.getLong("end"),j.getLong("cursor"));
            if(metadata.spec.launch>0&&plan.floor<metadata.spec.launch-MIN||metadata.spec.delivery>0&&plan.end>metadata.spec.delivery){
                archiveStatus="История: сроки инструмента изменились; сохранённый план не продолжен";return;
            }
        }
        for(int page=0;page<6&&!plan.done()&&!closed&&!Thread.currentThread().isInterrupted();page++){
            if(!DeviceBudget.hasSpace(DeviceBudget.databaseDirectory(archiveContext,"enacore7.db"),256L*1024*1024,0)){archiveStatus="История: недостаточно свободного места, курсор сохранён";return;}
            Map<String,String> p=new HashMap<>();p.put("category",m.category);p.put("symbol",m.symbol);p.put("interval","1");p.put("limit","1000");p.put("start",Long.toString(plan.pageStart()));p.put("end",Long.toString(plan.pageEndInclusive()));
            JSONObject response=get("/v5/market/kline",p);
            HistoryPage data=HistoryPage.parse(m.category,m.symbol,plan,response,System.currentTimeMillis());
            if(closed||!core.archiveHistoryPage(m.id,data.bars,data.received,data.published))return;
            HistoryPlan next=plan.advance();if(!savePlan(key,next))throw new IOException("Checkpoint unavailable");plan=next;Thread.sleep(250);
        }
        archiveStatus=m.id+" · "+(plan.done()?"Диапазон просмотрен":"Загрузка возобновляема")+" · проверено "+plan.attemptedMinutes()+" / "+plan.totalMinutes()+" календарных минут\n"+core.historyCoverage(m.id,plan.floor,plan.end)+(metadata.spec.launch==0?"\nДата листинга неизвестна":"")+"\nПустой интервал не означает закрытый рынок. Данные REST не считаются доступными в прошлом.";
    }
    private boolean savePlan(String key,HistoryPlan p)throws JSONException{
        return checkpoints.edit().putString(key,new JSONObject().put("floor",p.floor).put("end",p.end).put("cursor",p.cursor).toString()).commit();
    }
    /** All producers with possible local writes have actually exited. */
    public boolean terminated(){if(!closed||!timer.isTerminated()||!rest.isTerminated()||!repairRest.isTerminated()||recorder!=null&&!recorder.terminated())return false;for(Channel c:channels.values())if(c.worker!=null&&c.worker.isAlive())return false;return true;}
    @Override public void close(){
        synchronized(this){if(closed)return;closed=true;}
        ingress.close();timer.shutdownNow();rest.shutdownNow();repairRest.shutdownNow();client.dispatcher().cancelAll();
        for(Channel c:channels.values())if(c.worker!=null)c.worker.interrupt();
        for(Channel c:channels.values())c.stop();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        for(Channel c:channels.values()){Thread w=c.worker;if(w==null||w==Thread.currentThread())continue;try{long left=deadline-System.nanoTime();if(left>0)w.join(Math.max(1,TimeUnit.NANOSECONDS.toMillis(left)));}catch(InterruptedException e){Thread.currentThread().interrupt();break;}}
        try{for(ExecutorService executor:new ExecutorService[]{timer,rest,repairRest})executor.awaitTermination(Math.max(0,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        client.connectionPool().evictAll();client.dispatcher().executorService().shutdown();if(recorder!=null)recorder.close();
    }
}
