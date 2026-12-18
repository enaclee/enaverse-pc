package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Bounded strict-local-as-of replay of actual legacy model families on a fixed default catalog.
 * Not an exact replay of dynamic instrument registry, quote gates, execution or historical publication. */
public final class MultiMarketStudy {
    private MultiMarketStudy(){}
    public static final String VERSION="multi-market-development-v4";
    public static final int MAX_MINUTES=4320,MAX_ORIGINS=32,DELAY=30000,EMBARGO=5;
    public static final class Dataset {
        public final String selected;public final long start,end,frozen,trainEnd,validationEnd;
        public final Map<String,Market> catalog;
        private final Map<String,NavigableMap<Long,ResearchDataset.Row>> rows;
        public Dataset(String selected,long start,long end,long frozen,Map<String,? extends Collection<ResearchDataset.Row>> input){
            if(start<=0||end<=start||start%MIN!=0||end%MIN!=0||end-start<1440*MIN||end-start>MAX_MINUTES*MIN||frozen<end)throw new IllegalArgumentException("Invalid multi-market bounds");
            this.selected=selected;this.start=start;this.end=end;this.frozen=frozen;
            long minutes=(end-start)/MIN;trainEnd=start+minutes*3/5*MIN;validationEnd=start+minutes*4/5*MIN;
            Map<String,Market> cat=new LinkedHashMap<>();Map<String,NavigableMap<Long,ResearchDataset.Row>> copy=new LinkedHashMap<>();
            for(Market m:Market.defaults()){
                cat.put(m.id,m);Collection<ResearchDataset.Row> source=input.get(m.id);if(source==null||source.size()>MAX_MINUTES)throw new IllegalArgumentException("Missing fixed catalog entry");
                TreeMap<Long,ResearchDataset.Row> r=new TreeMap<>();
                for(ResearchDataset.Row row:source){long t=row.bar.t;if(t<start||t>=end||row.received>frozen||row.available>frozen||row.conflict>frozen||r.put(t,row)!=null)throw new IllegalArgumentException("Invalid multi-market row");}
                copy.put(m.id,Collections.unmodifiableNavigableMap(r));
            }
            if(!cat.containsKey(selected)||!cat.keySet().equals(input.keySet()))throw new IllegalArgumentException("Unsupported fixed catalog");
            catalog=Collections.unmodifiableMap(cat);rows=Collections.unmodifiableMap(copy);
        }
        public Collection<ResearchDataset.Row> rows(String id){return rows.get(id).values();}
        public boolean origin(long o){return o%MIN==0&&o>=trainEnd+EMBARGO*MIN&&o<=validationEnd-5*MIN;}
        public Map<String,NavigableMap<Long,Market.Bar>> asOf(long o){
            if(!origin(o))throw new IllegalArgumentException("Only outer VALIDATION decisions");
            Map<String,NavigableMap<Long,Market.Bar>> out=new LinkedHashMap<>();
            for(String id:catalog.keySet()){
                cancel();TreeMap<Long,Market.Bar> map=new TreeMap<>();
                for(ResearchDataset.Row r:rows.get(id).headMap(o,false).values())if(eligible(r,o+DELAY))map.put(r.bar.t,r.bar);
                out.put(id,Collections.unmodifiableNavigableMap(map));
            }return Collections.unmodifiableMap(out);
        }
        ReplayWindow regimeFrame(long o){
            if(!origin(o))throw new IllegalArgumentException("Only outer VALIDATION decisions");
            ReplayWindow.Builder b=new ReplayWindow.Builder(selected,o+DELAY,RegimeDetector.LOOKBACK);
            for(ResearchDataset.Row r:rows.get(selected).subMap(b.start(),true,b.end(),false).values())if(r.conflict==0)b.add(new ReplayWindow.Observation(r.bar,r.source,r.received,r.available),0);
            return b.finish();
        }
        ResearchDataset.Row target(long o,int h){
            if(!origin(o)||h<1||h>5)throw new IllegalArgumentException("Outside outer validation");
            ResearchDataset.Row r=rows.get(selected).get(o+(h-1)*MIN);
            return eligible(r,frozen)?r:null;
        }
    }
    private static void cancel(){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Multi-market replay interrupted");}
    private static boolean eligible(ResearchDataset.Row r,long at){return r!=null&&r.conflict==0&&r.quality(at)==ReplayWindow.Quality.ELIGIBLE;}
    private static double log(double x,double anchor){return (Math.log(x)-Math.log(anchor))*10000;}
    private static Object avg(double x,int n){return n==0?JSONObject.NULL:x/n;}
    private static final String[] NAMES={"forecast-legacy","cscalp-knn-v1-own","cscalp-knn-v1-peer"};
    private static final class Loss{
        int issued,n,covered,up,down,hitUp,hitDown,flat,abstain;double abs,sq,base,bias,width,interval;double[] pin=new double[3];
        final ValidationStatistics evidence=new ValidationStatistics();
        void add(long o,double y,double lo,double mid,double hi){
            evidence.add(o,y,mid);
            double e=mid-y;n++;abs+=Math.abs(e);sq+=e*e;base+=Math.abs(y);bias+=e;width+=hi-lo;
            if(y>=lo&&y<=hi)covered++;interval+=hi-lo+10*Math.max(0,lo-y)+10*Math.max(0,y-hi);
            double[] v={lo,mid,hi},q={.1,.5,.9};for(int i=0;i<3;i++){double r=y-v[i];pin[i]+=r>=0?q[i]*r:(q[i]-1)*r;}
            if(y>0){up++;if(mid>0)hitUp++;}else if(y<0){down++;if(mid<0)hitDown++;}else flat++;if(y!=0&&mid==0)abstain++;
        }
        JSONObject json(int scheduled)throws JSONException{
            JSONArray p=new JSONArray();for(double x:pin)p.put(avg(x,n));
            return new JSONObject().put("evidence",evidence.json(scheduled,issued,15)).put("issued",issued).put("n",n).put("mae",avg(abs,n)).put("baseline_mae",avg(base,n)).put("rmse",n==0?JSONObject.NULL:Math.sqrt(sq/n))
                .put("bias",avg(bias,n)).put("skill",base>0?1-abs/base:JSONObject.NULL).put("pinball",p).put("coverage",avg(covered,n)).put("width",avg(width,n)).put("interval_score",avg(interval,n))
                .put("balanced_direction",up>0&&down>0?.5*(hitUp/(double)up+hitDown/(double)down):JSONObject.NULL)
                .put("actual_up",up).put("actual_down",down).put("actual_flat",flat).put("correct_up",hitUp).put("correct_down",hitDown).put("abstain",abstain);
        }
    }
    private static final class Path{
        final String state;final double[] lo,mid,hi;
        Path(String state,double[] lo,double[] mid,double[] hi){this.state=state;this.lo=lo;this.mid=mid;this.hi=hi;}
        boolean valid(long origin,long now,double anchor){return lo!=null&&PredictionGate.valid(origin,now,anchor,lo,mid,hi);}
    }
    private static Path scalp(NavigableMap<Long,Market.Bar> own,NavigableMap<Long,Market.Bar> peer,long o,boolean requirePeer,HistoricalSampleGate gate){
        if(requirePeer&&!Double.isFinite(CrossMarket.ret(peer,o-MIN,3)))return new Path("PEER_UNAVAILABLE",null,null,null);
        ScalpStudy.Result r=ScalpStudy.compute(own,peer,o+DELAY,gate);
        boolean ok=r.available()&&r.passed&&r.origin==o&&r.peer==requirePeer;
        return new Path(r.state,ok?r.low:null,ok?r.median:null,ok?r.high:null);
    }
    private static Loss[][] losses(){Loss[][] a=new Loss[3][5];for(int i=0;i<3;i++)for(int h=0;h<5;h++)a[i][h]=new Loss();return a;}
    private static JSONObject json(Loss[][] a,int scheduled)throws JSONException{JSONObject out=new JSONObject();for(int i=0;i<3;i++){JSONArray h=new JSONArray();for(Loss m:a[i])h.put(m.json(scheduled));out.put(NAMES[i],h);}return out;}
    public static JSONObject evaluate(Dataset ds,String datasetHash)throws JSONException{
        if(datasetHash==null||!datasetHash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Dataset identity");
        long step=5*MIN*Math.max(1,(ds.validationEnd-ds.trainEnd+MAX_ORIGINS*5*MIN-1)/(MAX_ORIGINS*5*MIN));
        long first=ds.trainEnd+(step-ds.trainEnd%step)%step;
        Loss[][] separate=losses(),common=losses();Map<String,Loss[][]> regimes=new TreeMap<>();Map<String,Integer> regimeSlots=new TreeMap<>();JSONArray slots=new JSONArray();int scheduled=0;
        Market selected=ds.catalog.get(ds.selected);String peer=Engine.researchPeer(selected);
        for(long o=first;o<ds.validationEnd;o+=step){
            cancel();if(!ds.origin(o))continue;scheduled++;
            JSONObject slot=new JSONObject().put("origin",o);
            Map<String,NavigableMap<Long,Market.Bar>> hist=ds.asOf(o);NavigableMap<Long,Market.Bar> own=hist.get(ds.selected);
            ModelInputIdentity identity=ModelInputIdentity.capture(ds.catalog,hist,o+DELAY);
            slot.put("input_sha",identity.sha256).put("input_rows",identity.rows);
            if(!own.containsKey(o-MIN)){slot.put("state","ANCHOR_UNAVAILABLE");slots.put(slot);continue;}
            double anchor=own.get(o-MIN).c;
            // Descriptive raw state from the canonical L05 detector, not simulated confirmation history.
            RegimeDetector.Observation regime=RegimeDetector.observe(ds.regimeFrame(o),Double.NaN,false);
            String state=regime.readings.get(1).raw.name();slot.put("regime_m15_raw",state);
            Loss[][] group=regimes.computeIfAbsent(state,k->losses());regimeSlots.merge(state,1,Integer::sum);
            Path[] p=new Path[3];
            Map<String,Integer> fw=new LinkedHashMap<>();for(String id:ds.catalog.keySet())fw.put(id,4);
            Map<String,Integer> sw=new LinkedHashMap<>();sw.put(ds.selected,21);
            Map<String,Integer> pw=new LinkedHashMap<>(sw);if(ds.catalog.containsKey(peer)&&!ds.selected.equals(peer))pw.put(peer,4);
            HistoricalSampleGate[] gates={new HistoricalSampleGate(ds.selected,fw,ds.rows,hist,o+DELAY,DELAY),new HistoricalSampleGate(ds.selected,sw,ds.rows,hist,o+DELAY,DELAY),new HistoricalSampleGate(ds.selected,pw,ds.rows,hist,o+DELAY,DELAY)};
            if(selected.target){Forecast.Result r=Forecast.compute(ds.catalog,hist,selected,o+DELAY,Structure.analyze(Structure.tail(own,600)),new FeatureCache(ds.catalog,hist),gates[0]);
                boolean ok=r.available()&&r.origin==o;p[0]=new Path(r.state,ok?r.low:null,ok?r.median:null,ok?r.high:null);}
            else p[0]=new Path("NOT_FORECAST_TARGET",null,null,null);
            p[1]=scalp(own,new TreeMap<>(),o,false,gates[1]);
            p[2]=scalp(own,hist.getOrDefault(peer,Collections.emptyNavigableMap()),o,true,gates[2]);
            boolean[] valid=new boolean[3];boolean all=true;JSONArray candidates=new JSONArray();
            for(int i=0;i<3;i++){
                valid[i]=p[i].valid(o,o+DELAY,anchor);all&=valid[i];JSONObject c=new JSONObject().put("model",NAMES[i]).put("state",p[i].state).put("issued",valid[i]).put("historical_feature_rejections",gates[i].featureRejected).put("historical_label_rejections",gates[i].labelRejected).put("historical_fit_rejections",gates[i].fitRejected);
                if(valid[i]){for(int h=0;h<5;h++){separate[i][h].issued++;group[i][h].issued++;}c.put("output_sha",ModelInputIdentity.output(anchor,p[i].lo,p[i].mid,p[i].hi));}
                candidates.put(c);
            }
            if(all)for(Loss[] family:common)for(Loss h:family)h.issued++;
            slot.put("state","EVALUATED").put("anchor",anchor).put("candidates",candidates);JSONArray targets=new JSONArray();
            for(int h=1;h<=5;h++){
                ResearchDataset.Row r=ds.target(o,h);JSONObject target=new JSONObject().put("h",h);
                double actual=r==null?Double.NaN:log(r.bar.c,anchor);
                if(r==null)target.put("state","TARGET_UNAVAILABLE");
                else target.put("state","OBSERVED").put("actual",actual).put("available",r.available);
                // The path was issued at the origin. Outcome availability gates scoring only.
                JSONArray predictions=new JSONArray();
                for(int i=0;i<3;i++){
                    if(!valid[i]){predictions.put(JSONObject.NULL);continue;}
                    double lo=log(p[i].lo[h-1],anchor),mid=log(p[i].mid[h-1],anchor),hi=log(p[i].hi[h-1],anchor);
                    predictions.put(new JSONArray().put(lo).put(mid).put(hi));
                    if(r==null)continue;
                    separate[i][h-1].add(o,actual,lo,mid,hi);group[i][h-1].add(o,actual,lo,mid,hi);
                    if(all)common[i][h-1].add(o,actual,lo,mid,hi);
                }target.put("predictions",predictions);targets.put(target);
            }slot.put("targets",targets);slots.put(slot);
        }
        JSONObject byRegime=new JSONObject();for(Map.Entry<String,Loss[][]> e:regimes.entrySet())byRegime.put(e.getKey(),json(e.getValue(),regimeSlots.get(e.getKey())));
        return new JSONObject().put("version",VERSION).put("dataset_sha",datasetHash).put("selected",ds.selected).put("peer",peer).put("start",ds.start).put("end",ds.end).put("frozen",ds.frozen)
            .put("scheduled",scheduled).put("stride_minutes",step/MIN).put("delay_ms",DELAY).put("slots",slots).put("paired_persistence",json(separate,scheduled)).put("common_three_models",json(common,scheduled)).put("by_m15_raw_state",byRegime)
            .put("limits","Fixed default catalog, strict local available_at at outer decision and retrospective conflict quarantine; inner historical feature parity gate rejects late outer-visible rows in relevant windows, all 5 labels must be known at fit cutoff; not exact dynamic live registry or full live execution parity. Bounded development VALIDATION only; no TEST read, no significance, no promotion. No quote gates or execution.");
    }
    public static String report(JSONObject result)throws JSONException{
        StringBuilder s=new StringBuilder("MULTI_MARKET_REPLAY · ").append(result.getString("selected")).append(" · ").append(result.getString("version")).append("\n").append(result.getString("dataset_sha")).append("\nОкон ").append(result.getInt("scheduled")).append(" · шаг ").append(result.getLong("stride_minutes")).append(" мин");
        JSONObject m=result.getJSONObject("paired_persistence");for(String name:NAMES){s.append("\n\n").append(name);JSONArray a=m.getJSONArray(name);
            for(int i=0;i<5;i++){JSONObject x=a.getJSONObject(i);s.append("\n+").append(i+1).append("м: выдано ").append(x.getInt("issued")).append(", оценено ").append(x.getInt("n")).append(" · MAE ").append(x.get("mae")).append(" / база ").append(x.get("baseline_mae")).append(" · skill ").append(x.get("skill"));}}
        s.append("\nСтатус статистической проверки: INSUFFICIENT_EVIDENCE (не более 32 окон; минимум 100).\nОбщий набор трёх моделей (+5м): ").append(result.getJSONObject("common_three_models").getJSONArray(NAMES[0]).getJSONObject(4).getInt("n"));
        return s.append("\n\n").append(result.getString("limits")).toString();
    }
}
