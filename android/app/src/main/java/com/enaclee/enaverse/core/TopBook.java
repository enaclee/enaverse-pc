package com.enaclee.enaverse.core;
/** L1 is snapshot-only. Identical u heartbeats renew publication/receipt, not matching-engine time. */
public final class TopBook {
    private Market.Quote last;private double bidSize,askSize;private long resetAt;
    public void reset(){last=null;bidSize=askSize=0;resetAt=0;}
    public void resetForRepair(){reset();resetAt=-1;}
    public Market.Quote apply(long u,long seq,long published,long matching,long received,long elapsed,double[][] bids,double[][] asks){
        try{
            if(u<=0||seq<0||bids.length!=1||asks.length!=1||bids[0].length!=2||asks[0].length!=2||!Market.positive(bids[0][1])||!Market.positive(asks[0][1]))throw new IllegalArgumentException("L1 levels");
            double bs=bids[0][1],as=asks[0][1];
            if(last!=null){
                if(published<last.publishedAt)return null;
                boolean restarted=u==1&&(last.updateId>1||seq>0&&last.sequence>0&&seq<last.sequence);
                if(!restarted&&(u<last.updateId||seq>0&&last.sequence>0&&seq<last.sequence))return null;
                if(restarted)resetAt=published;
                else if(u==last.updateId&&(bids[0][0]!=last.bid||asks[0][0]!=last.ask||bs!=bidSize||as!=askSize))throw new IllegalArgumentException("L1 same update changed payload");
            }
            if(resetAt<0)resetAt=published;
            Market.Quote q=new Market.Quote(published,matching,received,elapsed,seq,u,resetAt,bids[0][0],asks[0][0],(bs-as)/(bs+as),1);
            last=q;bidSize=bs;askSize=as;return q;
        }catch(RuntimeException e){resetForRepair();throw e;}
    }
}
