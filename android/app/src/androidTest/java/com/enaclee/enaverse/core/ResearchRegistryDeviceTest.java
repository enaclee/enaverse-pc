package com.enaclee.enaverse.core;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ResearchExperimentArchive;
import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ResearchRegistryDeviceTest{
    @Test public void registryUniqueAndAdvancedGateBlocked(){
        Set<String> ids=new HashSet<>();for(ResearchStudyRegistry.Entry e:ResearchStudyRegistry.models()){assertTrue(ids.add(e.id));assertFalse("VALIDATED".equals(e.status));}
        assertTrue(ids.contains(RidgeReturnModel.ID));assertTrue(ids.contains("forecast-legacy"));assertTrue(ids.contains("price-plus-flow"));assertTrue(ResearchStudyRegistry.advancedGate().startsWith("BLOCKED"));
    }
    @Test public void sharedRunnerBindsProtocolAndReusesVerifiedResult()throws Exception{
        File dir=new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir(),"registry-"+UUID.randomUUID());
        long limit=1024*1024,total=4*limit;int[] count={0};
        JSONObject protocol=new JSONObject().put("version","fixture"),manifest=new JSONObject(protocol.toString()).put("build","fixture");
        try{
            ResearchExperimentArchive.Evaluate work=()->{count[0]++;return new JSONObject().put("protocol",protocol).put("scheduled",1).put("slots",new JSONArray().put(new JSONObject().put("state","NO_DATA")));};
            String a=ResearchExperimentArchive.run(dir,manifest,true,limit,total,work,o->"fixture");
            assertEquals(1,count[0]);assertTrue(a.contains("Отчёт:"));
            String b=ResearchExperimentArchive.run(dir,manifest,true,limit,total,work,o->"fixture");
            assertEquals(1,count[0]);assertTrue(b.contains("Повторно не рассчитывался"));
            JSONObject other=new JSONObject().put("version","other").put("build","fixture");
            try{ResearchExperimentArchive.run(dir,other,true,limit,total,work,o->"fixture");fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("protocol mismatch"));}
            assertEquals(2,count[0]);
        }finally{File[] f=dir.listFiles();if(f!=null)for(File x:f)x.delete();dir.delete();}
    }
}
