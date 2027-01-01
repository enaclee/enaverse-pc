package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import org.json.*;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class HistoryPageTest {
    private static final long T=1800000000000L,M=Market.MIN;
    private static JSONArray row(long t){return new JSONArray().put(Long.toString(t)).put("100").put("101").put("99").put("100").put("1");}
    private static JSONObject response(String category,String symbol,JSONArray rows)throws JSONException{return new JSONObject().put("retCode",0).put("time",T).put("result",new JSONObject().put("category",category).put("symbol",symbol).put("list",rows));}
    private static HistoryPage parse(HistoryPlan p,JSONObject r)throws JSONException{return HistoryPage.parse("linear","BTCUSDT",p,r,T+1);}
    private static void rejected(HistoryPlan p,JSONObject r)throws Exception{
        try{parse(p,r);fail("Invalid page accepted");}catch(JSONException|IllegalArgumentException expected){}
    }
    @Test public void startupPrioritizesOnlySelectedMarketAndPreservesCatalog(){
        List<Market> original=Collections.unmodifiableList(Market.activeDefaults());
        Market last=original.get(original.size()-1);
        List<Market> order=BybitFeed.prioritized(original,last.id);
        assertSame(last,order.get(0));
        assertEquals(original.subList(0,original.size()-1),order.subList(1,order.size()));
        assertEquals(original,BybitFeed.prioritized(original,null));
        assertEquals(original,BybitFeed.prioritized(original,"spot:UNKNOWN"));
    }
    @Test public void startupCoversOneThousandClosedMinutesAndCalibratesOffline()throws Exception{
        HistoryPlan first=BybitFeed.closedWindow(T+M-1,HistoryPlan.PAGE_MINUTES);
        assertEquals(T-1,first.pageEndInclusive());
        assertEquals(T-1000*M,first.pageStart());
        HistoryPlan next=BybitFeed.closedWindow(first.pageStart(),HistoryPlan.PAGE_MINUTES);
        assertEquals(first.pageStart()-1,next.pageEndInclusive());
        rejected(first,response("linear","BTCUSDT",new JSONArray().put(row(T))));
        rejected(first,response("linear","BTCUSDT",new JSONArray().put(row(T-M))).put("time",T-1));
        JSONArray rows=new JSONArray();
        for(int i=1;i<=1000;i++){
            double close=100+.1*Math.sin(i*.35);
            rows.put(row(T-i*M).put(4,Double.toString(close)));
        }
        HistoryPage page=parse(first,response("linear","BTCUSDT",rows));
        MinuteLab.Result r=MinuteLab.train(page.bars.toArray(new Market.Bar[0]),Collections.emptySet(),T+1);
        assertEquals(T,r.origin);assertEquals(120,r.calibrationN);
        assertEquals(619,r.training);assertTrue(r.current(T+2));
    }
    @Test public void staleOrEmptyFirstPageNeedsRepairEvenAfterSuccessfulHttp()throws Exception{
        HistoryPlan first=BybitFeed.closedWindow(T,HistoryPlan.PAGE_MINUTES);
        HistoryPage current=parse(first,response("linear","BTCUSDT",new JSONArray().put(row(T-M))));
        assertTrue(BybitFeed.currentPage(current,T+M-1));
        assertFalse(BybitFeed.currentPage(current,T+M));
        HistoryPage lagging=parse(first,response("linear","BTCUSDT",new JSONArray().put(row(T-2*M))));
        assertFalse(BybitFeed.currentPage(lagging,T+1));
        assertFalse(BybitFeed.currentPage(parse(first,response("linear","BTCUSDT",new JSONArray())),T+1));
        assertEquals(360,BybitFeed.closedWindow(T+1,360).totalMinutes());
        for(int size:new int[]{0,-1,HistoryPlan.PAGE_MINUTES+1}){
            try{BybitFeed.closedWindow(T,size);fail("Invalid page size accepted");}
            catch(IllegalArgumentException expected){}
        }
    }
    @Test public void recentResponseChecksIdentityAndSkipsOnlyCurrentFormingBar()throws Exception{
        HistoryPage page=HistoryPage.parseRecent("linear","BTCUSDT",T+1000,response("linear","BTCUSDT",new JSONArray().put(row(T)).put(row(T-M))),T+1000);
        assertEquals(2,page.responseRows);assertEquals(1,page.bars.size());assertEquals(T-M,page.bars.get(0).t);
        JSONObject[] invalid={response("spot","BTCUSDT",new JSONArray()),response("linear","ETHUSDT",new JSONArray()),
            response("linear","BTCUSDT",new JSONArray().put(row(T+M))),response("linear","BTCUSDT",new JSONArray().put(row(T)).put(row(T))),
            response("linear","BTCUSDT",new JSONArray().put(row(T-M)).put(row(T-M)))};
        for(JSONObject bad:invalid){try{HistoryPage.parseRecent("linear","BTCUSDT",T+1000,bad,T+1000);fail("Malformed recent page accepted");}catch(JSONException|IllegalArgumentException expected){}}
    }
    @Test public void crossingMinuteBoundaryNeedsExchangeTime()throws Exception{
        JSONObject page=response("linear","BTCUSDT",new JSONArray().put(row(T-M))).put("time",T-1);
        assertTrue(HistoryPage.parseRecent("linear","BTCUSDT",T-1,page,T+1).bars.isEmpty());
        HistoryPlan plan=HistoryPlan.start(T,0,0);
        rejected(plan,page);
        for(Object stamp:new Object[]{null,JSONObject.NULL,0L,"invalid",T+0.5,true}){
            if(stamp==null)page.remove("time");else page.put("time",stamp);
            rejected(plan,page);
            try{
                HistoryPage.parseRecent("linear","BTCUSDT",T-1,page,T+1);
                fail("Missing exchange time treated as confirmed close");
            }catch(JSONException|IllegalArgumentException expected){}
        }
        page.put("time",T);
        assertEquals(1,parse(plan,page).bars.size());
    }

    @Test public void exactRangeIdentityAndNoInventedRows()throws Exception{
        HistoryPlan p=HistoryPlan.start(T,0,0);
        HistoryPage page=parse(p,response("linear","BTCUSDT",new JSONArray().put(row(T-M)).put(row(T-3*M))));
        assertEquals(2,page.bars.size());assertEquals(T-3*M,page.bars.get(0).t);assertEquals(T-M,page.bars.get(1).t);
        assertEquals(T,page.published);assertEquals(T+1,page.received);
        assertTrue(parse(p,response("linear","BTCUSDT",new JSONArray())).bars.isEmpty());
        rejected(p,response("spot","BTCUSDT",new JSONArray()));rejected(p,response("linear","ETHUSDT",new JSONArray()));
        rejected(p,response("linear","BTCUSDT",new JSONArray().put(row(T)).put(row(T-M))));
        rejected(p,response("linear","BTCUSDT",new JSONArray().put(row(p.pageStart()-M))));
        rejected(p,response("linear","BTCUSDT",new JSONArray().put(row(T-M)).put(row(T-M))));
        JSONObject future=response("linear","BTCUSDT",new JSONArray()).put("time",T+5000);rejected(p,future);
        rejected(p,response("linear","BTCUSDT",new JSONArray()).put("retCode",10006));
        assertEquals(T,p.cursor);assertEquals(T-1000*M,p.advance().cursor);
    }
}
