package com.enaclee.enaverse.core;
import java.util.*;
import static com.enaclee.enaverse.core.Market.*;
/** Prior 30m range level reaction. Nonoverlapping event windows; historical descriptive counts only. */
public final class LevelStudy{
    public final int supportN,supportBreak,supportBounce,resistanceN,resistanceBreak,resistanceBounce;
    LevelStudy(int n,int b,int r,int un,int ub,int ur){supportN=n;supportBreak=b;supportBounce=r;resistanceN=un;resistanceBreak=ub;resistanceBounce=ur;}
    public String summary(){return "\nПоддержка: n="+supportN+", закрепление ниже="+supportBreak+", отскок="+supportBounce+"\nСопротивление: n="+resistanceN+", закрепление выше="+resistanceBreak+", откат="+resistanceBounce+"\nОстальные события: неразрешённые. Историческая частота, не вероятность.";}
    public static LevelStudy compute(List<Bar> a){
        int n=0,br=0,bo=0,un=0,ub=0,uo=0;int h=5;
        for(int i=30;i+h<a.size();i++){
            Bar now=a.get(i);double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY,tr=0;
            for(int j=i-30;j<i;j++){Bar b=a.get(j);lo=Math.min(lo,b.l);hi=Math.max(hi,b.h);tr+=b.h-b.l;}
            double tol=Math.max(tr/30*.35,now.c*.0001),move=tol*2;
            boolean support=now.l<=lo+tol&&now.c>=lo-tol&&now.c<=lo+2*tol;
            boolean resistance=now.h>=hi-tol&&now.c<=hi+tol&&now.c>=hi-2*tol;
            if(support==resistance)continue; // skip ambiguous touches of both sides
            int side=support?-1:1;double level=support?lo:hi;int count=0,outcome=0;
            for(int j=i+1;j<=i+h;j++){
                double delta=side*(a.get(j).c-level);
                if(delta>tol)count++;else count=0;
                if(count>=2){outcome=1;break;}
                if(delta<=-move){outcome=-1;break;}
            }
            if(support){n++;if(outcome==1)br++;if(outcome==-1)bo++;}
            else{un++;if(outcome==1)ub++;if(outcome==-1)uo++;}
            i+=h;
        }
        return new LevelStudy(n,br,bo,un,ub,uo);
    }
}
