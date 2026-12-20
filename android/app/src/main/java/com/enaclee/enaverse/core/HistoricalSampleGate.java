package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Conservative parity gate: if any candle visible to the outer computation
 * in a historical feature window was unavailable at that sample's decision, reject the
 * entire sample rather than recompute it with retrospectively enriched inputs.
 * All five labels must be known by the relevant fit cutoff. */
public final class HistoricalSampleGate {
    public static final String VERSION="strict-inner-window-v1";
    private final String own;
    private final Map<String,Integer> windows;
    private final Map<String,? extends NavigableMap<Long,ResearchDataset.Row>> lineage;
    private final Map<String,? extends NavigableMap<Long,Market.Bar>> visible;
    private final long outer;
    private final int delay;
    public int featureRejected,labelRejected,fitRejected;
    public HistoricalSampleGate(String own,Map<String,Integer> windows,Map<String,? extends NavigableMap<Long,ResearchDataset.Row>> lineage,Map<String,? extends NavigableMap<Long,Market.Bar>> visible,long outer,int delay){
        if(!windows.containsKey(own)||delay<0||delay>30000||outer<=0||!lineage.keySet().containsAll(windows.keySet())||!visible.keySet().containsAll(windows.keySet()))throw new IllegalArgumentException("Invalid historical gate");
        for(int n:windows.values())if(n<1||n>21)throw new IllegalArgumentException("Feature window");
        this.own=own;this.windows=new LinkedHashMap<>(windows);this.lineage=lineage;this.visible=visible;this.outer=outer;this.delay=delay;
    }
    /** Never move the decision backwards when the most recent anchor is quarantined. */
    boolean current(long t){
        return t==outer/MIN*MIN-MIN&&featuresAt(t,outer);
    }
    /** t is the open of the last feature candle, not the decision timestamp. */
    public boolean features(long t){
        return featuresAt(t,t+MIN+delay);
    }
    private boolean featuresAt(long t,long decision){
        if(t%MIN!=0||decision>outer){featureRejected++;return false;}
        for(Map.Entry<String,Integer> e:windows.entrySet()){
            String id=e.getKey();NavigableMap<Long,Market.Bar> map=visible.get(id);
            for(int i=0;i<e.getValue();i++){
                long k=t-i*MIN;Market.Bar b=map.get(k);
                // Absent data stays absent. Never permit a late candle to alter a bucket or peer availability.
                if(b!=null&&!DecisionHistory.matches(lineage.get(id).get(k),b,decision)){featureRejected++;return false;}
            }
        }
        return true;
    }
    private boolean labelsAt(long t,long cutoff){
        if(cutoff>outer||t%MIN!=0||t+6*MIN>cutoff)return false;
        for(int h=1;h<=5;h++){long k=t+h*MIN;if(!DecisionHistory.matches(lineage.get(own).get(k),visible.get(own).get(k),cutoff))return false;}
        return true;
    }
    public boolean labels(long t){if(labelsAt(t,outer))return true;labelRejected++;return false;}
    public boolean fit(long t,long cutoff){if(labelsAt(t,cutoff))return true;fitRejected++;return false;}
}
