package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class CalibrationDeviceTest{
    private static final long T=1800000000000L;private static final String HASH=TestStrings.repeat('a',64);
    @Test public void intervalRankAndTemperatureHeldOut()throws Exception{
        List<IntervalCalibration.Row> r=new ArrayList<>();List<ProbabilityCalibration.Row> p=new ArrayList<>();
        for(int i=0;i<120;i++){long o=T+i*5*MIN;r.add(new IntervalCalibration.Row(o,o+MIN,i%10,new double[]{0,0,0}));
            p.add(new ProbabilityCalibration.Row(o,o+MIN,new double[]{8,0,0},i%3));}
        long end=T+610*MIN;IntervalCalibration a=IntervalCalibration.fit(r,T,end,1,1);assertEquals(97,a.rank);assertEquals(8,a.expansion,0);
        assertArrayEquals(new double[]{-9,0,9},a.apply(new double[]{-1,0,1}),0);
        ProbabilityCalibration.Fit f=ProbabilityCalibration.fit(p,T,end,1,1);assertNotNull(f);assertEquals(4,f.temperature,0);assertTrue(ForecastDecisionGate.probabilities(f.apply(new double[]{8,0,0})));
        assertNull(ProbabilityCalibration.fit(p.subList(0,20),T,end,1,1));
        try{IntervalCalibration.fit(r,T,T+500*MIN,1,1);fail();}catch(IllegalArgumentException expected){}
        try{ProbabilityCalibration.fit(p,T,T+500*MIN,1,1);fail();}catch(IllegalArgumentException expected){}
        ProbabilityCalibration.Metrics empty=new ProbabilityCalibration.Metrics();assertTrue(empty.json().isNull("log_loss"));assertTrue(empty.json().isNull("brier_multiclass_sum"));
        empty.add(new double[]{0,1,0},1);assertEquals(0,empty.json().getDouble("brier_multiclass_sum"),0);
    }
    private ResearchDataset fixture(double mutate,boolean late){
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<4800;i++){long t=T+i*MIN;double price=100+(i>=3840?mutate:0);rows.add(new ResearchDataset.Row(new Market.Bar(t,price,price,price,price,1),"WS_CONFIRMED",t+MIN,t+MIN+(late?31000:0),0));}
        return new ResearchDataset("linear:BTCUSDT",T,T+4800*MIN,T+4802*MIN,T+2880*MIN,T+3840*MIN,6,5,5,30000,rows);
    }
    @Test public void actualCalibrationDagExplanationAndTestIsolation()throws Exception{
        JSONObject a=CalibrationStudy.evaluate(fixture(0,false),HASH),b=CalibrationStudy.evaluate(fixture(100,false),HASH);assertEquals(a.toString(),b.toString());
        assertTrue(a.getInt("scored")>0);assertEquals(a.getInt("scheduled"),a.getJSONArray("slots").length());assertEquals(1,a.getJSONObject("expanded_interval").getDouble("coverage"),0);
        assertEquals(0,a.getInt("probability_issued"));assertTrue(a.isNull("temperature_fit"));
        JSONObject proto=a.getJSONObject("protocol");long cut=proto.getLong("fit_end");
        JSONArray ids=a.getJSONArray("fit_origins");for(int i=0;i<ids.length();i++)assertTrue(ids.getLong(i)+10*MIN<=cut);
        JSONObject e=a.getJSONObject("example_explanation");double expected=e.getDouble("intercept_bps")+e.getDouble("median_residual_bps");
        JSONArray f=e.getJSONArray("features");for(int i=0;i<f.length();i++)expected+=f.getJSONObject(i).getDouble("contribution_bps");assertEquals(e.getDouble("raw_median_bps"),expected,1e-10);
        JSONArray slots=a.getJSONArray("slots");for(int i=0;i<slots.length();i++)assertFalse(slots.getJSONObject(i).getJSONObject("gate").getBoolean("live_authorized"));
        JSONObject late=CalibrationStudy.evaluate(fixture(0,true),HASH);assertEquals(0,late.getInt("issued"));assertTrue(late.getJSONObject("expanded_interval").isNull("coverage"));
    }
}
