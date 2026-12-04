package com.enaclee.enaverse.core;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
/** Exact ordered example origins at the actual legacy split and selection stages.
 * Not a guarantee of feature availability, blind OOS, or stored numerical feature values. */
public final class TrainingMembership {
    public static final String VERSION="training-membership-v1";
    public static final int MAX_BYTES=65536;
    public final String sha256,payload;
    private TrainingMembership(String payload){
        this.payload=payload;
        byte[] bytes=payload.getBytes(StandardCharsets.UTF_8);if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("Membership limit");
        try{byte[] hash=MessageDigest.getInstance("SHA-256").digest(bytes);StringBuilder s=new StringBuilder();for(byte b:hash)s.append(String.format(Locale.ROOT,"%02x",b&255));sha256=s.toString();}
        catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
    }
    private static void append(StringBuilder s,String name,List<Long> rows,boolean ordered){
        if(rows.size()>ScalpStudy.MAX_BARS)throw new IllegalArgumentException("Membership rows");
        s.append(name).append(':').append(rows.size()).append(':');
        long last=0;Set<Long> seen=new HashSet<>();
        for(long t:rows){
            if(t<=0||t%Market.MIN!=0||!seen.add(t)||(ordered&&t<=last))throw new IllegalArgumentException("Membership timestamp");
            // First absolute minute, thereafter signed deltas; preserve KNN ranking.
            s.append((t-last)/Market.MIN).append(',');last=t;
        }s.append('\n');
    }
    public static TrainingMembership create(List<Long> train,List<Long> test,List<Long> fit,List<Long> scored,List<Long> neighbors){
        Set<Long> a=new HashSet<>(train),b=new HashSet<>(test);
        if(!Collections.disjoint(a,b)||!a.containsAll(fit)||!b.containsAll(scored)||!a.containsAll(neighbors))throw new IllegalArgumentException("Membership split");
        StringBuilder s=new StringBuilder(VERSION).append('\n');
        append(s,"train",train,true);append(s,"test",test,true);append(s,"fit",fit,true);append(s,"scored",scored,true);append(s,"neighbors",neighbors,false);
        return new TrainingMembership(s.toString());
    }
}
