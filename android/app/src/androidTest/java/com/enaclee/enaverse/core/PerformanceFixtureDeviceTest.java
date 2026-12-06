package com.enaclee.enaverse.core;
import android.os.Build;
import android.os.Debug;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import java.util.concurrent.*;
/** Same deterministic workload can be run on emulator or ARM. No hardware-independent SLO. */
public class PerformanceFixtureDeviceTest{
    @Test public void burstSlowConsumerAndNativeParity()throws Exception{
        IngressQueue q=new IngressQueue(64,65536,1024);LatencyWindow offer=new LatencyWindow(1024);
        q.advance("spot",1);q.advance("linear",1);
        for(int i=0;i<64;i++){long n=System.nanoTime();assertTrue(q.offer("spot",1,"frame-"+i,1000+i,i));offer.add(System.nanoTime()-n);}
        long start=System.nanoTime();
        assertFalse(q.offer("spot",1,"overflow",2000,2000));assertEquals(65,q.lost());assertTrue(q.take().gap);
        long recovery=System.nanoTime()-start;q.advance("spot",2);assertTrue(q.offer("spot",2,"snapshot",3000,3000));assertEquals("snapshot",q.take().raw);q.close();
        Random random=new Random(511);double[] m=new double[1024*6],x=new double[32*6];for(int i=0;i<m.length;i++)m[i]=random.nextInt(31)-15;for(int i=0;i<x.length;i++)x[i]=random.nextInt(31)-15;
        LatencyWindow javaMs=new LatencyWindow(16),batchMs=new LatencyWindow(16);boolean nativeBefore=NativeKnn.available();
        for(int i=0;i<6;i++){long n=System.nanoTime();int[] ref=NativeKnn.reference(m,x,6,16);javaMs.add(System.nanoTime()-n);n=System.nanoTime();int[] result=NativeKnn.batch(m,x,6,16);batchMs.add(System.nanoTime()-n);assertArrayEquals(ref,result);}
        Debug.MemoryInfo memory=new Debug.MemoryInfo();Debug.getMemoryInfo(memory);
        android.util.Log.i("ENA_BENCH","L11_BENCH model="+Build.MODEL+" abi="+Arrays.toString(Build.SUPPORTED_ABIS)+" pss_kib="+memory.getTotalPss()+" offer "+offer.snapshot().report()+" recovery_ns="+recovery+" java "+javaMs.snapshot().report()+" batch "+batchMs.snapshot().report()+" native_before="+nativeBefore+" native_after="+NativeKnn.available());
    }
    @Test public void separateFeedQueuesPreserveOtherChannelDuringBurst()throws Exception{
        IngressPartitions p=new IngressPartitions(64,65536,1024);try{
            IngressQueue spot=p.queue("spot"),linear=p.queue("linear");spot.advance("spot",1);linear.advance("linear",1);
            for(int i=0;i<64;i++)assertTrue(spot.offer("spot",1,"frame"+i,1000+i,i));
            assertFalse(spot.offer("spot",1,"overflow",2000,2000));
            for(int i=0;i<64;i++)assertTrue(linear.offer("linear",1,"linear"+i,3000+i,3000+i));
            for(int i=0;i<64;i++){assertEquals("linear"+i,linear.take().raw);linear.done(true,false);}
            assertTrue(spot.take().gap);spot.advance("spot",2);assertTrue(spot.offer("spot",2,"snapshot",5000,5000));
            assertEquals("snapshot",spot.take().raw);spot.done(true,false);
            org.json.JSONObject j=p.json();assertEquals(65,j.getLong("loss"));assertEquals(65,j.getLong("processed"));
            assertEquals(0,j.getJSONObject("partitions").getJSONObject("linear").getLong("loss"));
        }finally{p.close();}
    }
    @Test public void concurrentBoundedQueueShutdown()throws Exception{
        IngressQueue q=new IngressQueue(32,4096,128);ExecutorService worker=Executors.newSingleThreadExecutor();CountDownLatch entered=new CountDownLatch(1);
        try{Future<Integer> future=worker.submit(()->{entered.countDown();int count=0;for(IngressQueue.Frame f;(f=q.take())!=null;){count++;if(!f.gap)q.done(true,false);}return count;});
            assertTrue(entered.await(2,TimeUnit.SECONDS));for(int i=0;i<10000;i++){q.offer("spot",1,"frame",1000+i,i);assertTrue(q.depth()<=32);}
            q.close();assertTrue(future.get(5,TimeUnit.SECONDS)>=0);assertTrue(q.depth()==0);assertTrue(q.lost()>0||q.report().contains("processed="));
        }finally{q.close();worker.shutdownNow();}
    }
}
