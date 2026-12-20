package com.enaclee.enaverse.data;

import com.enaclee.enaverse.core.AutoScalp;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.TargetQuotes;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Compact, validated copy of the label evidence. A rolling or unrelated decision
 * can never supply the label for a non-overlapping replay lane. */
final class ReplayTargets implements TargetQuotes.Batch {
    private static final String TRAIN="NONOVERLAP_TRAIN";
    private final Set<Integer> issued=new HashSet<>();
    private final Map<Integer,Label> labels=new HashMap<>();
    final String kind;
    boolean interrupted;

    // JSONObject.getLong coerces strings and truncates decimals. Reject both for market clocks.
    static long integer(JSONObject source,String key)throws JSONException{
        Object value=source.get(key);
        if(!(value instanceof Long||value instanceof Integer))throw new JSONException("Invalid integer: "+key);
        return ((Number)value).longValue();
    }
    private static int small(JSONObject source,String key)throws JSONException{
        long n=integer(source,key);
        if(n!=(int)n)throw new JSONException("Invalid integer range: "+key);
        return (int)n;
    }
    private static double number(JSONObject source,String key)throws JSONException{
        Object value=source.get(key);
        if(!(value instanceof Number))throw new JSONException("Invalid number: "+key);
        return ((Number)value).doubleValue();
    }

    private static final class Label {
        final long origin;
        final double anchor;
        final String kind;
        final int sign;
        final Market.Quote quote;
        Label(JSONObject f,JSONObject outcome,long at)throws JSONException{
            origin=integer(f,"at");anchor=number(f,"anchor");kind=f.getString("kind");sign=small(f,"sign");
            long target=integer(f,"target");
            JSONObject q=outcome.getJSONObject("target_quote");
            quote=new Market.Quote(integer(q,"published"),integer(q,"matching"),integer(q,"received"),
                0,integer(q,"sequence"),integer(q,"update_id"),integer(q,"sequence_reset_at"),
                number(q,"bid"),number(q,"ask"),number(q,"imbalance"),small(q,"depth"));
            double actual=Market.bps(quote.mid(),anchor),saved=number(outcome,"actual_bps");
            if(integer(outcome,"observed_at")!=at||!TargetQuotes.eligible(quote,target,at)
                    ||integer(outcome,"target_delay_ms")!=quote.received-target
                    ||!Double.isFinite(actual)||!Double.isFinite(saved)||Math.abs(saved-actual)>1e-6)
                throw new JSONException("Invalid target evidence");
        }
    }

    private static int horizon(JSONObject f)throws JSONException{
        int h=small(f,"horizon_s");long at=integer(f,"at");
        if((h!=15&&h!=30&&h!=60)||at<=0||integer(f,"target")!=at+h*1000L)
            throw new JSONException("Invalid horizon");
        return h;
    }

    ReplayTargets(JSONObject auto,long at,double mid)throws JSONException{
        if(!AutoScalp.VERSION.equals(auto.getString("version"))||!AutoScalp.POLICY.equals(auto.getString("policy"))
                ||!TargetQuotes.POLICY.equals(auto.getString("label_policy"))||!auto.has("kind"))
            throw new JSONException("Incompatible label policy");
        kind=auto.isNull("kind")?null:auto.getString("kind");
        JSONArray decisions=auto.getJSONArray("decisions"),outcomes=auto.getJSONArray("outcomes");
        for(int i=0;i<decisions.length();i++){
            JSONObject f=decisions.getJSONObject(i);
            if(!TRAIN.equals(f.getString("track")))continue;
            if(!issued.add(horizon(f))||integer(f,"at")!=at||!Market.positive(mid)
                    ||number(f,"anchor")!=mid||!f.getString("kind").equals(kind))
                throw new JSONException("Invalid replay origin");
        }
        Set<Integer> seen=new HashSet<>();
        for(int i=0;i<outcomes.length();i++){
            JSONObject o=outcomes.getJSONObject(i),f=o.getJSONObject("forecast");
            if(!TRAIN.equals(f.getString("track")))continue;
            int h=horizon(f);
            if(!seen.add(h))throw new JSONException("Ambiguous replay outcome");
            if("GAP_OR_INVALID".equals(o.getString("status")))interrupted=true;
            if("MATURED".equals(o.getString("status")))labels.put(h,new Label(f,o,at));
        }
    }
    @Override public boolean issued(int horizon){return issued.contains(horizon);}
    @Override public Market.Quote first(AutoScalp.Forecast f){
        Label label=labels.get(f.horizon);
        return !f.rolling&&label!=null&&label.origin==f.at&&label.anchor==f.anchor
            &&label.kind.equals(f.kind.name())&&label.sign==f.sign?label.quote:null;
    }
}
