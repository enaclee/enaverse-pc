package com.enaclee.enaverse.core;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
/** Bounded batch KNN; training rows must be chronological, ties use row index. */
public final class NativeKnn {
    private static volatile boolean enabled=load();
    private static final AtomicLong nativeCalls=new AtomicLong(),javaCalls=new AtomicLong(),failures=new AtomicLong(),nanos=new AtomicLong(),checks=new AtomicLong(),mismatches=new AtomicLong(),attempts=new AtomicLong();
    private NativeKnn(){}
    private static boolean load(){try{System.loadLibrary("enacore_native");return true;}catch(LinkageError|SecurityException e){return false;}}
    private static native int[] nativeBatch(double[] m,double[] q,int d,int k);
    public static boolean available(){return enabled;}
    public static String report(){return (enabled?"C++ доступен":"Java fallback")+" · native="+nativeCalls.get()+" · Java="+javaCalls.get()+" · fallback="+failures.get()+" · контроль="+checks.get()+" · несовпадения="+mismatches.get()+" · ms="+nanos.get()/1000000;}
    private static void validate(double[] m,double[] q,int d,int k){if(m==null||q==null||d<1||d>6||m.length%d!=0||q.length%d!=0||m.length/d>4032||q.length/d<1||q.length/d>181||k<1||k>32||k>m.length/d)throw new IllegalArgumentException("shape");for(double v:m)if(!Double.isFinite(v)||Math.abs(v)>1e100)throw new IllegalArgumentException("matrix");for(double v:q)if(!Double.isFinite(v)||Math.abs(v)>1e100)throw new IllegalArgumentException("query");}
    private static double distance(double[] m,double[] q,int d,int a,int b){double s=0;for(int j=0;j<d;j++){double x=q[b*d+j]-m[a*d+j];s+=x*x;}return s;}
    private static boolean valid(int[] r,double[] m,double[] q,int d,int k){if(r==null||r.length!=q.length/d*k)return false;for(int b=0;b<q.length/d;b++){double prev=-1;int last=-1;for(int j=0;j<k;j++){int a=r[b*k+j];if(a<0||a>=m.length/d)return false;double x=distance(m,q,d,a,b);if(x<prev||(x==prev&&a<=last))return false;prev=x;last=a;}}return true;}
    /** Validate one rotating query against independent Java selection on first and every 64th call. */
    private static boolean parity(int[] r,double[] m,double[] q,int d,int k,long attempt){
        if(attempt!=1&&attempt%64!=0)return true;
        int row=(int)((attempt/64)%(q.length/d));
        int[] expected=reference(m,Arrays.copyOfRange(q,row*d,(row+1)*d),d,k);
        checks.incrementAndGet();
        boolean ok=Arrays.equals(expected,Arrays.copyOfRange(r,row*k,(row+1)*k));
        if(!ok)mismatches.incrementAndGet();
        return ok;
    }
    public static int[] batch(double[] m,double[] q,int d,int k){validate(m,q,d,k);long at=System.nanoTime();try{if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();if(enabled){try{long attempt=attempts.incrementAndGet();int[] r=nativeBatch(m,q,d,k);if(valid(r,m,q,d,k)&&parity(r,m,q,d,k,attempt)){nativeCalls.incrementAndGet();return r;}}catch(LinkageError e){enabled=false;}failures.incrementAndGet();enabled=false;}javaCalls.incrementAndGet();return reference(m,q,d,k);}finally{nanos.addAndGet(System.nanoTime()-at);}}
    public static int[] reference(double[] m,double[] q,int d,int k){validate(m,q,d,k);int[] out=new int[q.length/d*k];double[] dist=new double[m.length/d];for(int b=0;b<q.length/d;b++){if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();for(int i=0;i<dist.length;i++)dist[i]=distance(m,q,d,i,b);Comparator<Integer> cmp=(a,c)->{int v=Double.compare(dist[a],dist[c]);return v!=0?v:Integer.compare(a,c);};PriorityQueue<Integer> h=new PriorityQueue<>(cmp.reversed());for(int i=0;i<dist.length;i++){if(h.size()<k)h.add(i);else if(cmp.compare(i,h.peek())<0){h.poll();h.add(i);}}Integer[] a=h.toArray(new Integer[0]);Arrays.sort(a,cmp);for(int i=0;i<k;i++)out[b*k+i]=a[i];}return out;}
}
