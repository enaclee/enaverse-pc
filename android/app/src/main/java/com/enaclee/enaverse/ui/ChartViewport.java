package com.enaclee.enaverse.ui;
/** Shared pure viewport math for chart and later synchronized panels. UTC milliseconds, no synthetic bars. */
public final class ChartViewport{
    private ChartViewport(){}
    public static final long LIVE=Long.MAX_VALUE;
    public static double bars(double count){return Double.isFinite(count)?Math.max(3,Math.min(300,count)):55;}
    public static long bound(long anchor,long oldest,long newest){
        if(oldest<=0||newest<oldest)throw new IllegalArgumentException("Invalid time bounds");
        return anchor>=newest?LIVE:Math.max(oldest,anchor);
    }
    public static final class Time{
        public final long start,end,span,width;
        public final float left,right;
        public Time(long anchor,long oldest,long newest,long width,double count,float left,float right){
            if(oldest<=0||newest<oldest||width<=0||!Float.isFinite(left)||!Float.isFinite(right)||right<=left)throw new IllegalArgumentException("Time viewport");
            this.width=width;this.left=left;this.right=right;
            long last=anchor==LIVE?newest:Math.max(oldest,Math.min(anchor,newest));
            end=Math.addExact(last,width);span=Math.max(width,Math.round(bars(count)*width));start=end-span;
        }
        public float x(long time){return (float)(left+(time-start)/(double)span*(right-left));}
        public long time(float x){return start+Math.round((x-left)/(double)(right-left)*span);}
        public long bucket(float x){long t=time(x);return Math.floorDiv(t,width)*width;}
        /** Preserve timestamp under pinch focus unless an actual data boundary clamps it. */
        public long zoomAnchor(double newBars,float focus,long oldest,long newest){
            double fraction=Math.max(0,Math.min(1,(focus-left)/(double)(right-left)));
            long newEnd=time((float)(left+fraction*(right-left)))+Math.round((1-fraction)*bars(newBars)*width);
            return bound(newEnd-width,oldest,newest);
        }
        public long panAnchor(float dx,long oldest,long newest){
            return bound(end-width-Math.round(dx*span/(double)(right-left)),oldest,newest);
        }
    }
    public static final class Price{
        public final double center,extent;
        public Price(double center,double extent){
            if(!Double.isFinite(center)||center<=0||!Double.isFinite(extent)||extent<=0)throw new IllegalArgumentException("Price viewport");
            this.extent=extent;this.center=Math.max(center,extent/2+Math.max(Math.ulp(extent),1e-12));
        }
        public static Price auto(double lo,double hi,double factor){
            if(!Double.isFinite(lo)||!Double.isFinite(hi)||lo<=0||hi<lo)throw new IllegalArgumentException("Price bounds");
            double center=lo+(hi-lo)/2;
            return new Price(center,Math.max((hi-lo)*1.12,center*.00008)*Math.max(.15,Math.min(8,factor)));
        }
        public double floor(){return center-extent/2;}
        public double value(float y,float top,float bottom){return floor()+(bottom-y)/(double)(bottom-top)*extent;}
        public float y(double value,float top,float bottom){return (float)(bottom-(value-floor())/extent*(bottom-top));}
        public Price zoom(double factor,float focus,float top,float bottom){
            if(!Double.isFinite(factor)||factor<=0||bottom<=top)return this;
            double f=Math.max(.15,Math.min(8,factor)),fraction=Math.max(0,Math.min(1,(bottom-focus)/(double)(bottom-top)));
            double next=Math.max(center*.000001,Math.min(center*2,extent*f));
            double pivot=value(Math.max(top,Math.min(bottom,focus)),top,bottom);
            return new Price(Math.max(center*.000001,pivot+(.5-fraction)*next),next);
        }
        public Price pan(float dy,float top,float bottom){
            if(bottom<=top||!Float.isFinite(dy))return this;
            return new Price(Math.max(center*.000001,center+dy*extent/(bottom-top)),extent);
        }
    }
    /** Adaptive pane reserved only for an actual current scenario; retain a usable history plot. */
    public static float scenarioWidth(float width,float density,boolean current){
        return current&&density>0&&width>=248*density?Math.min(190*density,Math.max(92*density,width*.27f)):0;
    }
}
