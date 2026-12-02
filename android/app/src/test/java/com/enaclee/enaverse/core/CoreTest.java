package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
public class CoreTest{
    static final long T=1800000000000L;
    static Bar b(long t,double c){return new Bar(t,c,c*1.001,c*.999,c,1);}
    @Test public void registry(){List<Market> list=Market.defaults();assertEquals(17,list.size());assertEquals(7,list.stream().filter(x->x.target).count());assertEquals(17,list.stream().map(x->x.id).distinct().count());}
    @Test public void malformedBar(){try{new Bar(T,10,9,8,10,1);fail();}catch(IllegalArgumentException expected){}}
    @Test public void bookBeforeAckAndReset(){Book b=new Book();assertNull(b.apply(false,1,T,T,new double[][]{{10,2}},new double[][]{{11,1}}));Quote q=b.apply(true,2,T,T,new double[][]{{10,2}},new double[][]{{11,1}});assertEquals(10,q.bid,0);assertEquals(1.0/3,q.imbalance,1e-8);assertTrue(q.fresh(T+5000));assertFalse(q.fresh(T+5001));assertNull(b.apply(false,1,T,T,new double[0][0],new double[0][0]));b.reset();assertNull(b.apply(false,3,T,T,new double[0][0],new double[0][0]));}
    @Test public void bookDelta(){Book b=new Book();b.apply(true,1,T,T,new double[][]{{10,2},{9,2}},new double[][]{{11,1}});Quote q=b.apply(false,2,T+1,T+1,new double[][]{{10,0}},new double[0][0]);assertEquals(9,q.bid,0);}
    @Test public void gapsAreNotBridged(){NavigableMap<Long,Bar> x=new TreeMap<>();x.put(T,b(T,100));x.put(T+2*MIN,b(T+2*MIN,102));assertEquals(1,Structure.tail(x,10).size());assertTrue(Double.isNaN(CrossMarket.ret(x,T+2*MIN,2)));}
    @Test public void actualTradesDedup(){VolumeProfile p=new VolumeProfile();p.add(T,100,2,true,"a",T);p.add(T,100,2,true,"a",T);p.add(T+1,101,1,false,"b",T+1);VolumeProfile.Result r=p.result(T+1);assertEquals(2,r.count);assertEquals(1.0/3,r.flow,1e-8);assertTrue(r.partial);assertNull(p.result(T+3600002));}
    @Test public void knownCorrelation(){NavigableMap<Long,Bar> a=new TreeMap<>(),b=new TreeMap<>();double x=100;for(int i=0;i<130;i++){x*=1+Math.sin(i)*.002;a.put(T+i*MIN,b(T+i*MIN,x));b.put(T+i*MIN,b(T+i*MIN,x*2));}assertEquals(1,CrossMarket.correlation(a,b,T+129*MIN,0),1e-8);}
    @Test public void lagOrientation(){NavigableMap<Long,Bar> a=new TreeMap<>(),b=new TreeMap<>();Random rng=new Random(42);double x=100,y=100,prev=0;for(int i=0;i<150;i++){double r=(rng.nextDouble()-.5)*.02;x*=Math.exp(r);y*=Math.exp(prev);prev=r;a.put(T+i*MIN,b(T+i*MIN,x));b.put(T+i*MIN,b(T+i*MIN,y));}CrossMarket.Edge edge=CrossMarket.edge(a,b,T+149*MIN);assertNotNull(edge);assertEquals(1,edge.lag);assertEquals(-1,edge.reverse().lag);assertEquals(1,edge.best,1e-8);}
    @Test public void levelEventsNotOverlapping(){List<Bar> a=new ArrayList<>();for(int i=0;i<80;i++)a.add(b(T+i*MIN,100));LevelStudy x=LevelStudy.compute(a);assertEquals(0,x.supportN+x.resistanceN);}
    @Test public void noForecastMissingContext(){Market m=new Market("BTC","linear","BTCUSDT",true);Map<String,Market> ms=new LinkedHashMap<>();ms.put(m.id,m);Map<String,NavigableMap<Long,Bar>> hs=new HashMap<>();NavigableMap<Long,Bar> bars=new TreeMap<>();for(int i=0;i<1200;i++)bars.put(T+i*MIN,b(T+i*MIN,100+i*.01));hs.put(m.id,bars);Forecast.Result r=Forecast.compute(ms,hs,m,T+1200*MIN,null);assertFalse(r.available());assertEquals("MISSING_ALIGNED_CONTEXT",r.state);}
    @Test public void breakoutUsesPriorRange(){List<Bar> a=new ArrayList<>();for(int i=0;i<31;i++)a.add(b(T+i*MIN,100));a.add(b(T+31*MIN,105));Structure.Result s=Structure.analyze(a);assertEquals("CLOSE_ABOVE_30M_HIGH",s.state);assertTrue(s.previousHigh<105);}
    @Test public void noFutureBarsAcceptedByFreshness(){Quote q=new Quote(T,T,100,101,0);assertFalse(q.fresh(T-1));}
    @Test public void conditionalPathCanPassSyntheticHoldout(){
        Map<String,Market> ms=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> hs=new LinkedHashMap<>();
        for(Market m:Market.defaults()){
            ms.put(m.id,m);NavigableMap<Long,Bar> h=new TreeMap<>();double x=100;
            for(int i=0;i<1800;i++){x*=Math.exp((i/60%2==0?.001:-.001));h.put(T+i*MIN,b(T+i*MIN,x));}hs.put(m.id,h);
        }
        Forecast.Result r=Forecast.compute(ms,hs,ms.get("linear:BTCUSDT"),T+1800*MIN,null);
        assertTrue(r.state,r.available());assertEquals(5,r.median.length);
        for(int i=0;i<5;i++){assertTrue(r.low[i]<=r.median[i]);assertTrue(r.median[i]<=r.high[i]);}
        assertTrue(r.mae<r.zeroMae);assertFalse(r.withheld("NOT_JOURNALED").available());
    }
    @Test public void liquidationSideAndExpiry(){Liquidations l=new Liquidations();assertNull(l.result(T));l.ready(T);l.add(T,"Buy",2,100,T);l.add(T+1,"Sell",1,101,T+1);l.add(T+2,"Other",1,101,T+2);Liquidations.Result r=l.result(T+2);assertEquals(200,r.longs,0);assertEquals(101,r.shorts,0);assertEquals(2,r.count);assertTrue(r.partial);r=l.result(T+300002);assertEquals(0,r.count);assertFalse(r.partial);}
    @Test public void priceActivityDoesNotBridgeGap(){List<Bar> a=Arrays.asList(b(T,100),b(T+MIN,101),b(T+3*MIN,500));PriceActivity.Result r=PriceActivity.compute(a);assertEquals(1,r.observations);assertEquals(Math.abs(bps(101,100)),r.rms[0],1e-8);assertEquals(101,r.vwapTypical,1e-8);}
    @Test public void goldReferenceRequiresSpotAndTwoSources(){Map<String,Market> ms=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> hs=new HashMap<>();for(Market m:Market.defaults())ms.put(m.id,m);Market gold=ms.get("linear:XAUUSDT");for(String id:Arrays.asList("spot:XAUTUSDT","linear:XAUTUSDT")){NavigableMap<Long,Bar> h=new TreeMap<>();for(int i=0;i<4;i++)h.put(T+i*MIN,b(T+i*MIN,100+i));hs.put(id,h);}assertEquals(bps(103,100),CrossMarket.reference(ms,hs,gold,T+3*MIN),1e-8);hs.remove("spot:XAUTUSDT");assertTrue(Double.isNaN(CrossMarket.reference(ms,hs,gold,T+3*MIN)));}
    @Test public void higherFramesRequireCompleteUtcBins(){long t=T-T%(5*MIN);List<Bar> a=new ArrayList<>();for(int i=0;i<12;i++)if(i!=3)a.add(b(t+i*MIN,100+i));List<MarketContext.Frame> frames=MarketContext.frames(a);assertEquals(1,frames.size());assertEquals(5,frames.get(0).minutes);assertEquals(1,frames.get(0).count);assertEquals(109*1.001,frames.get(0).high,1e-8);}
    @Test public void retestRequiresClosedConfirmation(){List<Bar> a=new ArrayList<>();for(int i=0;i<30;i++)a.add(b(T+i*MIN,100));a.add(b(T+30*MIN,101));assertEquals("BREAKOUT_CANDIDATE",MarketContext.retest(a).state);a.add(b(T+31*MIN,101));assertEquals("ACCEPTED_BREAKOUT",MarketContext.retest(a).state);a.add(new Bar(T+32*MIN,100.3,100.5,100.1,100.3,1));assertEquals("RETEST_TOUCHED",MarketContext.retest(a).state);a.add(b(T+33*MIN,101));assertEquals("RETEST_HELD",MarketContext.retest(a).state);}
    @Test public void constantReturnsDoNotAdmitForecast(){Map<String,Market> ms=new LinkedHashMap<>();Map<String,NavigableMap<Long,Bar>> hs=new LinkedHashMap<>();for(Market m:Market.defaults()){ms.put(m.id,m);NavigableMap<Long,Bar> h=new TreeMap<>();for(int i=0;i<1000;i++)h.put(T+i*MIN,b(T+i*MIN,100));hs.put(m.id,h);}Market m=ms.get("linear:BTCUSDT");Forecast.Result r=Forecast.compute(ms,hs,m,T+1000*MIN,null);assertFalse(r.available());assertEquals("BASELINE_NOT_BEATEN",r.state);}
}
