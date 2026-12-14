package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import java.io.*;
import java.security.*;
import java.util.*;
/** Immutable bounded binary dataset, with versioned manifest and checksum.
 * Only local public Bybit market data; distribution permission is not asserted. */
public final class DatasetArchive {
    private static final int MAGIC=0x454e4431;
    public static final long MAX_BYTES=4L*1024*1024,TOTAL_BYTES=64L*1024*1024;
    private static final String SOURCE="Bybit public WebSocket / V5 REST";
    private static final String TERMS="https://www.bybit.com/en/help-center/terms-of-service";
    private DatasetArchive(){}
    public static final class Verified {
        public final ResearchDataset dataset;public final String sha256;
        Verified(ResearchDataset d,String h){dataset=d;sha256=h;}
    }
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    private static MessageDigest digest()throws IOException{try{return MessageDigest.getInstance("SHA-256");}catch(GeneralSecurityException ex){throw new IOException(ex);}}
    public static String write(ResearchDataset ds,OutputStream out)throws IOException{
        MessageDigest hash=digest();DigestOutputStream stream=new DigestOutputStream(out,hash);DataOutputStream d=new DataOutputStream(stream);
        d.writeInt(MAGIC);d.writeUTF(ResearchDataset.VERSION);d.writeUTF("UTC");d.writeUTF(SOURCE);d.writeUTF(TERMS);d.writeUTF("redistribution-unverified");d.writeUTF("strict-local-observed");
        d.writeUTF(ds.market);d.writeLong(ds.start);d.writeLong(ds.end);d.writeLong(ds.frozen);d.writeLong(ds.trainEnd);d.writeLong(ds.validationEnd);d.writeInt(ds.lookback);d.writeInt(ds.horizon);d.writeInt(ds.embargo);d.writeInt(ds.decisionDelayMs);d.writeInt(ds.rows().size());
        for(ResearchDataset.Row r:ds.rows()){
            Market.Bar b=r.bar;d.writeLong(b.t);d.writeDouble(b.o);d.writeDouble(b.h);d.writeDouble(b.l);d.writeDouble(b.c);d.writeDouble(b.v);d.writeUTF(r.source==null?"":r.source);d.writeLong(r.received);d.writeLong(r.available);d.writeLong(r.conflict);
        }
        stream.on(false);byte[] checksum=hash.digest();d.write(checksum);d.flush();return hex(checksum);
    }
    private static final class Limited extends FilterInputStream{
        long n;Limited(InputStream in){super(in);}
        @Override public int read()throws IOException{int b=in.read();if(b!=-1&&++n>MAX_BYTES)throw new IOException("Dataset byte limit");return b;}
        @Override public int read(byte[] b,int off,int len)throws IOException{int k=in.read(b,off,(int)Math.min(len,MAX_BYTES-n+1));if(k>0&&(n+=k)>MAX_BYTES)throw new IOException("Dataset byte limit");return k;}
    }
    public static Verified read(InputStream in)throws IOException{
        MessageDigest hash=digest();DigestInputStream stream=new DigestInputStream(new Limited(new BufferedInputStream(in)),hash);DataInputStream d=new DataInputStream(stream);
        try{
            if(d.readInt()!=MAGIC||!ResearchDataset.VERSION.equals(d.readUTF())||!"UTC".equals(d.readUTF())||!SOURCE.equals(d.readUTF())||!TERMS.equals(d.readUTF())||!"redistribution-unverified".equals(d.readUTF())||!"strict-local-observed".equals(d.readUTF()))throw new IOException("Unknown dataset manifest");
            String market=d.readUTF();long start=d.readLong(),end=d.readLong(),frozen=d.readLong(),train=d.readLong(),validation=d.readLong();int lookback=d.readInt(),h=d.readInt(),embargo=d.readInt(),delay=d.readInt(),n=d.readInt();
            if(n<0||n>ResearchDataset.MAX_MINUTES)throw new IOException("Dataset row limit");
            List<ResearchDataset.Row> rows=new ArrayList<>(n);long previous=0;
            for(int i=0;i<n;i++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Dataset read interrupted");
                long t=d.readLong();if(t<=previous)throw new IOException("Unordered dataset");previous=t;
                Market.Bar b=new Market.Bar(t,d.readDouble(),d.readDouble(),d.readDouble(),d.readDouble(),d.readDouble());String source=d.readUTF();
                if(!source.isEmpty()&&!Arrays.asList("WS_CONFIRMED","REST_HISTORY","REST_RESEARCH").contains(source))throw new IOException("Unknown source");
                rows.add(new ResearchDataset.Row(b,source.isEmpty()?null:source,d.readLong(),d.readLong(),d.readLong()));
            }
            stream.on(false);byte[] expected=hash.digest(),stored=new byte[32];d.readFully(stored);
            if(!MessageDigest.isEqual(expected,stored)||d.read()!=-1)throw new IOException("Dataset checksum mismatch");
            return new Verified(new ResearchDataset(market,start,end,frozen,train,validation,lookback,h,embargo,delay,rows),hex(stored));
        }catch(IllegalArgumentException ex){throw new IOException("Invalid dataset",ex);}
    }
    public static synchronized File save(File dir,ResearchDataset ds)throws IOException{
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Dataset directory unavailable");
        // Resolve immutable identity before admission: an existing verified dataset
        // does not consume another file slot or require a temporary disk copy.
        final class Counter extends OutputStream {
            long size;
            @Override public void write(int b){size++;}
            @Override public void write(byte[] b,int off,int len){size+=len;}
        }
        Counter counter=new Counter();
        String identity=write(ds,counter);
        if(counter.size>MAX_BYTES)throw new IOException("Dataset byte limit");
        File dest=new File(dir,"dataset-"+identity+".end");
        if(dest.exists()){
            open(dir,dest.getName());
            return dest;
        }
        File[] entries=dir.listFiles();if(entries==null||entries.length>=128)throw new IOException("Dataset file quota");
        long used=0;for(File f:entries)if(f.isFile())used+=f.length();
        if(used+counter.size>TOTAL_BYTES||!DeviceBudget.hasSpace(dir,128L*1024*1024,counter.size))throw new IOException("Dataset storage quota");
        File tmp=File.createTempFile("dataset-",".pending",dir);
        try{
            String hash;try(FileOutputStream file=new FileOutputStream(tmp);BufferedOutputStream out=new BufferedOutputStream(file)){hash=write(ds,out);out.flush();file.getFD().sync();}
            if(tmp.length()!=counter.size||!identity.equals(hash))throw new IOException("Dataset changed during serialization");
            Verified check;try(InputStream in=new FileInputStream(tmp)){check=read(in);}
            if(!hash.equals(check.sha256))throw new IOException("Dataset readback mismatch");
            if(dest.exists()){open(dir,dest.getName());return dest;}
            if(!tmp.renameTo(dest))throw new IOException("Dataset commit failed");
            return dest;
        }finally{if(tmp.exists())tmp.delete();}
    }
    /** Export verified canonical bytes only, without modifying the private dataset. */
    public static String exportVerified(File dir,String name,OutputStream out)throws IOException{
        Verified source=open(dir,name);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        String hash=write(source.dataset,bytes);
        if(!source.sha256.equals(hash)||bytes.size()>MAX_BYTES)throw new IOException("Dataset canonical export mismatch");
        bytes.writeTo(out);out.flush();return hash;
    }
    public static void verifyExport(InputStream in,String expected)throws IOException{
        if(expected==null||!expected.matches("[0-9a-f]{64}")||!expected.equals(read(in).sha256))throw new IOException("Export identity mismatch");
    }
    public static Verified open(File dir,String name)throws IOException{
        if(name==null||!name.matches("dataset-[0-9a-f]{64}\\.end"))throw new IOException("Invalid dataset filename");
        File f=new File(dir,name);if(!f.isFile()||f.length()>MAX_BYTES||!f.getCanonicalFile().equals(new File(dir.getCanonicalFile(),name)))throw new IOException("Dataset unavailable");
        try(InputStream in=new FileInputStream(f)){Verified v=read(in);if(!name.equals("dataset-"+v.sha256+".end"))throw new IOException("Dataset identity mismatch");return v;}
    }
}
