package com.enaclee.enaverse.ui;
import com.enaclee.enaverse.core.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SpecialistReviewTest {
    @Test public void reportUsesRealTicketsAndSeparatesUnobservedMarkets()throws Exception{
        String market="linear:BTCUSDT";
        AutoScalp model=new AutoScalp();
        AutoScalpAudit log=new AutoScalpAudit("fixture",1);
        for(int i=1;i<=24;i++){
            long time=i*5000L;
            AutoScalp.Sample sample=new AutoScalp.Sample(time,99.99,100.01,.8,.8,LiveMarketState.Direction.UP);
            log.saved(market,1,QuoteFixtures.tick(model,time,sample,false),1,false);
        }
        JSONArray progress=log.progress();
        JSONObject ticket=progress.getJSONObject(1).getJSONObject("last_specialists");
        assertEquals(8,ticket.getJSONObject("models").length());
        assertEquals("NO_INPUT",ticket.getJSONObject("models").getJSONObject("CROSS_MARKET").getString("state"));
        assertTrue(progress.getJSONObject(0).isNull("last_specialists"));
        String report=MarketPresentation.modelReview(progress,market,120000);
        assertTrue(report.contains("Связи рынков · нет входных данных"));
        assertTrue(report.contains("Общая оценка"));
        assertFalse(report.contains("NaN"));
        assertFalse(report.contains("Средняя ошибка на одних"));
        assertFalse(MarketPresentation.modelReview(progress,"spot:BTCUSDT",120000).contains("Общая оценка"));
    }
}
