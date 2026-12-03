package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import static com.enaclee.enaverse.core.Market.*;
/** Bounded descriptive replay study over fixed chronological blocks; no target or model fit.
 * Test partition intentionally untouched until L06 protocol. Real regime ground truth is unavailable. */
public final class RegimeStudy {
    private RegimeStudy(){}
    public static final String VERSION="regime-study-v1";
    public static final int BLOCK=180;
    private static class Counts{
        final EnumMap<RegimeDetector.State,Integer> states=new EnumMap<>(RegimeDetector.State.class);
        int n,transitions,known,confirmed,cuN,cuAlerts,ewN,ewAlerts,kalN;long delay;
        Counts(){for(RegimeDetector.State s:RegimeDetector.State.values())states.put(s,0);}
        void add(RegimeDetector.Track t){
            n++;states.merge(t.state,1,Integer::sum);
            if(t.reading.raw!=RegimeDetector.State.UNKNOWN&&t.reading.raw!=RegimeDetector.State.ILLQ_OR_DATA_GAP)known++;
            if(t.changed){transitions++;if(t.confirmed==RegimeDetector.State.TREND_UP||t.confirmed==RegimeDetector.State.TREND_DOWN||t.confirmed==RegimeDetector.State.RANGE){confirmed++;delay+=t.confirmedAt-t.knownAt;}}
            RegimeCandidates.Result r=t.reading.alternatives;if(r.cusumAvailable){cuN++;if(r.cusumAlert)cuAlerts++;}if(r.ewmaAvailable){ewN++;if(r.ewmaAlert)ewAlerts++;}if(r.kalmanAvailable)kalN++;
        }
        String report(){return "n="+n+" · usable "+known+" · transitions "+transitions+" · mean rule confirmation delay "+(confirmed>0?delay/confirmed/1000+"s":"—")+"\n"+states+"\nCUSUM "+cuAlerts+"/"+cuN+" · EWMA "+ewAlerts+"/"+ewN+" · Kalman available "+kalN;}
    }
    public static String report(ResearchDataset ds,String hash){
        if(ds==null||hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Unverified dataset identity");
        StringBuilder out=new StringBuilder("HISTORICAL_RESEARCH · ").append(VERSION).append("\n").append(ds.market).append("\nDataset SHA-256: ").append(hash).append("\nFixed first and last nonoverlapping blocks per TRAIN/VALIDATION; TEST untouched.");
        for(ResearchDataset.Partition part:new ResearchDataset.Partition[]{ResearchDataset.Partition.TRAIN,ResearchDataset.Partition.VALIDATION}){
            List<Long> origins=new ArrayList<>();for(long t=ds.start;t<ds.end;t+=MIN)if(ds.partition(t)==part)origins.add(t);
            if(origins.isEmpty()){out.append("\n").append(part).append(": no eligible boundaries");continue;}
            int k=Math.min(BLOCK,origins.size()),last=Math.max(k,origins.size()-BLOCK);
            for(int from:new int[]{0,last}){
                if(from>=origins.size())continue;
                int to=Math.min(origins.size(),from+BLOCK);
                Counts[] counts={new Counts(),new Counts(),new Counts()};RegimeDetector.Snapshot prior=null;
                for(int i=from;i<to;i++){
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Regime study interrupted");
                    ReplayWindow frame=ds.frame(origins.get(i));RegimeDetector.Observation obs=RegimeDetector.observe(frame,Double.NaN,false);
                    prior=RegimeDetector.advance(prior,obs,frame.decision,"REPLAY_SIMULATED");
                    for(int h=0;h<3;h++)counts[h].add(prior.tracks.get(h));
                }
                out.append("\n\n").append(part).append(" · ").append(java.time.Instant.ofEpochMilli(origins.get(from))).append(" — ").append(java.time.Instant.ofEpochMilli(origins.get(to-1)));
                for(int h=0;h<3;h++)out.append("\n").append(RegimeDetector.scale(new int[]{1,15,60}[h])).append(": ").append(counts[h].report());
            }
        }
        return out.append("\n\nCounts are minute observations, not independent samples. Confirmation delay is rule persistence, not delay against known market truth. No real ground-truth labels; false alert rate, forecast lift and superiority not established. No liquidity history; no target reads; no model selection. HMM/clustering deferred until sufficient data and independent protocol.").toString();
    }
}
