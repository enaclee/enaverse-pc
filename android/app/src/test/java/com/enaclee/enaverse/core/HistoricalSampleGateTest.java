package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class HistoricalSampleGateTest {
    private static final long T=1800000000000L;
    private static final String OWN="linear:BTCUSDT",PEER="spot:BTCUSDT";
    private ResearchDataset.Row row(long t,long avail){return new ResearchDataset.Row(new Market.Bar(t,100,101,99,100,1),"WS_CONFIRMED",t+MIN,avail,0);}
    @Test public void lateHistoricalPeerAndLateFitLabelAreRejected(){
        Map<String,NavigableMap<Long,ResearchDataset.Row>> rows=new LinkedHashMap<>();
        Map<String,NavigableMap<Long,Market.Bar>> visible=new LinkedHashMap<>();
        for(String id:Arrays.asList(OWN,PEER)){rows.put(id,new TreeMap<>());visible.put(id,new TreeMap<>());}
        for(long t=T-20*MIN;t<=T+5*MIN;t+=MIN){
            ResearchDataset.Row r=row(t,t==T+5*MIN?T+10*MIN:t+MIN+1);
            rows.get(OWN).put(t,r);visible.get(OWN).put(t,r.bar);
        }
        ResearchDataset.Row late=row(T,T+MIN+31000);rows.get(PEER).put(T,late);visible.get(PEER).put(T,late.bar);
        Map<String,Integer> both=new LinkedHashMap<>();both.put(OWN,21);both.put(PEER,4);
        HistoricalSampleGate peer=new HistoricalSampleGate(OWN,both,rows,visible,T+20*MIN,30000);
        assertFalse(peer.features(T));assertEquals(1,peer.featureRejected);
        HistoricalSampleGate own=new HistoricalSampleGate(OWN,Collections.singletonMap(OWN,21),rows,visible,T+20*MIN,30000);
        assertTrue(own.features(T));assertTrue(own.labels(T));assertFalse(own.fit(T,T+6*MIN));assertEquals(1,own.fitRejected);assertTrue(own.fit(T,T+10*MIN));
        assertFalse(own.features(T+20*MIN));
        assertFalse(own.fit(T,T+21*MIN));
    }
}
