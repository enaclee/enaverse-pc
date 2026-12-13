package com.enaclee.enaverse.core;
import java.math.BigDecimal;
import org.json.*;
/** Exact instrument identity and observed specification. No guessed contract units or delisting. */
public final class InstrumentRegistry {
    public static final long TTL_MS=3600000;
    public enum Fetch { NOT_REQUESTED, FOUND, NOT_RETURNED, ERROR }
    public static final class Spec {
        public final String category,symbol,base,quote,settle,contract,status,tick,quantityStep,quotePrecision,symbolId;
        public final long launch,delivery,observedUtc,observedElapsed;
        public final int fundingIntervalMinutes;
        private Spec(String category,JSONObject x,long utc,long elapsed)throws JSONException{
            this.category=category;symbol=required(x,"symbol");base=required(x,"baseCoin");quote=required(x,"quoteCoin");
            status=required(x,"status");boolean linear="linear".equals(category);
            settle=linear?required(x,"settleCoin"):null;contract=linear?required(x,"contractType"):"Spot";
            JSONObject price=x.getJSONObject("priceFilter"),lot=x.getJSONObject("lotSizeFilter");
            tick=decimal(price,"tickSize",true);quantityStep=decimal(lot,linear?"qtyStep":"basePrecision",true);
            quotePrecision=linear?null:decimal(lot,"quotePrecision",false);
            launch=linear?timestamp(x,"launchTime"):0;delivery=linear?timestamp(x,"deliveryTime"):0;
            fundingIntervalMinutes=linear?x.optInt("fundingInterval",0):0;
            if(fundingIntervalMinutes<0||delivery>0&&launch>0&&delivery<launch||utc<=0||elapsed<0)throw new IllegalArgumentException("Invalid instrument times");
            symbolId=x.has("symbolId")&&!x.isNull("symbolId")?x.getString("symbolId"):null;
            observedUtc=utc;observedElapsed=elapsed;
        }
        public String id(){return category+":"+symbol;}
        public boolean trading(long now){return "Trading".equals(status)&&(delivery==0||now<delivery)&&(launch==0||now>=launch);}
        public boolean fresh(long now,long elapsed){return now>=observedUtc&&elapsed>=observedElapsed&&Math.max(now-observedUtc,elapsed-observedElapsed)<=TTL_MS;}
    }
    public static final class View {
        public final Spec spec;public final Fetch fetch;public final long attemptedUtc;
        View(Spec s,Fetch f,long t){spec=s;fetch=f;attemptedUtc=t;}
        /** Preserve explicit last-known non-trading state; unknown is not a delisting. */
        public boolean confirmed(long now,long elapsed){
            return fetch==Fetch.FOUND&&spec!=null&&spec.trading(now)&&spec.fresh(now,elapsed);
        }
        public boolean blocksResearch(long now){return spec!=null&&!spec.trading(now);}
        public String label(long now,long elapsed){
            if(spec==null)return fetch==Fetch.NOT_RETURNED?"Биржа не вернула инструмент (статус неизвестен)":fetch==Fetch.ERROR?"Спецификация недоступна":"Спецификация ожидается";
            return spec.status+" · "+spec.contract+" · шаг цены "+spec.tick+" · шаг количества "+spec.quantityStep+(spec.fresh(now,elapsed)&&fetch==Fetch.FOUND?"":" · последнее наблюдение, не подтверждено сейчас")+(blocksResearch(now)?" · прогноз не публикуется":"");
        }
        public JSONObject json(long now,long elapsed)throws JSONException{
            JSONObject out=new JSONObject().put("fetch",fetch.name()).put("attempted_at_ms",attemptedUtc>0?attemptedUtc:JSONObject.NULL).put("research_blocked",blocksResearch(now));
            if(spec==null)return out.put("spec",JSONObject.NULL);
            return out.put("spec",new JSONObject().put("category",spec.category).put("symbol",spec.symbol).put("symbol_id",nullable(spec.symbolId)).put("base",spec.base).put("quote",spec.quote).put("settle",nullable(spec.settle)).put("contract",spec.contract).put("status",spec.status).put("tick_size",spec.tick).put("quantity_step",spec.quantityStep).put("quote_precision",nullable(spec.quotePrecision)).put("launch_ms",spec.launch>0?spec.launch:JSONObject.NULL).put("delivery_ms",spec.delivery>0?spec.delivery:JSONObject.NULL).put("funding_interval_min",spec.fundingIntervalMinutes>0?spec.fundingIntervalMinutes:JSONObject.NULL).put("observed_at_ms",spec.observedUtc).put("fresh",spec.fresh(now,elapsed)&&fetch==Fetch.FOUND).put("status_scope","last observed exchange status; not a market-session calendar"));
        }
    }
    private Spec last;private Fetch fetch=Fetch.NOT_REQUESTED;private long attempted;
    public View view(){return new View(last,fetch,attempted);}
    public void update(Spec s,Fetch f,long utc){
        if(utc<=0||utc<attempted)return;
        if(f==Fetch.FOUND&&(s==null||s.observedUtc!=utc)||f!=Fetch.FOUND&&s!=null)throw new IllegalArgumentException("Invalid specification result");
        if(s!=null){if(last!=null&&!last.id().equals(s.id()))throw new IllegalArgumentException("Instrument changed");last=s;}
        attempted=utc;fetch=f;
    }
    public static Spec parseExact(String category,String symbol,JSONObject result,long utc,long elapsed)throws JSONException{
        if(!"spot".equals(category)&&!"linear".equals(category)||!category.equals(result.getString("category")))throw new IllegalArgumentException("Instrument category mismatch");
        JSONArray list=result.getJSONArray("list");Spec match=null;
        for(int i=0;i<list.length();i++){JSONObject x=list.getJSONObject(i);if(!symbol.equals(x.optString("symbol")))continue;if(match!=null)throw new IllegalArgumentException("Duplicate exact symbol");match=new Spec(category,x,utc,elapsed);}
        return match;
    }
    private static String required(JSONObject x,String k)throws JSONException{String v=x.getString(k);if(v.isEmpty()||v.length()>128||"null".equals(v))throw new IllegalArgumentException("Missing "+k);return v;}
    private static String decimal(JSONObject x,String k,boolean required)throws JSONException{
        if(!required&&(!x.has(k)||x.isNull(k)||x.optString(k).isEmpty()))return null;
        String s=required(x,k);if(!s.matches("[0-9]+(\\.[0-9]+)?")||new BigDecimal(s).signum()<=0)throw new IllegalArgumentException("Invalid "+k);return s;
    }
    private static long timestamp(JSONObject x,String k)throws JSONException{if(!x.has(k)||x.isNull(k)||x.optString(k).isEmpty())return 0;long n=Long.parseLong(x.getString(k));if(n<0)throw new IllegalArgumentException("Invalid "+k);return n;}
    private static Object nullable(String x){return x==null?JSONObject.NULL:x;}
}
