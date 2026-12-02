package com.enaclee.enaverse.core;
import com.enaclee.enaverse.data.Store;
/** Local research simulation only. No private API, no leverage, no network orders. */
public final class Paper {
    private static final double NOTIONAL=100,FEE=.00055,SLIP=.00020,STOP=.0025;
    private final Store store;private Store.Position pos;private String cachedScore;boolean enabled=false;
    public Paper(Store s){store=s;pos=s.position();cachedScore=s.paperScore();}
    public void signal(String id,Forecast.Result f,Market.Quote q,long now){
        if(!enabled||pos!=null||!f.available()||!q.fresh(now)||now-f.origin>30000)return;
        double target=f.median[Forecast.H-1];int dir=target>q.mid()?1:-1;double entry=dir==1?q.ask*(1+SLIP):q.bid*(1-SLIP);
        double expected=dir*(target-entry)/entry-2*FEE-SLIP;
        if(expected<.0010||Math.abs(q.ask-q.bid)/q.mid()>.0005)return;
        double stop=entry*(1-dir*STOP);
        if(store.open(id,now,f.origin,dir,entry,stop,target,f.origin+Forecast.H*Market.MIN))pos=store.position();
    }
    public void quote(String id,Market.Quote q,long now){
        if(pos==null||!pos.market.equals(id)||!q.fresh(now))return;
        double price=pos.direction==1?q.bid*(1-SLIP):q.ask*(1+SLIP);
        String reason=pos.direction*(price-pos.stop)<=0?"STOP":pos.direction*(price-pos.target)>=0?"TARGET":now>=pos.deadline?"TIME":null;
        if(reason==null)return;
        double qty=NOTIONAL/pos.entry,net=qty*pos.direction*(price-pos.entry)-FEE*qty*(pos.entry+price);
        store.exit(pos.id,now,price,net,reason);pos=null;cachedScore=store.paperScore();
    }
    public String status(){return (enabled?"Paper включён":"Новые сделки выключены")+"\n"+(pos==null?"Нет открытой позиции":pos.market+" "+(pos.direction==1?"LONG":"SHORT")+" · вход "+pos.entry+" · выход по следующей свежей котировке после стопа/цели/срока")+"\n"+cachedScore+"\n$100 без плеча; комиссия 5.5 bps/сторона, проскальзывание 2 bps/сторона — допущения, не тариф биржи.";}
}
