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
}
