package com.enaclee.enaverse.data;
import android.content.Context;
/** Read-only memory index over actual durable evidence; does not train from predictions or LLM text.
 * Raw archives, failed jobs and technical decisions remain in their owning registries. */
public final class ResearchMemoryAgent{
    private ResearchMemoryAgent(){}
    public static String report(Context c,String market)throws Exception{
        try(ModelLifecycle life=new ModelLifecycle(c);HypothesisJournal hypotheses=new HypothesisJournal(c);ActualModelCohort actual=new ActualModelCohort(c,ActualModelCohort.NAME)){
            return "Память исследований · "+market+"\n\n"+life.history(market)+"\n\n"+hypotheses.history(market)+"\n\n"+actual.lifecycleDrift(market)+"\n\n"+actual.contradictionMemory(market,System.currentTimeMillis()).summary()
                +"\n\nИсточники: неизменяемые отчёты кандидатов/когорт, журнал гипотез и фактические наблюдения. Нет самоподтверждающего обучения на прогнозах. Пользовательские архивы не удаляются.";
        }
    }
}
