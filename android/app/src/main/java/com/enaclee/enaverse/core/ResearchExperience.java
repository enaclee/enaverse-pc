package com.enaclee.enaverse.core;
import java.util.*;
/** Prospective journal observations only; never alters weights or issues trades. */
public final class ResearchExperience {
    private static final long MIN=60000L;
    private ResearchExperience(){}
    public static final class Row {
        final String model;final long origin,created;final int h;final double anchor,median,lo,hi,actual;
        public Row(String model,long origin,int h,long created,double anchor,double median,double lo,double hi,double actual){this.model=model;this.origin=origin;this.h=h;this.created=created;this.anchor=anchor;this.median=median;this.lo=lo;this.hi=hi;this.actual=actual;}
        boolean valid(long now){return ("cscalp-knn-v1-peer".equals(model)||"cscalp-knn-v1-own".equals(model))&&h>=1&&h<=5&&origin>0&&origin%MIN==0&&created>=origin&&created-origin<=30000&&now>=origin&&now-origin>=h*MIN&&positive(anchor)&&positive(median)&&positive(lo)&&positive(hi)&&positive(actual)&&lo<=median&&median<=hi&&Double.isFinite(error())&&Double.isFinite(baseline());}
        double error(){return Math.abs(actual-median)/anchor*10000;}
        double baseline(){return Math.abs(actual-anchor)/anchor*10000;}
        boolean covered(){return actual>=lo&&actual<=hi;}
    }
    private static boolean positive(double v){return Double.isFinite(v)&&v>0;}
    public static final class Metric {
        public final int n;public final double mae,zero,coverage;
        Metric(List<Row> rows,int from,int to){n=to-from;double e=0,z=0;int hits=0;for(int i=from;i<to;i++){Row r=rows.get(i);e+=r.error()/n;z+=r.baseline()/n;if(r.covered())hits++;}mae=n==0?Double.NaN:e;zero=n==0?Double.NaN:z;coverage=n==0?Double.NaN:hits/(double)n;}
        boolean support(){return n>=30&&zero>0&&mae<.95*zero&&coverage>=.65&&coverage<=.95;}
        String format(){return String.format(Locale.US,"n=%d · MAE %.2f / %.2f б.п. · покрытие %.1f%%",n,mae,zero,coverage*100);}
    }
    public static final class Evidence {
        public final String model,state;public final int h;public final Metric total,recent,previous;
        Evidence(String model,int h,List<Row> rows){this.model=model;this.h=h;int n=rows.size();total=new Metric(rows,0,n);recent=new Metric(rows,0,Math.min(30,n));previous=new Metric(rows,Math.min(30,n),Math.min(60,n));state=recent.n<30?"INSUFFICIENT":previous.support()&&!recent.support()?"DEGRADATION_WATCH":recent.support()?"OBSERVATIONAL_SUPPORT":"NOT_CONFIRMED";}
    }
    public static List<Evidence> summarize(List<Row> rows,long now){Map<String,List<Row>> groups=new TreeMap<>();for(Row r:rows)if(r!=null&&r.valid(now))groups.computeIfAbsent(r.model+":"+r.h,k->new ArrayList<>()).add(r);List<Evidence> out=new ArrayList<>();for(List<Row> group:groups.values()){group.sort(Comparator.comparingLong((Row r)->r.origin).reversed());List<Row> selected=new ArrayList<>();long last=Long.MAX_VALUE;for(Row r:group)if(last-r.origin>=r.h*MIN){selected.add(r);last=r.origin;}Row first=group.get(0);out.add(new Evidence(first.model,first.h,selected));}return Collections.unmodifiableList(out);}
    public static String report(List<Evidence> list){if(list.isEmpty())return "Опыт: нет завершённых наблюдений";StringBuilder s=new StringBuilder("Опыт: непересекающиеся окна, максимум 5000 последних точек; эвристика, не независимые выборки");for(Evidence e:list)s.append("\n").append(e.model.endsWith("peer")?"peer":"own").append(" +").append(e.h).append("м · ").append(e.total.format()).append(" · ").append(e.state);return s.toString();}
}
