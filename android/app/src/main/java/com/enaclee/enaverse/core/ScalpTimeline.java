package com.enaclee.enaverse.core;
import java.util.*;
/** Causal sampled event annotations, never reconstructed from future candles.
 * Prices are observed mid or displayed L50 levels, not execution prices. */
public final class ScalpTimeline {
    public static final int CAP=240;
    public static final long RETAIN=30*Market.MIN;
    public enum Type { FLOW, CONFLICT, REVISION, PAUSE, RESUME, LIQUIDITY, GAP }
    public static final class Event {
        public final long at,previousOrigin;public final Type type;public final double price,previousBps,nextBps,quantity;
        public final String reason;public final int side;
        Event(long at,Type type,double price,String reason,int side,double previousBps,double nextBps,long origin,double qty){
            this.at=at;this.type=type;this.price=price;this.reason=reason;this.side=side;this.previousBps=previousBps;this.nextBps=nextBps;previousOrigin=origin;quantity=qty;
        }
    }
    private final ArrayDeque<Event> events=new ArrayDeque<>();
    private AutoScalp.Kind kind;private int sign;private AutoScalp.Forecast previous;
    private String previousState="";private long last=-1;private double bid=Double.NaN,ask=Double.NaN;
    private void add(List<Event> delta,Event e){events.addLast(e);delta.add(e);while(events.size()>CAP)events.removeFirst();}
    private static boolean conflict(AutoScalp.Kind k){return k==AutoScalp.Kind.BOOK_TRADE_CONFLICT||k==AutoScalp.Kind.PRICE_CONFLICT;}
    private static int direction(AutoScalp.Forecast f){double dead=f.features()[3]*5;return Math.abs(f.estimateBps)<=dead?0:f.estimateBps>0?1:-1;}
    private void resetInputs(){kind=null;sign=0;previous=null;previousState="";bid=ask=Double.NaN;}
    public void clear(){events.clear();last=-1;resetInputs();}
    public List<Event> capture(long at,AutoScalp.Sample sample,double mid,AutoScalp.Forecast next,String quality,boolean continuous,LivePressure.Liquidity liquidity){
        if(at<=last||at<=0)throw new IllegalArgumentException("Timeline clock");
        List<Event> out=new ArrayList<>();
        if(!continuous&&last>0){add(out,new Event(at,Type.GAP,mid,"CONTINUITY_BREAK",0,Double.NaN,Double.NaN,0,Double.NaN));resetInputs();}
        last=at;
        while(!events.isEmpty()&&events.peekFirst().at<at-RETAIN)events.removeFirst();
        if(sample!=null&&(sample.kind!=kind||sample.sign!=sign)){
            add(out,new Event(at,conflict(sample.kind)?Type.CONFLICT:Type.FLOW,sample.mid(),sample.kind.name(),sample.sign,Double.NaN,Double.NaN,0,Double.NaN));
            kind=sample.kind;sign=sample.sign;
        }
        // Only a ready, compatible, current candidate can be described as a visible estimate.
        String state=sample==null?"NO_INPUT":next==null||!next.ready()?quality.equals("DEGRADED_PAUSE")?"DEGRADED_PAUSE":"WARMUP":next.conflicts(sample)?"CONFLICT":"ESTIMATE";
        AutoScalp.Forecast current="ESTIMATE".equals(state)?next:null;
        if(!state.equals(previousState)){
            if(current!=null)add(out,new Event(at,Type.RESUME,mid,"ESTIMATE_AVAILABLE",direction(current),Double.NaN,current.estimateBps,0,Double.NaN));
            else if(previous!=null||previousState.isEmpty()||!previousState.equals(state))add(out,new Event(at,Type.PAUSE,mid,state,0,previous==null?Double.NaN:previous.estimateBps,Double.NaN,previous==null?0:previous.at,Double.NaN));
        }else if(previous!=null&&current!=null){
            String reason=!previous.model.equals(current.model)?"MODEL_CHANGED":direction(previous)!=direction(current)?"DIRECTION_CHANGED":Math.abs(current.estimateBps-previous.estimateBps)>=Math.max(1,Math.abs(previous.estimateBps)*.5)?"ESTIMATE_CHANGED":null;
            if(reason!=null)add(out,new Event(at,Type.REVISION,mid,reason,direction(current),previous.estimateBps,current.estimateBps,previous.at,Double.NaN));
        }
        previous=current;previousState=state;
        if(liquidity!=null&&liquidity.at<=at&&at-liquidity.at<=2000){
            for(ChartTape.Level l:new ChartTape.Level[]{liquidity.bid,liquidity.ask}){
                if(l==null||!Market.positive(l.price)||!Market.positive(l.quantity))continue;
                double old=l.bid?bid:ask;
                if(!Double.isFinite(old)||Math.abs(Market.bps(l.price,old))>=2){
                    add(out,new Event(at,Type.LIQUIDITY,l.price,l.bid?"L50_BID_MAX":"L50_ASK_MAX",l.bid?1:-1,Double.NaN,Double.NaN,0,l.quantity));
                    if(l.bid)bid=l.price;else ask=l.price;
                }
            }
        }else{bid=ask=Double.NaN;}
        return Collections.unmodifiableList(out);
    }
    public List<Event> snapshot(){return Collections.unmodifiableList(new ArrayList<>(events));}
}
