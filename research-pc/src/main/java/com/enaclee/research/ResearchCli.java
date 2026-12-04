package com.enaclee.research;

import com.enaclee.enaverse.core.*;
import com.enaclee.enaverse.data.DatasetArchive;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Optional offline worker, sharing the exact Android research code. No network or model deployment. */
public final class ResearchCli {
    private ResearchCli(){}
    public static final String VERSION="enaverse-offline-research-v1";
    public static void main(String[] args){
        try{System.out.println(run(args).toString(2));}
        catch(Exception e){System.err.println("Research refused: "+e.getClass().getSimpleName()+": "+e.getMessage());System.exit(2);}
    }
    private static String buildIdentity()throws IOException{
        try(InputStream in=ResearchCli.class.getResourceAsStream("/ena-worker-source.txt")){
            if(in==null)throw new IOException("Missing worker build identity");
            byte[] data=in.readNBytes(65);String sha=new String(data,java.nio.charset.StandardCharsets.UTF_8).trim();
            if(data.length>=65||!("UNKNOWN".equals(sha)||sha.matches("[0-9a-f]{40}")))throw new IOException("Invalid worker build identity");
            return sha;
        }
    }
    public static JSONObject run(String[] args)throws Exception{
        if(args.length<2||args.length>3)throw new IllegalArgumentException("Usage: validate FILE | replay FILE ORIGIN_MS | train FILE | evaluate FILE");
        String command=args[0];
        if(!Arrays.asList("validate","replay","train","evaluate").contains(command)||("replay".equals(command)?args.length!=3:args.length!=2))
            throw new IllegalArgumentException("Only validate, replay, train and fixed development evaluate are supported");
        Path path=Paths.get(args[1]);
        if(!Files.isRegularFile(path)||Files.size(path)>DatasetArchive.MAX_BYTES)throw new IOException("Invalid dataset file or size");
        DatasetArchive.Verified v;
        try(InputStream in=Files.newInputStream(path)){v=DatasetArchive.read(in);}
        ResearchDataset d=v.dataset;
        JSONObject out=new JSONObject().put("worker",VERSION).put("worker_source_sha",buildIdentity()).put("java_runtime",System.getProperty("java.runtime.version")).put("command",command).put("dataset_sha",v.sha256).put("dataset_version",ResearchDataset.VERSION)
            .put("market",d.market).put("start",d.start).put("end",d.end).put("frozen",d.frozen).put("train_end",d.trainEnd).put("validation_end",d.validationEnd)
            .put("horizon",d.horizon).put("lookback",d.lookback).put("embargo",d.embargo).put("delay_ms",d.decisionDelayMs)
            .put("scope","LOCAL_OFFLINE_RESEARCH_ONLY").put("authenticity","checksum integrity only; redistribution permission unverified");
        if("validate".equals(command)){
            JSONObject quality=new JSONObject(),parts=new JSONObject();
            for(Map.Entry<ReplayWindow.Quality,Integer> q:d.coverage().entrySet())quality.put(q.getKey().name(),q.getValue());
            for(Map.Entry<ResearchDataset.Partition,int[]> p:d.sampleCounts().entrySet()){
                int[] x=p.getValue();parts.put(p.getKey().name(),new JSONObject().put("boundaries",x[0]).put("eligible_inputs",x[1]).put("with_target_available",x[2]));
            }
            return out.put("quality",quality).put("partition_counts",parts).put("limitations","Coverage only; not a prediction, independent OOS or market skill.");
        }
        if("replay".equals(command)){
            long origin=Long.parseLong(args[2]);ResearchDataset.Partition p=d.partition(origin);
            if(p!=ResearchDataset.Partition.TRAIN&&p!=ResearchDataset.Partition.VALIDATION)throw new IllegalArgumentException("Replay limited to TRAIN/VALIDATION; TEST and excluded boundaries refused");
            ReplayWindow f=d.frame(origin);
            return out.put("partition",p.name()).put("frame",f.json(false)).put("features",FeatureStore.compute(f).json())
                .put("regime",RegimeDetector.advance(null,RegimeDetector.observe(f,Double.NaN,false),f.decision,"REPLAY_SIMULATED_SINGLE_FRAME").json())
                .put("limitations","Only decision-available M1 inputs; retrospective coverage is diagnostic. No label, no live data.");
        }
        if("train".equals(command))return out.put("result",ModelLibraryStudy.trainOnly(d,v.sha256)).put("limits","Unsigned research artifact only; no install, no validation or TEST score.");
        return out.put("result",ModelLibraryStudy.evaluate(d,v.sha256)).put("limitations","Fixed Ridge TRAIN/VALIDATION development only; no TEST, production promotion, calibrated claim or trade.");
    }
}
