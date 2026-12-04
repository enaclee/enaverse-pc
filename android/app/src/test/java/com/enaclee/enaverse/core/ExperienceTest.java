package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.*;
public class ExperienceTest {
    @Test public void rejectsOverlapAndDetectsDeterioration(){
        long min=60000L,base=100*min;List<ResearchExperience.Row> rows=new ArrayList<>();
        for(int i=0;i<60;i++){long t=base+i*5*min;boolean old=i<30;double pred=old?109:90;double hi=old&&i%5==0?109:111;rows.add(new ResearchExperience.Row("cscalp-knn-v1-own",t,5,t+1,100,pred,80,Math.max(hi,pred),110));}
        rows.add(new ResearchExperience.Row("cscalp-knn-v1-own",base,5,base-1,100,100,90,110,110));
        List<ResearchExperience.Evidence> e=ResearchExperience.summarize(rows,base+400*min);assertEquals(1,e.size());assertEquals(60,e.get(0).total.n);assertEquals("UNKNOWN_LINEAGE",e.get(0).state);
        rows.clear();for(int i=0;i<10;i++){long t=base+i*min;rows.add(new ResearchExperience.Row("cscalp-knn-v1-peer",t,5,t+1,100,110,90,120,110));}
        e=ResearchExperience.summarize(rows,base+20*min);assertEquals(2,e.get(0).total.n);assertEquals("UNKNOWN_LINEAGE",e.get(0).state);
        rows.clear();long t0=1800000000000L,step=30*min,now=t0+672*step;String build="a".repeat(40);
        for(int i=0;i<672;i++){long t=t0+i*step;boolean old=i<336;double pred=old?109:90;double hi=old&&i%5==0?109:111;rows.add(new ResearchExperience.Row("cscalp-knn-v1-own",build,t,5,t+1,t+5*min,t+5*min+1,100,pred,80,Math.max(hi,pred),110));}
        e=ResearchExperience.summarize(rows,now);assertEquals("DEGRADATION_WATCH",e.get(0).state);assertTrue(e.get(0).previous.blocks>=20);
        assertEquals("INSUFFICIENT",ResearchExperience.summarize(rows.subList(0,60),now).get(0).state);
    }
    @Test public void coordinatorLanesAndLifecycle()throws Exception{
        AgentCoordinator a=new AgentCoordinator();CountDownLatch live=new CountDownLatch(1),research=new CountDownLatch(1);
        try{a.start(live::countDown,research::countDown,()->{});assertTrue(live.await(5,TimeUnit.SECONDS));assertTrue(research.await(5,TimeUnit.SECONDS));try{a.start(()->{},()->{},()->{});fail();}catch(IllegalStateException expected){}}finally{a.close();}
        try{a.start(()->{},()->{},()->{});fail();}catch(IllegalStateException expected){}
    }
}
