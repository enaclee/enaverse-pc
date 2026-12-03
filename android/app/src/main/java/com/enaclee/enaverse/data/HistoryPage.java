package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import org.json.*;
import java.util.*;
/** Exact response parser for the opt-in fixed history interval; malformed page never advances cursor. */
public final class HistoryPage {
    public final long received,published;
    public final List<Market.Bar> bars;
    private HistoryPage(long r,long p,List<Market.Bar> b){received=r;published=p;bars=Collections.unmodifiableList(new ArrayList<>(b));}
    public static HistoryPage parse(String category,String symbol,HistoryPlan plan,JSONObject response,long received)throws JSONException{
        if(received<=0||plan.done())throw new IllegalArgumentException("Invalid history page request");
        long published=response.optLong("time",0);
        if(published<0||published>received+2000||response.getInt("retCode")!=0)throw new JSONException("Invalid history response");
        JSONObject result=response.getJSONObject("result");
        if(!category.equals(result.getString("category"))||!symbol.equals(result.getString("symbol")))throw new JSONException("History identity mismatch");
        JSONArray list=result.getJSONArray("list");if(list.length()>HistoryPlan.PAGE_MINUTES)throw new JSONException("History page limit");
        TreeMap<Long,Market.Bar> bars=new TreeMap<>();
        for(int i=0;i<list.length();i++){
            JSONArray row=list.getJSONArray(i);long t=Long.parseLong(row.getString(0));
            if(!plan.accepts(t)||bars.containsKey(t)||t+Market.MIN>received||published>0&&t+Market.MIN>published)throw new JSONException("History window mismatch");
            Market.Bar bar=new Market.Bar(t,Double.parseDouble(row.getString(1)),Double.parseDouble(row.getString(2)),Double.parseDouble(row.getString(3)),Double.parseDouble(row.getString(4)),Double.parseDouble(row.getString(5)));
            bars.put(t,bar);
        }
        return new HistoryPage(received,published,new ArrayList<>(bars.values()));
    }
}
