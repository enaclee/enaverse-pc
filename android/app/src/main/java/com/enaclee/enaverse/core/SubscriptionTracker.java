package com.enaclee.enaverse.core;
import java.util.*;
/** Channel-owned bounded request correlation. Request IDs never reused within a channel object. */
public final class SubscriptionTracker {
    public static final long TIMEOUT_MS=30000;
    public static final class Request {
        public final String id,market;public final List<FeedTelemetry.Topic> topics;public final long sentAt;
        Request(String id,String market,List<FeedTelemetry.Topic> topics,long sentAt){this.id=id;this.market=market;this.topics=Collections.unmodifiableList(new ArrayList<>(topics));this.sentAt=sentAt;}
    }
    private final Map<String,Request> pending=new LinkedHashMap<>();
    private long serial;
    public Request begin(String market,List<FeedTelemetry.Topic> topics,long elapsed){
        if(pending.size()>=128||topics.isEmpty()||new HashSet<>(topics).size()!=topics.size())throw new IllegalStateException("subscription budget");
        for(FeedTelemetry.Topic t:topics)if(pending(market,t))throw new IllegalStateException("overlapping subscription");
        Request r=new Request("sub-"+(++serial),market,topics,elapsed);pending.put(r.id,r);return r;
    }
    public Request finish(String id){return pending.remove(id);}
    /** A missing success flag is not an authoritative refusal; leave it pending until timeout. */
    public Request acknowledge(String id,Object success,long receivedElapsed){
        Request r=pending.get(id);if(r==null||!(success instanceof Boolean)||receivedElapsed<r.sentAt||receivedElapsed-r.sentAt>=TIMEOUT_MS)return null;
        return pending.remove(id);
    }
    public List<Request> expire(long elapsed){List<Request> out=new ArrayList<>();Iterator<Request> i=pending.values().iterator();while(i.hasNext()){Request r=i.next();if(elapsed>=r.sentAt&&elapsed-r.sentAt>=TIMEOUT_MS){out.add(r);i.remove();}}return out;}
    public boolean pending(String market,FeedTelemetry.Topic topic){for(Request r:pending.values())if(r.market.equals(market)&&r.topics.contains(topic))return true;return false;}
    public void remove(String market){pending.values().removeIf(r->r.market.equals(market));}
    public void reset(){pending.clear();}
}
