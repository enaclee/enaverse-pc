package com.enaclee.enaverse.core;
import java.util.EnumMap;
/** Ticker delta preserves last explicitly observed field, never its observation time.
 * Access is serialized by Engine. Timeouts are local conservative policy, not exchange guarantees. */
public final class DerivativeState {
    public enum Field {
        MARK(15000,true), INDEX(15000,true), FUNDING(900000,false), OPEN_INTEREST(120000,false);
        public final long ttlMs;final boolean price;
        Field(long ttl,boolean price){this.ttlMs=ttl;this.price=price;}
        boolean valid(double v){return Double.isFinite(v)&&(price?v>0:this!=OPEN_INTEREST||v>=0);}
    }
    public enum Quality { NOT_OBSERVED, INVALID, STALE, CLOCK_SKEW, FRESH }
    public static final class Observation {
        public final long publishedAt,receivedAt,ttlMs;
        public final Quality quality;
        /** Only a FRESH observation has a numeric value. */
        public final double value;
        private Observation(long p,long r,long ttl,Quality q,double value){publishedAt=p;receivedAt=r;ttlMs=ttl;quality=q;this.value=value;}
    }
    public static final class Snapshot {
        public final long lastPublishedAt,lastReceivedAt;
        public final boolean initialized;
        private final EnumMap<Field,Observation> fields;
        private final EnumMap<Field,Change> changes;
        private Snapshot(long p,long r,boolean initialized,EnumMap<Field,Observation> fields,EnumMap<Field,Change> changes){lastPublishedAt=p;lastReceivedAt=r;this.initialized=initialized;this.fields=fields;this.changes=changes;}
        public Observation get(Field f){return fields.get(f);}
        public Change change(Field f){return changes.get(f);}
    }
    public static final class Change{
        public final double delta;public final long previousPublished,published,previousReceived,received;
        Change(Cell a,Cell b){delta=b.value-a.value;previousPublished=a.p;published=b.p;previousReceived=a.r;received=b.r;}
    }
    private static final class Cell {
        final long p,r;final double value;
        Cell(long p,long r,double value){this.p=p;this.r=r;this.value=value;}
    }
    private final EnumMap<Field,Cell> values=new EnumMap<>(Field.class),prior=new EnumMap<>(Field.class);
    private long lastPublished,lastReceived,lastSequence;private boolean initialized;
    public void reset(){values.clear();prior.clear();lastPublished=lastReceived=lastSequence=0;initialized=false;}
    /** null means absent; NaN means present but malformed. A delta requires a session snapshot. */
    public boolean accept(boolean snapshot,long published,long received,long sequence,Double mark,Double index,Double funding,Double oi){
        if(published<=0||received<=0||published-received>2000||sequence<0)return false;
        if(!snapshot&&!initialized)return false;
        if(initialized&&(published<lastPublished||sequence>0&&lastSequence>0&&sequence<lastSequence))return false;
        if(snapshot){initialized=true;for(Field f:Field.values()){
            boolean present=f==Field.MARK?mark!=null:f==Field.INDEX?index!=null:f==Field.FUNDING?funding!=null:oi!=null;
            if(!present){values.remove(f);prior.remove(f);}
        }}
        put(Field.MARK,mark,published,received);put(Field.INDEX,index,published,received);
        put(Field.FUNDING,funding,published,received);put(Field.OPEN_INTEREST,oi,published,received);
        lastPublished=published;lastReceived=received;if(sequence>0)lastSequence=sequence;return true;
    }
    private void put(Field f,Double value,long p,long r){if(value!=null){
        Cell old=values.get(f);if(old!=null&&p>old.p&&r>=old.r&&f.valid(old.value)&&f.valid(value))prior.put(f,old);
        else if(old==null||p<=old.p||r<old.r||!f.valid(value))prior.remove(f);
        values.put(f,new Cell(p,r,value));
    }}
    public Snapshot snapshot(long now){
        EnumMap<Field,Observation> result=new EnumMap<>(Field.class);EnumMap<Field,Change> changes=new EnumMap<>(Field.class);
        for(Field f:Field.values()){
            Cell c=values.get(f);Quality q;
            if(c==null){result.put(f,new Observation(0,0,f.ttlMs,Quality.NOT_OBSERVED,Double.NaN));continue;}
            if(!f.valid(c.value))q=Quality.INVALID;
            else if(now<c.r||c.p-now>2000)q=Quality.CLOCK_SKEW;
            else if(now-c.p>f.ttlMs||now-c.r>f.ttlMs)q=Quality.STALE;
            else q=Quality.FRESH;
            result.put(f,new Observation(c.p,c.r,f.ttlMs,q,q==Quality.FRESH?c.value:Double.NaN));
            Cell previous=prior.get(f);if(q==Quality.FRESH&&previous!=null&&previous.p<c.p&&previous.r<=c.r&&Double.isFinite(c.value-previous.value))changes.put(f,new Change(previous,c));
        }
        return new Snapshot(lastPublished,lastReceived,initialized,result,changes);
    }
}
