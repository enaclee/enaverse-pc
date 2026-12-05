package com.enaclee.enaverse.data;
import java.util.*;
import org.json.*;
import com.enaclee.enaverse.core.Market;
/** Archived explicit field observations; no inferred values or forward-filled quotes. */
public final class SampledIndicators{
    private SampledIndicators(){}
    public static final class Point{
        public final long at,bucket;public final double value,spotMid,perpMid;public final String unit;
        Point(long at,double value,String unit){this(at,at/Market.MIN*Market.MIN,value,unit,Double.NaN,Double.NaN);}
        Point(long at,long bucket,double value,String unit,double spotMid,double perpMid){this.at=at;this.bucket=bucket;this.value=value;this.unit=unit;this.spotMid=spotMid;this.perpMid=perpMid;}
    }
    private static final class Quote{
        final long bucket,at,observed;final double mid;final String base,quote;
        Quote(long bucket,long at,long observed,double mid,String base,String quote){this.bucket=bucket;this.at=at;this.observed=observed;this.mid=mid;this.base=base;this.quote=quote;}
    }
    private static JSONObject checked(JSONObject row,String market,long now)throws JSONException{
        long t=row.getLong("bucket_ms"),at=row.getLong("observed_at_ms"),attempt=row.getLong("archive_attempt_at_ms");
        JSONObject p=row.getJSONObject("payload");
        if(!market.equals(row.getString("market"))||!MarketObservationArchive.MARKET.equals(row.getString("kind"))||t<=0||t%Market.MIN!=0||t!=at/Market.MIN*Market.MIN||t<now-MarketObservationArchive.RETAIN_MS||at>attempt||attempt>now||p.getLong("observed_at_ms")!=at||!"market-sample-v1".equals(p.getString("schema")))throw new JSONException("Sample envelope");
        return p;
    }
    private static boolean clock(long published,long received,long observed,long ttl){return published>0&&received>0&&published<=observed&&received<=observed&&published<=received+2000&&observed-published<=ttl&&observed-received<=ttl;}
    private static JSONObject spec(JSONObject p,String market,long observed)throws JSONException{
        JSONObject i=p.getJSONObject("instrument"),s=i.optJSONObject("spec");
        if(s==null||!"FOUND".equals(i.optString("fetch"))||!s.optBoolean("fresh")||!"Trading".equals(s.optString("status"))||!market.equals(s.getString("category")+":"+s.getString("symbol")))return null;
        long at=s.getLong("observed_at_ms"),launch=s.optLong("launch_ms",0),delivery=s.optLong("delivery_ms",0);
        if(at<=0||at>observed||observed-at>3600000||launch>observed||delivery>0&&delivery<=observed)return null;
        return s;
    }
    public static List<Point> oi(String market,List<JSONObject> rows,long now){
        if(!market.startsWith("linear:"))return Collections.emptyList();
        TreeMap<Long,Point> out=new TreeMap<>();Set<Long> conflicts=new HashSet<>();
        for(JSONObject row:rows)try{
            JSONObject p=checked(row,market,now),d=p.getJSONObject("derivatives").getJSONObject("OPEN_INTEREST");
            long at=d.getLong("published_ms"),received=d.getLong("received_ms"),observed=row.getLong("observed_at_ms");
            double value=d.getDouble("value");
            if(!"FRESH".equals(d.getString("quality"))||!clock(at,received,observed,120000)||!Double.isFinite(value)||value<0)continue;
            JSONObject s=spec(p,market,observed);String unit=s==null?"raw; spec unknown":"raw; "+s.getString("contract")+" "+s.getString("base")+"/"+s.getString("quote");
            if(conflicts.contains(at))continue;
            Point old=out.get(at);if(old==null)out.put(at,new Point(at,value,unit));else if(old.value!=value||!old.unit.equals(unit)){out.remove(at);conflicts.add(at);}
        }catch(JSONException|IllegalArgumentException ex){/* malformed or unavailable sample stays absent */}
        return Collections.unmodifiableList(new ArrayList<>(out.values()));
    }
    private static Map<Long,Quote> quotes(String market,List<JSONObject> rows,long now,boolean spot){
        Map<Long,Quote> out=new TreeMap<>();
        for(JSONObject row:rows)try{
            JSONObject p=checked(row,market,now),q=p.getJSONObject("quote");long observed=row.getLong("observed_at_ms"),at=q.getLong("published_ms"),received=q.getLong("received_ms");
            JSONObject s=spec(p,market,observed);
            if(s==null||!(spot?"Spot":"LinearPerpetual").equals(s.getString("contract"))||!clock(at,received,observed,Market.Quote.TTL_MS))continue;
            double bid=q.getDouble("bid"),ask=q.getDouble("ask");
            if(!Double.isFinite(bid)||!Double.isFinite(ask)||bid<=0||ask<=bid)continue;
            String base=s.getString("base"),quote=s.getString("quote");
            if(base.isEmpty()||quote.isEmpty()||!spot&&!quote.equals(s.getString("settle")))continue;
            long bucket=row.getLong("bucket_ms");out.putIfAbsent(bucket,new Quote(bucket,at,observed,bid/2+ask/2,base,quote));
        }catch(JSONException|IllegalArgumentException ex){/* no observation */}
        return out;
    }
    public static List<Point> basis(String symbol,List<JSONObject> spot,List<JSONObject> linear,long now){
        Map<Long,Quote> a=quotes("spot:"+symbol,spot,now,true),b=quotes("linear:"+symbol,linear,now,false);
        List<Point> out=new ArrayList<>();
        for(Map.Entry<Long,Quote> entry:a.entrySet()){
            Quote x=entry.getValue(),y=b.get(entry.getKey());
            if(y==null||!x.base.equals(y.base)||!x.quote.equals(y.quote)||Math.abs(x.at-y.at)>2000||Math.abs(x.observed-y.observed)>2000)continue;
            double v=(y.mid/x.mid-1)*10000;if(Double.isFinite(v))out.add(new Point(Math.max(x.at,y.at),x.bucket,v,"bps",x.mid,y.mid));
        }
        out.sort(Comparator.comparingLong(p->p.at));return Collections.unmodifiableList(out);
    }
}
