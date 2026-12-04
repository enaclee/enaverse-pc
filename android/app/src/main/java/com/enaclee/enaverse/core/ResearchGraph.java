package com.enaclee.enaverse.core;
import java.util.*;
/** Bounded semantic evidence graph for the active research request. No inferred trades or weight changes. */
public final class ResearchGraph {
    public enum Relation { FIXED_PEER, HISTORICAL_SCREEN, FLOW_SCREEN, LAG_HYPOTHESIS, PROSPECTIVE_EVIDENCE, NEEDS_RETEST }
    public static final class Link {
        public final String from,to,state;public final Relation relation;public final long at;
        Link(String from,String to,Relation relation,String state,long at){this.from=from;this.to=to;this.relation=relation;this.state=state;this.at=at;}
    }
    public final List<Link> links;public final int nodes,retests;
    private ResearchGraph(List<Link> data){links=Collections.unmodifiableList(new ArrayList<>(data));Set<String> ids=new HashSet<>();int n=0;for(Link e:data){ids.add(e.from);ids.add(e.to);if(e.relation==Relation.NEEDS_RETEST)n++;}nodes=ids.size();retests=n;}
    public static ResearchGraph build(String id,String peer,long at,ScalpStudy.Result scalp,FlowResearch.Result micro,LeadLagStudy.Result lag,List<ResearchExperience.Evidence> experience){
        String source="market:"+id,related="market:"+peer;List<Link> data=new ArrayList<>();
        data.add(new Link(source,related,Relation.FIXED_PEER,"CONFIGURED",at));
        if(scalp!=null)data.add(new Link(source,"model:cscalp:"+(scalp.peer?"peer":"own"),Relation.HISTORICAL_SCREEN,scalp.state,scalp.origin));
        if(micro!=null)data.add(new Link(source,"model:flow-v1",Relation.FLOW_SCREEN,micro.passed?"HISTORICAL_SCREEN_PASSED":"NOT_CONFIRMED",at));
        if(lag!=null)data.add(new Link(source,related,Relation.LAG_HYPOTHESIS,lag.state,lag.end));
        for(ResearchExperience.Evidence e:experience){String model="model:cscalp:"+(e.model.endsWith("peer")?"peer":"own");String horizon=model+":h"+e.h+":"+ (e.build==null?"unknown":e.build);
            data.add(new Link(source,horizon,Relation.PROSPECTIVE_EVIDENCE,e.state,at));
            if("DEGRADATION_WATCH".equals(e.state))data.add(new Link(horizon,model,Relation.NEEDS_RETEST,"RECENT_WINDOW_DEGRADED",at));
        }
        return new ResearchGraph(data);
    }
    /** Persistent typed L09 lineage. Candidate fits are research artifacts, never live models. */
    public enum Kind{FEATURE,HYPOTHESIS,EXPERIMENT,EVIDENCE,MODEL,FORECAST,OUTCOME}
    private static void node(org.json.JSONArray a,String id,Kind kind,String state,long at)throws org.json.JSONException{
        a.put(new org.json.JSONObject().put("id",id).put("kind",kind.name()).put("state",state).put("at",at));
    }
    private static void edge(org.json.JSONArray a,String from,String to,String relation)throws org.json.JSONException{
        a.put(new org.json.JSONObject().put("from",from).put("to",to).put("relation",relation));
    }
    public static org.json.JSONObject hypothesisRegistry(String job,String parent,org.json.JSONObject output,long at)throws org.json.JSONException{
        org.json.JSONArray nodes=new org.json.JSONArray(),edges=new org.json.JSONArray(),retests=new org.json.JSONArray();String experiment="experiment:"+job;
        node(nodes,experiment,Kind.EXPERIMENT,"COMPLETED",at);if(parent!=null&&!parent.isEmpty())edge(edges,experiment,"experiment:"+parent,"RETEST_OF");
        Set<String> seen=new HashSet<>();org.json.JSONObject results=output.getJSONObject("results");org.json.JSONArray artifacts=output.getJSONArray("artifacts");
        CandidateGenerator.Template[] ts=CandidateGenerator.Template.values();
        for(int i=0;i<ts.length;i++){
            CandidateGenerator.Template t=ts[i];String feature="feature:"+t.feature,hypothesis="hypothesis:"+t.id(),evidence="evidence:"+job+":"+t.id();
            org.json.JSONObject r=results.getJSONObject(t.id()),a=artifacts.getJSONObject(i);String state=r.getString("state");
            if(seen.add(feature))node(nodes,feature,Kind.FEATURE,"REGISTERED",at);
            node(nodes,hypothesis,Kind.HYPOTHESIS,state,at);node(nodes,evidence,Kind.EVIDENCE,state,at);
            edge(edges,feature,hypothesis,"REQUIRED_FEATURE");edge(edges,hypothesis,experiment,"EVALUATED_IN");edge(edges,experiment,evidence,"PRODUCED");
            if("FIT".equals(a.getJSONObject("payload").getString("state"))){
                String model="model:"+a.getString("sha256");node(nodes,model,Kind.MODEL,"RESEARCH_ARTIFACT_ONLY",at);edge(edges,evidence,model,"EVALUATES");
                if(r.getInt("issued")>0){
                    String forecast="forecast:"+job+":"+t.id();node(nodes,forecast,Kind.FORECAST,"HISTORICAL_RESEARCH_GROUP",at);
                    nodes.getJSONObject(nodes.length()-1).put("slot_reference","slots[].decisions[id="+t.id()+"]").put("n",r.getInt("issued"));edge(edges,model,forecast,"ISSUED_RESEARCH");
                    if(r.getInt("scored")>0){String outcome="outcome:"+job+":"+t.id();node(nodes,outcome,Kind.OUTCOME,"HISTORICAL_OBSERVED_GROUP",at);
                        nodes.getJSONObject(nodes.length()-1).put("slot_reference","slots[].state=SCORED, matching issued template").put("n",r.getInt("scored"));edge(edges,forecast,outcome,"OBSERVED");edge(edges,outcome,evidence,"SCORED_IN");}
                }
            }
            if("NEEDS_RETEST".equals(state)&& (parent==null||parent.isEmpty())){retests.put(t.id());edge(edges,evidence,hypothesis,"NEEDS_RETEST");}
            else if("NOT_REPLICATED".equals(state)||"TRAIN_SIGN_NOT_SUPPORTED".equals(state))edge(edges,evidence,hypothesis,"COUNTEREVIDENCE");
        }
        // Actual forecast/outcome nodes are not fabricated for historical candidate fits.
        return new org.json.JSONObject().put("version","typed-hypothesis-graph-v1").put("nodes",nodes).put("edges",edges).put("needs_retest",retests).put("forecast_outcome_scope","Historical research forecast/outcome groups reference actual slots; no live forecasts issued");
    }
    public String report(){StringBuilder s=new StringBuilder("Граф доказательств: ").append(nodes).append(" узлов, ").append(links.size()).append(" связей, ").append(retests).append(" повторных проверок");for(Link e:links)if(e.relation==Relation.NEEDS_RETEST)s.append("\nПовторная проверка: ").append(e.from).append(" · ").append(e.state);return s.toString();}
}
