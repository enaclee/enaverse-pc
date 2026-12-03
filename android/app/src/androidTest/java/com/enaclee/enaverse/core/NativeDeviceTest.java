package com.enaclee.enaverse.core;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Random;
public class NativeDeviceTest {
    @Test public void nativeBatchParity(){assertTrue("JNI library not loaded",NativeKnn.available());Random r=new Random(42);for(int d=1;d<=6;d++)for(int size:new int[]{32,100,1000,4032})for(int count:new int[]{1,4,181})for(int k:new int[]{1,16,32}){double[] m=new double[size*d],q=new double[count*d];for(int i=0;i<m.length;i++)m[i]=r.nextInt(11)-5;for(int i=0;i<q.length;i++)q[i]=r.nextInt(11)-5;assertArrayEquals(NativeKnn.reference(m,q,d,k),NativeKnn.batch(m,q,d,k));}assertTrue("unexpected fallback",NativeKnn.available());}
}
