package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;
/** Selected-market display-only tape. Accepted regular trades and actual accepted L50 states.
 * Bounded RAM, no additional subscriptions, no model input and no synthetic observations. Caller holds Engine monitor. */
public final class ChartTape{
    public static final int TICK_MINUTES=30,TICKS_PER_MINUTE=512,DEPTH_SECONDS=600;
    private String market="",tickText="";
    private double tick=Double.NaN;
    private long depthSecond=-1,lastSnapshotAt=-1;
    private Snapshot cached;
    private final TreeMap<Long,MutableMinute> minutes=new TreeMap<>();
    private final ArrayDeque<Depth> depth=new ArrayDeque<>();
    private static final class Qty{double buy,sell;}
    private static final class MutableMinute{
        final double tick;final TreeMap<Long,Qty> rows=new TreeMap<>();boolean partial;
        MutableMinute(double tick){this.tick=tick;}
    }
    public static final class Tick{
        public final long index;public final double buy,sell;
        Tick(long index,double buy,double sell){this.index=index;this.buy=buy;this.sell=sell;}
    }
    public static final class Minute{
        public final long t;public final double tick;public final List<Tick> ticks;public final boolean partial;
        Minute(long t,double tick,List<Tick> ticks,boolean partial){this.t=t;this.tick=tick;this.ticks=Collections.unmodifiableList(ticks);this.partial=partial;}
    }
    public static final class Level{
        public final double price,quantity;public final boolean bid;
        Level(double price,double quantity,boolean bid){this.price=price;this.quantity=quantity;this.bid=bid;}
    }
    public static final class Depth{
        public final long at,received;public final List<Level> levels;
        Depth(long at,long received,List<Level> levels){this.at=at;this.received=received;this.levels=Collections.unmodifiableList(levels);}
    }
    public static final class Snapshot{
        public final String market;public final List<Minute> minutes;public final List<Depth> depth;
        Snapshot(String market,List<Minute> minutes,List<Depth> depth){this.market=market;this.minutes=Collections.unmodifiableList(minutes);this.depth=Collections.unmodifiableList(depth);}
    }
    public void select(String id){if(!market.equals(id)){market=id;reset();}}
    public void reset(){minutes.clear();depth.clear();depthSecond=-1;tickText="";tick=Double.NaN;cached=null;lastSnapshotAt=-1;}
    public void resetDepth(){depth.clear();depthSecond=-1;cached=null;lastSnapshotAt=-1;}
    public boolean selected(String id){return !market.isEmpty()&&market.equals(id);}
    public void trade(String id,long t,double price,double qty,boolean buy,String step,long now){
        if(!selected(id)||step==null||t<=0||t>now+2000||now-t>2*MIN||!Market.positive(price)||!Market.positive(qty))return;
        if(!step.equals(tickText)){
            double parsed;try{parsed=Double.parseDouble(step);}catch(NumberFormatException e){return;}
            if(!Market.positive(parsed))return;
            if(Double.isFinite(tick)&&parsed!=tick){minutes.clear();cached=null;lastSnapshotAt=-1;}tick=parsed;tickText=step;
        }
        long m=t/ MIN*MIN;MutableMinute row=minutes.computeIfAbsent(m,k->new MutableMinute(tick));
        double raw=price/tick,nearest=Math.rint(raw),value=price*qty;
        if(!Double.isFinite(raw)||nearest<1||nearest>9007199254740991d||Math.abs(raw-nearest)>Math.min(.0001,Math.max(1e-8,4*Math.ulp(raw)))||!Market.positive(value)){row.partial=true;prune(now);return;}
        long key=(long)nearest;Qty q=row.rows.get(key);
        if(q==null){if(row.rows.size()>=TICKS_PER_MINUTE){row.partial=true;prune(now);return;}q=new Qty();row.rows.put(key,q);}
        double next=(buy?q.buy:q.sell)+value;if(!Double.isFinite(next)){row.partial=true;prune(now);return;}
        if(buy)q.buy=next;else q.sell=next;prune(now);
    }
    public boolean wantsDepth(String id,long now){return selected(id)&&now>0&&now/1000>depthSecond;}
    public void book(String id,Book.Levels book,long now){
        if(book==null||!wantsDepth(id,now))return;
        Market.Quote q=book.quote;if(q.depth!=50||q.publishedAt>now||q.received>now||now-q.publishedAt>2000||now-q.received>2000)return;
        if(!depth.isEmpty()&&q.publishedAt<=depth.peekLast().at)return;
        List<Level> levels=new ArrayList<>(100);
        for(double[] row:book.bids)levels.add(new Level(row[0],row[1],true));
        for(double[] row:book.asks)levels.add(new Level(row[0],row[1],false));
        if(levels.isEmpty()||levels.size()>100)return;
        depthSecond=now/1000;depth.addLast(new Depth(q.publishedAt,q.received,levels));prune(now);
    }
    private void prune(long now){
        while(!minutes.isEmpty()&&(minutes.size()>TICK_MINUTES||minutes.firstKey()<now-TICK_MINUTES*MIN))minutes.pollFirstEntry();
        while(!depth.isEmpty()&&(depth.size()>DEPTH_SECONDS||depth.peekFirst().at<now-DEPTH_SECONDS*1000L))depth.removeFirst();
    }
    public Snapshot snapshot(String id,long now){
        if(!selected(id))return new Snapshot(id,Collections.emptyList(),Collections.emptyList());
        if(lastSnapshotAt>=0&&now<lastSnapshotAt){reset();return new Snapshot(id,Collections.emptyList(),Collections.emptyList());}
        if(cached!=null&&now-lastSnapshotAt<1000)return cached;
        prune(now);List<Minute> out=new ArrayList<>();
        for(Map.Entry<Long,MutableMinute> e:minutes.entrySet()){
            List<Tick> ticks=new ArrayList<>();MutableMinute m=e.getValue();
            for(Map.Entry<Long,Qty> x:m.rows.entrySet())ticks.add(new Tick(x.getKey(),x.getValue().buy,x.getValue().sell));
            if(!ticks.isEmpty())out.add(new Minute(e.getKey(),m.tick,ticks,m.partial));
        }
        lastSnapshotAt=now;cached=new Snapshot(id,out,new ArrayList<>(depth));return cached;
    }
}
