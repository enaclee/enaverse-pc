package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Read-only, bounded, explicit serialization. No credentials, device IDs or private exchange data. */
public final class AssistantContext {
    private AssistantContext(){}
    private static Object number(double d){return Double.isFinite(d)?d:JSONObject.NULL;}
    private static JSONArray numbers(double[] a)throws JSONException{JSONArray out=new JSONArray();if(a!=null)for(double x:a)out.put(number(x));return out;}
    static JSONObject derivatives(DerivativeState.Snapshot s)throws JSONException{
        JSONObject fields=new JSONObject();String[] names={"mark","index","funding","open_interest"};
        DerivativeState.Field[] keys=DerivativeState.Field.values();JSONObject out=new JSONObject();
        for(int i=0;i<keys.length;i++){DerivativeState.Observation o=s.get(keys[i]);out.put(names[i],number(o.value));fields.put(names[i],new JSONObject().put("value",number(o.value)).put("quality",o.quality.name()).put("published_at_ms",o.publishedAt==0?JSONObject.NULL:o.publishedAt).put("received_at_ms",o.receivedAt==0?JSONObject.NULL:o.receivedAt).put("ttl_ms",o.ttlMs));}
        return out.put("timestamp_ms",s.lastPublishedAt==0?JSONObject.NULL:s.lastPublishedAt).put("timestamp_meaning","last ticker message only, not field freshness").put("last_received_ms",s.lastReceivedAt==0?JSONObject.NULL:s.lastReceivedAt).put("initialized",s.initialized).put("fields",fields);
    }
    public static String capture(Engine e,String id,long now)throws JSONException{
        JSONObject out=new JSONObject().put("schema",2).put("installed_build",BuildIdentity.report()).put("captured_at_ms",now).put("market",id).put("scope","public analytical snapshot; missing numeric values are null");
        if(e==null)return out.put("engine","STOPPED").toString(2);
        // Engine monitor ensures consistent snapshot; no network or disk operation is initiated here.
        final Engine.View v;final ResearchGraph graph;
        synchronized(e){v=e.view(id,now,60);graph=e.researchGraph(id);out.put("overview",e.overview(now)).put("diagnostics",e.diagnostics(now));}
            if(v==null)return out.put("state","NO_MARKET_VIEW").toString(2);
            out.put("bars_fresh",v.barsFresh(now)).put("subscription",v.ack).put("rest",v.rest).put("error",v.error).put("breadth",number(v.breadth));
            if(v.quote!=null){Market.Quote q=v.quote;out.put("quote",new JSONObject().put("event_ms",q.event).put("event_meaning","exchange publication time").put("published_at_ms",q.publishedAt).put("matching_at_ms",q.matchingAt==0?JSONObject.NULL:q.matchingAt).put("received_ms",q.received).put("received_monotonic_ms",q.receivedElapsed==0?JSONObject.NULL:q.receivedElapsed).put("sequence",q.sequence==0?JSONObject.NULL:q.sequence).put("update_id",q.updateId==0?JSONObject.NULL:q.updateId).put("sequence_reset_at_ms",q.sequenceResetAt==0?JSONObject.NULL:q.sequenceResetAt).put("bid",q.bid).put("ask",q.ask).put("imbalance",q.imbalance).put("depth",q.depth));}
            else out.put("quote",JSONObject.NULL);
            JSONArray bars=new JSONArray();for(Market.Bar b:v.bars)bars.put(new JSONArray().put(b.t).put(b.o).put(b.h).put(b.l).put(b.c).put(b.v));out.put("m1_ohlcv_columns","timestamp_ms,open,high,low,close,volume").put("m1_closed",bars);
            if(v.structure!=null){Structure.Result r=v.structure;out.put("structure",new JSONObject().put("state",r.state).put("n",r.n).put("support",number(r.support)).put("resistance",number(r.resistance)).put("atr",number(r.atr)).put("relative_volume",number(r.relativeVolume)).put("volatility",number(r.volatility)).put("move5",number(r.move5)).put("slope",number(r.trendSlope)).put("previous_high",number(r.previousHigh)).put("previous_low",number(r.previousLow)));}
            if(v.forecast!=null){Forecast.Result r=v.forecast;out.put("forecast",new JSONObject().put("state",r.state).put("origin_ms",r.origin).put("train",r.train).put("test",r.test).put("matched",r.matched).put("mae",number(r.mae)).put("zero_mae",number(r.zeroMae)).put("base_mae",number(r.baseMae)).put("median",numbers(r.median)).put("low",numbers(r.low)).put("high",numbers(r.high)).put("up",number(r.up)).put("down",number(r.down)).put("regime_train",r.regimeTrain).put("regime_test",r.regimeTest));}
            if(v.scalp!=null){ScalpStudy.Result r=v.scalp;JSONArray paths=new JSONArray();if(r.paths!=null)for(double[] p:r.paths)paths.put(numbers(p));out.put("cscalp",new JSONObject().put("state",r.state).put("origin_ms",r.origin).put("anchor",number(r.anchor)).put("train",r.train).put("test",r.test).put("neighbors",r.neighbors).put("peer",r.peer).put("historical_screen_passed",r.passed).put("prospectively_journaled",v.scalpJournaled).put("mae",number(r.mae)).put("zero_mae",number(r.zeroMae)).put("base_mae",number(r.baseMae)).put("coverage",number(r.coverage)).put("median",numbers(r.median)).put("low",numbers(r.low)).put("high",numbers(r.high)).put("paths",paths));}
            if(v.micro!=null){FlowResearch.Result r=v.micro;out.put("flow_research",new JSONObject().put("train",r.train).put("test",r.test).put("mae",number(r.mae)).put("zero_mae",number(r.zeroMae)).put("mean_mae",number(r.meanMae)).put("beta",number(r.beta)).put("passed",r.passed));}
            if(v.profile!=null){VolumeProfile.Result r=v.profile;out.put("profile",new JSONObject().put("poc",number(r.poc)).put("val",number(r.val)).put("vah",number(r.vah)).put("flow",number(r.flow)).put("count",r.count).put("partial",r.partial).put("prices",numbers(r.prices)).put("volumes",numbers(r.volumes)));}
            if(v.bookFlow!=null){Book.Flow r=v.bookFlow;out.put("book_flow",new JSONObject().put("ofi",number(r.ofi)).put("normalized_mean",number(r.normalizedMean)).put("count",r.count).put("partial",r.partial));}
            JSONArray flow=new JSONArray();for(OrderFlow.Candle c:v.flow)flow.put(new JSONArray().put(c.t).put(number(c.buy)).put(number(c.sell)).put(number(c.block)).put(number(c.base)).put(c.count).put(c.partial));out.put("flow_columns","timestamp_ms,buy,sell,block,base,count,partial").put("flow",flow).put("large_threshold",number(v.largeThreshold)).put("flow_next_return",number(v.flowNextReturn));
            JSONArray links=new JSONArray();for(Map.Entry<String,CrossMarket.Edge> x:v.cross.entrySet()){CrossMarket.Edge r=x.getValue();links.put(new JSONObject().put("market",x.getKey()).put("zero",number(r.zero)).put("best",number(r.best)).put("lag",r.lag));}out.put("cross_market",links);
            JSONObject fl=new JSONObject();for(Map.Entry<String,Double> x:v.flowLinks.entrySet())fl.put(x.getKey(),number(x.getValue()));out.put("cross_flow",fl).put("cross_flow_at",v.flowAt);
            JSONArray frames=new JSONArray();for(MarketContext.Frame r:v.frames)frames.put(new JSONObject().put("minutes",r.minutes).put("count",r.count).put("high",number(r.high)).put("low",number(r.low)).put("rms",number(r.rms)).put("change",number(r.change)));out.put("frames",frames);
            if(v.retest!=null){MarketContext.Retest r=v.retest;out.put("retest",new JSONObject().put("state",r.state).put("direction",r.direction).put("age",r.age).put("level",number(r.level)).put("tolerance",number(r.tolerance)).put("trigger",r.trigger));}
            if(v.liquidations!=null){Liquidations.Result r=v.liquidations;out.put("liquidations",new JSONObject().put("longs",number(r.longs)).put("shorts",number(r.shorts)).put("count",r.count).put("partial",r.partial));}
            out.put("derivatives",derivatives(v.derivatives));
            if(v.levelStudy!=null){LevelStudy x=v.levelStudy;out.put("level_study",new JSONObject().put("support_n",x.supportN).put("support_break",x.supportBreak).put("support_bounce",x.supportBounce).put("resistance_n",x.resistanceN).put("resistance_break",x.resistanceBreak).put("resistance_bounce",x.resistanceBounce));}
            if(v.priceActivity!=null){PriceActivity.Result x=v.priceActivity;out.put("price_activity",new JSONObject().put("prices",numbers(x.prices)).put("rms",numbers(x.rms)).put("mean",numbers(x.mean)).put("count",new JSONArray(x.count)).put("vwap_typical",number(x.vwapTypical)).put("observations",x.observations));}
            if(v.scalp!=null&&v.scalp.structure!=null){ScalpStructure.Result x=v.scalp.structure;JSONArray events=new JSONArray();for(ScalpStructure.Event event:x.events)events.put(new JSONObject().put("at",event.at).put("price",number(event.price)).put("label",event.label).put("direction",event.direction));out.put("scalp_structure",new JSONObject().put("events",events).put("from",x.from).put("to",x.to).put("low",number(x.low)).put("high",number(x.high)));}
            if(graph!=null){JSONArray edges=new JSONArray();for(ResearchGraph.Link link:graph.links)edges.put(new JSONObject().put("from",link.from).put("to",link.to).put("relation",link.relation.name()).put("state",link.state).put("source_at_ms",link.at));out.put("evidence_graph",edges);}
            out.put("forecast_journal_summary",v.score).put("scalp_journal_summary",v.scalpScore);
        return out.toString(2);
    }
}
