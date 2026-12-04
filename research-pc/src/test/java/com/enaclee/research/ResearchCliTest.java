package com.enaclee.research;

import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.DatasetArchive;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ResearchCliTest {
    private static final long M=Market.MIN,T=1800000000000L;
    private static ResearchDataset fixture(boolean changeTest){
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<720;i++){
            long t=T+i*M;double c=100+Math.sin(i*.17)*.8+i*.001+(changeTest&&i>=576?10:0);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,c,c+.1,c-.1,c,1),"WS_CONFIRMED",t+M,t+M,0));
        }
        return new ResearchDataset("linear:BTCUSDT",T,T+720*M,T+721*M,T+432*M,T+576*M,6,1,1,rows);
    }
    private static String write(Path p,ResearchDataset d)throws Exception{
        try(OutputStream out=Files.newOutputStream(p)){return DatasetArchive.write(d,out);}
    }
    @Test public void exactSharedReaderReplayAndDevelopment()throws Exception{
        Path a=Files.createTempFile("fixture-",".end"),b=Files.createTempFile("mutated-test-",".end");
        try{
            ResearchDataset d=fixture(false);String hash=write(a,d);write(b,fixture(true));
            JSONObject v=ResearchCli.run(new String[]{"validate",a.toString()});
            assertEquals(hash,v.getString("dataset_sha"));assertEquals(720,v.getJSONObject("quality").getInt("ELIGIBLE"));
            long origin=T+440*M;
            JSONObject r=ResearchCli.run(new String[]{"replay",a.toString(),Long.toString(origin)});
            assertEquals(d.frame(origin).inputSha256,r.getJSONObject("frame").getString("input_sha256"));
            assertEquals("VALIDATION",r.getString("partition"));assertFalse(r.has("target"));
            assertTrue(v.getString("worker_source_sha").matches("UNKNOWN|[0-9a-f]{40}"));
            JSONObject train=ResearchCli.run(new String[]{"train",a.toString()}).getJSONObject("result");
            JSONObject trainChanged=ResearchCli.run(new String[]{"train",b.toString()}).getJSONObject("result");
            assertEquals("FIT",train.getString("state"));assertEquals("RESEARCH_ONLY_UNSIGNED_NOT_INSTALLABLE",train.getString("scope"));
            JSONObject p=train.getJSONObject("artifact").getJSONObject("payload"),q=trainChanged.getJSONObject("artifact").getJSONObject("payload");
            assertEquals(p.getString("training_sha"),q.getString("training_sha"));assertTrue(p.getJSONArray("beta").similar(q.getJSONArray("beta")));
            assertNotEquals(p.getString("dataset_sha"),q.getString("dataset_sha"));
            JSONArray origins=train.getJSONArray("training_origins");
            for(int i=0;i<origins.length();i++)assertTrue(origins.getLong(i)+2*M<=d.trainEnd);
            JSONObject eval=ResearchCli.run(new String[]{"evaluate",a.toString()}).getJSONObject("result");
            JSONObject changed=ResearchCli.run(new String[]{"evaluate",b.toString()}).getJSONObject("result");
            assertTrue(eval.getInt("scored")>0);
            assertEquals(eval.getInt("scored"),changed.getInt("scored"));
            assertTrue(eval.getJSONObject("metrics").similar(changed.getJSONObject("metrics")));
            try{ResearchCli.run(new String[]{"replay",a.toString(),Long.toString(T+600*M)});fail();}catch(IllegalArgumentException expected){}
            try{ResearchCli.run(new String[]{"export-model",a.toString()});fail();}catch(IllegalArgumentException expected){}
            byte[] data=Files.readAllBytes(a);data[data.length-1]^=1;Files.write(a,data);
            try{ResearchCli.run(new String[]{"validate",a.toString()});fail();}catch(IOException expected){}
        }finally{Files.deleteIfExists(a);Files.deleteIfExists(b);}
    }
    @Test public void trainingRefusesInsufficientData()throws Exception{
        ResearchDataset d=new ResearchDataset("linear:BTCUSDT",T,T+60*M,T+61*M,T+30*M,T+45*M,6,1,1,Collections.emptyList());
        Path file=Files.createTempFile("empty-",".end");
        try{write(file,d);JSONObject r=ResearchCli.run(new String[]{"train",file.toString()}).getJSONObject("result");assertEquals("INSUFFICIENT_TRAIN",r.getString("state"));assertTrue(r.isNull("artifact"));}finally{Files.deleteIfExists(file);}
    }
}
