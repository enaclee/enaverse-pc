package com.enaclee.enaverse.cfd;

import java.util.*;
import org.json.*;

/** Only for the admin-published live namespace. Source text is a declaration, not proof of broker provenance.
 * Samples are independent of synthetic tests and never enter crypto model training. */
public final class CfdLiveState {
    public static final String PATH="cfd_live/v1/latest", SOURCE="bybit-cfd";
    private static final int LIMIT=480;
    private static final long FUTURE=500, MAX_TRANSPORT=2000;
    private final ArrayDeque<Tick> points=new ArrayDeque<>();
    private boolean connected, confirmed;
    private long observedElapsed=-1, observedAge=Long.MAX_VALUE, rejected;
    private Tick last;
    public static final class Tick {
        public final long event,published,seq;
        public final double bid,ask;
        private Tick(long event,long published,long seq,double bid,double ask){this.event=event;this.published=published;this.seq=seq;this.bid=bid;this.ask=ask;}
        public double mid(){return bid+(ask-bid)/2;}
        JSONObject json()throws JSONException{return new JSONObject().put("schema",1).put("symbol","XAUUSD.s").put("source",SOURCE).put("eventMs",event).put("publishedMs",published).put("seq",seq).put("bid",bid).put("ask",ask);}
        boolean same(Tick t){return event==t.event&&published==t.published&&seq==t.seq&&bid==t.bid&&ask==t.ask;}
    }
    private static long integer(Map<?,?> m,String k){
        Object o=m.get(k);if(!(o instanceof Number))throw new IllegalArgumentException(k);
        double n=((Number)o).doubleValue();if(!Double.isFinite(n)||n<=0||n>9_007_199_254_740_991d||n!=Math.rint(n))throw new IllegalArgumentException(k);
        return ((Number)o).longValue();
    }
    private static double price(Map<?,?> m,String k){Object o=m.get(k);if(!(o instanceof Number))throw new IllegalArgumentException(k);double d=((Number)o).doubleValue();if(!Double.isFinite(d)||d<=0||d>1e9)throw new IllegalArgumentException(k);return d;}
    private static Tick parse(Map<?,?> m,long utc){
        if(m==null||!"XAUUSD.s".equals(m.get("symbol"))||!SOURCE.equals(m.get("source"))||integer(m,"schema")!=1)throw new IllegalArgumentException("source");
        long e=integer(m,"eventMs"),p=integer(m,"publishedMs"),s=integer(m,"seq");double b=price(m,"bid"),a=price(m,"ask");
        if(e>utc+FUTURE||p>utc+FUTURE||e>p+FUTURE||p-e>MAX_TRANSPORT||a<b)throw new IllegalArgumentException("time/spread");
        return new Tick(e,p,s,b,a);
    }
    public void connection(boolean value){if(connected!=value){confirmed=false;observedElapsed=-1;}connected=value;}
    public boolean accept(Map<?,?> m,long utc,long elapsed){
        if(!connected)return false;
        try{
            Tick t=parse(m,utc);
            if(last!=null&&(t.seq<last.seq||t.event<last.event))throw new IllegalArgumentException("order");
            if(last!=null&&t.seq==last.seq){if(!last.same(t))throw new IllegalArgumentException("collision");return false;}
            if(last!=null&&t.event==last.event&&t.bid==last.bid&&t.ask==last.ask)return false;
            last=t;points.addLast(t);while(points.size()>LIMIT)points.removeFirst();
            observedElapsed=elapsed;observedAge=Math.max(0,utc-Math.min(t.event,t.published));confirmed=true;return true;
        }catch(IllegalArgumentException ex){rejected++;confirmed=false;return false;}
    }
    public boolean fresh(long utc,long elapsed){return connected&&confirmed&&last!=null&&elapsed>=observedElapsed&&utc>=last.event-FUTURE&&utc-last.event<=CfdQuote.FRESH_MS&&observedAge+elapsed-observedElapsed<=CfdQuote.FRESH_MS;}
    public Tick last(){return last;}
    public long rejected(){return rejected;}
    public List<Tick> points(){return Collections.unmodifiableList(new ArrayList<>(points));}
    public String cache(){JSONArray a=new JSONArray();try{for(Tick t:points)a.put(t.json());}catch(JSONException impossible){return "[]";}return a.toString();}
    /** Cached quotes are archive only; never restore a live flag or a forecast. */
    public void restore(String raw,long utc){
        if(last!=null||raw==null||raw.length()>180000)return;
        try{
            JSONArray a=new JSONArray(raw);if(a.length()>LIMIT)return;
            ArrayDeque<Tick> restored=new ArrayDeque<>();Tick previous=null;
            for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);Map<String,Object> m=new HashMap<>();Iterator<String> keys=o.keys();while(keys.hasNext()){String k=keys.next();m.put(k,o.get(k));}Tick t=parse(m,utc);if(previous!=null&&(t.seq<=previous.seq||t.event<previous.event))throw new IllegalArgumentException("cache order");restored.add(t);previous=t;}
            points.addAll(restored);last=previous;confirmed=false;
        }catch(JSONException|IllegalArgumentException ignored){}
    }
    public static final class Candle{
        public final long minute; public final double open; public double high,low,close; public int samples;
        Candle(long minute,double mid){this.minute=minute;open=high=low=close=mid;samples=1;}
        void add(double mid){high=Math.max(high,mid);low=Math.min(low,mid);close=mid;samples++;}
    }
    /** Observed midpoint candles only. Missing minutes remain missing, never filled. */
    public List<Candle> candles(){
        ArrayList<Candle> out=new ArrayList<>();Candle c=null;
        if(last==null)return out;
        long from=last.event/60000*60000-59*60000;
        for(Tick t:points){long m=t.event/60000*60000;if(m<from)continue;if(c==null||m!=c.minute){c=new Candle(m,t.mid());out.add(c);}else c.add(t.mid());}
        return out;
    }
}
