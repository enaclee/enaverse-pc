package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class DatasetArchiveTest {
    @Test public void optimizedCoverageMatchesReferenceAcrossMissingAndLateRows(){
        Random random=new Random(8731);long m=Market.MIN,start=1800000000000L,end=start+180*m;
        for(int run=0;run<30;run++){
            List<ResearchDataset.Row> rows=new ArrayList<>();
            for(int i=0;i<180;i++){
                if(random.nextInt(8)==0)continue;long t=start+i*m,received=t+m,available=received+random.nextInt(90000);
                String source=random.nextInt(8)==0?null:"REST_HISTORY";
                long conflict=random.nextInt(10)==0?t+2*m:0;
                if(source==null){received=0;available=0;}
                rows.add(new ResearchDataset.Row(new Market.Bar(t,100,101,99,100,1),source,received,available,conflict));
            }
            ResearchDataset ds=new ResearchDataset("spot:XAUTUSDT",start,end,end+3*m,start+80*m,start+130*m,1+random.nextInt(12),1,1,random.nextInt(30001),rows);
            Map<ResearchDataset.Partition,int[]> counts=ds.sampleCounts();
            for(ResearchDataset.Partition p:ResearchDataset.Partition.values()){
                int[] reference=new int[3];
                for(long x=start;x<end;x+=m)if(ds.partition(x)==p){reference[0]++;if(!ds.inputs(x).isEmpty()){reference[1]++;if(ds.target(x)!=null)reference[2]++;}}
                assertArrayEquals(reference,counts.get(p));
            }
        }
    }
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
    @Test public void exportVerifiedRetainsExactIdentityAndRejectsDamage()throws Exception{
        long m=Market.MIN,start=1800000000000L,end=start+60*m;
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<60;i++){long t=start+i*m;rows.add(new ResearchDataset.Row(new Market.Bar(t,100,101,99,100,1),"WS_CONFIRMED",t+m,t+m,0));}
        ResearchDataset ds=new ResearchDataset("linear:BTCUSDT",start,end,end+m,start+30*m,start+45*m,3,2,2,rows);
        File dir=java.nio.file.Files.createTempDirectory("ena-export-").toFile();
        try{
            ByteArrayOutputStream source=new ByteArrayOutputStream();String hash=DatasetArchive.write(ds,source);
            File file=new File(dir,"dataset-"+hash+".end");java.nio.file.Files.write(file.toPath(),source.toByteArray());
            ByteArrayOutputStream copy=new ByteArrayOutputStream();assertEquals(hash,DatasetArchive.exportVerified(dir,file.getName(),copy));
            assertArrayEquals(source.toByteArray(),copy.toByteArray());DatasetArchive.verifyExport(new ByteArrayInputStream(copy.toByteArray()),hash);
            byte[] bad=copy.toByteArray();bad[bad.length-1]^=1;try{DatasetArchive.verifyExport(new ByteArrayInputStream(bad),hash);fail();}catch(IOException expected){}
            try{DatasetArchive.verifyExport(new ByteArrayInputStream(copy.toByteArray()),"0".repeat(64));fail();}catch(IOException expected){}
            try{DatasetArchive.exportVerified(dir,"../"+file.getName(),new ByteArrayOutputStream());fail();}catch(IOException expected){}
            assertArrayEquals(source.toByteArray(),java.nio.file.Files.readAllBytes(file.toPath()));
        }finally{for(File f:Objects.requireNonNull(dir.listFiles()))f.delete();dir.delete();}
    }
    @Test public void existingDatasetIsReusableAtFileQuotaButDamageFailsClosed()throws Exception{
        long m=Market.MIN,start=1800000000000L,end=start+60*m;
        List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<60;i++){long t=start+i*m;rows.add(new ResearchDataset.Row(new Market.Bar(t,100,101,99,100,1),"WS_CONFIRMED",t+m,t+m,0));}
        ResearchDataset ds=new ResearchDataset("linear:BTCUSDT",start,end,end+m,start+30*m,start+45*m,3,2,2,rows);
        ResearchDataset other=new ResearchDataset("linear:BTCUSDT",start,end,end+2*m,start+30*m,start+45*m,3,2,2,rows);
        File dir=java.nio.file.Files.createTempDirectory("ena-quota-").toFile();
        try{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();String hash=DatasetArchive.write(ds,bytes);
            File existing=new File(dir,"dataset-"+hash+".end");
            java.nio.file.Files.write(existing.toPath(),bytes.toByteArray());
            for(int j=0;j<127;j++)assertTrue(new File(dir,"fixture-"+j).createNewFile());
            assertEquals(existing,DatasetArchive.save(dir,ds));
            assertEquals(128,Objects.requireNonNull(dir.list()).length);
            assertArrayEquals(bytes.toByteArray(),java.nio.file.Files.readAllBytes(existing.toPath()));
            try{DatasetArchive.save(dir,other);fail("New identity must respect quota");}catch(IOException expected){assertEquals("Dataset file quota",expected.getMessage());}
            byte[] damaged=bytes.toByteArray();damaged[damaged.length-1]^=1;
            java.nio.file.Files.write(existing.toPath(),damaged);
            try{DatasetArchive.save(dir,ds);fail("Must not accept damaged identity");}catch(IOException expected){}
            assertArrayEquals(damaged,java.nio.file.Files.readAllBytes(existing.toPath()));
        }finally{for(File f:Objects.requireNonNull(dir.listFiles()))f.delete();dir.delete();}
    }
}
