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
        for(ResearchExperience.Evidence e:experience){String model="model:cscalp:"+(e.model.endsWith("peer")?"peer":"own");String horizon=model+":h"+e.h;
            data.add(new Link(source,horizon,Relation.PROSPECTIVE_EVIDENCE,e.state,at));
            if("DEGRADATION_WATCH".equals(e.state))data.add(new Link(horizon,model,Relation.NEEDS_RETEST,"RECENT_WINDOW_DEGRADED",at));
        }
        return new ResearchGraph(data);
    }
    public String report(){StringBuilder s=new StringBuilder("Граф доказательств: ").append(nodes).append(" узлов, ").append(links.size()).append(" связей, ").append(retests).append(" повторных проверок");for(Link e:links)if(e.relation==Relation.NEEDS_RETEST)s.append("\nПовторная проверка: ").append(e.from).append(" · ").append(e.state);return s.toString();}
}
