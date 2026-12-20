package com.enaclee.enaverse.core;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayDeque;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Empirical three-class calibration for the frozen Meta prediction. Both its bin
 * and its eventual label use the *origin* full spread. The comparator is the
 * unconditional class frequency from the very same prior observations.
 */
final class MinuteCalibration {
    private static final int CAP=192, MIN_BIN=12;
    private static final class Row {
        final long at;
        final int bin,label;
        final double brier,reference;
        Row(long at,int bin,int label,double brier,double reference){
            this.at=at;this.bin=bin;this.label=label;this.brier=brier;this.reference=reference;
        }
    }
    private final ArrayDeque<Row> rows=new ArrayDeque<>();
    private static int side(double value,double spread){
        return value>spread?2:value< -spread?0:1;
    }

    static final class Fit {
        private final long origin;
        final int n,bin,binN,scored;
        final double spread,brier,referenceBrier;
        private final double[] probability,reference;
        private Fit(ArrayDeque<Row> rows,long origin,double estimate,double spread){
            this.origin=origin;
            this.spread=spread;
            bin=Double.isFinite(estimate)?side(estimate,spread):-1;
            n=rows.size();
            int[] prior=new int[3],conditional=new int[3];
            int matched=0,seen=0;
            double loss=0,control=0;
            for(Row r:rows){
                prior[r.label]++;
                if(r.bin==bin){conditional[r.label]++;matched++;}
                if(Double.isFinite(r.brier)){loss+=r.brier;control+=r.reference;seen++;}
            }
            binN=matched;scored=seen;
            brier=seen==0?Double.NaN:loss/seen;
            referenceBrier=seen==0?Double.NaN:control/seen;
            if(n<AutoScalp.MIN_CAL||binN<MIN_BIN){probability=null;reference=null;return;}
            probability=new double[3];reference=new double[3];
            for(int i=0;i<3;i++){
                reference[i]=(prior[i]+1d)/(n+3);
                // Shrink the sparse conditional bin towards past base rates.
                probability[i]=(conditional[i]+6*reference[i])/(matched+6);
            }
        }
        double[] probabilities(){return probability==null?null:probability.clone();}
        JSONObject json()throws JSONException{
            JSONObject j=new JSONObject().put("method","meta-origin-spread-frequency-v1")
                .put("n",n).put("bin_n",binN).put("scored_n",scored)
                .put("state",bin<0?"NO_META":probability==null?"COLLECTING":"SHADOW")
                .put("brier_sum",scored==0?JSONObject.NULL:brier)
                .put("matched_prior_brier_sum",scored==0?JSONObject.NULL:referenceBrier);
            String[] keys={"down","inside","up"};
            for(int i=0;i<3;i++)j.put(keys[i],probability==null?JSONObject.NULL:probability[i]);
            return j;
        }
    }

    Fit issue(long at,double estimate,double spread){
        while(!rows.isEmpty()&&at-rows.peekFirst().at>MinuteSpecialists.AGE)rows.removeFirst();
        return new Fit(rows,at,estimate,spread);
    }
    private static double loss(double[] p,int label){
        if(p==null)return Double.NaN;
        double total=0;
        for(int i=0;i<3;i++){double d=p[i]-(label==i?1:0);total+=d*d;}
        return total;
    }
    void observe(Fit f,long at,double actual){
        if(f.bin<0||!Double.isFinite(actual)||at-f.origin<Market.MIN||
                at-f.origin>Market.MIN+AutoScalp.MAX_LATE||
                !rows.isEmpty()&&rows.peekLast().at>f.origin)return;
        int label=side(actual,f.spread);
        rows.addLast(new Row(at,f.bin,label,loss(f.probability,label),loss(f.reference,label)));
        if(rows.size()>CAP)rows.removeFirst();
    }
    void write(DataOutput out)throws IOException{
        out.writeInt(rows.size());
        for(Row r:rows){
            out.writeLong(r.at);out.writeByte(r.bin);out.writeByte(r.label);
            out.writeDouble(r.brier);out.writeDouble(r.reference);
        }
    }
    void read(DataInput in,long through,long before)throws IOException{
        int n=AutoScalp.count(in,CAP);
        long prev=0;
        for(int i=0;i<n;i++){
            Row r=new Row(in.readLong(),in.readUnsignedByte(),in.readUnsignedByte(),in.readDouble(),in.readDouble());
            boolean unscored=Double.isNaN(r.brier)&&Double.isNaN(r.reference);
            if(r.at<=prev||r.at-prev<Market.MIN||r.at>through||r.bin>2||r.label>2||
                    !unscored&&!(r.brier>=0&&r.brier<=2&&r.reference>=0&&r.reference<=2))
                throw new IOException("Invalid minute calibration row");
            prev=r.at;
            if(before-r.at<=MinuteSpecialists.AGE)rows.addLast(r);
        }
    }
}
