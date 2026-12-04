package com.enaclee.enaverse.core;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class IndependentValidationTest {
    private static final long S=1800000000000L;
    private ResearchDataset fixture(boolean testChanged,boolean missing,boolean conflict,boolean flat,int minutes){
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<minutes;i++){
            if(missing&&i==7)continue;
            long t=S+i*MIN;double p=100*Math.exp((flat?0:i*.0001)+(testChanged&&i>=minutes*8/10?.1:0));
            rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),"WS_CONFIRMED",t+MIN,t+MIN+1,
                conflict&&i==9?S+(minutes+1)*MIN:0));
        }
        return new ResearchDataset("linear:BTCUSDT",S,S+minutes*MIN,S+(minutes+2)*MIN,S+minutes*6/10*MIN,S+minutes*8/10*MIN,3,2,2,1000,rows);
    }
    @Test public void risingFixtureBeatsPersistenceAndCountsPairedRows(){
        IndependentValidation.Result r=IndependentValidation.evaluate(fixture(false,false,false,false,200),ResearchDataset.Partition.TRAIN);
        assertTrue(r.pairs>10);assertEquals(r.scheduled,r.pairs);
        assertEquals(2,r.baselineMae,1e-8);assertEquals(0,r.candidateMae,1e-8);
        assertEquals(r.directional,r.correct);assertEquals(r.pairs,r.directional);
        assertTrue(Double.isNaN(r.ciLow));assertEquals(2,r.stride);
    }
    @Test public void missingAndConflictingInputsAreNotImputed(){
        IndependentValidation.Result r=IndependentValidation.evaluate(fixture(false,true,true,false,200),ResearchDataset.Partition.TRAIN);
        assertTrue(r.missingInput>0);assertTrue(r.conflictedInput>0);
        assertEquals(r.scheduled,r.pairs+r.missingInput+r.conflictedInput+r.missingTarget);
    }
    @Test public void testPartitionIsNotScoredAndFutureRowsDoNotChangeMetrics(){
        ResearchDataset a=fixture(false,false,false,false,200),b=fixture(true,false,false,false,200);
        assertEquals(IndependentValidation.evaluate(a,ResearchDataset.Partition.VALIDATION).report(),IndependentValidation.evaluate(b,ResearchDataset.Partition.VALIDATION).report());
        try{IndependentValidation.evaluate(a,ResearchDataset.Partition.TEST);fail();}catch(IllegalArgumentException expected){}
        try{IndependentValidation.evaluate(a,ResearchDataset.Partition.EXCLUDED);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void flatAndBlockBootstrapRemainExplicitAndDeterministic(){
        IndependentValidation.Result f=IndependentValidation.evaluate(fixture(false,false,false,true,200),ResearchDataset.Partition.TRAIN);
        assertEquals(0,f.candidateMae,0);assertEquals(f.pairs,f.flatActual);assertEquals(0,f.directional);
        ResearchDataset ds=fixture(false,false,false,false,6000);
        IndependentValidation.Result r=IndependentValidation.evaluate(ds,ResearchDataset.Partition.TRAIN);
        assertTrue(r.scheduled<=IndependentValidation.MAX_ORIGINS);
        assertTrue(r.blocks>=IndependentValidation.MIN_BLOCKS);assertTrue(r.ciLow>0);
        assertEquals(r.report(),IndependentValidation.evaluate(ds,ResearchDataset.Partition.TRAIN).report());
    }
}
