package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Counts actual closed M1 history, gaps and freshness. No invented candles or correction of stored history. */
public final class DataQuality {
    private DataQuality(){}
    public static final int WINDOW=240;
    public static final class Result {
        public final int present,missing,contiguous,openOrFuture;
        public final long lastClosed,ageMs;
        public final String state;
        Result(int p,int m,int c,int future,long t,long age,String state){present=p;missing=m;contiguous=c;openOrFuture=future;lastClosed=t;ageMs=age;this.state=state;}
    }
    public static Result inspect(NavigableMap<Long,Bar> history,long now){
        long expected=now-now%MIN-MIN,first=expected-(WINDOW-1L)*MIN;
        if(history==null||history.isEmpty())return new Result(0,WINDOW,0,0,0,-1,"NO_HISTORY");
        int future=history.tailMap(expected,false).size(),present=history.subMap(first,true,expected,true).size(),contiguous=0;
        for(long t=expected;t>=first&&history.containsKey(t);t-=MIN)contiguous++;
        Long last=history.floorKey(expected);long age=last==null?-1:Math.max(0,now-last-MIN);
        String state=future>0?"OPEN_OR_FUTURE":last==null?"NO_CLOSED_HISTORY":age>2*MIN?"STALE":present<WINDOW?"GAPS_OR_WARMUP":"READY";
        return new Result(present,WINDOW-present,contiguous,future,last==null?0:last,age,state);
    }
    public static String report(Map<String,Result> results){
        StringBuilder b=new StringBuilder("Качество M1 · последние 240 закрытых минут (разрывы или прогрев)");
        for(Map.Entry<String,Result> e:results.entrySet()){Result r=e.getValue();b.append("\n").append(e.getKey()).append(" · ").append(r.state).append(" · ").append(r.present).append("/").append(WINDOW).append(" · пропущено=").append(r.missing).append(" · подряд=").append(r.contiguous).append(" · возраст=").append(r.ageMs<0?"—":Long.toString(r.ageMs/1000)+"s").append(" · future=").append(r.openOrFuture);}
        return b.toString();
    }
}
