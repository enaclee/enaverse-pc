package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.Market;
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
    public static String quote(Market.Quote q,long now){
        if(q==null)return "Bid / Ask / Mid: —\nСпред: —";
        return "Bid "+price(q.bid)+" · Ask "+price(q.ask)+"\nMid "+price(q.mid())+" · спред "+String.format(Locale.US,"%.2f",(q.ask-q.bid)/q.mid()*10000)+" б.п.\nИсточник Bybit L"+q.depth+" · публикация "+java.time.Instant.ofEpochMilli(q.publishedAt)+" UTC\nВозраст "+Math.max(0,now-q.publishedAt)+" мс (по UTC)";
    }
}
