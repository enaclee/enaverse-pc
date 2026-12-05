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
        JSONObject states=new JSONObject();Map<String,Integer> counts=new TreeMap<>();
        for(int i=0;i<slots.length();i++){
            JSONObject slot=slots.getJSONObject(i);long o=slot.getLong("origin");require(o==plan.start+i*plan.step,"slot identity");
            for(String family:new String[]{"FORECAST","CSCALP"}){
                JSONObject f=slot.getJSONObject(family);String state=f.getString("state");JSONArray observations=f.getJSONArray("observations");
                require(Arrays.asList("UNOBSERVED","NO_CONFIRMED_PUBLICATION","PROVENANCE_INVALID","ANCHOR_UNVERIFIED","CONFIRMED").contains(state),"state");
                counts.merge(family+":"+state,1,Integer::sum);
                require(!"UNOBSERVED".equals(state)||observations.length()==0,"unobserved with events");
                boolean confirmed="CONFIRMED".equals(state),issued=confirmed||"ANCHOR_UNVERIFIED".equals(state);
                if(!issued){require(!f.has("points"),"unissued points");continue;}
                int group=Arrays.asList(GROUPS).indexOf(f.getString("model"));require(group>=0&&("FORECAST".equals(family)==(group==0)),"model family");
                long confirmedAt=0,createdAt=0;
                for(int j=0;j<observations.length();j++){
                    JSONObject event=observations.getJSONObject(j);
                    if("PUBLISHED".equals(event.getString("status"))&&f.getString("model").equals(event.getString("model"))&&event.getLong("attempt_origin")==o){
                        long c=event.getLong("created"),k=event.getLong("confirmed");
                        if(c>=o&&event.getLong("calculation")<=c&&k>=c&&k<=o+30000){confirmedAt=k;createdAt=c;}
                    }
                }
                require(confirmedAt>0,"publication clocks");
                for(Sum sum:sums[group])sum.issued++;
                if(!confirmed){require(!f.has("points"),"unverified anchor points");continue;}
                require(Market.positive(f.getDouble("anchor"))&&f.getLong("anchor_available")<=createdAt,"anchor");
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
        return new JSONObject().put("version","cohort-recount-v1").put("state","CONSISTENT").put("market",plan.market).put("build",plan.build).put("scheduled_per_family",plan.slots).put("state_counts",states).put("promotion_allowed",false).put("scope","Recounted stored slots and deterministic metrics only; no independent feature reconstruction or statistical promotion.");
    }
}
