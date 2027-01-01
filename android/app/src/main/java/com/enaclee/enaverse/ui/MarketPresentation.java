package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.core.Engine;
import org.json.*;
import java.util.Locale;
import java.util.List;
/** Descriptive facts only; never estimates missing prices or maps historical analogs to confidence. */
public final class MarketPresentation{
    private MarketPresentation(){}
    public static String freshness(boolean quote,boolean bars,boolean freshBars){
        if(!quote&&!bars)return "Нет данных";
        if(!quote)return "Нет свежей котировки · последнее закрытие";
        return freshBars?"Свежая котировка и закрытые M1":"Свежая котировка · история неполная или устарела";
    }
    public static String marketQuality(Engine.View v,long now,long elapsed){
        String data=freshness(v.quote!=null,!v.bars.isEmpty(),v.barsFresh(now));
        InstrumentRegistry.View i=v.instrument;
        String status=i.spec==null||i.fetch!=InstrumentRegistry.Fetch.FOUND||!i.spec.fresh(now,elapsed)?"Статус инструмента не подтверждён":i.spec.trading(now)?"Trading (по бирже)":"Инструмент не торгуется по спецификации";
        long end=now/Market.MIN*Market.MIN;int n=0,zero=0;
        for(Market.Bar b:v.bars)if(b.t>=end-60*Market.MIN&&b.t<end){n++;if(b.v==0)zero++;}
        return data+" · "+status+(n==0?" · M1 за час: нет данных":" · M1 за час: "+n+"/60, без объёма "+zero)+
            (v.quote==null?"":" · спред "+String.format(Locale.US,"%.2f",(v.quote.ask-v.quote.bid)/v.quote.mid()*10000)+" б.п.");
    }
    public static String evidence(boolean available,boolean journaled){
        return !available?"Нет доступного сценария":journaled?"Экспериментальный прогноз в журнале · независимая проверка не подтверждена":"Исторические аналоги · не опубликованный прогноз";
    }
    /** Compact observational context. Historical analogs and unqualified forecasts never become a direction signal. */
    public static String brief(Engine.View v,long now){
        if(v==null||v.quote==null)return "Нет свежей котировки";
        String impulse="Импульс: нет данных";
        if(v.observed!=null)for(LiveMarketState.Window w:v.observed.windows)if(w.seconds==15&&w.direction!=LiveMarketState.Direction.UNAVAILABLE){
            impulse="15с: "+(w.direction==LiveMarketState.Direction.UP?"рост":w.direction==LiveMarketState.Direction.DOWN?"снижение":"в пределах спреда")+" "+String.format(Locale.US,"%+.2f%%",w.changeBps/100);
            if(w.tradeObserved&&w.buyNotional+w.sellNotional>0)impulse+=" · Δ "+String.format(Locale.US,"%+.0f%%",100*(w.buyNotional-w.sellNotional)/(w.buyNotional+w.sellNotional));break;
        }
        return impulse+"\nПрогноз: независимое качество не подтверждено";
    }
    private static String percent(double x){return Double.isFinite(x)?String.format(Locale.US,"%+.0f%%",x*100):"—";}
    public static String livePressure(Engine.View v,long now){
        if(v==null||v.livePressure==null)return "Нет свежего потока";
        LivePressure.Result r=v.livePressure;
        long elapsed=android.os.SystemClock.elapsedRealtime();
        if(!v.analysisPause.isEmpty())return v.analysisPause;
        if(!QuickReadings.validPressure(r,now)||!QuickReadings.freshQuote(v.quote,now,elapsed))
            return "Нет свежих котировок для быстрого анализа";
        boolean level=QuickReadings.freshLevel(r,now);
        String state;
        if(!level)state="Нет свежего первого уровня стакана";
        else switch(r.state){
            case BUY_PRESSURE:state="Давление покупателей подтверждается ценой";break;
            case SELL_PRESSURE:state="Давление продавцов подтверждается ценой";break;
            case BUY_BUILDING:state="Покупатели активны; цена ещё в спреде";break;
            case SELL_BUILDING:state="Продавцы активны; цена ещё в спреде";break;
            case DIVERGENCE:state="Цена, исполнения и стакан расходятся";break;
            case MIXED:state="Потоки не дают согласованного направления";break;
            default:state="Набор наблюдений / нет свежего L1";
        }
        String out=state+" · наблюдение, не прогноз";
        out+="\nΔ 5с "+percent(r.delta5)+" · 15с "+percent(r.delta15)+" · 30с "+percent(r.delta30)
            +(r.trades5>0?" · сделок за 5 с "+r.trades5:" · нет наблюдений сделок за 5 с");
        if(level)out+="\nL1 "+percent(r.queue)+" · взвеш. mid "+price(r.microprice);
        out+="\nСпред "+QuickReadings.cost(r.spreadBps);
        if(Double.isFinite(r.ofi))out+="\nOFI L50 (60с) "+String.format(Locale.US,"%+.3f",r.ofi)+(r.ofiPartial?" · неполный":"");
        LivePressure.Liquidity liq=LivePressure.liquidity(v.tape,v.market.id,now);
        if(liq!=null){
            if(liq.bid!=null)out+="\nL50 макс. bid "+price(liq.bid.price)+" · qty "+String.format(Locale.US,"%.4g",liq.bid.quantity);
            if(liq.ask!=null)out+="\nL50 макс. ask "+price(liq.ask.price)+" · qty "+String.format(Locale.US,"%.4g",liq.ask.quantity);
        }
        ChartLevels levels=ChartLevels.confirmed(v,now);
        if(levels!=null){
            double sup=levels.support,res=levels.resistance;
            if(Market.positive(sup))out+="\n"+(levels.floor30?"Минимум 30 м ":"Поддержка ")+price(sup)+" · "+String.format(Locale.US,"%+.2f б.п.",Market.bps(v.quote.mid(),sup));
            if(Market.positive(res))out+="\n"+(levels.ceiling30?"Максимум 30 м ":"Сопротивление ")+price(res)+" · "+String.format(Locale.US,"%+.2f б.п.",Market.bps(v.quote.mid(),res));
        }
        return out+"\nВозраст котировки "+v.quote.age(now,elapsed)+" мс · прогнозная сила не проверена";
    }
    public static String autoKind(AutoScalp.Sample sample){
        if(sample==null)return "Нет свежего согласованного входа";
        String side=sample.sign>0?"покупки":"продажи";
        switch(sample.kind){
            case ALIGNED:return "Согласование: "+side;
            case BOOK_TRADE_CONFLICT:return "Сделки ↔ стакан: "+side;
            case PRICE_CONFLICT:return "Сделки ↔ цена: "+side;
            case BUILDING:return "Цена в спреде: "+side;
            default:return "Смешанный поток";
        }
    }
    private static String signed(double value){
        if(value==0)return "0";
        double abs=Math.abs(value);
        return (value>0?"+":"−")+String.format(Locale.US,abs>=.01?"%.2f":abs>=.0001?"%.4f":"%.3g",abs);
    }
    public static String autoDirection(AutoScalp.Forecast f){
        double move=f.center()-f.anchor;
        String size=signed(move)+" USDT";
        if(f.outlook.side(f.estimateBps)==0)return "В спреде · "+size;
        String side=f.estimateBps>0?"вверх":"вниз";
        return (f.direction()==0?"Слабый уклон ":"Оценка ")+side+" · "+size;
    }
    public static String forecastNote(AutoScalp.Forecast f){
        if(!f.guard.supported)return "Направление не подтверждено";
        return f.direction()==0?"Сдвиг меньше спреда":f.low()<=f.anchor&&f.high()>=f.anchor?
            "Диапазон допускает обе стороны":"Экспериментальная оценка";
    }
    public static String impactSide(DepthImpact.Side side){
        if(!side.complete)return Double.isFinite(side.covered)?
            "видно "+(side.covered<1?"<1":Long.toString((long)Math.floor(side.covered)))+" USDT · мало глубины":"нет оценки";
        return (side.bps>0&&side.bps<.01?"<0.01":String.format(Locale.US,"%.2f",side.bps))+
            " б.п. · "+side.levels+" ур. · "+price(side.vwap);
    }
    public static String impactStatus(DepthImpact.Result r){
        switch(r.state){
            case CONFLICT:return "Лучшие цены L1 и L50 расходятся";
            case BLOCKED:return "Проверка рынка или разрыв данных";
            case MISSING:return "Ожидаем обе стороны L50";
            case INVALID:return "Нет целостного стакана L50";
            default:return "Стакан устарел · ждём обновления";
        }
    }
    public static String impactBrief(DepthImpact.Result r,long now,long elapsed){
        if(r==null||!r.current(now,elapsed))return r==null?"Нет свежего стакана":impactStatus(r);
        return (r.state==DepthImpact.State.PARTIAL?"Часть глубины недоступна\n":"")+
            "Покупка   "+impactSide(r.buy)+"\nПродажа   "+impactSide(r.sell);
    }
    private static String flowHistory(FlowOutlook o){
        if(o.n<AutoScalp.MIN_CATEGORY)return "Похожих наблюдений "+o.n+" / "+AutoScalp.MIN_CATEGORY;
        return "Похожие случаи с учётом стороны · "+o.n+"\nВыше "+o.up+"   В спреде "+o.inside+"   Ниже "+o.down;
    }
    public static String autoFactors(AutoScalp.Forecast f,int count){
        double[] terms=f.contributions();
        if(terms.length==0)return "Модель по категории "+f.kind.name()+" · n="+f.categoryN;
        Integer[] order=new Integer[terms.length];for(int i=0;i<terms.length;i++)order[i]=i;
        java.util.Arrays.sort(order,(a,b)->Double.compare(Math.abs(terms[b]),Math.abs(terms[a])));
        StringBuilder text=new StringBuilder();for(int i=0;i<Math.min(count,order.length);i++){int k=order[i];if(i>0)text.append(" · ");text.append(MinuteRidge.GROUPS[k]).append(String.format(Locale.US," %+.2f",terms[k]));}
        return text+" б.п.";
    }
    public static String eventLabel(ScalpTimeline.Event e){
        switch(e.type){
            case CONFLICT:return e.reason.equals("BOOK_TRADE_CONFLICT")?"Сделки ↔ стакан":"Сделки ↔ цена";
            case FLOW:return e.reason.equals("ALIGNED")?(e.side>0?"Согласованные покупки":"Согласованные продажи"):e.reason.equals("BUILDING")?"Цена в спреде":"Смешанный поток";
            case REVISION:return e.reason.equals("DIRECTION_STATUS")?"Смена статуса направления":e.reason.equals("DIRECTION_CHANGED")?"Пересмотр направления":e.reason.equals("MODEL_CHANGED")?"Смена модели":"Пересмотр оценки";
            case PAUSE:return e.reason.equals("DEGRADED_PAUSE")?"Пауза: качество":e.reason.equals("CONFLICT")?"Пауза: конфликт":e.reason.equals("NO_INPUT")?"Пауза: данные":"Набор истории";
            case RESUME:return "Эксп. оценка доступна";
            case LIQUIDITY:return e.side>0?"Макс. bid L50":"Макс. ask L50";
            default:return "Разрыв наблюдений";
        }
    }
    public static String candleEvents(Engine.View v,long t,int limit){
        if(v==null||v.autoScalp==null||t<0)return "";
        StringBuilder out=new StringBuilder();int n=0;
        List<ScalpTimeline.Event> events=v.autoScalp.events;
        for(int i=events.size()-1;i>=0;i--){
            ScalpTimeline.Event e=events.get(i);if(e.at<t||e.at>=t+Market.MIN||e.at>v.autoScalp.at)continue;
            if(n++>=limit)continue;
            out.append("\n").append(new java.text.SimpleDateFormat("HH:mm:ss",Locale.US).format(new java.util.Date(e.at))).append(" · ").append(eventLabel(e));
            if(Market.positive(e.price))out.append(" @ ").append(price(e.price));
            if(e.type==ScalpTimeline.Type.REVISION)out.append(String.format(Locale.US," · %+.2f → %+.2f б.п.",e.previousBps,e.nextBps));
            if(e.type==ScalpTimeline.Type.LIQUIDITY)out.append(String.format(Locale.US," · %.4g base",e.quantity));
        }
        if(n==0)return "";
        if(n>limit)out.append("\nЕщё событий: ").append(n-limit);
        return "\nAutoScalp · наблюдения сессии"+out;
    }
    public static String autoQuality(String state){
        switch(state){
            case "DEGRADED_PAUSE":return "Пауза: качество ухудшилось";
            case "CATEGORY_FALLBACK":return "Резервная модель";
            case "MONITORING":return "Контроль ошибок активен";
            case "COLLECTING":return "Набор контрольной статистики";
            default:return "Нет свежего входа";
        }
    }
    public static String progressTable(JSONArray rows,long now)throws JSONException{
        StringBuilder text=new StringBuilder("Результаты за сеанс · 60 с\nГотовые / все завершённые. Ошибка в б.п. рядом с вариантом без изменения цены.\n");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i),scores=row.getJSONObject("nonoverlap_60s");
            String id=row.getString("market");
            text.append("\n").append(id.substring(id.indexOf(':')+1).replace("USDT",""))
                .append(id.startsWith("spot:")?" · спот":" · бессрочный")
                .append("    ").append(scores.getInt("eligible")).append(" / ").append(scores.getInt("matured"));
            if(scores.getInt("eligible")>0)text.append(String.format(Locale.US,"  ·  %.2f / %.2f",scores.getDouble("mae_bps"),scores.getDouble("flat_mae_bps")));
            long at=row.getLong("last_at");
            String state;
            if(at<0)state="Ожидание запуска";
            else if(now<at||now-at>AutoScalp.MAX_GAP)state="Нет свежей выборки";
            else switch(row.optString("last_input")){
                case "TOO_FEW_TRADES":state="Мало сделок за 5 с";break;
                case "INSTRUMENT_UNCONFIRMED":state="Проверка инструмента";break;
                case "UNCERTAIN_TRADES":state="Объём требует проверки";break;
                case "INGRESS_GAP":state="Разрыв потока";break;
                case "L1_UNAVAILABLE_OR_SKEWED":state="Ожидание стакана";break;
                case "NO_FRESH_QUOTE":state="Ожидание цены";break;
                case "AVAILABLE":state=autoQuality(row.optString("quality"));break;
                default:state="Ждём полное окно";
            }
            text.append("\n").append(state).append(" · в памяти ").append(row.getInt("ridge_train_n"));
            if(row.optLong("samples")>0)text.append("\nНе хватило данных · ").append(row.optLong("no_input")).append(" из ").append(row.optLong("samples"));
            text.append("\n");
        }
        return text.toString();
    }
    private static String regimeName(String name){
        switch(name){
            case "IMPULSE":return "Импульс";
            case "DRIFT":return "Устойчивое движение";
            case "RANGE":return "Без явного тренда";
            case "REVERSAL":return "Смена направления";
            default:return "Нет контекста";
        }
    }
    private static String reasonName(String reason){
        switch(reason){
            case "TOO_FEW_TRADES":return "Мало сделок за 5 с";
            case "L1_UNAVAILABLE_OR_SKEWED":return "Нет согласованного стакана L1";
            case "NO_FRESH_QUOTE":return "Устаревшая или отсутствующая цена";
            case "INGRESS_GAP":return "Разрыв потока";
            case "UNCERTAIN_TRADES":return "Проверка объёма";
            case "INSTRUMENT_UNCONFIRMED":return "Инструмент не подтверждён";
            case "INCOMPLETE_WINDOW":return "Неполное окно";
            case "INVALID_FEATURES":return "Непригодные признаки";
            default:return "Другая причина";
        }
    }
    private static String comparison(String state,String selected){
        switch(state){
            case "NOT_READY":return "Основная оценка ещё не готова";
            case "NO_CONTEXT":return "Мало данных о движении за 30 с";
            case "COLLECTING":return "Собираем сопоставимые минуты";
            case "NO_EDGE":return "Преимущество замены не найдено";
            case "NOT_REPEATED":return "На следующих минутах преимущество исчезло";
            case "RECENT_LOSS":return "Последние 8 проверок не подтвердили замену";
            case "SHADOW":
                if("CORRECTION".equals(selected))return "В фоне проверяется поправка по ошибкам";
                if("MEDIAN".equals(selected))return "В фоне проверяется медиана похожих случаев";
                if("FLAT".equals(selected))return "В фоне проверяется неизменная цена";
                return "Проверяем основной расчёт";
            default:return "Проверка ещё не началась";
        }
    }
    private static String specialistName(MinuteSpecialists.Model m){
        switch(m){
            case PRICE:return "Цена";
            case ORDER_FLOW:return "Поток сделок";
            case LIQUIDITY:return "Ликвидность";
            case CROSS_MARKET:return "Связи рынков";
            case SPOT_PERPETUAL:return "Спот и контракт";
            case REGIME:return "Режим рынка";
            case ERROR:return "Контроль ошибок";
            case META:return "Общая оценка";
            default:throw new AssertionError(m);
        }
    }
    private static void appendSpecialists(StringBuilder text,JSONObject ticket,long now){
        if(ticket==null||!MinuteSpecialists.VERSION.equals(ticket.optString("version")))return;
        JSONObject models=ticket.optJSONObject("models");
        if(models==null)return;
        long age=now-ticket.optLong("origin",now);
        text.append("\n\nИсследования на 60 с");
        if(age>=0)text.append(" · ").append(age/1000).append(" с назад");
        text.append("\nПамять рынка, включая прошлые сеансы. Результаты не меняют линию прогноза.");
        for(MinuteSpecialists.Model m:MinuteSpecialists.Model.values()){
            JSONObject r=models.optJSONObject(m.name());
            if(r==null)continue;
            text.append("\n").append(specialistName(m)).append(" · ");
            switch(r.optString("state")){
                case "COLLECTING":text.append("обучение");break;
                case "SHADOW":text.append("проверка");break;
                case "DEGRADED":text.append("ошибка выше контрольной");break;
                default:text.append("нет входных данных");
            }
            text.append(" · примеров ").append(r.optInt("train_n"));
        }
        JSONObject meta=models.optJSONObject("META");
        if(meta==null)return;
        int n=meta.optInt("matched_n");
        double mae=meta.optDouble("mae_bps"),base=meta.optDouble("matched_current_mae_bps"),
            flat=meta.optDouble("matched_flat_mae_bps");
        if(n>0&&Double.isFinite(mae)&&Double.isFinite(base)&&Double.isFinite(flat))
            text.append(String.format(Locale.US,"\n\nСредняя ошибка на одних и тех же минутах (%d), б.п.\nОбщая оценка %.3f · основная %.3f · без сдвига %.3f",n,mae,base,flat));
        JSONObject fit=ticket.optJSONObject("calibration");
        if(fit!=null)text.append("\nКалибровка вероятностей · проверено ").append(fit.optInt("scored_n"))
                .append(" из ").append(fit.optInt("n"));
    }
    public static String modelReview(JSONArray rows,String market,long now)throws JSONException{
        JSONObject row=null;
        for(int i=0;i<rows.length();i++)if(market.equals(rows.getJSONObject(i).optString("market"))){
            row=rows.getJSONObject(i);break;
        }
        if(row==null||row.optLong("samples")==0)return "Ожидаем первую выборку рынка";
        JSONObject score=row.getJSONObject("nonoverlap_60s"),last=row.optJSONObject("last_adaptive");
        StringBuilder text=new StringBuilder("Прогноз на 60 с · за этот сеанс\n");
        long count=score.optLong("adaptive_n"),trained=row.optLong("ridge_train_n"),cal=row.optLong("ridge_calibration_n");
        if(count>0){
            text.append("Проверено оценок · ").append(count).append("\n\nСредняя ошибка в б.п. Чем меньше, тем лучше.\n");
            double primary=score.getDouble("adaptive_matched_current_mae_bps"),flat=score.getDouble("adaptive_matched_flat_mae_bps");
            text.append(String.format(Locale.US,"Основная модель · %.3f\nВ фоне · %.3f\nЕсли цена не меняется · %.3f",primary,score.getDouble("adaptive_mae_bps"),flat));
            if(Math.abs(primary-flat)<.001)text.append("\nРазница с неизменной ценой меньше 0,001 б.п.");
            else text.append(primary<flat?"\nНа этих минутах точнее основная модель.":"\nНа этих минутах точнее вариант без изменения цены.");
            long changes=count-score.getJSONObject("adaptive_selected").optLong("CURRENT");
            if(changes==0)text.append("\nОшибка в фоне совпадает с основной. Во всех проверенных случаях осталась основная оценка.");
            else text.append("\nДругой вариант выбран в фоне · ").append(changes).append(" из ").append(count);
        }else text.append("Ждём первую готовую оценку и её исход.");
        text.append("\n\nМинутных примеров в памяти · ").append(trained);
        if(trained<MinuteRidge.MIN_TRAIN)text.append("\nДля модели Ridge нужно ").append(MinuteRidge.MIN_TRAIN).append(", затем калибровка.");
        else if(cal<AutoScalp.MIN_CAL)text.append("\nКалибровка Ridge · ").append(cal).append(" из ").append(AutoScalp.MIN_CAL);
        else text.append("\nДля калибровки Ridge учтено исходов · ").append(cal);
        if(last!=null){
            text.append("\n\nПоследний расчёт · ").append(regimeName(last.optString("regime")));
            long age=now-last.optLong("origin");
            if(age>=0)text.append(" · ").append(age/1000).append(" с назад");
            text.append("\n").append(comparison(last.optString("state"),last.optString("selected")));
            if(last.optInt("prior_n")>0||"COLLECTING".equals(last.optString("state"))){
                text.append("\nПримеров в этом режиме · ").append(last.optInt("prior_n"));
                text.append("\nДля сравнения всех вариантов · ").append(last.optInt("matched_n"))
                    .append(" · нужно ").append(MinuteContest.REQUIRED);
            }
        }
        JSONObject byRegime=row.optJSONObject("by_regime");
        if(byRegime!=null&&count>0){
            text.append("\n\nПо режимам · основная / в фоне / без сдвига");
            for(MinuteContest.Regime r:MinuteContest.Regime.values()){
                JSONObject part=byRegime.optJSONObject(r.name());
                if(part==null||part.optLong("adaptive_n")==0)continue;
                text.append("\n").append(regimeName(r.name())).append(" · ").append(part.optLong("adaptive_n"))
                    .append(String.format(Locale.US,"\n%.3f / %.3f / %.3f",part.getDouble("adaptive_matched_current_mae_bps"),
                        part.getDouble("adaptive_mae_bps"),part.getDouble("adaptive_matched_flat_mae_bps")));
            }
        }
        appendSpecialists(text,row.optJSONObject("last_specialists"),now);
        long missed=row.optLong("no_input");
        text.append("\n\nСнимки примерно каждые 5 с\nНе хватило данных · ").append(missed).append(" из ").append(row.optLong("samples"));
        JSONObject reasons=row.optJSONObject("no_input_reasons");
        if(reasons!=null)for(AutoScalpAudit.InputGap reason:AutoScalpAudit.InputGap.values()){
            long misses=reasons.optLong(reason.name());
            if(misses>0)text.append("\n").append(reasonName(reason.name())).append(" · ").append(misses);
        }
        text.append("\n\nНе удалось проверить прогноз в срок · ").append(score.optInt("missing"));
        return text.append("\n\nДля нового расчёта нужны сделки и стакан. Для проверки берём первую подходящую котировку, опубликованную с момента цели и принятую в пределах 6,5 с.\n\nМинуты не перекрываются. В сравнении по режимам берём последние 40 сопоставимых минут за сутки. На первых 20 выбираем вариант, на следующих 20 проверяем. Фоновая проверка не меняет линию на графике.").toString();
    }
    public static String contextNote(Engine.View view,long now){
        if(view.flowContext==null||!view.flowContext.fresh(now)||!view.analysisPause.isEmpty()
                ||view.quote==null||view.quote.publishedAt>now||view.quote.age(now,android.os.SystemClock.elapsedRealtime())>2000)
            return "Ждём свежий снимок потока";
        return view.flowContext.brief();
    }
    public static String readyScore(AutoScalp.Score score){
        String count="Проверено "+score.n+" · из них готовых "+score.rangeN+" · пропусков "+score.missing;
        if(score.rangeN==0)return count;
        return count+String.format(Locale.US,"\nОшибка готовых оценок %.2f б.п. · без изменения %.2f б.п.",score.eligibleMae,score.eligibleFlatMae)
            +(score.rangeN<30?"\nПока мало результатов для сравнения.":score.eligibleMae>=score.eligibleFlatMae?"\nБазовая оценка пока не хуже.":"");
    }
    public static String learningBrief(Engine.View v,long now){
        if(v==null)return "Запустите анализ для сбора наблюдений";
        long elapsed=android.os.SystemClock.elapsedRealtime();
        AutoScalpDisplay display=AutoScalpDisplay.from(v,now,elapsed);
        AutoScalp.Frame frame=v.autoScalp;AutoScalp.Forecast f=display.forecast;
        MinuteLab.Result ref=AutoScalpDisplay.reference(v,now,elapsed);
        String title=f==null?display.detail:display.detail+"\n"+forecastNote(f)
            +"\nОт "+price(f.anchor)+" до "+price(f.center())+" за 60 с"
            +"\nОсталось "+Math.max(1,(f.target-now+999)/1000)+" с · "+price(f.low())+" — "+price(f.high())
            +"\n"+flowHistory(f.outlook);
        if(f==null&&ref!=null){
            boolean outside=v.quote.mid()<ref.low()||v.quote.mid()>ref.high();
            title+="\nИсторический разброс к закрытию M1\n"+price(ref.low())+" — "+price(ref.high())
                +(outside?" · цена уже вне него":"")+"\nЭто ориентир по свечам, без направления.";
        }
        if(frame==null||now<frame.at||now-frame.at>AutoScalp.MAX_GAP)return title;
        AutoScalp.Score score=frame.scores.get(frame.scores.size()-1);
        return title+"\n"+readyScore(score);
    }
    private static String researchLabel(String name){
        return name.equals("CONTINUATION")?"продолжение":name.equals("REVERSAL")?"разворот":"медиана похожих состояний";
    }
    private static String researchBrief(MinuteLab.Result ref){
        if(ref==null)return "\nM1 · нет свежего расчёта по истории.";
        return "\n\nПроверка по закрытым M1 · "+ref.training+" примеров"
            +"\nВ фоне проверяется "+researchLabel(ref.strategy)+"."
            +String.format(Locale.US,"\nОшибка на %d отложенных минутах %.2f б.п. · без изменения %.2f б.п.",MinuteLab.TEST,ref.testMae,ref.flatMae)
            +"\nВ пределах разброса "+ref.hits+" из "+MinuteLab.TEST+". Ориентир от прошлого закрытия. Результаты отделены от живых оценок.";
    }
    public static String autoScalp(Engine.View v,long now){
        if(v==null)return "AutoScalp: нет данных";
        long elapsed=android.os.SystemClock.elapsedRealtime();
        AutoScalp.Sample sample=v.analysisPause.isEmpty()&&QuickReadings.freshQuote(v.quote,now,elapsed)
            &&QuickReadings.freshLevel(v.livePressure,now)&&v.instrument.confirmed(now,elapsed)
            ?AutoScalp.Sample.from(v.livePressure,v.quote,v.observed):null;
        AutoScalp.Frame frame=v.autoScalp;
        StringBuilder out=new StringBuilder("AutoScalp +60с · ").append(autoKind(sample)).append("\nЭкспериментальная оценка, не подтверждённый прогноз");
        AutoScalpDisplay display=AutoScalpDisplay.from(v,now,elapsed);
        out.append(researchBrief(AutoScalpDisplay.reference(v,now,elapsed))).append("\n");
        if(frame==null||frame.replay||now<frame.at||now-frame.at>AutoScalp.MAX_GAP)return out.append("\n").append(display.detail).toString();
        int i=AutoScalp.HORIZONS.length-1;AutoScalp.Forecast f=display.forecast;AutoScalp.Score score=frame.scores.get(i);
        if(f!=null)out.append("\n").append(autoDirection(f)).append(" · центр ").append(price(f.center())).append(" · ").append(price(f.low())).append("–").append(price(f.high())).append(" · ").append(f.model).append("\nВклад в оценку: ").append(autoFactors(f,7)).append("\nВклады модели не доказывают причинность.");
        else out.append("\n").append(display.detail);
        out.append("\nКонтроль: ").append(autoQuality(frame.qualityState)).append(" · n=").append(frame.recentN).append(" · текущий режим n=").append(frame.recentKindN);
        if(frame.recentN>0)out.append(String.format(Locale.US,"\nНедавние ошибки Ridge / категории / ноль: %.2f / %.2f / %.2f б.п.",frame.recentRidgeMae,frame.recentCategoryMae,frame.recentZeroMae));
        if(frame.recentIntervalN>0)out.append("\nНедавнее покрытие контрольных интервалов: ").append(frame.recentHits).append("/").append(frame.recentIntervalN);
        if(f!=null)out.append("\n").append(flowHistory(f.outlook))
            .append("\nИсходы одного режима за прошлые минуты развёрнуты по знаку дельты. Граница — спред в момент оценки. Это частоты наблюдений.");
        if(f!=null&&f.guard.weight<1)out.append("\nСдвиг от начальной цены уменьшен в 4 раза. Устойчивого преимущества не видно.");
        if(f!=null)out.append("\nКалибровка: ").append(f.intervalScope.equals("FLOW_KIND")?"по состоянию потока":"общая").append(" · n=").append(f.calibrationN);
        out.append("\nОбучение Ridge · ").append(score.ridgeTrainN).append("/").append(MinuteRidge.MIN_TRAIN).append(" · калибровка Ridge ").append(score.ridgeCalN).append("/").append(AutoScalp.MIN_CAL);
        out.append("\n").append(readyScore(score));
        if(score.rangeN>0)out.append(String.format(Locale.US,"\nБез ослабления %.2f б.п.",score.eligibleRawMae));
        for(int j=0;j<2;j++){
            AutoScalp.Score shortScore=frame.scores.get(j);
            out.append("\n\n").append(AutoScalp.HORIZONS[j]).append(" с · ").append(readyScore(shortScore));
        }
        out.append("\n\nПроверки 60 с");
        if(score.ridgeMatchedN>0)out.append(String.format(Locale.US,"\nRidge / категории / ноль: %.2f / %.2f / %.2f б.п. (n=%d)",score.ridgeMae,score.ridgeCategoryMae,score.ridgeZeroMae,score.ridgeMatchedN));
        if(score.rangeN>0)out.append("\nПокрытие ").append(score.hits).append("/").append(score.rangeN);
        out.append("\nСкользящие (зависимые): ").append(frame.rollingMatured).append(" · пропущено ").append(frame.rollingMissing);
        if(!frame.events.isEmpty()){ScalpTimeline.Event last=frame.events.get(frame.events.size()-1);out.append("\nПоследнее событие: ").append(eventLabel(last));}
        return out.toString();
    }
    public static String marketLinks(Engine.View v,long now){
        if(v==null)return "Ожидание синхронных данных рынков";
        StringBuilder out=new StringBuilder(crossContext(v.crossObserved,now));
        MarketLinkStudy.Result link=v.btcLink;
        if(link==null||!link.fresh(now)||v.quote==null||!v.quote.fresh(now))out.append("\nBTC: недостаточно свежих синхронных данных");
        else if(link.state.equals("SELF_REFERENCE"))out.append("\nBTC — опорный рынок; его собственный прогноз не замыкается на себя.");
        else{
            out.append("\nСвязь с BTC · ").append(link.leader.startsWith("spot")?"спот":"фьючерс");
            if(Double.isFinite(link.correlation))out.append(String.format(Locale.US," · r = %+.2f",link.correlation));
            out.append("\n").append(link.supported()?(link.conflict()?"Расхождение: движение пары противоречит исторической связи с BTC":"Связь прошла исторический экран; это не подтверждение будущего движения"):"Влияние BTC не подтверждено; самостоятельный расчёт пары сохраняется");
            if(link.n>0)out.append(String.format(Locale.US,"\nОшибка связи / ноль / импульс пары: %.2f / %.2f / %.2f б.п. · n=%d",link.modelMae,link.zeroMae,link.momentumMae,link.n));
            out.append("\nСравнение пересчитывается по закрытым минутам. Корреляция не доказывает причинность; прогноз не переписывается.");
        }
        return out.toString();
    }
    public static String flowDetail(Engine.View v,long now,long elapsed){
        String key="За 5, 15 и 30 завершённых секунд сравниваем суммы наблюдаемых сделок по стороне инициатора. "
            +"В строке стакана сравниваем объёмы заявок по лучшим ценам. Заявка может остаться без исполнения. "
            +"На шкалах показаны доли сторон. Δ показывает разницу между долями покупок и продаж.";
        if(!v.analysisPause.isEmpty())return v.analysisPause+"\n\n"+key;
        LivePressure.Result p=v.livePressure;
        String closed=closedContext(v.closedFrames,v.disputedBars,now);
        if(!QuickReadings.validPressure(p,now)||!QuickReadings.freshQuote(v.quote,now,elapsed))
            return "Поток устарел. Ждём новый снимок.\n\n"+key+"\n\n"+closed;
        return key+"\n\n"+observed(v.observed)+"\n\n"+livePressure(v,now)
            +"\n\n"+contextNote(v,now)+"\nИзменение видимого объёма не объясняет его причину. "
            +"Возможное поглощение отмечаем при расхождении цены и сделок."
            +"\n\n"+flowSummary(v,now)+"\n\n"+closed;
    }
    public static String linksDetail(Engine.View v,long now){
        QuickReadings.Reading r=QuickReadings.links(v,now);
        StringBuilder text=new StringBuilder(r.summary);
        if(!r.rows.isEmpty()){
            text.append("\n\nИзменение за 3 закрытые минуты и связь с ").append(v.market.asset)
                .append(v.market.category.equals("spot")?" на споте":" на фьючерсах").append("\n");
            for(QuickReadings.Row row:r.rows)text.append("\n").append(row.label).append("    r = ").append(row.value);
            text.append("\n\nСтрелки показывают направление цены. Шкала показывает историческую корреляцию минутных изменений без сдвига по времени. "
                +"До 120 минут, минимум 40 совпадений. Значения около +1 означают движение вместе, около −1 — в разные стороны. "
                +"При значениях около нуля линейная связь слабая. Прочерк означает, что сравнение недоступно.");
            if(QuickReadings.current(v.crossCalculatedAt,now,2*Market.MIN))
                text.append("\nРасчёт обновлён ").append(java.time.Instant.ofEpochMilli(v.crossCalculatedAt)).append(" UTC.");
        }
        return text+"\n\nСовпадение движений не доказывает, что один актив влияет на другой.\n\n"+marketLinks(v,now);
    }
    public static String candleCheck(Engine.View v,long now,long elapsed){
        MinuteLab.Result ref=AutoScalpDisplay.reference(v,now,elapsed);
        if(ref==null)return "Нет свежего расчёта. Нужны подтверждённые закрытия минутных свечей и свежая котировка.";
        return QuickReadings.historyStatus(ref.outside(v.quote.mid()),ref.degraded,ref.disagreement,ref.supported)
            +"\nИсторический диапазон к закрытию минуты\n"+price(ref.low())+" — "+price(ref.high())
            +"\nТекущая середина котировок "+price(v.quote.mid())
            +"\n\nИсходные данные — только закрытые минутные свечи. История не пополняет счётчики сделок и стакана."
            +"\n\nОбучение · "+ref.training+" наблюдений"
            +"\nКалибровка · "+ref.calibrationN+" наблюдений в "+ref.folds+" блоках"
            +"\n\nСредняя абсолютная ошибка (MAE)\nМодель и сравнение с неизменной ценой. Меньше — лучше. 1 б.п. = 0,01 %."
            +"\n\nКалибровка · "+QuickReadings.cost(ref.calibrationMae)+" / "+QuickReadings.cost(ref.calibrationFlatMae)
            +"\nПроверка на "+MinuteLab.TEST+" отложенных минутах · "+QuickReadings.cost(ref.testMae)+" / "+QuickReadings.cost(ref.flatMae)
            +"\nПоследние "+ref.recentN+" из них · "+QuickReadings.cost(ref.recentMae)+" / "+QuickReadings.cost(ref.recentFlatMae)
            +"\n\nВ диапазоне "+ref.hits+" из "+MinuteLab.TEST+", за последние "+ref.recentN+" — "+ref.recentHits+"."
            +"\nРасхождения моделей · "+ref.disagreements+" из "+MinuteLab.TEST+"."
            +"\n\nДиапазон описывает прошлый разброс. Он не задаёт направление и не гарантирует, что цена останется внутри.";
    }

    public static String contextBrief(Engine.View v){
        if(v==null)return "Нет наблюдений";
        StringBuilder s=new StringBuilder();for(MarketContext.ClosedFrame f:v.closedFrames){
            if(s.length()>0)s.append("   ");s.append(f.minutes==60?"H1":"M"+f.minutes).append(" ");
            s.append(f.direction==MarketContext.Direction.UNAVAILABLE?"—":String.format(Locale.US,"%+.2f%%",f.changeBps/100));
        }
        return s.toString();
    }
    public static String scenario(Engine.View v,long now){
        if(v==null||v.quote==null||!v.barsFresh(now))return "Нет свежих данных для сценария.";
        if(v.scenarioState==ScenarioGuard.State.SELECTION_CHANGED)return "Сценарий закрыт при смене инструмента. Ожидается новая закрытая минута.";
        if(v.scenarioState==ScenarioGuard.State.SESSION_RESET)return "Поток или стакан прерывался. Прежний сценарий снят до новой закрытой минуты.";
        if(v.scenarioState==ScenarioGuard.State.CONFLICT)return "Рынок изменился. Прежний сценарий снят; ожидается новый расчёт M1.";
        if(v.scenarioState==ScenarioGuard.State.EXPIRED)return "Сценарий устарел. Ожидается новая закрытая минута.";
        if(v.scenarioState!=ScenarioGuard.State.CURRENT||v.scalp==null||now-v.scalp.origin>=Market.MIN)return "CScalp: пока нет актуального сценария. Анализ продолжится.";
        ScalpStudy.Result r=v.scalp;String direction=r.median[0]>r.anchor?"вверх":r.median[0]<r.anchor?"вниз":"без изменения";
        return (v.scalpJournaled?"Экспериментальный сценарий":"Исторические аналоги (не прогноз)")+" · "+direction+"\nОриентир +1м: "+price(r.median[0])+" · диапазон "+price(r.low[0])+" – "+price(r.high[0])+"\n"+horizonSummary(r)+"\nИсторические экраны не являются независимой перспективной проверкой.";
    }
    private static String horizonSummary(ScalpStudy.Result r){
        if(r.horizonScores().isEmpty())return "По горизонтам нет результатов проверки.";
        StringBuilder s=new StringBuilder("Исторический экран:");
        for(ScalpStudy.HorizonScore h:r.horizonScores())s.append(" +").append(h.minutes).append("м ").append(h.passed?"пройден":"не пройден").append(" (n=").append(h.n).append(')');
        return s.toString();
    }
    public static String movement(Engine.View v,long now){
        if(v==null)return "Нет свежих наблюдений.";
        String live=observed(v.observed);
        String context=closedContext(v.closedFrames,v.disputedBars,now)+"\n"+crossContext(v.crossObserved,now);
        if(v.quote==null||!v.barsFresh(now)||v.bars.isEmpty())return live+"\n"+context+"\nНет свежей цены и закрытых минут для M1-контекста.";
        double close=v.bars.get(v.bars.size()-1).c,mid=v.quote.mid(),pct=(mid/close-1)*100;
        String s="Цена "+(pct>0?"выше":pct<0?"ниже":"на уровне")+" последнего закрытия: "+String.format(Locale.US,"%+.3f%%",pct)+".";
        if(v.structure!=null)s+="\nПоддержка "+price(v.structure.support)+" · сопротивление "+price(v.structure.resistance)+".";
        if(v.regime!=null&&v.regime.decision<=now&&now-v.regime.decision<2*Market.MIN)for(RegimeDetector.Track t:v.regime.tracks)if(t.reading.minutes==1){s+="\nРежим по закрытым минутам: "+RegimeDetector.label(t.state)+".";break;}
        return live+"\n"+context+"\n"+s;
    }
    public static String crossContext(LiveCrossContext.Snapshot x){return crossContext(x,x==null?0:x.at);}
    public static String crossContext(LiveCrossContext.Snapshot x,long now){
        if(x==null)return "Межрыночные наблюдения: нет данных.";
        LiveCrossContext.Pair p=x.pair;StringBuilder s=new StringBuilder("Spot / perpetual · ").append(p.spot).append(" / ").append(p.perpetual);
        if(x.basisFresh(now))s.append("\nБазис mid: ").append(String.format(Locale.US,"%+.2f б.п.",p.basisBps)).append(" · разница времени ").append(p.quoteSkewMs).append(" мс");
        else{
            String reason;
            switch(p.status){
                case AVAILABLE:reason="снимок устарел";break;
                case MISSING_PAIR:reason="нет точной пары spot/perpetual";break;
                case METADATA_UNCONFIRMED:reason="не подтверждены спецификации или поток прерван";break;
                case INCOMPATIBLE_SPEC:reason="разные спецификации контрактов";break;
                case QUOTE_NOT_ALIGNED:reason="котировки не синхронизированы";break;
                default:reason="нет свежих котировок";
            }
            s.append("\nБазис недоступен: ").append(reason);
        }
        if(!x.currentClose(now))return s.append("\nЗакрытые 3м и ширина рынка устарели.").toString();
        s.append("\nЗакрытые 3м: spot ").append(Double.isFinite(p.spotReturn3)?String.format(Locale.US,"%+.2f б.п.",p.spotReturn3):"—")
            .append(" / perpetual ").append(Double.isFinite(p.perpetualReturn3)?String.format(Locale.US,"%+.2f б.п.",p.perpetualReturn3):"—");
        s.append("\nШирина рынка: ").append(x.breadthObserved).append('/').append(x.breadthExpected).append(" других активов · рост ").append(x.up).append(" / снижение ").append(x.down).append(" / без изменения ").append(x.flat);
        if(!Double.isFinite(x.breadth))s.append(" · недостаточно пар");
        return s.append("\nНаблюдения, не сигнал и не прогноз.").toString();
    }
    public static String closedContext(java.util.List<MarketContext.ClosedFrame> frames){
        return closedContext(frames,java.util.Collections.emptySet(),-1);
    }
    static String closedContext(List<MarketContext.ClosedFrame> frames,java.util.Set<Long> disputed,long now){
        StringBuilder s=new StringBuilder("Последние завершённые интервалы UTC · не прогноз");
        for(MarketContext.ClosedFrame f:frames){
            s.append("\n").append(f.minutes==60?"H1":"M"+f.minutes).append(": ");
            if(f.direction==MarketContext.Direction.UNAVAILABLE)s.append("неполный интервал ").append(f.observed).append('/').append(f.minutes);
            else if(now>=0&&!QuickReadings.usableFrame(f,disputed,now))s.append("интервал устарел или закрытия расходятся");
            else s.append(f.direction==MarketContext.Direction.UP?"рост":f.direction==MarketContext.Direction.DOWN?"снижение":"без изменения").append(" · ").append(String.format(Locale.US,"%+.2f б.п.",f.changeBps)).append(" · диапазон ").append(String.format(Locale.US,"%.2f",f.rangeBps)).append(" б.п.");
        }return s.toString();
    }
    public static String observed(LiveMarketState.Snapshot snapshot){
        if(snapshot==null)return "Текущее движение: нет наблюдений.";
        StringBuilder s=new StringBuilder("Наблюдаемое движение · не прогноз");
        for(LiveMarketState.Window w:snapshot.windows){
            s.append("\n").append(w.seconds).append("с: ");
            if(w.direction==LiveMarketState.Direction.UNAVAILABLE)s.append("котировки не покрывают окно");
            else s.append(w.direction==LiveMarketState.Direction.UP?"вверх":w.direction==LiveMarketState.Direction.DOWN?"вниз":"в пределах спреда").append(" · ").append(String.format(Locale.US,"%+.2f б.п.",w.changeBps)).append(" за ").append(String.format(Locale.US,"%.1fс",(w.to-w.from)/1000d));
            if(w.tradeObserved){double total=w.buyNotional+w.sellNotional;s.append(" · ").append(w.tradeCount).append(" сделок");if(Double.isFinite(total)&&total>0)s.append(" · Δ ").append(String.format(Locale.US,"%+.1f%%",100*(w.buyNotional-w.sellNotional)/total)).append(" (набл.)");}
            else s.append(" · сделки: нет наблюдений");
        }return s.toString();
    }
    public static String flowSummary(Engine.View v,long now){
        if(v==null||v.quote==null||v.flow.isEmpty())return "Нет свежих наблюдений потока.";
        OrderFlow.Candle row=v.flow.get(v.flow.size()-1);
        if(now<row.t||now-row.t>=2*Market.MIN||!Double.isFinite(row.imbalance()))return "Свежий объём исполнений отсутствует.";
        return (row.delta()>0?"В наблюдавшихся сделках больше покупок":row.delta()<0?"В наблюдавшихся сделках больше продаж":"Объёмы покупок и продаж равны")+(row.partial?" (неполные данные).":".")+" Это наблюдение, не прогноз.";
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
