package com.enaclee.enaverse.data;
import java.util.*;
import org.json.*;
import com.enaclee.enaverse.core.Market;
/** Bounded, immutable display-only archive data. */
public final class ChartEvidence{
    public final String market,status;public final long readAt;
    public final List<Minute> minutes;public final List<Depth> depth;public final List<SampledIndicators.Point> oi,basis;
    private ChartEvidence(String m,long at,String status,List<Minute> minutes,List<Depth> depth,List<SampledIndicators.Point> oi,List<SampledIndicators.Point> basis){
        market=m;readAt=at;this.status=status;this.minutes=Collections.unmodifiableList(minutes);this.depth=Collections.unmodifiableList(depth);this.oi=oi;this.basis=basis;
    }
    public static ChartEvidence empty(String market,long now,String status){return new ChartEvidence(market,now,status,Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),Collections.emptyList());}
    public static final class Bin{
        public final double price,buy,sell;Bin(double p,double b,double s){price=p;buy=b;sell=s;}
    }
    public static final class Minute{
        public final long t;public final boolean partial,aggregatePartial;public final double buy,sell;public final List<Bin> bins;
        Minute(long t,boolean p,boolean aggregatePartial,double buy,double sell,List<Bin> b){this.t=t;partial=p;this.aggregatePartial=aggregatePartial;this.buy=buy;this.sell=sell;bins=Collections.unmodifiableList(b);}
    }
    public static final class Level{
        public final double price,quantity;public final boolean bid;
        Level(double p,double q,boolean b){price=p;quantity=q;bid=b;}
    }
    public static final class Depth{
        public final long publishedAt;public final List<Level> levels;
        Depth(long t,List<Level> rows){publishedAt=t;levels=Collections.unmodifiableList(rows);}
    }
    private static boolean positive(double v){return Double.isFinite(v)&&v>0;}
    private static JSONObject payload(JSONObject row,String market,String kind,long now)throws JSONException{
        long t=row.getLong("bucket_ms"),at=row.getLong("observed_at_ms"),attempt=row.getLong("archive_attempt_at_ms");
        if(!market.equals(row.getString("market"))||!kind.equals(row.getString("kind"))||t<=0||t%Market.MIN!=0||t<now-MarketObservationArchive.RETAIN_MS||t>at||at>attempt||attempt>now)throw new JSONException("Archive envelope");
        JSONObject p=row.getJSONObject("payload");if(p.getLong("observed_at_ms")!=at)throw new JSONException("Archive clock");return p;
    }
    public static ChartEvidence read(MarketObservationArchive archive,String market,long now)throws Exception{return read(archive,market,now,false);}
    public static ChartEvidence read(MarketObservationArchive archive,String market,long now,boolean pair)throws Exception{
        long end=now+1,start=Math.max(0,end-MarketObservationArchive.RETAIN_MS);
        List<JSONObject> samples=archive.load(market,MarketObservationArchive.MARKET,start,end,360);
        ChartEvidence base=parse(market,now,archive.load(market,MarketObservationArchive.FOOTPRINT,start,end,360),samples);
        if(!pair)return base;
        String symbol=market.substring(market.indexOf(':')+1);boolean spot=market.startsWith("spot:");
        List<JSONObject> peer=archive.load((spot?"linear:":"spot:")+symbol,MarketObservationArchive.MARKET,start,end,360);
        return new ChartEvidence(market,now,base.status,base.minutes,base.depth,base.oi,SampledIndicators.basis(symbol,spot?samples:peer,spot?peer:samples,now));
    }
    public static ChartEvidence parse(String market,long now,List<JSONObject> footprint,List<JSONObject> samples)throws JSONException{
        if(footprint.size()>360||samples.size()>360)throw new JSONException("Archive limit");
        TreeMap<Long,Minute> minutes=new TreeMap<>();TreeMap<Long,Depth> depth=new TreeMap<>();int rejected=0;
        for(JSONObject row:footprint)try{
            JSONObject p=payload(row,market,MarketObservationArchive.FOOTPRINT,now);long t=row.getLong("bucket_ms");
            if(!"footprint-log-bin-v1".equals(p.getString("schema"))||p.getLong("minute_open_ms")!=t||p.getLong("minute_close_ms")!=t+Market.MIN||row.getLong("observed_at_ms")<t+2*Market.MIN||!"log_price_step_0.0005_center; executed trades aggregated, not exact tick prices".equals(p.getString("bin_method")))throw new JSONException("Footprint contract");
            JSONArray raw=p.getJSONArray("bins");if(raw.length()>128)throw new JSONException("Bin limit");
            List<Bin> bins=new ArrayList<>();double prev=0;
            for(int i=0;i<raw.length();i++){JSONArray a=raw.getJSONArray(i);if(a.length()!=3)throw new JSONException("Bin shape");double price=a.getDouble(0),b=a.getDouble(1),s=a.getDouble(2);
                if(!positive(price)||price<=prev||!Double.isFinite(b)||!Double.isFinite(s)||b<0||s<0||!positive(b+s))throw new JSONException("Bin value");prev=price;bins.add(new Bin(price,b,s));}
            boolean aggregatePartial=p.getBoolean("aggregate_partial")||!("RECONCILED".equals(p.getString("coverage"))||"PARTIAL_FOOTPRINT".equals(p.getString("coverage")));
            boolean partial=aggregatePartial||p.getBoolean("footprint_partial");
            double buy=p.getDouble("buy_quote_notional"),sell=p.getDouble("sell_quote_notional");
            if(!Double.isFinite(buy)||!Double.isFinite(sell)||buy<0||sell<0||!Double.isFinite(buy+sell))throw new JSONException("Trade totals");
            double bs=0,ss=0;for(Bin b:bins){bs+=b.buy;ss+=b.sell;}
            if(bs>buy+Math.max(1e-8,buy*1e-8)||ss>sell+Math.max(1e-8,sell*1e-8))throw new JSONException("Bin totals exceed observations");
            if(!partial&&(Math.abs(bs-buy)>Math.max(1e-8,buy*1e-8)||Math.abs(ss-sell)>Math.max(1e-8,sell*1e-8)))throw new JSONException("Complete bins inconsistent");
            if(buy+sell>0)minutes.putIfAbsent(t,new Minute(t,partial,aggregatePartial,buy,sell,bins));
        }catch(JSONException|IllegalArgumentException ex){rejected++;}
        for(JSONObject row:samples)try{
            JSONObject p=payload(row,market,MarketObservationArchive.MARKET,now);
            if(!"market-sample-v1".equals(p.getString("schema")))throw new JSONException("Sample schema");
            if(p.isNull("book_l50"))continue;
            JSONObject book=p.getJSONObject("book_l50"),q=book.getJSONObject("quote");
            long t=row.getLong("bucket_ms"),at=row.getLong("observed_at_ms"),published=q.getLong("published_ms"),received=q.getLong("received_ms");
            if(at/Market.MIN*Market.MIN!=t||published<=0||published>at||received>at||at-received>2000||at-published>2000||q.getInt("depth")!=50)throw new JSONException("Book clocks");
            List<Level> levels=new ArrayList<>();double bid=levels(book.getJSONArray("bids"),true,levels),ask=levels(book.getJSONArray("asks"),false,levels);
            if(bid>=ask||bid!=q.getDouble("bid")||ask!=q.getDouble("ask"))throw new JSONException("Book identity");
            depth.putIfAbsent(t,new Depth(published,levels));
        }catch(JSONException|IllegalArgumentException ex){rejected++;}
        return new ChartEvidence(market,now,rejected==0?"OK":"REJECTED_ROWS_"+rejected,new ArrayList<>(minutes.values()),new ArrayList<>(depth.values()),SampledIndicators.oi(market,samples,now),Collections.emptyList());
    }
    private static double levels(JSONArray rows,boolean bid,List<Level> out)throws JSONException{
        if(rows.length()<1||rows.length()>50)throw new JSONException("Depth limit");
        double best=Double.NaN,prev=bid?Double.POSITIVE_INFINITY:0;
        for(int i=0;i<rows.length();i++){JSONArray a=rows.getJSONArray(i);if(a.length()!=2)throw new JSONException("Level shape");double p=a.getDouble(0),q=a.getDouble(1);
            if(!positive(p)||!positive(q)||(bid?p>=prev:p<=prev))throw new JSONException("Level value");if(i==0)best=p;prev=p;out.add(new Level(p,q,bid));}
        return best;
    }
}
