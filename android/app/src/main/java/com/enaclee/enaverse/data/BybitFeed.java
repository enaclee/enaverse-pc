package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import android.os.SystemClock;
import okhttp3.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;
import static com.enaclee.enaverse.core.Market.*;
/** Two public WebSockets; no authentication, no private/trading endpoints. REST limited to history and discovery. */
public final class BybitFeed implements AutoCloseable {
    private final Engine core;private final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(12,TimeUnit.SECONDS).callTimeout(15,TimeUnit.SECONDS).build();
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor(),rest=Executors.newSingleThreadScheduledExecutor();
    private final Map<String,Channel> channels=new HashMap<>();private volatile boolean closed=false;
    private final class Channel{
        final String category;volatile WebSocket ws;volatile long last=0;int generation=0,attempt=0;boolean pending=false,opened=false;long openedAt=0;final Map<String,Long> repair=new HashMap<>();
        Channel(String c){category=c;}
        synchronized boolean current(int g){return !closed&&g==generation;}
        synchronized void connect(){
            if(closed||ws!=null)return;pending=false;opened=false;int g=++generation;last=SystemClock.elapsedRealtime();core.connection(category,"Соединение…");
            ws=client.newWebSocket(new Request.Builder().url("wss://stream.bybit.com/v5/public/"+category).build(),new WebSocketListener(){
                @Override public void onOpen(WebSocket s,Response r){
                    synchronized(Channel.this){if(!current(g)){s.cancel();return;}attempt=0;opened=true;openedAt=SystemClock.elapsedRealtime();repair.clear();
                        for(Market m:core.markets())if(m.category.equals(category))subscribe(s,m);
                    }
                }
                @Override public void onMessage(WebSocket s,String raw){long utc=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();synchronized(Channel.this){if(!current(g))return;last=elapsed;try{message(category,new JSONObject(raw),utc,elapsed);}catch(Exception e){core.discovery("Ошибка сообщения "+category+": "+e.getClass().getSimpleName());}}}
                @Override public void onFailure(WebSocket s,Throwable e,Response r){if(current(g))retry(g,"WS "+(r!=null?"HTTP "+r.code():e.getClass().getSimpleName()+": "+e.getMessage()),r!=null&&(r.code()==403||r.code()==429)?900000:0);}
                @Override public void onClosed(WebSocket s,int code,String reason){if(current(g))retry(g,"WS closed "+code);}
                @Override public void onClosing(WebSocket s,int code,String reason){s.close(code,reason);}
            });
        }
        JSONArray topics(Market m){JSONArray a=new JSONArray().put("orderbook.1."+m.symbol).put("orderbook.50."+m.symbol).put("publicTrade."+m.symbol).put("kline.1."+m.symbol);if(category.equals("linear"))a.put("tickers."+m.symbol);return a;}
        void subscribe(WebSocket s,Market m){
            try{
                if(!s.send(new JSONObject().put("op","subscribe").put("req_id",m.id).put("args",topics(m)).toString()))core.ack(m.id,"Ошибка отправки подписки");
                if(category.equals("linear"))s.send(new JSONObject().put("op","subscribe").put("req_id","liq:"+m.id).put("args",new JSONArray().put("allLiquidation."+m.symbol)).toString());
            }catch(JSONException ex){core.ack(m.id,"Ошибка подписки");}
        }
        synchronized void add(Market m){if(opened&&ws!=null&&!closed)subscribe(ws,m);}
        synchronized void remove(Market m){
            repair.remove(m.id+":1");repair.remove(m.id+":50");if(!opened||ws==null||closed)return;
            try{JSONArray a=topics(m);if(category.equals("linear"))a.put("allLiquidation."+m.symbol);ws.send(new JSONObject().put("op","unsubscribe").put("args",a).toString());}catch(JSONException ignored){}
        }
        private void repairBooks(long now,long elapsed){
            if(!opened||elapsed-openedAt<30000||ws==null)return;
            int attempts=0;
            for(Market m:core.markets())if(m.category.equals(category))for(int depth:new int[]{1,50}){
                String key=m.id+":"+depth;Long previous=repair.get(key);
                if(core.quoteAge(m.id,depth,now,elapsed)<=30000||previous!=null&&elapsed-previous<120000)continue;
                if(attempts++>=2)return;repair.put(key,elapsed);
                JSONArray topics=new JSONArray().put("orderbook."+depth+"."+m.symbol);
                try{core.resetBook(m.id,depth);
                    if(!ws.send(new JSONObject().put("op","unsubscribe").put("args",topics).toString())||!ws.send(new JSONObject().put("op","subscribe").put("req_id","book:"+depth+":"+m.id).put("args",topics).toString())){retry(generation,"WS repair send failed");return;}
                }catch(JSONException ex){core.error(m.id,"Ошибка повторной подписки L"+depth);}
            }
        }
        synchronized void retry(int g,String why){retry(g,why,0);}
        synchronized void retry(int g,String why,long minimumDelayMs){
            if(!current(g)||pending)return;generation++;opened=false;WebSocket old=ws;ws=null;if(old!=null)old.cancel();core.connection(category,why);pending=true;long delay=Math.min(60000,(1000L<<Math.min(6,attempt++))+ThreadLocalRandom.current().nextLong(250,1001));timer.schedule(this::connect,Math.max(delay,minimumDelayMs),TimeUnit.MILLISECONDS);
        }
        synchronized void pulse(){if(closed)return;if(category.equals("linear"))for(Market m:core.expireDated(System.currentTimeMillis()))remove(m);if(ws!=null){if(SystemClock.elapsedRealtime()-last>45000)retry(generation,"WS timeout");else if(!ws.send("{\"op\":\"ping\"}"))retry(generation,"WS ping failed");else repairBooks(System.currentTimeMillis(),SystemClock.elapsedRealtime());}}
        synchronized void refresh(){if(closed)return;generation++;if(ws!=null)ws.cancel();ws=null;connect();}
        synchronized void stop(){generation++;opened=false;if(ws!=null)ws.cancel();ws=null;}
    }
    public BybitFeed(Engine core){this.core=core;channels.put("spot",new Channel("spot"));channels.put("linear",new Channel("linear"));}
    public void start(){for(Channel c:channels.values())c.connect();timer.scheduleWithFixedDelay(()->{for(Channel c:channels.values())c.pulse();},20,20,TimeUnit.SECONDS);rest.scheduleWithFixedDelay(this::backfill,0,15,TimeUnit.MINUTES);}
    private static double d(JSONObject o,String key)throws JSONException{return Double.parseDouble(o.getString(key));}
    private static Double optional(JSONObject o,String key){if(!o.has(key))return null;try{double x=d(o,key);return Double.isFinite(x)?x:Double.NaN;}catch(Exception e){return Double.NaN;}}
    private static double[][] levels(JSONArray a)throws JSONException{double[][] out=new double[a.length()][2];for(int i=0;i<a.length();i++){JSONArray r=a.getJSONArray(i);out[i][0]=Double.parseDouble(r.getString(0));out[i][1]=Double.parseDouble(r.getString(1));}return out;}
    private void message(String category,JSONObject j,long now,long elapsed)throws JSONException{
        String topic=j.optString("topic","");
        if(topic.isEmpty()){if("subscribe".equals(j.optString("op"))){String id=j.optString("req_id");if(id.startsWith("liq:")){if(j.optBoolean("success"))core.liquidationReady(id.substring(4),now);else core.liquidationError(id.substring(4),"Отказ liquidation: "+j.optString("ret_msg"));}else if(id.startsWith("book:1:")||id.startsWith("book:50:")){int split=id.indexOf(':',5);core.error(id.substring(split+1),j.optBoolean("success")?"Ожидание нового L"+id.substring(5,split):"Отказ стакана L"+id.substring(5,split)+": "+j.optString("ret_msg"));}else core.ack(id,j.optBoolean("success")?"Подписка подтверждена":"Отказ WS: "+j.optString("ret_msg"));}return;}
        String symbol=topic.substring(topic.lastIndexOf('.')+1),id=category+":"+symbol;
        try{
            if(topic.startsWith("orderbook.1.")){
                JSONObject a=j.getJSONObject("data");if(!"snapshot".equals(j.optString("type"))||!symbol.equals(a.getString("s")))throw new JSONException("Invalid L1 envelope");
                core.topBook(id,a.getLong("u"),a.optLong("seq",0),j.getLong("ts"),j.optLong("cts",0),now,elapsed,levels(a.getJSONArray("b")),levels(a.getJSONArray("a")));
            }else if(topic.startsWith("orderbook.50.")){
                JSONObject a=j.getJSONObject("data");String type=j.getString("type");if(!symbol.equals(a.getString("s"))||!("snapshot".equals(type)||"delta".equals(type)))throw new JSONException("Invalid L50 envelope");
                core.book(id,"snapshot".equals(type),a.getLong("u"),a.optLong("seq",0),j.getLong("ts"),j.optLong("cts",0),now,elapsed,levels(a.getJSONArray("b")),levels(a.getJSONArray("a")));
            }else if(topic.startsWith("kline.1.")){
                JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);core.candle(id,new Bar(x.getLong("start"),d(x,"open"),d(x,"high"),d(x,"low"),d(x,"close"),d(x,"volume")),x.getBoolean("confirm"),now);}
            }else if(topic.startsWith("publicTrade.")){
                JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);String side=x.getString("S");if(symbol.equals(x.getString("s"))&&("Buy".equals(side)||"Sell".equals(side)))core.trades(id,x.getLong("T"),d(x,"p"),d(x,"v"),"Buy".equals(side),x.getString("i"),x.optBoolean("BT",false),now);}
            }else if(topic.startsWith("allLiquidation.")){
                JSONArray a=j.getJSONArray("data");for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);if(symbol.equals(x.getString("s")))core.liquidation(id,x.getLong("T"),x.getString("S"),d(x,"v"),d(x,"p"),now);}
            }else if(topic.startsWith("tickers.")){
                JSONObject x=j.getJSONObject("data");String type=j.getString("type");if(!("snapshot".equals(type)||"delta".equals(type))||("snapshot".equals(type)||x.has("symbol"))&&!symbol.equals(x.optString("symbol")))throw new JSONException("Invalid ticker envelope");core.ticker(id,"snapshot".equals(type),j.getLong("ts"),now,j.optLong("cs",0),optional(x,"markPrice"),optional(x,"indexPrice"),optional(x,"fundingRate"),optional(x,"openInterest"));
            }
        }catch(Exception e){core.error(id,"Ошибка "+topic+": "+e.getClass().getSimpleName()+": "+e.getMessage());}
    }
    private static final class HttpError extends Exception{final int code;HttpError(int c){super("HTTP "+c);code=c;}}
    private JSONObject get(String path,Map<String,String> params)throws Exception{
        HttpUrl.Builder u=Objects.requireNonNull(HttpUrl.parse("https://api.bybit.com"+path)).newBuilder();for(Map.Entry<String,String> p:params.entrySet())u.addQueryParameter(p.getKey(),p.getValue());
        try(Response r=client.newCall(new Request.Builder().url(u.build()).build()).execute()){
            if(!r.isSuccessful())throw new HttpError(r.code());if(r.body()==null)throw new IllegalStateException("empty body");
            JSONObject j=new JSONObject(r.body().string());if(j.getInt("retCode")==10006)throw new HttpError(429);if(j.getInt("retCode")!=0)throw new IllegalStateException("retCode "+j.getInt("retCode")+" "+j.optString("retMsg"));return j;
        }
    }
    private void discover()throws Exception{
        long now=System.currentTimeMillis();for(Market m:core.expireDated(now))channels.get(m.category).remove(m);int n=0,skipped=0;
        for(String base:Arrays.asList("XAUT","PAXG")){
            String cursor="";Set<String> seen=new HashSet<>();
            do{Map<String,String> p=new HashMap<>();p.put("category","linear");p.put("baseCoin",base);p.put("limit","500");if(!cursor.isEmpty())p.put("cursor",cursor);
                JSONObject r=get("/v5/market/instruments-info",p).getJSONObject("result");JSONArray list=r.getJSONArray("list");
                for(int i=0;i<list.length();i++){JSONObject x=list.getJSONObject(i);if(!base.equals(x.optString("baseCoin"))||!"USDT".equals(x.optString("quoteCoin"))||!"LinearFutures".equals(x.optString("contractType"))||!"Trading".equals(x.optString("status")))continue;String s=x.getString("symbol");long delivery=x.optLong("deliveryTime",0);if(delivery<=now)continue;n++;Market m=new Market("GOLD","linear",s,false,delivery);if(core.markets().stream().anyMatch(old->old.id.equals(m.id)))continue;if(core.markets().size()>=32){skipped++;continue;}if(core.add(m))channels.get("linear").add(m);}
                cursor=r.optString("nextPageCursor","");if(!seen.add(cursor))break;
            }while(!closed&&!cursor.isEmpty()&&seen.size()<10);
        }
        core.discovery("Срочные gold: найдено "+n+", сверх лимита "+skipped);
        // New contracts subscribe individually; no reset of the other linear feeds.
    }
    private void backfill(){
        if(closed)return;
        try{discover();}catch(HttpError e){core.discovery("Срочные gold: "+e.getMessage()+"; WS остаётся активным");if(e.code==403||e.code==429){for(Market m:core.markets())core.rest(m.id,e.getMessage()+" · пауза REST 15 мин");return;}}
        catch(Exception e){core.discovery("Срочные gold: "+e.getClass().getSimpleName()+": "+e.getMessage());}
        for(Market m:core.markets()){
            if(closed||Thread.currentThread().isInterrupted())return;
            try{
                Map<String,String> params=new HashMap<>();params.put("category",m.category);params.put("symbol",m.symbol);params.put("interval","1");params.put("limit","1000");long end=System.currentTimeMillis();int pages=core.contiguousCount(m.id)>=4000?1:5;int total=0;
                for(int page=0;page<pages&&!closed;page++){params.put("end",Long.toString(end));JSONObject j=get("/v5/market/kline",params);
                long now=Math.min(System.currentTimeMillis(),j.optLong("time",System.currentTimeMillis()));JSONArray a=j.getJSONObject("result").getJSONArray("list");List<Bar> bars=new ArrayList<>();
                for(int i=0;i<a.length();i++){JSONArray row=a.getJSONArray(i);long t=Long.parseLong(row.getString(0));if(t+MIN>now)continue;bars.add(new Bar(t,Double.parseDouble(row.getString(1)),Double.parseDouble(row.getString(2)),Double.parseDouble(row.getString(3)),Double.parseDouble(row.getString(4)),Double.parseDouble(row.getString(5))));}
                if(bars.isEmpty())break;core.backfill(m.id,bars);total+=bars.size();long oldest=Long.MAX_VALUE;for(Bar b:bars)oldest=Math.min(oldest,b.t);if(oldest>=end)break;end=oldest-1;Thread.sleep(250);if(a.length()<1000)break;}
                core.rest(m.id,"REST: "+total+" получено · непрерывно "+core.contiguousCount(m.id));
            }catch(HttpError e){core.rest(m.id,e.getMessage());if(e.code==403||e.code==429){for(Market x:core.markets())core.rest(x.id,e.getMessage()+" · пауза REST 15 мин");return;}}
            catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){core.rest(m.id,e.getClass().getSimpleName()+": "+e.getMessage());}
        }
        try{extendResearch();}catch(HttpError ex){core.discovery("История CScalp: "+ex.getMessage());}catch(InterruptedException ex){Thread.currentThread().interrupt();}catch(Exception ex){core.discovery("История CScalp: "+ex.getClass().getSimpleName());}
    }
    /** One additional historical page per selected source per REST cycle, bounded to 14 days. */
    private void extendResearch()throws Exception{
        for(Market m:core.researchMarkets()){
            if(closed)return;long oldest=core.oldestStored(m.id),floor=System.currentTimeMillis()-ScalpStudy.MAX_BARS*MIN;
            if(oldest<=0||oldest<=floor)continue;
            Map<String,String> p=new HashMap<>();p.put("category",m.category);p.put("symbol",m.symbol);p.put("interval","1");p.put("limit","1000");p.put("end",Long.toString(oldest-1));
            JSONArray list=get("/v5/market/kline",p).getJSONObject("result").getJSONArray("list");List<Bar> bars=new ArrayList<>();
            for(int i=0;i<list.length();i++){JSONArray a=list.getJSONArray(i);long t=Long.parseLong(a.getString(0));if(t<floor||t>=oldest)continue;bars.add(new Bar(t,Double.parseDouble(a.getString(1)),Double.parseDouble(a.getString(2)),Double.parseDouble(a.getString(3)),Double.parseDouble(a.getString(4)),Double.parseDouble(a.getString(5))));}
            core.archiveResearch(m.id,bars);Thread.sleep(250);
        }
    }
    @Override public void close(){closed=true;for(Channel c:channels.values())c.stop();timer.shutdownNow();rest.shutdownNow();client.dispatcher().cancelAll();client.connectionPool().evictAll();client.dispatcher().executorService().shutdown();}
}
