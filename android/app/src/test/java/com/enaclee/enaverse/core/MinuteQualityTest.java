package com.enaclee.enaverse.core;
import org.junit.Test;
import java.io.*;
import java.util.ArrayDeque;
import static org.junit.Assert.*;
public class MinuteQualityTest{
    @Test public void simplerEstimatorNeedsBothMatchedWindowsAndCanRecover(){
        MinuteQuality q=new MinuteQuality();AutoScalp.Kind k=AutoScalp.Kind.ALIGNED;
        MinuteQuality.Error e=new MinuteQuality.Error(1.5,1,2,true,true);
        for(int i=0;i<40;i++)q.global.add(e);
        assertEquals("MONITORING",q.state(k));
        for(int i=0;i<24;i++)q.groups.get(k).add(e);
        assertEquals("CATEGORY_FALLBACK",q.state(k));
        assertEquals("MONITORING",q.state(AutoScalp.Kind.MIXED));
        for(int i=0;i<96;i++){
            MinuteQuality.Error good=new MinuteQuality.Error(.5,1,2,true,true);
            MinuteQuality.push(q.global,good,96);MinuteQuality.push(q.groups.get(k),good,96);
        }
        assertEquals("MONITORING",q.state(k));
    }
    @Test public void globalAndLocalDegradationCanPauseOrFallback(){
        MinuteQuality q=new MinuteQuality();AutoScalp.Kind k=AutoScalp.Kind.ALIGNED;
        assertEquals("COLLECTING",q.state(k));
        for(int i=0;i<40;i++)MinuteQuality.push(q.global,new MinuteQuality.Error(4,3,2,true,false),MinuteQuality.CAP);
        assertEquals("DEGRADED_PAUSE",q.state(k));
        q.global.clear();
        for(int i=0;i<40;i++)MinuteQuality.push(q.global,new MinuteQuality.Error(4,1,2,true,true),MinuteQuality.CAP);
        assertEquals("CATEGORY_FALLBACK",q.state(k));
        q.global.clear();
        for(int i=0;i<24;i++)MinuteQuality.push(q.groups.get(k),new MinuteQuality.Error(4,3,2,true,false),MinuteQuality.CAP);
        assertEquals("DEGRADED_PAUSE",q.state(k));
        assertEquals("COLLECTING",q.state(AutoScalp.Kind.MIXED));
    }
    @Test public void calibrationRequiresEnoughLocalErrors(){
        MinuteQuality q=new MinuteQuality();AutoScalp.Kind k=AutoScalp.Kind.PRICE_CONFLICT;
        ArrayDeque<Double> fallback=new ArrayDeque<>();fallback.add(2d);
        assertSame(fallback,q.interval(k,true,fallback));
        for(int i=0;i<40;i++)q.ridgeErrors.get(k).add(3d);
        assertSame(q.ridgeErrors.get(k),q.interval(k,true,fallback));
        assertSame(fallback,q.interval(k,false,fallback));
    }
    @Test public void qualityRoundTripPreservesScopeAndCounts()throws Exception{
        MinuteQuality q=new MinuteQuality();AutoScalp.Kind k=AutoScalp.Kind.BOOK_TRADE_CONFLICT;
        for(int i=0;i<40;i++){q.global.add(new MinuteQuality.Error(4,1,2,true,i%2==0));q.groups.get(k).add(new MinuteQuality.Error(4,1,2,true,i%2==0));q.ridgeErrors.get(k).add(4d);}
        ByteArrayOutputStream b=new ByteArrayOutputStream();q.write(new DataOutputStream(b));
        MinuteQuality r=new MinuteQuality();r.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray())));
        assertEquals("CATEGORY_FALLBACK",r.state(k));assertEquals(20,r.global().hits);assertEquals(40,r.kind(k).n);
    }
}
