package com.enaclee.enaverse.core;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.Assert.*;

public class MinuteRidgeAdaptationTest {
    private static double[] intercept(){
        double[] x=new double[MinuteRidge.DIM];
        x[0]=1;
        return x;
    }

    private static void live(MinuteRidge m,double[] x,double y,int count){
        for(int i=0;i<count;i++)m.learn(x,y,false,m.adaptation().lastUpdate+Market.MIN);
    }

    private static MinuteRidge warm(double[] x,double value){
        MinuteRidge m=new MinuteRidge();
        for(int i=0;i<MinuteRidge.MIN_TRAIN;i++)m.learn(x,value,true,(i+1)*Market.MIN);
        return m;
    }

    private static void empty(MinuteRidge.Adaptation a){
        assertEquals(0,a.checked);
        assertEquals(0,a.updates);
        assertEquals(0,a.switches);
        assertEquals(0,a.lastUpdate);
        assertEquals(0,a.fastWeight,0);
        assertEquals("COLLECTING",a.state);
        assertTrue(Double.isNaN(a.fastMae));
        assertTrue(Double.isNaN(a.slowMae));
        assertTrue(Double.isNaN(a.flatMae));
        assertTrue(Double.isNaN(a.blendMae));
    }

    @Test public void coldStartLearnsFromFirstLabelAndScoresBeforeEachSubsequentUpdate(){
        MinuteRidge m=new MinuteRidge();
        double[] x=intercept();
        empty(m.adaptation());
        m.learn(x,10,false,Market.MIN);
        MinuteRidge.Adaptation first=m.adaptation();
        assertFalse(m.ready());
        assertEquals(1,first.updates);
        assertEquals(0,first.checked);
        assertEquals(Market.MIN,first.lastUpdate);
        assertEquals(10./17,m.predict(x),1e-12);
        double issued=m.predict(x);
        double[] terms=m.contributions(x);
        m.learn(x,-20,false,2*Market.MIN);
        MinuteRidge.Adaptation second=m.adaptation();
        assertEquals(1,second.checked);
        assertEquals(2,second.updates);
        assertEquals(20+issued,second.slowMae,1e-12);
        assertEquals(20+10./5,second.fastMae,1e-12);
        assertEquals(20+.75*issued+.25*10./5,second.blendMae,1e-12);
        assertEquals(20,second.flatMae,0);
        assertEquals(-10./18,m.predict(x),1e-12);
        assertEquals(issued,terms[0],0);
        assertEquals(1,first.updates);
        assertTrue(Double.isNaN(first.slowMae));
        // The third prediction gives an independent closed form for forgetting.
        m.learn(x,0,false,3*Market.MIN);
        assertEquals((second.fastMae+Math.abs((.94*10-20)/(4+.94+1)))/2,m.adaptation().fastMae,1e-12);
    }

    @Test public void rejectsInvalidDuplicateReorderedAndOverlappingLabelsWithoutTouchingEitherFit(){
        double[] x=intercept();
        MinuteRidge m=new MinuteRidge();
        m.learn(x,1,false,0);
        assertEquals(0,m.n());
        live(m,x,10,2);
        MinuteRidge.Adaptation before=m.adaptation();
        double issued=m.predict(x);
        for(long time:new long[]{-1,Market.MIN,2*Market.MIN,3*Market.MIN-1})
            m.learn(x,20,false,time);
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-10001})
            m.learn(x,invalid,false,3*Market.MIN);
        double[] bad=x.clone();
        bad[1]=Double.NaN;
        m.learn(bad,5,false,3*Market.MIN);
        bad[1]=1.01;
        m.learn(bad,5,false,3*Market.MIN);
        m.learn(null,5,false,3*Market.MIN);
        m.learn(new double[1],5,false,3*Market.MIN);
        assertEquals(2,m.n());
        assertSame(before,m.adaptation());
        assertEquals(issued,m.predict(x),0);
        m.learn(x,0,false,3*Market.MIN);
        assertEquals(3,m.n());
        assertEquals(3,m.adaptation().updates);
        assertEquals(2,m.adaptation().checked);
    }

    @Test public void activatesOnlyAfterTwoHalvesAndContributionsUseTheSameBlendedCoefficients(){
        double[] x=intercept();
        x[1]=-.5;
        x[2]=1;
        double norm=2.25;
        MinuteRidge m=warm(x,0);
        assertTrue(m.ready());
        empty(m.adaptation());
        int required=m.adaptation().required;
        assertEquals(24,required);
        live(m,x,10,required);
        assertEquals("COLLECTING",m.adaptation().state);
        assertEquals(0,m.adaptation().fastWeight,0);
        assertEquals(required-1,m.adaptation().checked);
        double prior=m.predict(x);
        assertEquals(10*required*norm/(16+m.n()*norm),prior,1e-10);
        live(m,x,10,1);
        MinuteRidge.Adaptation active=m.adaptation();
        assertEquals("BLENDED",active.state);
        assertEquals(.25,active.fastWeight,0);
        assertEquals(1,active.switches);
        assertEquals(required,active.checked);
        double mass=(1-Math.pow(.94,required+1))/(1-.94);
        double slow=10*(required+1)*norm/(16+m.n()*norm);
        double fast=10*mass*norm/(4+mass*norm);
        assertTrue(fast>slow);
        assertEquals(.75*slow+.25*fast,m.predict(x),1e-10);
        double[] terms=m.contributions(x);
        assertEquals(m.predict(x),Arrays.stream(terms).sum(),1e-10);
        assertEquals(terms[0]*.25,terms[1],1e-10);
        assertEquals(terms[0],terms[2],1e-10);
        terms[0]=0;
        assertTrue(m.contributions(x)[0]>0);
    }

    @Test public void overallWinCannotReplaceTwoSeparateWinsOrBeatAZeroControlByItself(){
        double[] x=intercept();
        MinuteRidge m=warm(x,0);
        live(m,x,0,13);
        live(m,x,10,12);
        MinuteRidge.Adaptation oneHalf=m.adaptation();
        assertEquals("NO_EDGE",oneHalf.state);
        assertTrue(oneHalf.blendMae<oneHalf.slowMae);
        assertTrue(oneHalf.fastMae<oneHalf.flatMae);
        assertEquals(0,oneHalf.fastWeight,0);
        // Here fast beats zero, but the proposed blend still points the wrong way.
        m=warm(x,-10);
        live(m,x,10,25);
        MinuteRidge.Adaptation badBlend=m.adaptation();
        assertTrue(badBlend.fastMae<badBlend.flatMae);
        assertTrue(badBlend.blendMae>badBlend.flatMae);
        assertEquals(0,badBlend.fastWeight,0);
    }

    @Test public void recentLossRestoresBaselineEvenWhenFullPairedWindowStillFavoursFast(){
        double[] x=intercept();
        MinuteRidge m=warm(x,0);
        live(m,x,10,25);
        MinuteRidge.Adaptation active=m.adaptation();
        assertTrue(active.fastWeight>0);
        double frozen=m.predict(x);
        live(m,x,0,4);
        MinuteRidge.Adaptation loss=m.adaptation();
        assertEquals(loss.required,loss.checked);
        assertEquals("RECENT_LOSS",loss.state);
        assertEquals(2,loss.switches);
        assertTrue(loss.fastMae<loss.slowMae);
        assertTrue(loss.blendMae<loss.slowMae);
        assertEquals(0,loss.fastWeight,0);
        assertEquals(250./(16+m.n()),m.predict(x),1e-10);
        assertTrue(frozen>m.predict(x));
        assertEquals(1,active.switches);
        assertEquals(25,active.updates);
        assertEquals(.25,active.fastWeight,0);
    }

    @Test public void gapDropsOnlyLiveStateAndReplayNeverPromotesFast(){
        double[] x=intercept();
        MinuteRidge m=warm(x,0);
        live(m,x,10,25);
        assertTrue(m.adaptation().fastWeight>0);
        int n=m.n();
        m.resetAdaptation();
        m.resetAdaptation();
        empty(m.adaptation());
        assertEquals(n,m.n());
        assertTrue(m.ready());
        assertEquals(250./(16+n),m.predict(x),1e-10);
        m.learn(x,0,false,100*Market.MIN);
        m.learn(x,10,false,101*Market.MIN);
        assertEquals(10,m.adaptation().fastMae,0);
        m.learn(x,10,true,102*Market.MIN);
        for(int i=0;i<100;i++)m.learn(x,10,true,(103+i)*Market.MIN);
        empty(m.adaptation());
        assertEquals(n+103,m.n());
        m.learn(x,10,false,203*Market.MIN);
        assertEquals(1,m.adaptation().updates);
        assertEquals(0,m.adaptation().checked);
    }

    private static byte[] checkpoint(MinuteRidge m)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        m.write(new DataOutputStream(bytes));
        return bytes.toByteArray();
    }

    @Test public void rowOnlyCheckpointIsByteCompatibleAndCannotRestoreAnActiveSelection()throws IOException{
        MinuteRidge m=new MinuteRidge();
        double[] x=intercept();
        for(int i=0;i<MinuteRidge.CAP;i++)m.learn(x,0);
        live(m,x,10,25);
        assertEquals(.25,m.adaptation().fastWeight,0);
        x[0]=0; // Stored rows must own their features.
        byte[] payload=checkpoint(m);
        ByteArrayOutputStream legacy=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(legacy);
        out.writeInt(MinuteRidge.CAP);
        for(int i=0;i<MinuteRidge.CAP;i++){
            for(double value:intercept())out.writeDouble(value);
            out.writeDouble(i<MinuteRidge.CAP-25?0:10);
        }
        assertArrayEquals(legacy.toByteArray(),payload);
        MinuteRidge restored=new MinuteRidge();
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(payload));
        restored.read(in);
        assertEquals(0,in.available());
        empty(restored.adaptation());
        assertEquals(MinuteRidge.CAP,restored.n());
        assertEquals(250./(16+MinuteRidge.CAP),restored.predict(intercept()),1e-10);
        assertArrayEquals(payload,checkpoint(restored));
    }

    @Test public void longRunIsDeterministicAndBoundedAcrossChangingFeatures(){
        MinuteRidge a=new MinuteRidge(),b=new MinuteRidge();
        for(int i=1;i<=1500;i++){
            double[] x=intercept();
            for(int j=1;j<x.length;j++)x[j]=Math.sin(i*.05+j*.3);
            double y=(i%120<60?10:-10)*x[1];
            a.learn(x,y,false,i*Market.MIN);
            b.learn(x.clone(),y,false,i*Market.MIN);
            assertEquals(Math.min(i,MinuteRidge.CAP),a.n());
            assertEquals(i,a.adaptation().updates);
            assertEquals(Math.min(i-1,a.adaptation().required),a.adaptation().checked);
            assertEquals(a.adaptation().state,b.adaptation().state);
            assertEquals(a.adaptation().fastMae,b.adaptation().fastMae,0);
            assertEquals(a.predict(x),b.predict(x),0);
            assertTrue(Double.isFinite(a.predict(x)));
            assertEquals(a.predict(x),Arrays.stream(a.contributions(x)).sum(),1e-10);
        }
    }
}
