package com.enaclee.enaverse.core;
import org.json.*;
import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;
/** Independent deterministic check of stored slot accounting and numerical metrics.
 * Does not prove external availability, model skill, or authenticity of the underlying exchange data. */
public final class CohortAudit{
    private CohortAudit(){}
    private static final String[] GROUPS={"forecast-legacy","cscalp-knn-v1-own","cscalp-knn-v1-peer"};
    private static final class Sum{
        int issued,n,covered,up,down,flat,hitUp,hitDown,abstain;
        double abs,sq,baseline,bias,width,interval;final double[] pin=new double[3];
        void add(double y,double lo,double mid,double hi){
            double e=mid-y;n++;abs+=Math.abs(e);sq+=e*e;baseline+=Math.abs(y);bias+=e;width+=hi-lo;
            if(y>=lo&&y<=hi)covered++;interval+=hi-lo+10*Math.max(0,lo-y)+10*Math.max(0,y-hi);
            double[] v={lo,mid,hi},q={.1,.5,.9};
            for(int i=0;i<3;i++){double r=y-v[i];pin[i]+=r>=0?q[i]*r:(q[i]-1)*r;}
            if(y>0){up++;if(mid>0)hitUp++;}else if(y<0){down++;if(mid<0)hitDown++;}else flat++;if(y!=0&&mid==0)abstain++;
        }
    }
    private static final String[] PAIR_GROUPS={"cscalp-selected","cscalp-knn-v1-own","cscalp-knn-v1-peer"};
    private static final class Pair {
        int compared,scored,forecastBetter,cscalpBetter,tied,anchorMismatch,targetMismatch,lateInputs;
        double forecastAbs,cscalpAbs,persistenceAbs,forecastSq,cscalpSq,persistenceSq;
        final Set<Long> utcBlocks=new HashSet<>();
        void add(long origin,double actual,double forecast,double cscalp){
            double f=forecast-actual,c=cscalp-actual,p=-actual;
            double fe=Math.abs(f),ce=Math.abs(c);
            require(Double.isFinite(f*f)&&Double.isFinite(c*c)&&Double.isFinite(p*p),"paired loss");
            scored++;forecastAbs+=fe;cscalpAbs+=ce;persistenceAbs+=Math.abs(p);
            forecastSq+=f*f;cscalpSq+=c*c;persistenceSq+=p*p;
            if(fe<ce)forecastBetter++;else if(ce<fe)cscalpBetter++;else tied++;
            utcBlocks.add(origin/(3*60*MIN));
        }
        JSONObject json(int scheduled)throws JSONException{
            return new JSONObject().put("scheduled",scheduled).put("both_anchor_verified",compared).put("matched_scored",scored)
                .put("anchor_mismatch",anchorMismatch).put("target_mismatch",targetMismatch).put("late_inputs",lateInputs)
                .put("matched_coverage",scored/(double)scheduled).put("utc_3h_blocks",utcBlocks.size())
                .put("forecast_mae",nullable(avg(forecastAbs,scored))).put("cscalp_mae",nullable(avg(cscalpAbs,scored)))
                .put("persistence_mae",nullable(avg(persistenceAbs,scored))).put("cscalp_mae_improvement_vs_forecast",nullable(avg(forecastAbs-cscalpAbs,scored)))
                .put("forecast_rmse",nullable(Math.sqrt(avg(forecastSq,scored)))).put("cscalp_rmse",nullable(Math.sqrt(avg(cscalpSq,scored))))
                .put("persistence_rmse",nullable(Math.sqrt(avg(persistenceSq,scored))))
                .put("forecast_lower_loss",forecastBetter).put("cscalp_lower_loss",cscalpBetter).put("ties",tied);
        }
    }
    private static Object nullable(double x){return Double.isFinite(x)?x:JSONObject.NULL;}
    private static void match(JSONObject slot,long origin,long firstCalculation,Pair[][] pairs)throws JSONException{
        JSONObject forecast=slot.getJSONObject("FORECAST"),cscalp=slot.getJSONObject("CSCALP");
        if(!"CONFIRMED".equals(forecast.getString("state"))||!"CONFIRMED".equals(cscalp.getString("state")))return;
        boolean anchorMatches=Double.compare(forecast.getDouble("anchor"),cscalp.getDouble("anchor"))==0
            &&forecast.getLong("anchor_available")==cscalp.getLong("anchor_available");
        int selected="cscalp-knn-v1-own".equals(cscalp.getString("model"))?1:2;
        for(int i=0;i<5;i++){
            Pair overall=pairs[0][i],stratum=pairs[selected][i];overall.compared++;stratum.compared++;
            if(!anchorMatches){overall.anchorMismatch++;stratum.anchorMismatch++;continue;}
            if(firstCalculation<origin||forecast.getLong("anchor_available")>firstCalculation){overall.lateInputs++;stratum.lateInputs++;continue;}
            JSONObject f=forecast.getJSONArray("points").getJSONObject(i),c=cscalp.getJSONArray("points").getJSONObject(i);
            if(!"SCORED".equals(f.getString("state"))||!"SCORED".equals(c.getString("state")))continue;
            double y=f.getDouble("actual");
            if(Double.compare(y,c.getDouble("actual"))!=0||Double.compare(f.getDouble("target_price"),c.getDouble("target_price"))!=0
                    ||f.getLong("target_received")!=c.getLong("target_received")||f.getLong("target_available")!=c.getLong("target_available")){
                overall.targetMismatch++;stratum.targetMismatch++;continue;
            }
            double fMid=f.getDouble("median"),cMid=c.getDouble("median");
            overall.add(origin,y,fMid,cMid);stratum.add(origin,y,fMid,cMid);
        }
    }
    public static String pairedReport(JSONObject root)throws JSONException{
        JSONObject p=verify(root).getJSONObject("paired");
        StringBuilder text=new StringBuilder("L04 · Forecast и CScalp на одних и тех же свечах");
        JSONObject groups=p.getJSONObject("groups");
        for(String name:PAIR_GROUPS){
            JSONArray horizons=groups.getJSONArray(name);text.append("\n").append(name);
            for(int i=0;i<horizons.length();i++){
                JSONObject h=horizons.getJSONObject(i);
                text.append("\n+").append(i+1).append("м · ").append(h.getInt("matched_scored")).append("/")
                    .append(h.getInt("scheduled")).append(" совпавших исходов · MAE Forecast / CScalp / неизменная цена: ")
                    .append(display(h,"forecast_mae")).append(" / ").append(display(h,"cscalp_mae")).append(" / ").append(display(h,"persistence_mae"));
                int mismatched=h.getInt("anchor_mismatch")+h.getInt("target_mismatch")+h.getInt("late_inputs");
                if(mismatched>0)text.append(" · исключено из-за данных или времени: ").append(mismatched);
            }
        }
        return text.append("\nЛог. б.п. Сравнение описательное, только по общим подтверждённым исходам; не допуск в live.").toString();
    }
    private static String display(JSONObject row,String field)throws JSONException{
        return row.isNull(field)?"—":String.format(Locale.ROOT,"%.3f",row.getDouble(field));
    }
    private static void require(boolean ok,String why){if(!ok)throw new IllegalArgumentException("Cohort audit: "+why);}
    private static void number(Object actual,double expected,String field)throws JSONException{
        if(Double.isNaN(expected)){require(actual==JSONObject.NULL,field+" must be null");return;}
        require(actual instanceof Number,field+" missing");
        double value=((Number)actual).doubleValue();
        require(Double.isFinite(value)&&Math.abs(value-expected)<=1e-8*Math.max(1,Math.abs(expected)),field+" mismatch");
    }
    private static double avg(double sum,int n){return n==0?Double.NaN:sum/n;}
    public static JSONObject verify(JSONObject root)throws JSONException{
        require("actual-model-cohort-v1".equals(root.getString("version")),"version");
        ActualCohortPlan plan=new ActualCohortPlan(root.getString("market"),root.getString("build"),root.getString("protocol"),root.getLong("registered"),root.getLong("start"),root.getLong("end"));
        long cutoff=root.getLong("cutoff");
        require(root.getInt("schedule_slots")==plan.slots&&root.getLong("step_minutes")==plan.step/MIN&&cutoff==plan.end+ProspectiveEvaluation.GRACE&&root.getLong("sealed_at")>=cutoff,"schedule");
        JSONArray slots=root.getJSONArray("slots");require(slots.length()==plan.slots,"slot count");
        Sum[][] sums=new Sum[3][5];for(int i=0;i<3;i++)for(int h=0;h<5;h++)sums[i][h]=new Sum();
        Pair[][] pairs=new Pair[PAIR_GROUPS.length][5];for(Pair[] group:pairs)Arrays.setAll(group,i->new Pair());
        JSONObject states=new JSONObject();Map<String,Integer> counts=new TreeMap<>();
        for(int i=0;i<slots.length();i++){
            JSONObject slot=slots.getJSONObject(i);long o=slot.getLong("origin");require(o==plan.start+i*plan.step,"slot identity");
            long firstCalculation=Long.MAX_VALUE;
            for(String family:new String[]{"FORECAST","CSCALP"}){
                JSONObject f=slot.getJSONObject(family);String state=f.getString("state");JSONArray observations=f.getJSONArray("observations");
                require(Arrays.asList("UNOBSERVED","NO_CONFIRMED_PUBLICATION","PROVENANCE_INVALID","ANCHOR_UNVERIFIED","CONFIRMED").contains(state),"state");
                counts.merge(family+":"+state,1,Integer::sum);
                require(!"UNOBSERVED".equals(state)||observations.length()==0,"unobserved with events");
                boolean confirmed="CONFIRMED".equals(state),issued=confirmed||"ANCHOR_UNVERIFIED".equals(state);
                if(!issued){require(!f.has("points"),"unissued points");continue;}
                int group=Arrays.asList(GROUPS).indexOf(f.getString("model"));require(group>=0&&("FORECAST".equals(family)==(group==0)),"model family");
                long confirmedAt=0,createdAt=0,calculatedAt=0;
                for(int j=0;j<observations.length();j++){
                    JSONObject event=observations.getJSONObject(j);
                    if("PUBLISHED".equals(event.getString("status"))&&f.getString("model").equals(event.getString("model"))&&event.getLong("attempt_origin")==o){
                        long c=event.getLong("created"),k=event.getLong("confirmed");
                        if(c>=o&&event.getLong("calculation")<=c&&k>=c&&k<=o+30000){confirmedAt=k;createdAt=c;calculatedAt=event.getLong("calculation");}
                    }
                }
                require(confirmedAt>0,"publication clocks");
                for(Sum sum:sums[group])sum.issued++;
                if(!confirmed){require(!f.has("points"),"unverified anchor points");continue;}
                firstCalculation=Math.min(firstCalculation,calculatedAt);
                long anchorAvailable=f.getLong("anchor_available");
                require(Market.positive(f.getDouble("anchor"))&&anchorAvailable>=o&&anchorAvailable<=createdAt,"anchor");
                JSONArray points=f.getJSONArray("points");require(points.length()==5,"horizon count");
                for(int h=1;h<=5;h++){
                    JSONObject p=points.getJSONObject(h-1);double lo=p.getDouble("lo"),mid=p.getDouble("median"),hi=p.getDouble("hi");
                    require(p.getInt("h")==h&&Double.isFinite(lo)&&Double.isFinite(mid)&&Double.isFinite(hi)&&lo<=mid&&mid<=hi,"quantile");
                    String q=p.getString("state");require(Arrays.asList("SCORED","TARGET_MISSING","TARGET_UNVERIFIED").contains(q),"target state");
                    if(!"SCORED".equals(q)){require(!p.has("actual"),"unscored actual");continue;}
                    long received=p.getLong("target_received"),available=p.getLong("target_available");
                    require(received>=o+h*MIN&&received>confirmedAt&&available>=received&&available<=cutoff,"target clocks");
                    double price=p.getDouble("target_price"),y=p.getDouble("actual");
                    require(Market.positive(price)&&Double.isFinite(y),"target");
                    number(y,(Math.log(price)-Math.log(f.getDouble("anchor")))*10000,"actual");
                    sums[group][h-1].add(y,lo,mid,hi);
                }
            }
            match(slot,o,firstCalculation,pairs);
        }
        JSONObject stored=root.getJSONObject("metrics");
        for(int g=0;g<3;g++){
            JSONArray metrics=stored.getJSONArray(GROUPS[g]);require(metrics.length()==5,"metric horizon count");
            for(int h=0;h<5;h++){
                Sum s=sums[g][h];JSONObject m=metrics.getJSONObject(h);
                require(m.getInt("scheduled")==plan.slots&&m.getInt("issued")==s.issued&&m.getInt("scored")==s.n,"metric denominator");
                number(m.get("mae"),avg(s.abs,s.n),"mae");number(m.get("baseline_mae"),avg(s.baseline,s.n),"baseline_mae");
                number(m.get("rmse"),s.n==0?Double.NaN:Math.sqrt(s.sq/s.n),"rmse");number(m.get("bias"),avg(s.bias,s.n),"bias");
                number(m.get("skill"),s.baseline>0?1-s.abs/s.baseline:Double.NaN,"skill");
                number(m.get("coverage"),avg(s.covered,s.n),"coverage");number(m.get("width"),avg(s.width,s.n),"width");number(m.get("interval_score"),avg(s.interval,s.n),"interval score");
                JSONArray pin=m.getJSONArray("pinball");require(pin.length()==3,"pinball shape");for(int k=0;k<3;k++)number(pin.get(k),avg(s.pin[k],s.n),"pinball");
                require(m.getInt("up")==s.up&&m.getInt("down")==s.down&&m.getInt("flat")==s.flat&&m.getInt("correct_up")==s.hitUp&&m.getInt("correct_down")==s.hitDown&&m.getInt("direction_abstain")==s.abstain,"direction");
                number(m.get("balanced_direction"),s.up>0&&s.down>0?.5*(s.hitUp/(double)s.up+s.hitDown/(double)s.down):Double.NaN,"balanced direction");
                require(!m.getJSONObject("evidence").getBoolean("promotion_allowed"),"promotion");
            }
        }
        for(Map.Entry<String,Integer> x:counts.entrySet())states.put(x.getKey(),x.getValue());
        JSONObject pairGroups=new JSONObject();
        for(int i=0;i<PAIR_GROUPS.length;i++){
            JSONArray h=new JSONArray();for(Pair pair:pairs[i])h.put(pair.json(plan.slots));pairGroups.put(PAIR_GROUPS[i],h);
        }
        JSONObject paired=new JSONObject().put("version","same-origin-horizon-v1").put("unit","log_bps")
            .put("groups",pairGroups).put("promotion_allowed",false)
            .put("scope","Descriptive, scored common origins only; scheduled denominator includes all slots. Own/peer reflects actual CScalp selection. Blocks do not establish independence; no significance, external replication, or promotion.");
        return new JSONObject().put("paired",paired).put("version","cohort-recount-v1").put("state","CONSISTENT").put("market",plan.market).put("build",plan.build).put("scheduled_per_family",plan.slots).put("state_counts",states).put("promotion_allowed",false).put("scope","Recounted stored slots and deterministic metrics only; no independent feature reconstruction or statistical promotion.");
    }
}
