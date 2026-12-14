package com.enaclee.enaverse.core;

import java.util.ArrayDeque;
import java.util.Locale;
import org.json.JSONException;
import org.json.JSONObject;
import static com.enaclee.enaverse.core.Market.MIN;
import static com.enaclee.enaverse.core.Market.positive;

/**
 * One instance per market on the capture thread. Descriptive only. No forecasts, order
 * attribution or claims that a change in displayed quantity was a cancellation or fill.
 */
public final class FlowContext {
    public static final String VERSION="observed-flow-v1";
    static final int MIN_BLOCKS=16,MAX_BLOCKS=40;
    private static final long AGE=2000,LEG=3*MIN,BLOCK=2*LEG;
    private static final double STRONG=.40,PERSISTENT=.20;
    private long last=-1,epoch=-1,lastClose=-1;
    private LivePressure.Liquidity previous;
    private String pairId;
    private Leg first;
    private final ArrayDeque<Block> blocks=new ArrayDeque<>();

    public FlowContext(){}

    private static Object number(double value){
        return Double.isFinite(value)?value:JSONObject.NULL;
    }

    /** The named side is the aggressive flow, not an inferred passive participant. */
    public enum Absorption {
        UNAVAILABLE, SPARSE, NO_DIVERGENCE, INSIDE_SPREAD, POSSIBLE_BUYS, POSSIBLE_SELLS
    }

    private static boolean usable(LiveMarketState.Window w,long at){
        if(w==null||!w.tradeObserved||w.direction==null||w.direction==LiveMarketState.Direction.UNAVAILABLE||
                w.from<=0||w.to>at||at-w.to>AGE||!Double.isFinite(w.changeBps)||
                !(w.buyNotional>=0&&w.sellNotional>=0&&positive(w.buyNotional+w.sellNotional)))return false;
        // Trade windows end at the preceding whole second, quote windows at the last tick.
        long end=at-at%1000,span=w.seconds*1000L;
        return w.to-w.from>=span&&w.to-w.from<=span+AGE&&Math.abs(w.to-end)<=AGE&&Math.abs(w.from-(end-span))<=AGE;
    }

    private static Absorption assess(long at,LivePressure.Result p,LiveMarketState.Snapshot s){
        if(s==null||s.at!=at||!s.freshQuote||p==null||p.at!=at||p.state==LivePressure.State.NO_DATA||
                p.quoteAgeMs<0||p.quoteAgeMs>AGE||p.l1AgeMs<0||p.l1AgeMs>AGE||
                !positive(p.spreadBps)||!Double.isFinite(p.queue))return Absorption.UNAVAILABLE;
        if(p.trades5<LivePressure.MIN_TRADES)return Absorption.SPARSE;
        LiveMarketState.Window w=null,longer=null;
        for(LiveMarketState.Window row:s.windows){
            if(row.seconds==5)w=row;
            if(row.seconds==15)longer=row;
        }
        if(p.state==LivePressure.State.WARMING||!usable(w,at)||!usable(longer,at)||
                w.to!=longer.to||w.tradeCount!=p.trades5||longer.tradeCount<w.tradeCount)
            return Absorption.UNAVAILABLE;
        if(longer.tradeCount-w.tradeCount<LivePressure.MIN_TRADES)return Absorption.SPARSE;
        // Compare disjoint 10s and 5s flow. The same late burst must not vote twice.
        double buy=longer.buyNotional-w.buyNotional,sell=longer.sellNotional-w.sellNotional;
        if(buy<0||sell<0||!positive(buy+sell))return Absorption.UNAVAILABLE;
        double d=(w.buyNotional-w.sellNotional)/(w.buyNotional+w.sellNotional);
        double total=(longer.buyNotional-longer.sellNotional)/(longer.buyNotional+longer.sellNotional);
        if(!Double.isFinite(p.delta5)||!Double.isFinite(p.delta15)||Math.abs(p.delta5-d)>1e-8||
                Math.abs(p.delta15-total)>1e-8)return Absorption.UNAVAILABLE;
        double side=Math.signum(d);
        if(Math.abs(d)<STRONG||side*(buy-sell)/(buy+sell)<PERSISTENT)return Absorption.NO_DIVERGENCE;
        LiveMarketState.Direction direct=side>0?LiveMarketState.Direction.UP:LiveMarketState.Direction.DOWN;
        if(w.direction==direct||longer.direction==direct)return Absorption.NO_DIVERGENCE;
        if(w.direction==LiveMarketState.Direction.WITHIN_SPREAD&&longer.direction==w.direction)
            return Absorption.INSIDE_SPREAD;
        return side>0?Absorption.POSSIBLE_BUYS:Absorption.POSSIBLE_SELLS;
    }

    private static boolean usable(ChartTape.Level level,boolean bid){
        return level!=null&&level.bid==bid&&positive(level.price)&&positive(level.quantity);
    }

    private static final class Depth {
        final String state;
        final ChartTape.Level current,old;
        final double change;
        Depth(ChartTape.Level now,ChartTape.Level before){
            current=now;old=before;
            double pct=now!=null&&before!=null&&now.price==before.price?
                    (now.quantity/before.quantity-1)*100:Double.NaN;
            change=Double.isFinite(pct)?pct:Double.NaN;
            state=now==null?"MISSING":before==null?"FIRST":before.price!=now.price?"PRICE_CHANGED":
                    Double.isFinite(change)?"SAME_PRICE":"INVALID";
        }
        JSONObject json()throws JSONException{
            JSONObject r=new JSONObject().put("state",state);
            if(current!=null)r.put("price",current.price).put("qty",current.quantity);
            if(current!=null&&old!=null)r.put("previous_price",old.price).put("previous_qty",old.quantity);
            if(Double.isFinite(change))r.put("qty_change_pct",change);
            return r;
        }
        String label(){
            if("PRICE_CHANGED".equals(state))return "смена цены";
            if(!Double.isFinite(change))return "—";
            if(change==0)return "0%";
            return Math.abs(change)<.1?"≈0%":String.format(Locale.US,"%+.1f%%",change);
        }
    }

    private static final class Leg {
        final long end;
        final double spot,perp;
        Leg(long end,LiveCrossContext.Pair pair){this.end=end;spot=pair.spotReturn3;perp=pair.perpetualReturn3;}
        boolean same(LiveCrossContext.Pair pair){return spot==pair.spotReturn3&&perp==pair.perpetualReturn3;}
    }

    private static final class Block {
        final Leg a,b;
        Block(Leg a,Leg b){this.a=a;this.b=b;}
    }

    private static final class Correlation {
        double x,y,xx,yy,xy;
        int n;
        void add(double u,double v){
            n++;
            double dx=u-x,dy=v-y;
            x+=dx/n;y+=dy/n;
            xx+=dx*(u-x);yy+=dy*(v-y);xy+=dx*(v-y);
        }
        double value(){
            if(n<MIN_BLOCKS||!positive(xx)||!positive(yy))return Double.NaN;
            double r=(xy/Math.sqrt(xx))/Math.sqrt(yy);
            return Double.isFinite(r)?Math.max(-1,Math.min(1,r)):Double.NaN;
        }
    }

    private static final class Lag {
        final int count;
        final long end;
        final double spotFirst,perpFirst;
        final String state;
        Lag(ArrayDeque<Block> rows,long at,boolean aligned){
            count=rows.size();
            end=count==0?-1:rows.getLast().b.end;
            double s=Double.NaN,p=Double.NaN;
            if(!aligned)state="UNAVAILABLE";
            else if(count<MIN_BLOCKS)state="COLLECTING";
            else if(at-end>=BLOCK+MIN)state="STALE";
            else{
                Correlation sp=new Correlation(),ps=new Correlation();
                for(Block r:rows){
                    sp.add(r.a.spot,r.b.perp);
                    ps.add(r.a.perp,r.b.spot);
                }
                s=sp.value();p=ps.value();
                state=Double.isFinite(s)&&Double.isFinite(p)?"OBSERVED":"NO_VARIATION";
            }
            boolean ready="OBSERVED".equals(state);
            spotFirst=ready?s:Double.NaN;perpFirst=ready?p:Double.NaN;
        }
        JSONObject json()throws JSONException{
            return new JSONObject().put("state",state).put("blocks",count).put("min_blocks",MIN_BLOCKS)
                    .put("last_closed_at",end<0?JSONObject.NULL:end)
                    .put("spot_then_perp_r",number(spotFirst)).put("perp_then_spot_r",number(perpFirst))
                    .put("difference_r",number(spotFirst-perpFirst));
        }
        String label(){
            if("OBSERVED".equals(state))return String.format(Locale.US,
                    "Связь через 3 м · спот → фьюч. r %+.2f · обратно %+.2f · n=%d",spotFirst,perpFirst,count);
            if("COLLECTING".equals(state))return "Связь через 3 м · блоки по 6 м "+count+"/"+MIN_BLOCKS;
            if("NO_VARIATION".equals(state))return "Связь через 3 м · мало изменений цены";
            return "Связь через 3 м · нет свежей пары";
        }
    }

    private static boolean aligned(long at,LiveCrossContext.Snapshot cross){
        if(cross==null||cross.at!=at||cross.closedAt!=at-at%MIN||cross.closedAt<BLOCK)return false;
        LiveCrossContext.Pair p=cross.pair;
        return p!=null&&p.status==LiveCrossContext.PairStatus.AVAILABLE&&p.quoteSkewMs>=0&&p.quoteSkewMs<=AGE&&
                Market.validId(p.spot)&&p.spot.startsWith("spot:")&&("linear:"+p.spot.substring(5)).equals(p.perpetual)&&
                Double.isFinite(p.spotReturn3)&&Double.isFinite(p.perpetualReturn3);
    }

    // Consume UTC-aligned returns once at 03,06,09,12,... Each six-minute block
    // contributes to exactly one paired estimate. No recycled leg or interpolated gap.
    private void samplePair(LiveCrossContext.Snapshot cross){
        long closed=cross.closedAt;
        LiveCrossContext.Pair pair=cross.pair;
        if(closed%LEG!=0)return;
        if(closed==lastClose){
            // A revision inside this minute invalidates the block. Do not select either version.
            if(first!=null&&first.end==closed&&!first.same(pair))first=null;
            if(!blocks.isEmpty()&&blocks.getLast().b.end==closed&&!blocks.getLast().b.same(pair))
                blocks.removeLast();
            return;
        }
        lastClose=closed;
        if(closed%BLOCK==LEG)first=new Leg(closed,pair);
        else{
            if(first!=null&&closed-first.end==LEG){
                blocks.addLast(new Block(first,new Leg(closed,pair)));
                if(blocks.size()>MAX_BLOCKS)blocks.removeFirst();
            }
            first=null;
        }
    }

    public static final class Snapshot {
        public final long at,generation,depthAt,previousDepthAt;
        public final boolean valid;
        public final Absorption absorption;
        private final Depth bid,ask;
        private final Lag lag;
        private Snapshot(long at,long generation,boolean valid,Absorption absorption,
                         LivePressure.Liquidity now,LivePressure.Liquidity before,Lag lag){
            this.at=at;this.generation=generation;this.valid=valid;this.absorption=absorption;this.lag=lag;
            depthAt=now==null?-1:now.at;previousDepthAt=before==null?-1:before.at;
            bid=new Depth(now==null?null:now.bid,before==null?null:before.bid);
            ask=new Depth(now==null?null:now.ask,before==null?null:before.ask);
        }
        public boolean fresh(long now){return valid&&now>=at&&now-at<=AutoScalp.MAX_GAP;}
        public JSONObject json()throws JSONException{
            return new JSONObject().put("version",VERSION).put("at",at).put("generation",generation)
                    .put("valid",valid).put("absorption",absorption.name())
                    .put("depth_at",depthAt<0?JSONObject.NULL:depthAt)
                    .put("previous_depth_at",previousDepthAt<0?JSONObject.NULL:previousDepthAt)
                    .put("bid_max",bid.json()).put("ask_max",ask.json()).put("lag_3m",lag.json());
        }
        public String brief(){
            if(!valid)return "Наблюдения потока приостановлены";
            String note;
            switch(absorption){
                case POSSIBLE_BUYS:note="Покупки при снижении цены за 5–15 с · возможно поглощение";break;
                case POSSIBLE_SELLS:note="Продажи при росте цены за 5–15 с · возможно поглощение";break;
                case INSIDE_SPREAD:note="Сильный поток, цена в спреде";break;
                case NO_DIVERGENCE:note="Явного расхождения потока и цены нет";break;
                case SPARSE:note="Мало сделок для сравнения";break;
                default:note="Ждём согласованные окна сделок и цены";
            }
            return note+"\nОбъём на пиках L50 по снимкам · bid "+bid.label()+" · ask "+ask.label()+"\n"+lag.label();
        }
    }

    public Snapshot observe(long at,long generation,LivePressure.Result pressure,LiveMarketState.Snapshot observed,
                            LiveCrossContext.Snapshot cross,LivePressure.Liquidity liquidity,boolean valid){
        if(at<=0||generation<0||at<=last){
            return new Snapshot(at,generation,false,Absorption.UNAVAILABLE,null,null,new Lag(blocks,at,false));
        }
        boolean pairOK=valid&&aligned(at,cross);
        if(generation!=epoch||pairOK&&pairId!=null&&!pairId.equals(cross.pair.spot)){
            first=null;previous=null;blocks.clear();lastClose=-1;pairId=null;
        }
        epoch=generation;
        if(!valid||at-last>AutoScalp.MAX_GAP)previous=null;
        last=at;
        while(!blocks.isEmpty()&&at-blocks.getFirst().b.end>=MAX_BLOCKS*BLOCK)blocks.removeFirst();
        if(!valid||first!=null&&at-first.end>=LEG+MIN)first=null;
        if(pairOK){pairId=cross.pair.spot;samplePair(cross);}
        LivePressure.Liquidity now=null;
        if(valid&&liquidity!=null&&liquidity.at>0&&liquidity.at<=at&&at-liquidity.at<=AGE&&
                (previous==null||liquidity.at>previous.at)){
            ChartTape.Level b=usable(liquidity.bid,true)?liquidity.bid:null;
            ChartTape.Level a=usable(liquidity.ask,false)?liquidity.ask:null;
            if((b!=null||a!=null)&&(a==null||b==null||b.price<a.price))now=new LivePressure.Liquidity(liquidity.at,b,a);
        }
        LivePressure.Liquidity before=now!=null&&previous!=null&&now.at-previous.at<=AutoScalp.MAX_GAP?previous:null;
        previous=now;
        return new Snapshot(at,generation,valid,valid?assess(at,pressure,observed):Absorption.UNAVAILABLE,
                now,before,new Lag(blocks,at,pairOK));
    }
}
