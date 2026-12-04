package com.enaclee.enaverse.core;
import java.util.*;
/** Versioned, nonoverlapping observational diagnostics, not a model validation or fit source. */
public final class ResearchExperience{
    public static final String VERSION="versioned-experience-v2";private static final long MIN=Market.MIN,WEEK=7*1440*MIN;
    private ResearchExperience(){}
    public static final class Row{
        final String model,build;final long origin,created,available,recorded;final int h;final double anchor,median,lo,hi,actual;
        public Row(String model,long origin,int h,long created,double anchor,double median,double lo,double hi,double actual){this(model,null,origin,h,created,0,0,anchor,median,lo,hi,actual);}
        public Row(String model,String build,long origin,int h,long created,long available,long recorded,double anchor,double median,double lo,double hi,double actual){
            this.model=model;this.build=build;this.origin=origin;this.h=h;this.created=created;this.available=available;this.recorded=recorded;this.anchor=anchor;this.median=median;this.lo=lo;this.hi=hi;this.actual=actual;
        }
        boolean timed(long now){return build!=null&&build.matches("[0-9a-f]{40}")&&available>=origin+h*MIN&&available>created&&recorded>=available&&recorded<=now;}
        boolean valid(long now){return ("cscalp-knn-v1-peer".equals(model)||"cscalp-knn-v1-own".equals(model))&&h>=1&&h<=5&&origin>0&&origin%MIN==0&&created>=origin&&created-origin<=30000&&now>=origin&&now-origin>=h*MIN&&Market.positive(anchor)&&Market.positive(median)&&Market.positive(lo)&&Market.positive(hi)&&Market.positive(actual)&&lo<=median&&median<=hi&&Double.isFinite(error())&&Double.isFinite(baseline());}
        double error(){return Math.abs(LifecycleStudy.log(actual,median));}
        double baseline(){return Math.abs(LifecycleStudy.log(actual,anchor));}
        boolean covered(){return actual>=lo&&actual<=hi;}
    }
    public static final class Metric{
        public final int n,blocks;public final double mae,zero,coverage;
        Metric(List<Row> rows){n=rows.size();double e=0,z=0;int hits=0;Set<Long> b=new HashSet<>();for(Row r:rows){e+=r.error()/n;z+=r.baseline()/n;if(r.covered())hits++;b.add(r.origin/DriftMonitor.BLOCK);}blocks=b.size();mae=n==0?Double.NaN:e;zero=n==0?Double.NaN:z;coverage=n==0?Double.NaN:hits/(double)n;}
        boolean enough(){return n>=DriftMonitor.MIN_PAIRS&&blocks>=DriftMonitor.MIN_BLOCKS;}
        boolean support(){return enough()&&zero>0&&mae<.95*zero&&coverage>=.65&&coverage<=.95;}
        String format(){return String.format(Locale.US,"n=%d · блоков=%d · MAE %.2f / %.2f лог. б.п. · покрытие %.1f%%",n,blocks,mae,zero,coverage*100);}
    }
    public static final class Evidence{
        public final String model,build,state;public final int h;public final Metric total,recent,previous;
        Evidence(String model,String build,int h,List<Row> rows,long now){
            this.model=model;this.build=build;this.h=h;total=new Metric(rows);long split=now-WEEK;
            List<Row> a=new ArrayList<>(),b=new ArrayList<>();for(Row r:rows)if(r.timed(now)&&r.origin>=now-2*WEEK){if(r.origin>=split)b.add(r);else if(r.origin+h*MIN<=split&&r.recorded<=split)a.add(r);}
            recent=new Metric(b);previous=new Metric(a);
            state=build==null?"UNKNOWN_LINEAGE":!recent.enough()||!previous.enough()?"INSUFFICIENT":previous.support()&&!recent.support()?"DEGRADATION_WATCH":recent.support()?"OBSERVATIONAL_SUPPORT":"NOT_CONFIRMED";
        }
    }
    public static List<Evidence> summarize(List<Row> rows,long now){
        Map<String,List<Row>> groups=new TreeMap<>();for(Row r:rows)if(r!=null&&r.valid(now))groups.computeIfAbsent(r.model+":"+r.h+":"+(r.timed(now)?r.build:"UNKNOWN"),k->new ArrayList<>()).add(r);
        List<Evidence> out=new ArrayList<>();for(List<Row> group:groups.values()){
            group.sort(Comparator.comparingLong((Row r)->r.origin).reversed());List<Row> selected=new ArrayList<>();long last=Long.MAX_VALUE;
            for(Row r:group)if(last-r.origin>=r.h*MIN){selected.add(r);last=r.origin;}
            Row first=group.get(0);out.add(new Evidence(first.model,first.timed(now)?first.build:null,first.h,selected,now));
        }return Collections.unmodifiableList(out);
    }
    public static String report(List<Evidence> list){
        if(list.isEmpty())return "Опыт: нет завершённых наблюдений";
        StringBuilder s=new StringBuilder("Опыт: раздельно по build и горизонту, две 7-дневные части, минимум 100 исходов и 20 шестичасовых блоков в каждой. Условные наблюдения, не независимая валидация.");
        for(Evidence e:list)s.append("\n").append(e.model.endsWith("peer")?"peer":"own").append(" +").append(e.h).append("м · ").append(e.build==null?"неизвестный build/исход":e.build.substring(0,8)).append(" · ").append(e.total.format()).append(" · ").append(e.state);
        return s.toString();
    }
}
