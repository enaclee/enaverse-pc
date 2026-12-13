package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
/** One display gate for the plot, header and quality panel. Never manufactures a forecast. */
public final class AutoScalpDisplay {
    public final AutoScalp.Forecast forecast;
    public final String state,detail;
    private AutoScalpDisplay(AutoScalp.Forecast f,String state,String detail){forecast=f;this.state=state;this.detail=detail;}
    public static MinuteLab.Result reference(Engine.View v,long now,long elapsed){
        if(v==null||v.minuteLab==null||!v.minuteLab.current(now)||!v.analysisPause.isEmpty()
            ||!v.instrument.confirmed(now,elapsed)||v.quote==null||v.quote.publishedAt>now
            ||v.quote.age(now,elapsed)>2000||v.bars.isEmpty()
            ||v.bars.get(v.bars.size()-1).t+Market.MIN!=v.minuteLab.origin)return null;
        return v.minuteLab;
    }
    public static String progress(AutoScalp.Forecast f){
        int need=Math.max(0,AutoScalp.MIN_CAL-f.calibrationN);
        int group=Math.max(0,AutoScalp.MIN_CATEGORY-f.categoryN);
        if(need>0)return "Калибровка "+f.calibrationN+"/"+AutoScalp.MIN_CAL+" · осталось "+need;
        if(group>0)return "Этому режиму нужно ещё "+group+" набл. ("+f.categoryN+"/"+AutoScalp.MIN_CATEGORY+")";
        return "Проверка допустимого диапазона";
    }
    public static AutoScalpDisplay from(Engine.View v,long now,long elapsed){
        if(v==null)return select(null,null,now,"Нет данных рынка");
        String reason=null;AutoScalp.Sample sample=null;
        if(!v.analysisPause.isEmpty())reason=v.analysisPause;
        else if(!v.instrument.confirmed(now,elapsed))reason=v.instrument.blocksResearch(now)?"Торги по инструменту недоступны":"Ждём подтверждения параметров рынка от Bybit";
        else if(v.quote==null||!v.quote.fresh(now,elapsed))reason="Нет свежей котировки";
        else if(v.livePressure==null||now<v.livePressure.at||now-v.livePressure.at>2000)reason="Быстрый анализ устарел";
        else if(v.livePressure.l1AgeMs<0||v.livePressure.l1AgeMs>2000)reason="Стакан L1 устарел";
        else if(v.livePressure.trades5<LivePressure.MIN_TRADES)reason="Сделки за 5с: "+v.livePressure.trades5+" / "+LivePressure.MIN_TRADES;
        else sample=AutoScalp.Sample.from(v.livePressure,v.quote,v.observed);
        return select(v.autoScalp,sample,now,reason==null?"Неполное окно наблюдений":reason);
    }
    public static AutoScalpDisplay select(AutoScalp.Frame frame,AutoScalp.Sample sample,long now,String missing){
        if(sample==null||sample.at>now||now-sample.at>2000)return new AutoScalpDisplay(null,"NO_FRESH_INPUT",missing);
        if(frame==null)return new AutoScalpDisplay(null,"NO_FRAME","Ожидание расчёта AutoScalp");
        if(frame.replay)return new AutoScalpDisplay(null,"REPLAY","Воспроизведение истории");
        if(now<frame.at||now-frame.at>AutoScalp.MAX_GAP)return new AutoScalpDisplay(null,"STALE_FRAME","Расчёт устарел; линия скрыта");
        if("DEGRADED_PAUSE".equals(frame.qualityState))return new AutoScalpDisplay(null,"QUALITY_PAUSE","Пауза: ошибка модели выше базовой");
        AutoScalp.Forecast f=frame.compatible(AutoScalp.PRIMARY,now,sample);
        if(f!=null)return new AutoScalpDisplay(f,"ESTIMATE_DRAWN",f.guard.supported?MarketPresentation.autoDirection(f)+" · эксперимент":"Направление не подтверждено");
        for(AutoScalp.Forecast candidate:frame.active)if(candidate.rolling&&candidate.horizon==AutoScalp.PRIMARY){
            if(candidate.ready())return new AutoScalpDisplay(null,"CONFLICT","Рынок изменился; оценка снята");
            return new AutoScalpDisplay(null,"CALIBRATING",progress(candidate));
        }
        return new AutoScalpDisplay(null,"WAITING","Ожидание следующего расчёта");
    }
}
