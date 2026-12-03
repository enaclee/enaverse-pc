package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class DatasetArchiveTest {
    @Test public void fixedSplitAndRealAvailabilitySurviveRoundTrip()throws Exception{
        long m=Market.MIN,start=1800000000000L,end=start+60*m;
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<60;i++){
            long t=start+i*m,available=t+m+(i==10?1:0);
            rows.add(new ResearchDataset.Row(new Market.Bar(t,100,101,99,100,1),"WS_CONFIRMED",t+m,available,i==12?t+5*m:0));
        }
        ResearchDataset ds=new ResearchDataset("linear:BTCUSDT",start,end,end+m,start+30*m,start+45*m,3,2,2,rows);
        assertEquals(ResearchDataset.Partition.TRAIN,ds.partition(start+3*m));
        assertEquals(ResearchDataset.Partition.EXCLUDED,ds.partition(start+29*m));
        assertEquals(ResearchDataset.Partition.EXCLUDED,ds.partition(start+34*m));
        assertEquals(ResearchDataset.Partition.VALIDATION,ds.partition(start+35*m));
        assertTrue(ds.inputs(start+11*m).isEmpty());assertEquals(3,ds.inputs(start+12*m).size());
        assertTrue(ds.inputs(start+13*m).size()==3);
        assertNull(ds.target(start+11*m)); // target at minute 12 later conflicted
        for(ResearchDataset.Partition p:ResearchDataset.Partition.values()){
            int[] reference=new int[3];for(long t=start;t<end;t+=m)if(ds.partition(t)==p){reference[0]++;if(!ds.inputs(t).isEmpty()){reference[1]++;if(ds.target(t)!=null)reference[2]++;}}
            assertArrayEquals(reference,ds.sampleCounts().get(p));
        }
        ResearchDataset delayed=new ResearchDataset("linear:BTCUSDT",start,end,end+m,start+30*m,start+45*m,3,2,2,1000,rows);
        assertEquals(3,delayed.inputs(start+11*m).size());
        for(ResearchDataset.Partition p:ResearchDataset.Partition.values()){
            int[] reference=new int[3];for(long x=start;x<end;x+=m)if(delayed.partition(x)==p){reference[0]++;if(!delayed.inputs(x).isEmpty()){reference[1]++;if(delayed.target(x)!=null)reference[2]++;}}
            assertArrayEquals(reference,delayed.sampleCounts().get(p));
        }
        ResearchDataset context=new ResearchDataset("linear:BTCUSDT",start,end,end+m,start+30*m,start+45*m,5,1,1,1000,rows);
        assertEquals(1,context.context(start+5*m,5).size());assertEquals(5,context.context(start+5*m,5).firstEntry().getValue().v,0);
        assertTrue(context.context(start+6*m,5).isEmpty());
        ByteArrayOutputStream out=new ByteArrayOutputStream();String hash=DatasetArchive.write(ds,out);
        DatasetArchive.Verified v=DatasetArchive.read(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(hash,v.sha256);assertEquals(ds.report(),v.dataset.report());
        assertEquals(3,v.dataset.inputs(start+12*m).size());
        byte[] bad=out.toByteArray();bad[bad.length-1]^=1;try{DatasetArchive.read(new ByteArrayInputStream(bad));fail();}catch(IOException expected){}
    }
}
