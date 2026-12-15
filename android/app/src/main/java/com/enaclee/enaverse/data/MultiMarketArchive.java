package com.enaclee.enaverse.data;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.*;
import java.util.*;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
/** Local immutable fixed-catalog snapshot and report, bounded and checked before evaluation. */
public final class MultiMarketArchive {
    private MultiMarketArchive(){}
    private static final int MAGIC=0x454e4d31;private static final String FORMAT="multi-market-development-v1";private static final long LIMIT=12L*1024*1024,TOTAL=64L*1024*1024;
    private static MessageDigest digest()throws Exception{return MessageDigest.getInstance("SHA-256");}
    public static String write(MultiMarketStudy.Dataset ds,OutputStream out)throws Exception{
        MessageDigest sha=digest();DigestOutputStream hash=new DigestOutputStream(out,sha);DataOutputStream d=new DataOutputStream(hash);
        d.writeInt(MAGIC);d.writeUTF(FORMAT);d.writeUTF(ds.selected);d.writeLong(ds.start);d.writeLong(ds.end);d.writeLong(ds.frozen);d.writeInt(ds.catalog.size());
        for(Market m:ds.catalog.values()){
            d.writeUTF(m.id);d.writeUTF(m.asset);d.writeBoolean(m.target);d.writeLong(m.deliveryAt);d.writeInt(ds.rows(m.id).size());
            for(ResearchDataset.Row r:ds.rows(m.id)){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Snapshot interrupted");
                Market.Bar b=r.bar;d.writeLong(b.t);d.writeDouble(b.o);d.writeDouble(b.h);d.writeDouble(b.l);d.writeDouble(b.c);d.writeDouble(b.v);d.writeUTF(r.source==null?"":r.source);d.writeLong(r.received);d.writeLong(r.available);d.writeLong(r.conflict);
            }
        }hash.on(false);byte[] checksum=sha.digest();d.write(checksum);d.flush();return ResearchBackup.hex(checksum);
    }
    public static final class Verified{
        public final MultiMarketStudy.Dataset dataset;public final String sha;
        Verified(MultiMarketStudy.Dataset d,String h){dataset=d;sha=h;}
    }
    public static Verified read(InputStream raw)throws Exception{
        MessageDigest sha=digest();DigestInputStream hash=new DigestInputStream(new BufferedInputStream(raw),sha);DataInputStream d=new DataInputStream(hash);
        if(d.readInt()!=MAGIC||!FORMAT.equals(d.readUTF()))throw new IOException("Unknown multi-market archive");
        String id=d.readUTF();long start=d.readLong(),end=d.readLong(),frozen=d.readLong();List<Market> catalog=Market.defaults();
        if(d.readInt()!=catalog.size())throw new IOException("Catalog mismatch");
        Map<String,List<ResearchDataset.Row>> rows=new LinkedHashMap<>();
        for(Market m:catalog){
            if(!m.id.equals(d.readUTF())||!m.asset.equals(d.readUTF())||m.target!=d.readBoolean()||m.deliveryAt!=d.readLong())throw new IOException("Catalog mismatch");
            int n=d.readInt();if(n<0||n>MultiMarketStudy.MAX_MINUTES)throw new IOException("Row limit");List<ResearchDataset.Row> list=new ArrayList<>(n);rows.put(m.id,list);long prev=0;
            for(int i=0;i<n;i++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Snapshot interrupted");
                long t=d.readLong();if(t<=prev)throw new IOException("Unordered rows");prev=t;
                Market.Bar b=new Market.Bar(t,d.readDouble(),d.readDouble(),d.readDouble(),d.readDouble(),d.readDouble());String source=d.readUTF();
                if(!source.isEmpty()&&!Arrays.asList("WS_CONFIRMED","REST_HISTORY","REST_RESEARCH").contains(source))throw new IOException("Unknown source");
                list.add(new ResearchDataset.Row(b,source.isEmpty()?null:source,d.readLong(),d.readLong(),d.readLong()));
            }
        }
        hash.on(false);byte[] computed=sha.digest(),stored=new byte[32];d.readFully(stored);if(!MessageDigest.isEqual(computed,stored)||d.read()!=-1)throw new IOException("Snapshot checksum");
        return new Verified(new MultiMarketStudy.Dataset(id,start,end,frozen,rows),ResearchBackup.hex(stored));
    }
    private static void budget(File dir,long next)throws IOException{
        File[] list=dir.listFiles();if(list==null||list.length>=128||next>LIMIT||!DeviceBudget.hasSpace(dir,128L*1024*1024,next))throw new IOException("Archive quota");
        long total=0;for(File f:list)total+=f.length();if(total+next>TOTAL)throw new IOException("Archive quota");
    }
    private static Verified open(File f)throws Exception{if(!f.isFile()||f.length()>LIMIT)throw new IOException("Archive size");try(InputStream in=new FileInputStream(f)){return read(in);}}
    public static synchronized String run(File dir,MultiMarketStudy.Dataset ds)throws Exception{return runInternal(dir,ds,0);}
    public static synchronized String runScalpV2(File dir,MultiMarketStudy.Dataset ds)throws Exception{return runInternal(dir,ds,1);}
    public static synchronized String runScalpCalibration(File dir,MultiMarketStudy.Dataset ds)throws Exception{return runInternal(dir,ds,2);}
    public static synchronized Verified saveVerified(File dir,MultiMarketStudy.Dataset ds)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Archive directory");
        // Resolve immutable identity before quota admission; no temporary copy for a duplicate.
        final class Counter extends OutputStream{
            long size;
            @Override public void write(int b){size++;}
            @Override public void write(byte[] b,int off,int len){size+=len;}
        }
        Counter counter=new Counter();String identity=write(ds,counter);
        if(counter.size>LIMIT)throw new IOException("Archive size");
        File dest=new File(dir,identity+".enmkt");
        if(dest.exists()){
            Verified existing=open(dest);
            if(!identity.equals(existing.sha))throw new IOException("Existing archive damaged");
            return existing;
        }
        budget(dir,counter.size);
        File tmp=File.createTempFile("multi-",".pending",dir);Verified v;
        try{
            String h;try(FileOutputStream raw=new FileOutputStream(tmp);BufferedOutputStream out=new BufferedOutputStream(raw)){h=write(ds,out);out.flush();raw.getFD().sync();}
            if(!identity.equals(h)||tmp.length()!=counter.size)throw new IOException("Snapshot changed during serialization");
            v=open(tmp);if(!h.equals(v.sha))throw new IOException("Snapshot readback");
            if(dest.exists()){if(!h.equals(open(dest).sha))throw new IOException("Existing archive damaged");}else if(!tmp.renameTo(dest))throw new IOException("Snapshot commit");
        }finally{if(tmp.exists())tmp.delete();}
        return v;
    }
    private static String runInternal(File dir,MultiMarketStudy.Dataset ds,int mode)throws Exception{
        Verified v=saveVerified(dir,ds);
        ResearchStudyRegistry.Study<MultiMarketStudy.Dataset> study=mode==2?ResearchStudyRegistry.SCALP_CAL:ResearchStudyRegistry.SCALP;
        JSONObject manifest=mode!=0?study.protocol(v.dataset,v.sha).put("build",BuildConfig.SOURCE_SHA):new JSONObject().put("version",MultiMarketStudy.VERSION).put("dataset_sha",v.sha).put("build",BuildConfig.SOURCE_SHA).put("dataset_frozen_at_utc_ms",v.dataset.frozen).put("statistics",ValidationStatistics.VERSION).put("hypothesis","strict historical input parity and paired forecast skill").put("feature_gate",HistoricalSampleGate.VERSION).put("horizons",new JSONArray(Arrays.asList(1,2,3,4,5))).put("maximum_origins",MultiMarketStudy.MAX_ORIGINS).put("decision_delay_ms",MultiMarketStudy.DELAY).put("embargo_minutes",MultiMarketStudy.EMBARGO).put("selection","no outer selection").put("multiplicity","descriptive all trials; no inferential promotion").put("acceptance","INSUFFICIENT_EVIDENCE: bounded development only").put("scope","fixed default catalog; outer VALIDATION; actual legacy Forecast and CScalp own/peer; paired persistence; no promotion");
        return ResearchExperimentArchive.run(dir,manifest,mode!=0,LIMIT,TOTAL,
            ()->mode!=0?study.evaluate(v.dataset,v.sha):MultiMarketStudy.evaluate(v.dataset,v.sha),
            out->mode!=0?study.report(out):MultiMarketStudy.report(out));
    }
}
