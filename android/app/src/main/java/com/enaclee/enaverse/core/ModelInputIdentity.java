package com.enaclee.enaverse.core;
import java.io.*;
import java.security.*;
import java.util.*;
/** Exact supplied OHLCV/catalog fingerprint, not proof of historical feature availability. */
public final class ModelInputIdentity {
    public static final String VERSION="legacy-model-input-v1";
    public final String sha256;public final int markets,rows;
    private ModelInputIdentity(String h,int m,int r){sha256=h;markets=m;rows=r;}
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    private static DataOutputStream stream(MessageDigest hash){
        return new DataOutputStream(new BufferedOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},hash),8192));
    }
    public static ModelInputIdentity capture(Map<String,Market> catalog,Map<String,NavigableMap<Long,Market.Bar>> history,long calculationTime){
        if(history.size()>32||catalog.size()>32||calculationTime<=0)throw new IllegalArgumentException("Invalid snapshot");
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");int rows=0;
            try(DataOutputStream d=stream(hash)){
                d.writeUTF(VERSION);d.writeLong(calculationTime);d.writeInt(catalog.size());
                for(Map.Entry<String,Market> e:catalog.entrySet()){
                    Market m=e.getValue();if(!e.getKey().equals(m.id))throw new IllegalArgumentException("Catalog identity");
                    d.writeUTF(e.getKey());d.writeUTF(m.asset);d.writeUTF(m.category);d.writeUTF(m.symbol);d.writeBoolean(m.target);d.writeLong(m.deliveryAt);
                }
                d.writeInt(history.size());
                for(Map.Entry<String,NavigableMap<Long,Market.Bar>> e:history.entrySet()){
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Snapshot interrupted");
                    if(e.getValue().size()>ScalpStudy.MAX_BARS)throw new IllegalArgumentException("Input limit");
                    d.writeUTF(e.getKey());d.writeInt(e.getValue().size());
                    for(Map.Entry<Long,Market.Bar> item:e.getValue().entrySet()){
                        Market.Bar b=item.getValue();if(item.getKey()!=b.t)throw new IllegalArgumentException("Bar identity");
                        d.writeLong(b.t);d.writeDouble(b.o);d.writeDouble(b.h);d.writeDouble(b.l);d.writeDouble(b.c);d.writeDouble(b.v);rows++;
                    }
                }
            }
            return new ModelInputIdentity(hex(hash.digest()),history.size(),rows);
        }catch(IOException|GeneralSecurityException ex){throw new IllegalStateException("Snapshot digest",ex);}
    }
    public static String output(double anchor,double[] low,double[] mid,double[] high){
        if(!Market.positive(anchor)||low==null||mid==null||high==null||low.length!=5||mid.length!=5||high.length!=5)throw new IllegalArgumentException("Output shape");
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");
            try(DataOutputStream d=stream(hash)){
                d.writeUTF("legacy-model-output-v1");d.writeDouble(anchor);
                for(int i=0;i<5;i++){if(!Market.positive(low[i])||!Market.positive(mid[i])||!Market.positive(high[i])||low[i]>mid[i]||mid[i]>high[i])throw new IllegalArgumentException("Output range");d.writeDouble(low[i]);d.writeDouble(mid[i]);d.writeDouble(high[i]);}
            }return hex(hash.digest());
        }catch(IOException|GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
}
