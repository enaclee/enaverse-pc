package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
/** One display gate for the plot, header and quality panel. Never manufactures a forecast. */
public final class AutoScalpDisplay {
    public final AutoScalp.Forecast forecast;
    public final String state,detail;
    private AutoScalpDisplay(AutoScalp.Forecast f,String state,String detail){forecast=f;this.state=state;this.detail=detail;}
    public static MinuteLab.Result reference(Engine.View v,long now,long elapsed){
        if(v==null||v.minuteLab==null||!v.minuteLab.current(now)||!v.analysisPause.isEmpty()
            ||!v.instrument.confirmed(now,elapsed)||!QuickReadings.freshQuote(v.quote,now,elapsed)||v.bars.isEmpty()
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
    static final String LEARNING_PAUSED = "Обучение на паузе";

    // A withdrawn estimate or quality veto can coexist with fresh learning outcomes.
    // A stale snapshot, replay or missing sample cannot establish live activity.
    MinuteRidge.Adaptation liveLearning(AutoScalp.Frame frame, long now) {
        if (frame == null || frame.replay || frame.kind == null || "NO_FRESH_INPUT".equals(state)
                || !QuickReadings.current(frame.at, now, AutoScalp.MAX_GAP)) return null;
        return frame.adaptation;
    }

    private boolean ridgeShown() {
        return forecast != null && MinuteRidge.VERSION.equals(forecast.model);
    }

    private String selection(MinuteRidge.Adaptation a) {
        if (a.checked < a.required || "COLLECTING".equals(a.state))
            return "Сравнение моделей · " + a.checked + " из " + a.required;
        // Match the displayed frozen estimate, even when its features disallow blending.
        if (ridgeShown()) return forecast.fastUsed
                ? "В оценке · основная и быстрая модели" : "В оценке · только основная модель";
        return "BLENDED".equals(a.state)
                ? "В фоне · основная и быстрая модели" : "В фоне · выбрана основная модель";
    }

    String learningSummary(MinuteRidge.Adaptation a) {
        if (a == null) return LEARNING_PAUSED;
        int n = a.updates;
        String noun = n % 100 >= 11 && n % 100 <= 14 ? "обновлений" : n % 10 == 1
                ? "обновление" : n % 10 >= 2 && n % 10 <= 4 ? "обновления" : "обновлений";
        return "Обучение · " + n + " " + noun + "\n"
                + (n == 0 ? "Ждём первый исход за 60 с" : selection(a));
    }

    /** Snapshot for the card dialog. Session scores, live fitting and internal comparisons
     * use different populations and must not be presented as one performance metric. */
    public static String learningDetail(Engine.View view, long now, long elapsed) {
        return from(view, now, elapsed).learningDetail(view == null ? null : view.autoScalp, now);
    }

    String learningDetail(AutoScalp.Frame frame, long now) {
        MinuteRidge.Adaptation a = liveLearning(frame, now);
        if (a == null) return LEARNING_PAUSED;
        StringBuilder text = new StringBuilder("Проверено исходов за сеанс");
        for (int i = 0; i < frame.scores.size() && i < AutoScalp.HORIZONS.length; i++) {
            text.append("\n").append(AutoScalp.HORIZONS[i]).append(" с · ").append(frame.scores.get(i).n);
        }
        text.append("\n\nОбновлений модели с начала непрерывного потока · ").append(a.updates);
        if (a.updates > 0 && a.lastUpdate > 0 && a.lastUpdate <= frame.at) {
            String stamp = Instant.ofEpochMilli(a.lastUpdate).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US));
            text.append("\nПоследнее обновление · ").append(stamp);
        }
        text.append("\nМодель учится после каждого подтверждённого исхода за 60 с. "
                + "Эти минуты не перекрываются. Пропуски не учитываются.");
        text.append("\n\n").append(selection(a));
        if (a.checked < a.required || "COLLECTING".equals(a.state))
            return text.append("\nПервый исход нужен для обучения быстрой модели. "
                    + "Со второго сравниваем ошибки обеих моделей.").toString();
        text.append("\nСредняя ошибка на последних ").append(a.checked).append(" общих исходах")
                .append("\nОсновная · ").append(QuickReadings.cost(a.slowMae))
                .append("\nБыстрая · ").append(QuickReadings.cost(a.fastMae))
                .append("\nВместе · ").append(QuickReadings.cost(a.blendMae))
                .append("\nБез изменения цены · ").append(QuickReadings.cost(a.flatMae))
                .append("\nДля этой проверки подходят и исходы во время калибровки.");
        if (ridgeShown() && forecast.fastUsed)
            text.append("\nДоля быстрой модели в исходной оценке · ").append(Math.round(forecast.fastWeight * 100)).append("%");
        else if ("BLENDED".equals(a.state))
            text.append(forecast == null ? "\nСейчас оценки по потоку на экране нет."
                    : "\nПоказанная оценка не включает быструю модель.");
        else if ("RECENT_LOSS".equals(a.state))
            text.append("\nПоследние ошибки не позволяют подключить быструю модель.");
        else if ("NO_EDGE".equals(a.state))
            text.append("\nПреимущество быстрой модели пока не подтверждено.");
        return text.toString();
    }
    public static AutoScalpDisplay from(Engine.View v,long now,long elapsed){
        if(v==null)return select(null,null,now,"Нет данных рынка");
        String reason=null;AutoScalp.Sample sample=null;
        if(!v.analysisPause.isEmpty())reason=v.analysisPause;
        else if(!v.instrument.confirmed(now,elapsed))reason=v.instrument.blocksResearch(now)?"Торги по инструменту недоступны":"Ждём подтверждения параметров рынка от Bybit";
        else if(!QuickReadings.freshQuote(v.quote,now,elapsed))reason="Нет свежей котировки";
        else if(!QuickReadings.validPressure(v.livePressure,now))reason="Нет свежего снимка потока";
        else if(!QuickReadings.freshLevel(v.livePressure,now))reason="Нет свежего стакана L1";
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
        if(f!=null)return new AutoScalpDisplay(f,"ESTIMATE_DRAWN",MarketPresentation.autoDirection(f));
        for(AutoScalp.Forecast candidate:frame.active)if(candidate.rolling&&candidate.horizon==AutoScalp.PRIMARY){
            if(candidate.ready())return new AutoScalpDisplay(null,"CONFLICT","Рынок изменился; оценка снята");
            return new AutoScalpDisplay(null,"CALIBRATING",progress(candidate));
        }
        return new AutoScalpDisplay(null,"WAITING","Ожидание следующего расчёта");
    }
}
