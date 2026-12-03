package com.enaclee.enaverse.core;
import com.enaclee.enaverse.data.*;
import java.util.*;
import java.util.function.Supplier;
import org.json.*;
/** One request's local capability scope. Read access is default; writes require separate UI confirmation. */
public final class AssistantRuntime implements AssistantLoop.Tools {
    private final AssistantGitHub github;private final Supplier<Engine> engine;private final AssistantMemory memory;private final String profile,market;
    private AssistantGitHub.Catalog catalog;private final Map<String,AssistantGitHub.Source> cache=new LinkedHashMap<>();
    private AssistantGitHub.Source proposalSource;private SourcePatch proposal;
    public AssistantRuntime(AssistantGitHub g,Supplier<Engine> e,AssistantMemory m,String p,String market){github=g;engine=e;memory=m;profile=p;this.market=market;}
    public AssistantGitHub.Source proposalSource(){return proposalSource;} public SourcePatch proposal(){return proposal;}
    private static JSONObject arg(String type,String desc)throws JSONException{return new JSONObject().put("type",type).put("description",desc);}
    private static JSONObject tool(String name,String description,String... fields)throws JSONException{
        JSONObject props=new JSONObject();JSONArray required=new JSONArray();for(int i=0;i<fields.length;i+=3){props.put(fields[i],arg(fields[i+1],fields[i+2]));required.put(fields[i]);}
        return new JSONObject().put("type","function").put("name",name).put("description",description).put("strict",true).put("parameters",new JSONObject().put("type","object").put("properties",props).put("required",required).put("additionalProperties",false));
    }
    @Override public JSONArray definitions()throws JSONException{
        JSONArray list=new JSONArray()
            .put(tool("list_files","List public readable project files at one pinned GitHub commit; include directory names in paths."))
            .put(tool("read_file","Read exact public source/document lines from the pinned commit. Use list_files first for paths.","path","string","Exact repository path","start","integer","First line, 1-based","count","integer","1 to 250 lines"))
            .put(tool("search_code","Literal case-insensitive search in a single named file; repeat with other paths as needed.","path","string","Exact repository path","query","string","Literal substring, not regex"))
            .put(tool("list_markets","List available market IDs and current quote freshness."))
            .put(tool("get_market_data","Fresh read of latest available in-memory quote and closed M1 bars; not a new network subscription.","market","string","Market ID or empty for selected"))
            .put(tool("get_regime","Read last observed multi-scale regime for currently observed market; stale or missing explicit; no forecast or probability.","market","string","Active market ID or empty for selected"))
            .put(tool("get_features","Compute a bounded fresh descriptive/candidate feature snapshot with unit, formula, quality, availability, sample count and hash; never a validated signal.","market","string","Active market ID or empty for selected"))
            .put(tool("get_calculations","Read existing calculated snapshot for a market; includes forecasts, CScalp, profiles, flow, evidence graph and timestamps.","market","string","Market ID or empty for selected"))
            .put(tool("list_archived_markets","Read stored historical instrument IDs including retired contracts, without subscribing.","after","string","Empty for first page; otherwise previous next_after","limit","integer","1 to 100"))
            .put(tool("query_database","Read bounded historical SQLite rows; fixed public tables only, no arbitrary SQL.","market","string","Active or archived market ID or empty for selected","table","string","bars, bar_lineage, bar_conflicts, flow_minutes, forecast_points, scalp_points, forecast_outcomes or scalp_outcomes (observed timing only; missing metadata is unknown)","before_ms","integer","0 means latest; otherwise use next_before_ms from previous page","after_h","integer","0 for first page or non-forecast tables; use next_after_h for forecast pagination","limit","integer","1 to 200 rows"))
            .put(tool("replay_m1","Read a historical observed-data M1 frame at an exact past UTC decision time; no live forecasts, no simulated book, no future rows. Coverage diagnostics are retrospective.","market","string","Active or archived market ID or empty for selected","decision_ms","integer","Historical UTC epoch milliseconds, not a candle open timestamp","minutes","integer","1 to 180 minutes for actual eligible rows"))
            .put(tool("inspect_agents","Get current agent counters, task failures, data quality and native diagnostics."))
            .put(tool("get_system_health","Get fresh engine overview and JVM memory and native status; no personal device identifiers."))
            .put(tool("search_memory","Find relevant local notes and past conversations for the current authenticated profile only.","query","string","Search terms"))
            .put(tool("check_build","Get recent public GitHub Actions run status for the development branch; does not execute builds."))
            .put(tool("propose_patch","Stage ONE exact replacement in a previously read editable Java/C++ file for user review. No writes or automatic merge.","path","string","Exact path","old","string","Unique exact existing fragment","new","string","Replacement text","summary","string","Short change explanation"));
        return new JSONArray().put(new JSONObject().put("type","namespace").put("name","enaverse").put("description","Local read-only technical tools and a review-only patch proposal").put("tools",list));
    }
    private static JSONObject ok()throws JSONException{return new JSONObject().put("ok",true);}
    private static String str(JSONObject a,String k,int max)throws JSONException{Object v=a.get(k);if(!(v instanceof String)||((String)v).length()>max)throw new IllegalArgumentException("Invalid string "+k);return (String)v;}
    private static int bounded(JSONObject a,String k,int min,int max)throws JSONException{Object v=a.get(k);if(!(v instanceof Number))throw new IllegalArgumentException("Invalid integer");double d=((Number)v).doubleValue();if(!Double.isFinite(d)||d!=Math.rint(d)||d<min||d>max)throw new IllegalArgumentException("Out of range");return (int)d;}
    private String id(JSONObject a)throws Exception{String v=str(a,"market",64);if(v.isEmpty())v=market;for(Market m:needEngine().markets())if(m.id.equals(v))return v;throw new IllegalArgumentException("Unknown market");}
    private String historicalId(JSONObject a)throws JSONException{String v=str(a,"market",64);if(v.isEmpty())v=market;if(!v.matches("(spot|linear):[A-Z0-9-]{2,45}"))throw new IllegalArgumentException("Invalid market ID");return v;}
    private Engine needEngine(){Engine e=engine.get();if(e==null)throw new IllegalStateException("Engine stopped");return e;}
    private AssistantGitHub.Catalog catalog()throws Exception{if(catalog==null)catalog=github.publicInventory();return catalog;}
    private AssistantGitHub.Source read(String path)throws Exception{AssistantGitHub.Source s=cache.get(path);if(s==null){if(cache.size()>=8)throw new IllegalStateException("Source read budget");s=github.readPublic(catalog(),path);cache.put(path,s);}return s;}
    @Override public String execute(String namespace,String name,JSONObject a)throws Exception{
        if(!namespace.isEmpty()&&!"enaverse".equals(namespace))throw new SecurityException("Unknown namespace");
        if(name.startsWith("enaverse."))name=name.substring(9);
        JSONObject out=ok();long now=System.currentTimeMillis();
        switch(name){
            case "list_files":{AssistantGitHub.Catalog c=catalog();out.put("commit",c.commit).put("paths",new JSONArray(c.paths)).put("scope","public readable source and documentation, not device files");break;}
            case "read_file":{AssistantGitHub.Source s=read(str(a,"path",300));int start=bounded(a,"start",1,100000),count=bounded(a,"count",1,250);String[] lines=s.text.split("\n",-1);if(start>lines.length)throw new IllegalArgumentException("Line outside file");StringBuilder b=new StringBuilder();int end=start-1;for(int i=start-1;i<lines.length&&i<start-1+count;i++){String line=(i+1)+": "+lines[i]+"\n";if(b.length()+line.length()>35000)break;b.append(line);end=i+1;}if(end<start)throw new IllegalArgumentException("Line exceeds read limit");out.put("commit",s.commit).put("path",s.path).put("start",start).put("end",end).put("total_lines",lines.length).put("next_line",end<lines.length?end+1:JSONObject.NULL).put("text",b.toString());break;}
            case "search_code":{AssistantGitHub.Source s=read(str(a,"path",300));String q=str(a,"query",120).toLowerCase(Locale.ROOT);if(q.trim().isEmpty())throw new IllegalArgumentException("Empty search");JSONArray matches=new JSONArray();String[] lines=s.text.split("\n",-1);int hits=0;for(int i=0;i<lines.length;i++)if(lines[i].toLowerCase(Locale.ROOT).contains(q)){hits++;if(matches.length()<40)matches.put(new JSONObject().put("line",i+1).put("text",lines[i].substring(0,Math.min(500,lines[i].length()))));}out.put("path",s.path).put("commit",s.commit).put("matches",matches).put("total_matches",hits);break;}
            case "list_markets":{Engine e=needEngine();JSONArray markets=new JSONArray();for(Market m:e.markets()){InstrumentRegistry.View spec=e.instrument(m.id);markets.put(new JSONObject().put("id",m.id).put("asset",m.asset).put("fresh_quote",e.quote(m.id,now)!=null).put("instrument_status",spec==null||spec.spec==null?JSONObject.NULL:spec.spec.status).put("instrument_fetch",spec==null?JSONObject.NULL:spec.fetch.name()).put("instrument_status_fresh",spec!=null&&spec.spec!=null&&spec.fetch==InstrumentRegistry.Fetch.FOUND&&spec.spec.fresh(now,android.os.SystemClock.elapsedRealtime())));}out.put("markets",markets).put("captured_at_ms",now);break;}
            case "get_market_data":{String id=id(a);JSONObject full=new JSONObject(AssistantContext.capture(needEngine(),id,now));for(String key:Arrays.asList("market","captured_at_ms","quote","m1_closed","m1_ohlcv_columns","bars_fresh","subscription","error","rest","derivatives","state","feed_health","feed_health_scope","instrument"))if(full.has(key))out.put(key,full.get(key));break;}
            case "get_regime":out.put("regime",needEngine().regimeState(id(a),now));break;
            case "get_features":out.put("feature_frame",needEngine().features(id(a)).json());break;
            case "get_calculations":{JSONObject full=new JSONObject(AssistantContext.capture(needEngine(),id(a),now));full.remove("diagnostics");full.remove("overview");out.put("snapshot",full);break;}
            case "list_archived_markets":out.put("archive",needEngine().archivedMarkets(str(a,"after",64),bounded(a,"limit",1,100)));break;
            case "query_database":{String id=historicalId(a),table=str(a,"table",32);Object v=a.get("before_ms");if(!(v instanceof Number)||((Number)v).doubleValue()!=Math.rint(((Number)v).doubleValue())||((Number)v).doubleValue()<0||((Number)v).doubleValue()>9007199254740991d)throw new IllegalArgumentException("Invalid time");out.put("data",needEngine().assistantRows(id,table,((Number)v).longValue(),bounded(a,"after_h",0,5),bounded(a,"limit",1,200)));break;}
            case "replay_m1":{String id=historicalId(a);Object v=a.get("decision_ms");if(!(v instanceof Number)||!Double.isFinite(((Number)v).doubleValue())||((Number)v).doubleValue()!=Math.rint(((Number)v).doubleValue())||((Number)v).doubleValue()<=0||((Number)v).doubleValue()>now)throw new IllegalArgumentException("Invalid historical decision");out.put("replay",needEngine().replayWindow(id,((Number)v).longValue(),bounded(a,"minutes",1,180)).json(true));break;}
            case "inspect_agents":out.put("diagnostics",needEngine().diagnostics(now,false)).put("captured_at_ms",now);break;
            case "get_system_health":{Runtime r=Runtime.getRuntime();out.put("overview",needEngine().overview(now)).put("java_heap_bytes",r.totalMemory()-r.freeMemory()).put("java_heap_max_bytes",r.maxMemory()).put("native",NativeKnn.report()).put("captured_at_ms",now);break;}
            case "search_memory":{String q=str(a,"query",600);String notes=memory.notesFor(q),history=memory.relevant(profile,q),recent=memory.history(profile);out.put("notes",notes.substring(0,Math.min(notes.length(),26000))).put("older_dialogue",history).put("recent_dialogue",recent.substring(Math.max(0,recent.length()-16000)));break;}
            case "check_build":out.put("builds",github.latestBuild());break;
            case "propose_patch":{if(proposal!=null)throw new IllegalStateException("Only one proposal per turn");String path=str(a,"path",300);if(!SourcePatch.allowed(path)||!cache.containsKey(path))throw new SecurityException("Read editable file first");AssistantGitHub.Source s=cache.get(path);SourcePatch p=SourcePatch.parse(s.text,new JSONObject().put("old",str(a,"old",12000)).put("new",str(a,"new",12000)).put("summary",str(a,"summary",800)).toString());proposalSource=s;proposal=p;out.put("state","STAGED_FOR_USER_REVIEW_ONLY").put("path",path).put("commit",s.commit).put("summary",p.summary);break;}
            default:throw new SecurityException("Unknown tool");
        }
        return out.toString();
    }
}
