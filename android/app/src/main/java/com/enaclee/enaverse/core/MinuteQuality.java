package com.enaclee.enaverse.core;
import java.io.*;
import java.util.*;
/** R16: bounded prequential monitor. Replay calibrates, never counts as new live evidence. */
final class MinuteQuality {
    static final int CAP=96,MIN_GLOBAL=40,MIN_KIND=24,MIN_INTERVAL=40;
    static final int VERSION=1;
    static final class Error {
        final double ridge,category,zero;final boolean ready,hit;
        Error(double r,double c,double z,boolean ready,boolean hit){ridge=r;category=c;zero=z;this.ready=ready;this.hit=hit;}
    }
    static final class Stats{
        final int n,intervalN,hits;final double ridge,category,zero;
        Stats(ArrayDeque<Error> a){n=a.size();double r=0,c=0,z=0;int b=0,h=0;for(Error e:a){r+=e.ridge;c+=e.category;z+=e.zero;if(e.ready){b++;if(e.hit)h++;}}ridge=n==0?Double.NaN:r/n;category=n==0?Double.NaN:c/n;zero=n==0?Double.NaN:z/n;intervalN=b;hits=h;}
        boolean ridgeBad(int min){return n>=min&&ridge>Math.max(.05,zero*1.10)&&ridge>zero+.05;}
        boolean categoryLeads(int min){
            return categoryGood(min)&&category+.05<ridge*.90;
        }
        boolean categoryGood(int min){return n>=min&&category+.05<zero*.95;}
    }
    final ArrayDeque<Error> global=new ArrayDeque<>();
    final EnumMap<AutoScalp.Kind,ArrayDeque<Error>> groups=new EnumMap<>(AutoScalp.Kind.class);
    final EnumMap<AutoScalp.Kind,ArrayDeque<Double>> ridgeErrors=new EnumMap<>(AutoScalp.Kind.class),categoryErrors=new EnumMap<>(AutoScalp.Kind.class);
    MinuteQuality(){for(AutoScalp.Kind k:AutoScalp.Kind.values()){groups.put(k,new ArrayDeque<>());ridgeErrors.put(k,new ArrayDeque<>());categoryErrors.put(k,new ArrayDeque<>());}}
    static <T> void push(ArrayDeque<T> a,T x,int cap){a.addLast(x);if(a.size()>cap)a.removeFirst();}
    void observe(AutoScalp.Forecast f,double actual,boolean replay){
        double c=Math.abs(actual-f.categoryBps);push(categoryErrors.get(f.kind),c,AutoScalp.CAP);
        if(!Double.isFinite(f.ridgeBps))return;
        double r=Math.abs(actual-f.ridgeBps);push(ridgeErrors.get(f.kind),r,AutoScalp.CAP);
        if(!replay){Error e=new Error(r,c,Math.abs(actual),f.ready(),f.ready()&&Math.abs(actual-f.estimateBps)<=f.radiusBps);push(global,e,CAP);push(groups.get(f.kind),e,CAP);}
    }
    void clear(){global.clear();for(AutoScalp.Kind k:AutoScalp.Kind.values()){groups.get(k).clear();ridgeErrors.get(k).clear();categoryErrors.get(k).clear();}}
    Stats global(){return new Stats(global);}
    Stats kind(AutoScalp.Kind k){return new Stats(groups.get(k));}
    String state(AutoScalp.Kind k){Stats a=global(),b=kind(k);boolean badA=a.ridgeBad(MIN_GLOBAL),badB=b.ridgeBad(MIN_KIND);
        if(badA||badB)return (!badA||a.categoryGood(MIN_GLOBAL))&&(!badB||b.categoryGood(MIN_KIND))?"CATEGORY_FALLBACK":"DEGRADED_PAUSE";
        // Both models are scored on the same matured, non-overlapping live observations.
        // Prefer the simpler estimator only with corroboration in this flow regime.
        if(a.categoryLeads(MIN_GLOBAL)&&b.categoryLeads(MIN_KIND))return "CATEGORY_FALLBACK";
        return a.n>=MIN_GLOBAL?"MONITORING":"COLLECTING";
    }
    ArrayDeque<Double> interval(AutoScalp.Kind k,boolean ridge,ArrayDeque<Double> fallback){ArrayDeque<Double> a=(ridge?ridgeErrors:categoryErrors).get(k);return a.size()>=MIN_INTERVAL?a:fallback;}
    private static void writeErrors(DataOutput out,ArrayDeque<Error> a)throws IOException{out.writeInt(a.size());for(Error e:a){out.writeDouble(e.ridge);out.writeDouble(e.category);out.writeDouble(e.zero);out.writeBoolean(e.ready);out.writeBoolean(e.hit);}}
    private static void readErrors(DataInput in,ArrayDeque<Error> a)throws IOException{int n=AutoScalp.count(in,CAP);for(int i=0;i<n;i++){double r=AutoScalp.number(in,true),c=AutoScalp.number(in,true),z=AutoScalp.number(in,true);boolean ready=in.readBoolean(),hit=in.readBoolean();if(hit&&!ready)throw new IOException("Invalid coverage");a.add(new Error(r,c,z,ready,hit));}}
    void write(DataOutput out)throws IOException{out.writeInt(VERSION);writeErrors(out,global);for(AutoScalp.Kind k:AutoScalp.Kind.values()){writeErrors(out,groups.get(k));AutoScalp.writeValues(out,ridgeErrors.get(k));AutoScalp.writeValues(out,categoryErrors.get(k));}}
    void read(DataInput in)throws IOException{if(in.readInt()!=VERSION)throw new IOException("Monitor version");readErrors(in,global);for(AutoScalp.Kind k:AutoScalp.Kind.values()){readErrors(in,groups.get(k));AutoScalp.readValues(in,ridgeErrors.get(k),true);AutoScalp.readValues(in,categoryErrors.get(k),true);}}
}
