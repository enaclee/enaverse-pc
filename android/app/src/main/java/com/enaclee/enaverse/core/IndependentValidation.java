package com.enaclee.enaverse.core;

import java.util.*;
import static com.enaclee.enaverse.core.Market.MIN;

/** Independent, paired chronological benchmark. No live model/journal writes.
 * Fixed candidate and schedule; TEST is never scored here. */
public final class IndependentValidation {
    private IndependentValidation(){}
    public static final String VERSION="paired-m1-momentum-v1";
    public static final int MAX_ORIGINS=1024, BOOTSTRAPS=1000, MIN_BLOCKS=20, MIN_PAIRS=100;
    private static final long HOUR=60*MIN;
    private static final class Block {
        int n; double delta;
        void add(double d){n++;delta+=d;}
    }
    public static final class Result {
        public final ResearchDataset.Partition partition;
        public final int scheduled,missingInput,conflictedInput,missingTarget,pairs,directional,correct,flatActual,abstained,blocks,stride;
        public final double baselineMae,candidateMae,baselineRmse,candidateRmse,bias,deltaMae,ciLow,ciHigh;
        private Result(ResearchDataset.Partition p,int scheduled,int missingInput,int conflictedInput,int missingTarget,
                int pairs,int directional,int correct,int flatActual,int abstained,int stride,
                double absBase,double absCandidate,double sqBase,double sqCandidate,double signed,TreeMap<Long,Block> groups){
            partition=p;this.scheduled=scheduled;this.missingInput=missingInput;this.conflictedInput=conflictedInput;
            this.missingTarget=missingTarget;this.pairs=pairs;this.directional=directional;this.correct=correct;
            this.flatActual=flatActual;this.abstained=abstained;this.stride=stride;blocks=groups.size();
            baselineMae=mean(absBase,pairs);candidateMae=mean(absCandidate,pairs);
            baselineRmse=Math.sqrt(mean(sqBase,pairs));candidateRmse=Math.sqrt(mean(sqCandidate,pairs));
            bias=mean(signed,pairs);deltaMae=mean(absBase-absCandidate,pairs);
            double[] ci=bootstrap(groups,pairs);ciLow=ci[0];ciHigh=ci[1];
        }
        public String report(){
            return partition+" · шаг "+stride+" мин\nГраниц: "+scheduled+" · пар: "+pairs+
                " · покрытие: "+fmt(100*mean(pairs,scheduled))+"%\nНет входов: "+missingInput+
                " · конфликт входов: "+conflictedInput+" · нет исхода: "+missingTarget+
                "\nMAE, лог. б.п. (база / кандидат): "+fmt(baselineMae)+" / "+fmt(candidateMae)+
                "\nRMSE: "+fmt(baselineRmse)+" / "+fmt(candidateRmse)+" · смещение (прогноз − исход): "+fmt(bias)+
                "\nПреимущество по MAE (база − кандидат): "+fmt(deltaMae)+
                "\nУсловная точность направления: "+correct+"/"+directional+" ("+fmt(100*mean(correct,directional))+"%)"+
                " · нулевых исходов: "+flatActual+" · воздержаний при ненулевом исходе: "+abstained+
                "\nЧасовых блоков с парами: "+blocks+" · диагностический 95% block-bootstrap: "+
                (Double.isFinite(ciLow)?"["+fmt(ciLow)+"; "+fmt(ciHigh)+"]":"недостаточно данных");
        }
    }
    private static double mean(double a,int n){return n>0?a/n:Double.NaN;}
    private static String fmt(double x){return Double.isFinite(x)?String.format(Locale.ROOT,"%.4f",x):"—";}
    /** Hour groups sampled with replacement; fixed seed, paired losses, weighted by row count.
     * This is a diagnostic conditional on observed blocks, not a significance or promotion test. */
    private static double[] bootstrap(TreeMap<Long,Block> groups,int pairs){
        if(groups.size()<MIN_BLOCKS||pairs<MIN_PAIRS)return new double[]{Double.NaN,Double.NaN};
        List<Block> blocks=new ArrayList<>(groups.values());Random rng=new Random(64021L);
        double[] distribution=new double[BOOTSTRAPS];
        for(int j=0;j<BOOTSTRAPS;j++){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Validation interrupted");
            double sum=0;int n=0;
            for(int i=0;i<blocks.size();i++){Block b=blocks.get(rng.nextInt(blocks.size()));sum+=b.delta;n+=b.n;}
            distribution[j]=sum/n;
        }
        Arrays.sort(distribution);
        return new double[]{distribution[24],distribution[974]};
    }
    private static double logBps(double to,double from){return (Math.log(to)-Math.log(from))*10000;}
    public static Result evaluate(ResearchDataset ds,ResearchDataset.Partition part){
        Objects.requireNonNull(ds);
        if(part!=ResearchDataset.Partition.TRAIN&&part!=ResearchDataset.Partition.VALIDATION)
            throw new IllegalArgumentException("TEST/EXCLUDED forbidden in development validation");
        if(ds.lookback<2)throw new IllegalArgumentException("Minimum lookback: 2");
        // Uniform schedule before reading data, UTC anchored, non-overlapping outcome windows.
        int minutes=(int)((ds.end-ds.start)/MIN);
        int multiplier=Math.max(1,(minutes+ds.horizon*MAX_ORIGINS-1)/(ds.horizon*MAX_ORIGINS));
        int stride=ds.horizon*multiplier;
        long width=stride*MIN;
        long begin=part==ResearchDataset.Partition.TRAIN?ds.start:ds.trainEnd;
        long end=part==ResearchDataset.Partition.TRAIN?ds.trainEnd:ds.validationEnd;
        NavigableSet<Long> conflicts=new TreeSet<>();
        for(ResearchDataset.Row r:ds.rows())
            if(r.bar.t>=begin&&r.bar.t<end&&r.conflict>0)conflicts.add(r.bar.t);
        int scheduled=0,missingInput=0,conflictedInput=0,missingTarget=0,pairs=0,directional=0,correct=0,flatActual=0,abstained=0;
        double absBase=0,absCandidate=0,sqBase=0,sqCandidate=0,signed=0;
        TreeMap<Long,Block> groups=new TreeMap<>();
        long first=begin+(width-begin%width)%width;
        for(long origin=first;origin<end;origin+=width){
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("Validation interrupted");
            if(ds.partition(origin)!=part)continue;
            scheduled++;
            Long conflict=conflicts.ceiling(origin-ds.lookback*MIN);
            // Conservative retrospective quarantine, reported separately, not simulated prior knowledge.
            if(conflict!=null&&conflict<origin){conflictedInput++;continue;}
            NavigableMap<Long,Market.Bar> in=ds.inputs(origin);
            if(in.size()!=ds.lookback){missingInput++;continue;}
            double anchor=in.lastEntry().getValue().c,prior=in.lowerEntry(in.lastKey()).getValue().c;
            // Candidate frozen in source; extrapolate last observed M1 close-to-close log return.
            // Persistence predicts zero log return. No labels read before both predictions are fixed.
            double prediction=ds.horizon*logBps(anchor,prior);
            Market.Bar target=ds.target(origin);
            if(target==null){missingTarget++;continue;}
            double actual=logBps(target.c,anchor),error=prediction-actual;
            double a=Math.abs(actual),b=Math.abs(error);
            pairs++;absBase+=a;absCandidate+=b;sqBase+=actual*actual;sqCandidate+=error*error;signed+=error;
            if(actual==0)flatActual++;else if(prediction==0)abstained++;
            else{directional++;if(Math.signum(actual)==Math.signum(prediction))correct++;}
            groups.computeIfAbsent(origin/HOUR,k->new Block()).add(a-b);
        }
        return new Result(part,scheduled,missingInput,conflictedInput,missingTarget,pairs,directional,correct,flatActual,abstained,stride,absBase,absCandidate,sqBase,sqCandidate,signed,groups);
    }
    public static String report(ResearchDataset ds,String hash){
        if(hash==null||!hash.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Unverified dataset identity");
        return "HISTORICAL_RESEARCH · "+VERSION+"\n"+ds.market+" · горизонт "+ds.horizon+" мин"+
            "\nSHA-256 датасета: "+hash+"\nБаза: неизменная цена. Кандидат: фиксированное продолжение последней M1 доходности. Без подгонки."+
            "\n\n"+evaluate(ds,ResearchDataset.Partition.TRAIN).report()+"\n\n"+evaluate(ds,ResearchDataset.Partition.VALIDATION).report()+
            "\n\nTEST не оценивается. Разбиение уже доступно в Replay, это не слепой OOS. Входы с известным к заморозке конфликтом исключены ретроспективно."+
            "\nНеперекрывающиеся горизонты не гарантируют независимость. Bootstrap по UTC-часам условен; зависимость между часами и множественные проверки не учтены."+
            "\nНе проверяет текущие модели Forecast/CScalp, вероятность, комиссии, исполнение или прибыль. Результат не допускает модель в live.";
    }
}
