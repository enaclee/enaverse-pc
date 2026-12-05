package com.enaclee.enaverse.core;
import java.util.*;
/** Fixed-size exact recent latency sample, monotonic nanoseconds, no unbounded history. */
public final class LatencyWindow{
    private final long[] samples;private int used,next;private long count,max,total;
    public LatencyWindow(int cap){if(cap<1||cap>8192)throw new IllegalArgumentException("Latency cap");samples=new long[cap];}
    public synchronized void add(long ns){if(ns<0)return;samples[next]=ns;next=(next+1)%samples.length;used=Math.min(samples.length,used+1);count++;max=Math.max(max,ns);total+=ns;}
    public static final class Snapshot{
        public final long count,p50,p95,p99,max;public final int sample;
        Snapshot(long c,int n,long a,long b,long d,long m){count=c;sample=n;p50=a;p95=b;p99=d;max=m;}
        public org.json.JSONObject json()throws org.json.JSONException{return new org.json.JSONObject().put("count",count).put("recent_samples",sample).put("p50_ns",p50<0?org.json.JSONObject.NULL:p50).put("p95_ns",p95<0?org.json.JSONObject.NULL:p95).put("p99_ns",p99<0?org.json.JSONObject.NULL:p99).put("max_ns",max<0?org.json.JSONObject.NULL:max);}
        public String report(){return "n="+count+" recent="+sample+" p50/p95/p99="+ms(p50)+"/"+ms(p95)+"/"+ms(p99)+" ms · max="+ms(max);}
        private static String ms(long n){return n<0?"—":String.format(Locale.ROOT,"%.3f",n/1e6);}
    }
    private static long q(long[] a,double p){return a.length==0?-1:a[Math.max(0,(int)Math.ceil(p*a.length)-1)];}
    public synchronized Snapshot snapshot(){long[] a=Arrays.copyOf(samples,used);Arrays.sort(a);return new Snapshot(count,used,q(a,.5),q(a,.95),q(a,.99),count==0?-1:max);}
}
