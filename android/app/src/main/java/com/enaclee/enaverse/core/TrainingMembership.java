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
    /** Parse and canonicalize portable membership, rejecting altered counts/order/overflow. */
    public static TrainingMembership parse(String payload){
        if(payload==null||payload.length()>MAX_BYTES)throw new IllegalArgumentException("Membership limit");
        String[] lines=payload.split("\\n",-1);
        if(lines.length!=7||!VERSION.equals(lines[0])||!lines[6].isEmpty())throw new IllegalArgumentException("Membership format");
        List<List<Long>> groups=new ArrayList<>();
        String[] names={"train","test","fit","scored","neighbors"};
        for(int i=0;i<names.length;i++){
            String[] parts=lines[i+1].split(":",-1);
            if(parts.length!=3||!names[i].equals(parts[0]))throw new IllegalArgumentException("Membership group");
            int n=Integer.parseInt(parts[1]);if(n<0||n>ScalpStudy.MAX_BARS)throw new IllegalArgumentException("Membership count");
            String[] deltas=parts[2].split(",",-1);
            if(deltas.length!=n+1||!deltas[n].isEmpty())throw new IllegalArgumentException("Membership count mismatch");
            List<Long> out=new ArrayList<>(n);long minute=0;
            for(int j=0;j<n;j++){minute=Math.addExact(minute,Long.parseLong(deltas[j]));out.add(Math.multiplyExact(minute,Market.MIN));}
            groups.add(out);
        }
        TrainingMembership result=create(groups.get(0),groups.get(1),groups.get(2),groups.get(3),groups.get(4));
        if(!payload.equals(result.payload))throw new IllegalArgumentException("Noncanonical membership");
        return result;
    }
    public static TrainingMembership create(List<Long> train,List<Long> test,List<Long> fit,List<Long> scored,List<Long> neighbors){
        Set<Long> a=new HashSet<>(train),b=new HashSet<>(test);
        if(!Collections.disjoint(a,b)||!a.containsAll(fit)||!b.containsAll(scored)||!a.containsAll(neighbors))throw new IllegalArgumentException("Membership split");
        StringBuilder s=new StringBuilder(VERSION).append('\n');
        append(s,"train",train,true);append(s,"test",test,true);append(s,"fit",fit,true);append(s,"scored",scored,true);append(s,"neighbors",neighbors,false);
        return new TrainingMembership(s.toString());
    }
}
