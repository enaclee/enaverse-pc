package com.enaclee.enaverse.cfd;

import java.util.*;

/** Transport-only synthetic namespace. Never feeds cryptocurrency storage or training. */
public final class FirebaseCfdFeed {
    private final ArrayDeque<CfdQuote> points = new ArrayDeque<>();
    private final CfdStudy study = new CfdStudy();
    private CfdQuote last;
    private long seq=-1, accepted, rejected, duplicates;
    private boolean connected,current;
    private String status="Нет подключения";

    public void connection(boolean value) {
        if(connected!=value){study.interrupt();points.clear();current=false;}
        connected=value;status=value?"Ожидание тестового пакета":"Нет подключения";
    }
    private static long integer(Map<?,?> m,String k){
        Object o=m.get(k);
        if(!(o instanceof Number))throw new IllegalArgumentException(k);
        double n=((Number)o).doubleValue();
        if(!Double.isFinite(n)||n<0||n>9_007_199_254_740_991d||n!=Math.rint(n))throw new IllegalArgumentException(k);
        return ((Number)o).longValue();
    }
    private static double price(Map<?,?> m,String k){
        Object o=m.get(k);if(!(o instanceof Number))throw new IllegalArgumentException(k);
        return ((Number)o).doubleValue();
    }
    public boolean accept(Map<?,?> m,long utc,long elapsed){
        if(!connected)return false;
        try{
            if(m==null||!"XAUUSD.s".equals(m.get("symbol"))||!"synthetic".equals(m.get("source"))||integer(m,"schema")!=1)throw new IllegalArgumentException("source");
            long event=integer(m,"eventMs"),published=integer(m,"publishedMs"),s=integer(m,"seq");
            if(event<=0||published<=0||event>published+500||published-event>2000||published>utc+500||event>utc+500)throw new IllegalArgumentException("clock");
            long age=Math.max(0,Math.max(utc-event,utc-published));
            CfdQuote q=new CfdQuote(event,price(m,"bid"),price(m,"ask"),elapsed,age);
            if(last!=null&&(s<seq||event<last.brokerMillis))throw new IllegalArgumentException("order");
            if(last!=null&&s==seq){if(!q.sameTick(last))throw new IllegalArgumentException("sequence collision");duplicates++;return false;}
            if(last!=null&&q.sameTick(last)){seq=s;duplicates++;return false;}
            if(!q.fresh(elapsed))throw new IllegalArgumentException("stale");
            seq=s;last=q;accepted++;current=true;study.observe(q);points.addLast(q);while(points.size()>480)points.removeFirst();
            status="Тестовый пакет принят";return true;
        }catch(IllegalArgumentException ex){rejected++;current=false;study.interrupt();status="Пакет отклонён: "+ex.getMessage();return false;}
    }
    public Snapshot snapshot(long now){
        boolean fresh=connected&&current&&last!=null&&last.fresh(now);
        if(!fresh){current=false;study.interrupt();}
        return new Snapshot(now,fresh,connected,last,study.view(fresh,now),new ArrayList<>(points),accepted,rejected,duplicates,status);
    }
    public static final class Snapshot{
        public final long now,accepted,rejected,duplicates;
        public final boolean fresh,connected;
        public final CfdQuote quote;
        public final CfdStudy.View study;
        public final List<CfdQuote> points;
        public final int digits=2;
        public final String status;
        Snapshot(long now,boolean fresh,boolean connected,CfdQuote quote,CfdStudy.View study,List<CfdQuote> points,long a,long r,long d,String status){
            this.now=now;this.fresh=fresh;this.connected=connected;this.quote=quote;this.study=study;this.points=Collections.unmodifiableList(points);accepted=a;rejected=r;duplicates=d;this.status=status;
        }
    }
}
