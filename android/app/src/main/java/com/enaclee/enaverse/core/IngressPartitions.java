package com.enaclee.enaverse.core;
import org.json.*;
/** Separate FIFO and generation quarantine for each independent exchange connection.
 * Cross-market consumers must use synchronized timestamp/quote admission, not arrival order. */
public final class IngressPartitions implements AutoCloseable{
    private final IngressQueue spot,linear;
    public IngressPartitions(int limit,int chars,int frame){spot=new IngressQueue(limit,chars,frame);linear=new IngressQueue(limit,chars,frame);}
    public IngressQueue queue(String category){
        if("spot".equals(category))return spot;
        if("linear".equals(category))return linear;
        throw new IllegalArgumentException("Unknown ingress partition");
    }
    public JSONObject json()throws JSONException{
        JSONObject a=spot.json(),b=linear.json(),out=new JSONObject();
        for(String k:new String[]{"offered","accepted","processed","stale","failed","loss","shutdown_drops","gap_count","queue_depth","queue_capacity","queued_chars","char_capacity","peak_depth"})
            out.put(k,a.getLong(k)+b.getLong(k));
        return out.put("closed",a.getBoolean("closed")&&b.getBoolean("closed"))
            .put("scope","Sum of independent channel counters; loss overlaps accepted evictions; peak_depth is upper bound, not simultaneous peak.")
            .put("partitions",new JSONObject().put("spot",a).put("linear",b));
    }
    public String report(){return "Spot "+spot.report()+"\nLinear "+linear.report();}
    @Override public void close(){spot.close();linear.close();}
}
