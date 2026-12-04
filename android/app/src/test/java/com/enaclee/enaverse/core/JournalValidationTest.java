package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class JournalValidationTest {
    private static final long O=1800000000000L;
    private ResearchDataset.Row row(long t,double price,long received,long available,long conflict){
        return new ResearchDataset.Row(new Market.Bar(t,price,price,price,price,1),"WS_CONFIRMED",received,available,conflict);
    }
    private JournalValidation audit(){return new JournalValidation("linear:BTCUSDT",O-60*MIN,O+60*MIN,O+60*MIN);}
    private JournalValidation.Point point(long origin,long recorded,long targetConflict,double actual,String model){
        long target=origin+5*MIN;
        return new JournalValidation.Point(model,origin,5,origin+5000,100,101,99,102,actual,target,target,target+1,recorded,
            row(origin-MIN,100,origin,origin+1,0),row(origin-2*MIN,99,origin-MIN,origin-MIN+1,0),
            row(target-MIN,101,target,target+1,targetConflict));
    }
    @Test public void qualityAndGridAreExplicit(){
        JournalValidation a=audit();
        assertEquals(JournalValidation.Disposition.SCORED,a.add(point(O,O+5*MIN+2,0,101,"Forecast (legacy)")));
        assertEquals(JournalValidation.Disposition.OFF_GRID,a.add(point(O+MIN,O+6*MIN+2,0,101,"Forecast (legacy)")));
        assertEquals(JournalValidation.Disposition.UNKNOWN_OUTCOME_TIME,a.add(point(O,0,0,101,"cscalp-knn-v1-own")));
        assertEquals(JournalValidation.Disposition.TARGET_UNVERIFIED,a.add(point(O,O+5*MIN+2,O+6*MIN,101,"cscalp-knn-v1-peer")));
        assertEquals(JournalValidation.Disposition.UNRESOLVED,a.add(point(O,0,0,Double.NaN,"Forecast (legacy)")));
        assertEquals(JournalValidation.Disposition.TARGET_UNVERIFIED,a.add(point(O,O+5*MIN+2,0,103,"Forecast (legacy)")));
        assertEquals(JournalValidation.Disposition.INVALID_PREDICTION,a.add(point(O,O+5*MIN+2,0,101,"other")));
        assertTrue(a.report().contains("MAE модель / неизменная цена: 0.000 / 99.503"));
        assertTrue(a.report().contains("Общий поднабор n=1"));
    }
}
