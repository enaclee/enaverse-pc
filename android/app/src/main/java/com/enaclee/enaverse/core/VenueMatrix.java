package com.enaclee.enaverse.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One selected USDT market per instance. Independent socket callbacks replace the
 * last trade only; a single sampler freezes observations, never backdates them.
 * Last trade vs last trade. A gap is not a zero spread or an arbitrage quote.
 */
public final class VenueMatrix {
    public static final long TTL_MS=5000, ALIGN_MS=2000;
    public static final long STEP_MS=5000;
    private static final long CLOCK_TOLERANCE=1000;
    public static final class Print {
        public final double price;
        public final long at,received,elapsed;
        public Print(double price,long at,long received,long elapsed){
            this.price=price;this.at=at;this.received=received;this.elapsed=elapsed;
        }
        boolean sane(){
            return Market.positive(price)&&at>0&&received>0&&elapsed>=0&&at-received<=CLOCK_TOLERANCE;
        }
        public long age(long now,long mono){
            if(!sane()||now<received||mono<elapsed||Math.abs((now-received)-(mono-elapsed))>CLOCK_TOLERANCE)
                return Long.MAX_VALUE;
            return Math.max(Math.max(now-at,now-received),mono-elapsed);
        }
    }
    public static final class Row {
        public final String venue,reason;
        public final Print print;
        public final double gapBps;
        public final VenueStudy.Link link;
        Row(String name,Print price,double gap,String why,VenueStudy.Link link){
            venue=name;print=price;gapBps=gap;reason=why;this.link=link;
        }
    }
    public static final class Frame {
        public final String market;
        public final long at,elapsed;
        public final Print bybit;
        public final List<Row> rows;
        public final int count;
        public final double medianBps;
        public final VenueStudy.Score score;
        public final boolean sample;
        private final long lifetime;
        Frame(String id,long time,long mono,Print reference,List<Row> data,double[] gaps,int valid,
              VenueStudy.Score score,boolean sample,long ttl){
            market=id;at=time;elapsed=mono;bybit=reference;rows=Collections.unmodifiableList(data);
            count=valid;this.score=score;this.sample=sample;lifetime=ttl;
            medianBps=valid>=3?median(gaps,valid):Double.NaN;
        }
        public boolean current(long now,long mono){
            return now>=at&&mono>=elapsed&&Math.max(now-at,mono-elapsed)<=lifetime
                &&Math.abs((now-at)-(mono-elapsed))<=CLOCK_TOLERANCE;
        }
    }
    private static final class Slot {
        Print last;
        String status="Подключение";
        long generation;
    }
    private final Map<String,Slot> slots=new LinkedHashMap<>();
    private final String market;
    private final VenueStudy study;
    private long bucket=-1,lastWall,lastMono;
    public VenueMatrix(String market,String[] names){
        this.market=market;
        for(String name:names)if(slots.put(name,new Slot())!=null)throw new IllegalArgumentException("duplicate venue");
        study=new VenueStudy(names.length);
    }
    public synchronized void trade(String name,double price,long at,long received,long mono){
        Slot slot=slots.get(name);
        if(slot==null||!Market.positive(price)||at<=0||received<=0||mono<0||at-received>CLOCK_TOLERANCE
                ||received-at>TTL_MS||slot.last!=null&&(slot.last.at>at||slot.last.received>received
                ||slot.last.elapsed>mono))return;
        slot.last=new Print(price,at,received,mono);
        slot.status="";
    }
    public synchronized void status(String name,String why){
        Slot slot=slots.get(name);
        if(slot!=null){
            slot.generation++;slot.last=null;slot.status=why==null?"Нет данных":why;
        }
    }
    private static double median(double[] data,int n){
        Arrays.sort(data,0,n);
        return (n&1)==0?data[n/2-1]/2+data[n/2]/2:data[n/2];
    }
    /** Called only by the independent sampler. No storage or network work under this lock. */
    public synchronized Frame sample(Print ref,long now,long mono){
        if(now<=0||mono<0)throw new IllegalArgumentException("clock");
        if(lastWall>0&&(now<lastWall||mono<lastMono||Math.abs((now-lastWall)-(mono-lastMono))>CLOCK_TOLERANCE)){
            study.reset();
            // Wall-clock corrections must not cause another sample in the same monotonic slot.
            if(mono<lastMono)bucket=-1;
            for(Slot slot:slots.values())if(slot.last!=null){slot.last=null;slot.status="Смена часов";}
        }else if(lastWall>0&&mono-lastMono>STEP_MS*2){
            // A paused sampler breaks the series. Sockets may already have fresh
            // prints on resume, so apply normal age checks to each one below.
            study.reset();
        }
        lastWall=now;lastMono=mono;
        boolean snapshot=mono/STEP_MS!=bucket&&mono%STEP_MS<1200;
        if(snapshot)bucket=mono/STEP_MS;
        // The engine can withdraw its reference on a disconnect or rejected
        // feed even between samples. A quick reconnect must not bridge it.
        if(ref==null&&!snapshot)study.interruptReference();
        long life=1600,baseAge=ref==null?Long.MAX_VALUE:ref.age(now,mono);
        if(baseAge>TTL_MS)ref=null;
        int n=slots.size(),valid=0,k=0;
        double[] gaps=new double[n],values=new double[n];
        long[] generations=new long[n];
        Arrays.fill(values,Double.NaN);
        List<Row> data=new ArrayList<>(n);
        for(Map.Entry<String,Slot> entry:slots.entrySet()){
            Slot slot=entry.getValue();
            Print x=slot.last;
            String why=slot.status;
            long age=x==null?Long.MAX_VALUE:x.age(now,mono);
            double gap=Double.NaN;
            if(x!=null){
                if(age>TTL_MS){why=age==Long.MAX_VALUE?"Время вне допуска":"Нет свежих сделок";x=null;}
                else{
                    if(ref==null)why="Нет базы Bybit";
                    else if(Math.abs(x.at-ref.at)>ALIGN_MS||Math.abs(x.received-ref.received)>ALIGN_MS
                            ||Math.abs(x.elapsed-ref.elapsed)>ALIGN_MS)
                        why="Разные моменты";
                    else{
                        gap=(x.price/ref.price-1)*10000;
                        if(Double.isFinite(gap)){
                            gaps[valid++]=gap;
                            // Tighter data gate for lead/lag and forward errors than for a displayed print.
                            if(Math.max(age,baseAge)<=1500&&Math.abs(x.at-ref.at)<=1000)values[k]=x.price;
                        }else{gap=Double.NaN;why="Нет сравнения";}
                    }
                }
            }
            generations[k++]=slot.generation;
            data.add(new Row(entry.getKey(),x,gap,why,null));
        }
        if(snapshot)study.observe(bucket,mono,baseAge<=1500&&ref!=null?ref.price:Double.NaN,values,generations);
        for(int i=0;i<n;i++){
            Row row=data.get(i);
            data.set(i,new Row(row.venue,row.print,row.gapBps,row.reason,study.link(i)));
        }
        return new Frame(market,now,mono,ref,data,gaps,valid,study.score(),snapshot,life);
    }
}
