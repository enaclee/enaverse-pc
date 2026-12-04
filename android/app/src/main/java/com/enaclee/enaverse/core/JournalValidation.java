package com.enaclee.enaverse.core;

import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Retrospective audit of actual published legacy forecasts; NOT a blind holdout. */
public final class JournalValidation {
    public static final String VERSION="journal-audit-v1";
    public static final int DAYS=7;
    public enum Disposition { OFF_GRID, INVALID_PREDICTION, ANCHOR_UNVERIFIED, NOT_DUE, UNRESOLVED, UNKNOWN_OUTCOME_TIME, TARGET_UNVERIFIED, SCORED }
    public static final class Point {
        public final String model;
        public final long origin,created,targetClose,received,available,recorded;
        public final int h;
        public final double anchor,median,low,high,actual;
        public final ResearchDataset.Row anchorRow,priorRow,targetRow;
        public Point(String model,long origin,int h,long created,double anchor,double median,double low,double high,double actual,
                     long targetClose,long received,long available,long recorded,ResearchDataset.Row anchorRow,ResearchDataset.Row priorRow,ResearchDataset.Row targetRow){
            this.model=model;this.origin=origin;this.h=h;this.created=created;this.anchor=anchor;this.median=median;this.low=low;this.high=high;this.actual=actual;
            this.targetClose=targetClose;this.received=received;this.available=available;this.recorded=recorded;this.anchorRow=anchorRow;this.priorRow=priorRow;this.targetRow=targetRow;
        }
    }
    private static boolean eligible(ResearchDataset.Row r,long t,long at){
        return r!=null&&r.bar.t==t&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;
    }
    private static double log(double price,double anchor){return (Math.log(price)-Math.log(anchor))*10000;}
    private static String fmt(double x,int n){return n==0?"—":String.format(Locale.ROOT,"%.3f",x/n);}
    private static final class Group {
        final EnumMap<Disposition,Integer> counts=new EnumMap<>(Disposition.class);
        int n,covered,directional,correct,flat,abstained,momentumN;double base,mae,squared,baseSquared,bias,width,interval,subModel,subPersistence,momentum;
        Group(){for(Disposition d:Disposition.values())counts.put(d,0);}
        void count(Disposition d){counts.merge(d,1,Integer::sum);}
        void score(Point p){
            double y=log(p.actual,p.anchor),pred=log(p.median,p.anchor),lo=log(p.low,p.anchor),hi=log(p.high,p.anchor);
            double error=pred-y,a=Math.abs(error),b=Math.abs(y);
            n++;base+=b;mae+=a;squared+=error*error;baseSquared+=y*y;bias+=error;width+=hi-lo;
            // Central nominal 80% interval score: width plus 2/alpha * excess outside interval.
            interval+=hi-lo+10*Math.max(0,lo-y)+10*Math.max(0,y-hi);
            if(y>=lo&&y<=hi)covered++;
            if(y==0)flat++;else if(pred==0)abstained++;else{directional++;if(Math.signum(y)==Math.signum(pred))correct++;}
            if(eligible(p.priorRow,p.origin-2*MIN,p.created)){
                double m=p.h*log(p.anchor,p.priorRow.bar.c);
                momentumN++;subModel+=a;subPersistence+=b;momentum+=Math.abs(m-y);
            }
        }
        String report(){
            int total=0;for(int x:counts.values())total+=x;
            return "опубликовано "+total+" · оценено "+n+" · "+counts+
                "\nMAE модель / неизменная цена: "+fmt(mae,n)+" / "+fmt(base,n)+" лог. б.п. · преимущество "+fmt(base-mae,n)+
                "\nRMSE модель / база: "+(n==0?"—":String.format(Locale.ROOT,"%.3f / %.3f",Math.sqrt(squared/n),Math.sqrt(baseSquared/n)))+" · смещение "+fmt(bias,n)+
                "\nНаправление "+correct+"/"+directional+" · нулевых исходов "+flat+" · воздержаний "+abstained+
                "\nИнтервал 10–90%: фактическое покрытие "+fmt(100.0*covered,n)+"% · средняя ширина "+fmt(width,n)+" · interval score "+fmt(interval,n)+
                "\nОбщий поднабор n="+momentumN+": MAE модель / неизменная цена / импульс "+fmt(subModel,momentumN)+" / "+fmt(subPersistence,momentumN)+" / "+fmt(momentum,momentumN);
        }
    }
    private final String market;private final long start,end,asOf;
    private final Map<String,Group[]> groups=new LinkedHashMap<>();
    public JournalValidation(String market,long start,long end,long asOf){
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||start<=0||end<=start||start%MIN!=0||end%MIN!=0||end-start>DAYS*1440L*MIN||asOf<end)throw new IllegalArgumentException("Invalid journal bounds");
        this.market=market;this.start=start;this.end=end;this.asOf=asOf;
        for(String m:new String[]{"Forecast (legacy)","cscalp-knn-v1-own","cscalp-knn-v1-peer","UNKNOWN"}){
            Group[] a=new Group[5];for(int i=0;i<5;i++)a[i]=new Group();groups.put(m,a);
        }
    }
    public Disposition add(Point p){
        if(p.origin<start||p.origin>=end||p.h<1||p.h>5)throw new IllegalArgumentException("Point outside audit");
        String model=groups.containsKey(p.model)?p.model:"UNKNOWN";Group g=groups.get(model)[p.h-1];Disposition d;
        if(p.origin%(p.h*MIN)!=0)d=Disposition.OFF_GRID;
        else if("UNKNOWN".equals(model)||p.origin%MIN!=0||p.created<p.origin||p.created-p.origin>PredictionGate.PUBLICATION_WINDOW_MS||p.created>asOf
            ||!Market.positive(p.anchor)||!Market.positive(p.median)||!Market.positive(p.low)||!Market.positive(p.high)||p.low>p.median||p.median>p.high)d=Disposition.INVALID_PREDICTION;
        else if(!eligible(p.anchorRow,p.origin-MIN,p.created)||Double.compare(p.anchor,p.anchorRow.bar.c)!=0)d=Disposition.ANCHOR_UNVERIFIED;
        else if(p.origin+p.h*MIN>asOf)d=Disposition.NOT_DUE;
        else if(Double.isNaN(p.actual))d=Disposition.UNRESOLVED;
        else if(p.recorded==0||p.received==0||p.available==0)d=Disposition.UNKNOWN_OUTCOME_TIME;
        else if(!Market.positive(p.actual)||p.targetClose!=p.origin+p.h*MIN||p.received<p.targetClose||p.received<=p.created||p.available<p.received||p.recorded<p.available||p.recorded>asOf
            ||!eligible(p.targetRow,p.targetClose-MIN,asOf)||p.received!=p.targetRow.received||p.available!=p.targetRow.available||Double.compare(p.actual,p.targetRow.bar.c)!=0)d=Disposition.TARGET_UNVERIFIED;
        else{d=Disposition.SCORED;g.score(p);}
        g.count(d);return d;
    }
    public String report(){
        StringBuilder out=new StringBuilder("JOURNAL_AUDIT · "+VERSION+"\n"+market+"\nUTC: "+java.time.Instant.ofEpochMilli(start)+" — "+java.time.Instant.ofEpochMilli(end)+"\nСнимок: "+java.time.Instant.ofEpochMilli(asOf));
        for(Map.Entry<String,Group[]> e:groups.entrySet()){
            out.append("\n\n").append(e.getKey());
            for(int i=0;i<5;i++)out.append("\n+").append(i+1).append(" мин: ").append(e.getValue()[i].report());
        }
        return out.append("\n\nUTC-сетка отдельно для каждого горизонта, окна исходов не перекрываются внутри группы. Соседние окна всё равно могут зависеть друг от друга. Группы нельзя сравнивать напрямую: наборы публикаций различаются. Покрытие — эмпирическое, не калибровка. Номинальные квантили 0.1/0.9. Проверены опорная свеча и исход, но не полный набор признаков, обучение или build каждой старой записи. Пропущенные публикации не восстанавливаются; частота отказов моделей неизвестна. Не закрытая OOS, не доходность, не допуск в live.").toString();
    }
}
