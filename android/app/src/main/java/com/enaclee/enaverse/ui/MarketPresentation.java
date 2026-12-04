package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.Engine;
import org.json.*;
import java.util.Locale;
/** Descriptive facts only; never estimates missing prices or maps historical analogs to confidence. */
public final class MarketPresentation{
    private MarketPresentation(){}
    public static String freshness(boolean quote,boolean bars,boolean freshBars){
        if(!quote&&!bars)return "Нет данных";
        if(!quote)return "Нет свежей котировки · последнее закрытие";
        return freshBars?"Свежая котировка и закрытые M1":"Свежая котировка · история неполная или устарела";
    }
    public static String evidence(boolean available,boolean journaled){
        return !available?"Нет доступного сценария":journaled?"Экспериментальный прогноз в журнале · независимая проверка не подтверждена":"Исторические аналоги · не опубликованный прогноз";
    }
    public static String price(double value){return Double.isFinite(value)&&value>0?String.format(Locale.US,"%.8g",value):"—";}
    public static JSONObject observation(Engine.QuoteObservation o)throws JSONException{
        JSONObject r=new JSONObject().put("market",o.market.id).put("asset",o.market.asset).put("captured",o.captured).put("source","Bybit public data").put("last_close",Double.isFinite(o.lastClose)?o.lastClose:JSONObject.NULL).put("last_close_at",o.lastCloseAt);
        Market.Quote q=o.quote;
        if(q==null)return r.put("quote",JSONObject.NULL).put("state","NO_FRESH_QUOTE");
        return r.put("state","OBSERVED_QUOTE").put("quote",new JSONObject().put("bid",q.bid).put("ask",q.ask).put("mid",q.mid()).put("depth",q.depth).put("published",q.publishedAt).put("received",q.received).put("spread_bps",(q.ask-q.bid)/q.mid()*10000));
    }
    public static String comparison(Engine.QuoteObservation a,Engine.QuoteObservation b){
        String base=a.market.id+"\n"+quote(a.quote,a.captured)+"\n\n"+b.market.id+"\n"+quote(b.quote,b.captured);
        if(a.quote==null||b.quote==null||a.captured!=b.captured||Math.abs(a.quote.publishedAt-b.quote.publishedAt)>1500)return base+"\n\nСопоставимое синхронное наблюдение отсутствует.";
        if(!a.market.asset.equals(b.market.asset)||!a.market.symbol.endsWith("USDT")||!b.market.symbol.endsWith("USDT"))return base+"\n\nРазные активы или единицы: ценовое расхождение не вычисляется.";
        return base+"\n\nРазница mid (первый / второй − 1): "+String.format(Locale.US,"%.3f",(a.quote.mid()/b.quote.mid()-1)*10000)+" б.п.\nЭто разница наблюдаемых котировок, не подтверждённый базис и не арбитраж.";
    }
    public static String quote(Market.Quote q,long now){
        if(q==null)return "Bid / Ask / Mid: —\nСпред: —";
        return "Bid "+price(q.bid)+" · Ask "+price(q.ask)+"\nMid "+price(q.mid())+" · спред "+String.format(Locale.US,"%.2f",(q.ask-q.bid)/q.mid()*10000)+" б.п.\nИсточник Bybit L"+q.depth+" · публикация "+java.time.Instant.ofEpochMilli(q.publishedAt)+" UTC\nВозраст "+Math.max(0,now-q.publishedAt)+" мс (по UTC)";
    }
}
