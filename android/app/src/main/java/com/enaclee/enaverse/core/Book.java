package com.enaclee.enaverse.core;
import java.util.*;
/** Bybit depth-50 snapshot/delta. No assumed contiguous u; require monotonicity and a fresh snapshot after disconnect. */
public final class Book {
    private final NavigableMap<Double,Double> bids=new TreeMap<>(Collections.reverseOrder()), asks=new TreeMap<>();
    private boolean ready=false;private long update=-1;
    public void reset(){ready=false;update=-1;bids.clear();asks.clear();}
    public Market.Quote apply(boolean snapshot,long u,long event,long receive,double[][] b,double[][] a){
        if(u<=0)throw new IllegalArgumentException("book u");
        if(snapshot)reset();else if(!ready||u<=update)return null;
        try{
            change(bids,b);change(asks,a);
            while(bids.size()>50)bids.pollLastEntry();while(asks.size()>50)asks.pollLastEntry();
            if(bids.isEmpty()||asks.isEmpty())throw new IllegalArgumentException("empty book");
            double bs=bids.values().stream().mapToDouble(Double::doubleValue).sum(),as=asks.values().stream().mapToDouble(Double::doubleValue).sum();
            Market.Quote q=new Market.Quote(event,receive,bids.firstKey(),asks.firstKey(),(bs-as)/(bs+as));
            ready=true;update=u;return q;
        }catch(RuntimeException e){reset();throw e;}
    }
    private static void change(Map<Double,Double> side,double[][] changes){
        for(double[] row:changes){if(row.length!=2||!Market.positive(row[0])||!Double.isFinite(row[1])||row[1]<0)throw new IllegalArgumentException("book level");if(row[1]==0)side.remove(row[0]);else side.put(row[0],row[1]);}
    }
}
