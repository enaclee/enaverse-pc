package com.enaclee.enaverse.core;
/** Diagnostic evidence only. Does not change forecasts or train on prospective outcomes. */
public final class ResearchEvidence {
    private ResearchEvidence(){}
    public static String report(ScalpStudy.Result s,FlowResearch.Result micro,Forecast.Result f,long now){
        String scalp=s==null?"нет":s.passed?"исторический тест пройден":"не подтверждён";
        String flow=micro==null?"нет":micro.passed?"исторический тест пройден":"не подтверждён";
        String conflict="нет сравнимых сценариев";
        if(s!=null&&s.passed&&s.available()&&f!=null&&f.available()&&s.origin==f.origin&&now>=s.origin&&now<s.origin+Market.MIN&&Market.positive(s.anchor)&&Market.positive(s.median[4])&&Market.positive(f.median[4])){
            double a=Market.bps(s.median[4],s.anchor),b=Market.bps(f.median[4],s.anchor);
            if(Double.isFinite(a)&&Double.isFinite(b))conflict=Math.abs(a)<1||Math.abs(b)<1?"нейтральное движение":Math.signum(a)==Math.signum(b)?"направления совпадают":"противоречие направлений";
        }
        return "Гипотезы (исторические): CScalp="+scalp+"; Flow="+flow+"; "+conflict;
    }
}
