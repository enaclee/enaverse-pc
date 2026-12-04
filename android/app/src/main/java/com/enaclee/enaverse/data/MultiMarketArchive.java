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
        File[] list=dir.listFiles();if(list==null||list.length>=128||next>LIMIT||dir.getUsableSpace()<128L*1024*1024+next)throw new IOException("Archive quota");
        long total=0;for(File f:list)total+=f.length();if(total+next>TOTAL)throw new IOException("Archive quota");
    }
    private static Verified open(File f)throws Exception{if(!f.isFile()||f.length()>LIMIT)throw new IOException("Archive size");try(InputStream in=new FileInputStream(f)){return read(in);}}
    private static byte[] readBytes(File f)throws Exception{
        if(!f.isFile()||f.length()>LIMIT)throw new IOException("Report size");try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>LIMIT)throw new IOException("Report size");out.write(buf,0,n);}return out.toByteArray();}
    }
    private static void saveBytes(File dir,File dest,byte[] b)throws Exception{
        if(dest.exists()){if(!Arrays.equals(b,readBytes(dest)))throw new IOException("Immutable report mismatch");return;}
        budget(dir,b.length);File tmp=File.createTempFile("multi-",".pending",dir);
        try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(b);out.getFD().sync();}if(!Arrays.equals(b,readBytes(tmp))||!tmp.renameTo(dest))throw new IOException("Report commit");}finally{if(tmp.exists())tmp.delete();}
    }
    public static synchronized String run(File dir,MultiMarketStudy.Dataset ds)throws Exception{return runInternal(dir,ds,false);}
    public static synchronized String runScalpV2(File dir,MultiMarketStudy.Dataset ds)throws Exception{return runInternal(dir,ds,true);}
    private static String runInternal(File dir,MultiMarketStudy.Dataset ds,boolean scalpV2)throws Exception{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Archive directory");budget(dir,LIMIT);
        File tmp=File.createTempFile("multi-",".pending",dir);Verified v;
        try{
            String h;try(FileOutputStream raw=new FileOutputStream(tmp);BufferedOutputStream out=new BufferedOutputStream(raw)){h=write(ds,out);out.flush();raw.getFD().sync();}
            v=open(tmp);if(!h.equals(v.sha))throw new IOException("Snapshot readback");
            File dest=new File(dir,h+".enmkt");if(dest.exists()){if(!h.equals(open(dest).sha))throw new IOException("Existing archive damaged");}else if(!tmp.renameTo(dest))throw new IOException("Snapshot commit");
        }finally{if(tmp.exists())tmp.delete();}
        JSONObject manifest=scalpV2?ScalpV2Study.protocol(v.dataset,v.sha).put("build",BuildConfig.SOURCE_SHA):new JSONObject().put("version",MultiMarketStudy.VERSION).put("dataset_sha",v.sha).put("build",BuildConfig.SOURCE_SHA).put("dataset_frozen_at_utc_ms",v.dataset.frozen).put("statistics",ValidationStatistics.VERSION).put("hypothesis","strict historical input parity and paired forecast skill").put("feature_gate",HistoricalSampleGate.VERSION).put("horizons",new JSONArray(Arrays.asList(1,2,3,4,5))).put("maximum_origins",MultiMarketStudy.MAX_ORIGINS).put("decision_delay_ms",MultiMarketStudy.DELAY).put("embargo_minutes",MultiMarketStudy.EMBARGO).put("selection","no outer selection").put("multiplicity","descriptive all trials; no inferential promotion").put("acceptance","INSUFFICIENT_EVIDENCE: bounded development only").put("scope","fixed default catalog; outer VALIDATION; actual legacy Forecast and CScalp own/peer; paired persistence; no promotion");
        byte[] manifestBytes=manifest.toString().getBytes(StandardCharsets.UTF_8);String id=ResearchBackup.hex(digest().digest(manifestBytes));saveBytes(dir,new File(dir,id+".protocol"),manifestBytes);
        File result=new File(dir,id+".result");JSONObject out;
        if(result.exists()){
            JSONObject envelope=new JSONObject(new String(readBytes(result),StandardCharsets.UTF_8));String payload=envelope.getString("payload");
            if(!id.equals(envelope.getString("protocol_sha"))||!ResearchBackup.hex(digest().digest(payload.getBytes(StandardCharsets.UTF_8))).equals(envelope.getString("sha256")))throw new IOException("Report checksum");
            out=new JSONObject(payload);
        }else{
            out=scalpV2?ScalpV2Study.evaluate(v.dataset,v.sha):MultiMarketStudy.evaluate(v.dataset,v.sha);String payload=out.toString();
            JSONObject envelope=new JSONObject().put("protocol_sha",id).put("payload",payload).put("sha256",ResearchBackup.hex(digest().digest(payload.getBytes(StandardCharsets.UTF_8))));
            saveBytes(dir,result,envelope.toString().getBytes(StandardCharsets.UTF_8));
        }
        return (scalpV2?ScalpV2Study.report(out):MultiMarketStudy.report(out))+"\nОтчёт: "+result.getName();
    }
}
