package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import org.json.*;
import java.util.*;
/** Shared strict response parser for all public M1 history paths. Malformed pages never advance cursors. */
public final class HistoryPage {
    public final long received,published;
    public final int responseRows;
    public final List<Market.Bar> bars;
    private HistoryPage(long r,long p,int rows,List<Market.Bar> b){received=r;published=p;responseRows=rows;bars=Collections.unmodifiableList(new ArrayList<>(b));}
    public static HistoryPage parse(String category,String symbol,HistoryPlan plan,JSONObject response,long received)throws JSONException{
        if(plan==null||plan.done())throw new IllegalArgumentException("Invalid history page request");
        return parsePage(category,symbol,plan.pageStart(),plan.pageEndInclusive(),false,response,received);
    }
    /** The recent endpoint can include one forming candle. Exclude it, never archive it. */
    public static HistoryPage parseRecent(String category,String symbol,long endInclusive,JSONObject response,long received)throws JSONException{
        return parsePage(category,symbol,Market.MIN,endInclusive,true,response,received);
    }
    private static HistoryPage parsePage(String category,String symbol,long start,long end,boolean allowForming,JSONObject response,long received)throws JSONException{
        if(received<=0||start<=0||end<start||end>received+2000)throw new IllegalArgumentException("Invalid history page request");
        // Receipt can cross a minute boundary after the exchange built the page.
        Object stamp=response.get("time");
        if(!(stamp instanceof Long||stamp instanceof Integer))throw new JSONException("Invalid exchange timestamp");
        long published=((Number)stamp).longValue();
        if(published<=0||published>received+2000||response.getInt("retCode")!=0)throw new JSONException("Invalid history response");
        JSONObject result=response.getJSONObject("result");
        if(!category.equals(result.getString("category"))||!symbol.equals(result.getString("symbol")))throw new JSONException("History identity mismatch");
        JSONArray list=result.getJSONArray("list");if(list.length()>HistoryPlan.PAGE_MINUTES)throw new JSONException("History page limit");
        TreeMap<Long,Market.Bar> bars=new TreeMap<>();Set<Long> seen=new HashSet<>();
        long closedAt=Math.min(received,published);
        long forming=closedAt/Market.MIN*Market.MIN;
        for(int i=0;i<list.length();i++){
            JSONArray row=list.getJSONArray(i);long t=Long.parseLong(row.getString(0));
            if(t<start||t>end||t%Market.MIN!=0||!seen.add(t))throw new JSONException("History window mismatch");
            Market.Bar bar=new Market.Bar(t,Double.parseDouble(row.getString(1)),Double.parseDouble(row.getString(2)),Double.parseDouble(row.getString(3)),Double.parseDouble(row.getString(4)),Double.parseDouble(row.getString(5)));
            if(t>closedAt-Market.MIN){
                if(allowForming&&t==forming)continue;
                throw new JSONException("Unclosed or future history candle");
            }
            bars.put(t,bar);
        }
        return new HistoryPage(received,published,list.length(),new ArrayList<>(bars.values()));
    }
}
