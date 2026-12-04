package com.enaclee.enaverse.core;
import java.util.*;
/** Bounded, session-local telemetry. One owner (Engine monitor); no IO and no inferred packet loss. */
public final class FeedTelemetry {
    public enum Topic {
        L1("orderbook.1."), L50("orderbook.50."), TRADES("publicTrade."), M1("kline.1."),
        TICKER("tickers."), LIQUIDATIONS("allLiquidation.");
        public final String prefix;
        Topic(String p){prefix=p;}
        public static Topic parse(String topic,String symbol){
            for(Topic t:values())if((t.prefix+symbol).equals(topic))return t;
            return null;
        }
    }
    public enum Ack { NOT_REQUESTED, PENDING, CONFIRMED, REFUSED, SEND_FAILED, TIMEOUT, DISCONNECTED }
    public enum Outcome { APPLIED, IGNORED, REJECTED }
    public static final class Batch {
        public int applied,ignored,rejected;
        public boolean malformed,processingFailure;
        public void add(Outcome o){switch(o){case APPLIED:applied++;break;case IGNORED:ignored++;break;case REJECTED:rejected++;break;}}
    }
    private static final class Counter {
        Ack ack=Ack.NOT_REQUESTED;long requestedAt=-1,ackAt=-1,receivedAt=-1,appliedAt=-1,publishedAt=-1;
        long messages,applied,ignored,rejected,malformed,processingFailures,requests,refusals,timeouts,sendFailures;
        long lastWallDelta=Long.MIN_VALUE,lastProcessing=-1,maxProcessing=-1,firstReceived=-1;final LatencyWindow processing=new LatencyWindow(128);
        void session(){ack=Ack.DISCONNECTED;requestedAt=ackAt=receivedAt=appliedAt=publishedAt=-1;lastWallDelta=Long.MIN_VALUE;lastProcessing=-1;}
        void request(long elapsed){ack=Ack.PENDING;requestedAt=elapsed;ackAt=-1;receivedAt=appliedAt=publishedAt=-1;lastWallDelta=Long.MIN_VALUE;lastProcessing=-1;requests++;}
    }
    public static final class Observation {
        public final Topic topic;public final Ack ack;
        public final long requestAgeMs,ackDelayMs,messageAgeMs,appliedAgeMs,publishedAtMs,wallDeltaMs,processingMs,maxProcessingMs;
        public final long messages,applied,ignored,rejected,malformed,processingFailures,requests,refusals,timeouts,sendFailures;
        public final double messagesPerSecond;public final LatencyWindow.Snapshot latency;
        Observation(Topic topic,Counter c,long elapsed){
            this.topic=topic;ack=c.ack;requestAgeMs=age(elapsed,c.requestedAt);ackDelayMs=age(c.ackAt,c.requestedAt);
            messageAgeMs=age(elapsed,c.receivedAt);appliedAgeMs=age(elapsed,c.appliedAt);publishedAtMs=c.publishedAt;
            wallDeltaMs=c.lastWallDelta;processingMs=c.lastProcessing;maxProcessingMs=c.maxProcessing;
            messages=c.messages;messagesPerSecond=c.firstReceived<0||c.receivedAt<=c.firstReceived?Double.NaN:(messages-1)*1000d/(c.receivedAt-c.firstReceived);latency=c.processing.snapshot();applied=c.applied;ignored=c.ignored;rejected=c.rejected;malformed=c.malformed;processingFailures=c.processingFailures;
            requests=c.requests;refusals=c.refusals;timeouts=c.timeouts;sendFailures=c.sendFailures;
        }
        private static String ms(long value){return value<0?"—":value+"ms";}
        public String compact(){return topic+":"+ack+"/recv="+ms(messageAgeMs)+"/applied="+ms(appliedAgeMs)+"/errors="+(rejected+malformed+processingFailures);}
        public String summary(){return topic+" "+ack+" · msg="+messages+" · applied="+applied+" · ignored="+ignored+" · rejected="+rejected+" · malformed="+malformed+" · procFail="+processingFailures+" · recvAge="+ms(messageAgeMs)+" · appliedRecvAge="+ms(appliedAgeMs)+" · ACK="+ms(ackDelayMs)+" · msg/s="+(Double.isFinite(messagesPerSecond)?String.format(Locale.ROOT,"%.2f",messagesPerSecond):"—")+" · "+latency.report()+" · process="+ms(processingMs)+" · max="+ms(maxProcessingMs)+" · wallOffset="+(wallDeltaMs==Long.MIN_VALUE?"—":wallDeltaMs+"ms")+" · req/refused/timeout/sendFail="+requests+"/"+refusals+"/"+timeouts+"/"+sendFailures;}
    }
    private final EnumMap<Topic,Counter> counters=new EnumMap<>(Topic.class);
    public FeedTelemetry(boolean linear){for(Topic t:Topic.values())if(linear||t!=Topic.TICKER&&t!=Topic.LIQUIDATIONS)counters.put(t,new Counter());}
    private static long age(long now,long then){return then<0||now<then?-1:now-then;}
    public void disconnected(){for(Counter c:counters.values())c.session();}
    public void request(Topic t,long elapsed){Counter c=counters.get(t);if(c!=null)c.request(elapsed);}
    public void ack(Topic t,Ack state,long elapsed){
        Counter c=counters.get(t);if(c==null||c.ack!=Ack.PENDING||elapsed<c.requestedAt)return;
        if(state!=Ack.CONFIRMED&&state!=Ack.REFUSED&&state!=Ack.TIMEOUT&&state!=Ack.SEND_FAILED)throw new IllegalArgumentException("terminal ACK");
        c.ack=state;c.ackAt=elapsed;
        if(state==Ack.REFUSED)c.refusals++;else if(state==Ack.TIMEOUT)c.timeouts++;else if(state==Ack.SEND_FAILED)c.sendFailures++;
    }
    public void message(Topic t,long published,long receivedUtc,long receivedElapsed,long finishedElapsed,Batch b){
        Counter c=counters.get(t);if(c==null)return;
        if(c.firstReceived<0)c.firstReceived=receivedElapsed;c.messages++;c.applied+=b.applied;c.ignored+=b.ignored;c.rejected+=b.rejected;if(b.malformed)c.malformed++;if(b.processingFailure)c.processingFailures++;
        c.receivedAt=receivedElapsed;c.publishedAt=published>0?published:-1;
        c.lastWallDelta=published>0?receivedUtc-published:Long.MIN_VALUE;
        c.lastProcessing=age(finishedElapsed,receivedElapsed);
        c.maxProcessing=Math.max(c.maxProcessing,c.lastProcessing);if(c.lastProcessing>=0)c.processing.add(c.lastProcessing*1000000);
        if(b.applied>0)c.appliedAt=receivedElapsed;
    }
    public List<Observation> snapshot(long elapsed){List<Observation> result=new ArrayList<>(counters.size());for(Map.Entry<Topic,Counter> item:counters.entrySet())result.add(new Observation(item.getKey(),item.getValue(),elapsed));return Collections.unmodifiableList(result);}
}
