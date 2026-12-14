package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import com.enaclee.enaverse.core.FeedTelemetry;
/** Opt-in public WebSocket capture, one market. Bounded queue, separate writer, no automatic deletion.
 * Sequence means local recorder offer order, not exchange sequence or model application order. */
public final class EventRecorder implements AutoCloseable {
    public static final long SESSION_BYTES=32L*1024*1024,TOTAL_BYTES=128L*1024*1024,FREE_BYTES=128L*1024*1024;
    private static final int MAX_CHARS=65536,QUEUE_CHARS=1024*1024,QUEUE_COUNT=256,FOOTER_RESERVE=512;
    public static final int MAGIC=0x454e4331,RECORD=1,FOOTER=2;
    private final String market;private final File file;private final long limit;
    private final ArrayDeque<Entry> queue=new ArrayDeque<>();
    private final Thread worker;
    private int chars;private long offered,written,dropped,bytes;
    private boolean accepting=true,finished=false;private String reason="ACTIVE";
    private static final class Entry{
        final long seq,utc,elapsed;final int generation;final String kind,raw;
        Entry(long s,long u,long e,int g,String k,String r){seq=s;utc=u;elapsed=e;generation=g;kind=k;raw=r;}
    }
    private static EventRecorder previous;
    public static synchronized boolean isWriting(File f)throws IOException{return previous!=null&&previous.worker.isAlive()&&previous.file.getCanonicalFile().equals(f.getCanonicalFile());}
    public static synchronized EventRecorder open(File dir,String market)throws IOException{
        if(previous!=null&&previous.worker.isAlive())throw new IOException("Previous capture still closing");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("Capture directory unavailable");
        File[] entries=dir.listFiles();if(entries==null)throw new IOException("Capture quota unavailable");
        if(entries.length>=512)throw new IOException("Capture file count limit reached");
        long used=0;for(File f:entries)if(f.isFile()){used+=f.length();if(used>=TOTAL_BYTES)throw new IOException("Capture total quota reached");}
        long cap=Math.min(SESSION_BYTES,TOTAL_BYTES-used);
        if(cap<65536||!DeviceBudget.hasSpace(dir,FREE_BYTES,cap))throw new IOException("Capture space unavailable");
        previous=new EventRecorder(dir,market,cap,true);return previous;
    }
    // Package-private test constructor uses the same writer and bounded file protocol.
    EventRecorder(File dir,String market,long limit,boolean spaceCheck)throws IOException{
        if(market==null||!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||limit<1024||limit>SESSION_BYTES)throw new IllegalArgumentException("Invalid capture bounds");
        this.market=market;this.limit=limit;
        file=File.createTempFile("capture-",".enc",dir);
        worker=new Thread(()->write(spaceCheck),"enacore-event-recorder");worker.setDaemon(true);worker.start();
    }
    public String market(){return market;}
    public boolean matches(String category,String topic){
        if(!market.startsWith(category+":"))return false;
        String symbol=market.substring(category.length()+1);
        return FeedTelemetry.Topic.parse(topic,symbol)!=null;
    }
    public boolean category(String category){return market.startsWith(category+":");}
    /** Never performs disk IO or waits for queue space. Drop counts describe recorder only. */
    public synchronized long offer(long utc,long elapsed,int generation,String kind,String raw){
        if(!accepting)return 0;
        long seq=++offered;
        if(raw==null||kind==null||kind.length()>32||utc<=0||elapsed<0||generation<0||raw.length()>MAX_CHARS||queue.size()>=QUEUE_COUNT||chars+raw.length()>QUEUE_CHARS){dropped++;return 0;}
        queue.addLast(new Entry(seq,utc,elapsed,generation,kind,raw));chars+=raw.length();notifyAll();return seq;
    }
    private synchronized Entry next()throws InterruptedException{
        while(queue.isEmpty()&&accepting)wait();
        Entry e=queue.pollFirst();if(e!=null)chars-=e.raw.length();return e;
    }
    private synchronized void stop(String why,boolean discard){
        accepting=false;if("ACTIVE".equals(reason)||"LIMIT".equals(why)&&"STOPPED".equals(reason))reason=why;
        if(discard){dropped+=queue.size();queue.clear();chars=0;}notifyAll();
    }
    private static byte[] encode(Entry e)throws IOException{
        byte[] raw=e.raw.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream buf=new ByteArrayOutputStream(raw.length+64);
        try(DataOutputStream d=new DataOutputStream(buf)){d.writeByte(RECORD);d.writeLong(e.seq);d.writeLong(e.utc);d.writeLong(e.elapsed);d.writeInt(e.generation);d.writeUTF(e.kind);d.writeInt(raw.length);d.write(raw);}
        return buf.toByteArray();
    }
    private void write(boolean spaceCheck){
        boolean inFlight=false;
        try(FileOutputStream fileOut=new FileOutputStream(file);BufferedOutputStream buffered=new BufferedOutputStream(fileOut,65536)){
            MessageDigest hash=MessageDigest.getInstance("SHA-256");DigestOutputStream digest=new DigestOutputStream(buffered,hash);DataOutputStream d=new DataOutputStream(digest);
            d.writeInt(MAGIC);d.writeUTF(market);d.writeLong(System.currentTimeMillis());d.writeLong(limit);
            synchronized(this){bytes=4+2+market.length()+8+8;}
            for(Entry e;(e=next())!=null;){
                inFlight=true;byte[] record=encode(e);
                if(bytes+record.length+FOOTER_RESERVE>limit||spaceCheck&&written%64==0&&!DeviceBudget.hasSpace(file,FREE_BYTES,record.length+FOOTER_RESERVE)){
                    synchronized(this){dropped++;inFlight=false;stop("LIMIT",true);}break;
                }
                d.write(record);synchronized(this){bytes+=record.length;written++;inFlight=false;}
            }
            // Snapshot counters under queue lock, then perform ALL file IO outside it.
            final long total,stored,lost;final String terminal;
            synchronized(this){total=offered;stored=written;lost=dropped;terminal=reason;}
            d.writeByte(FOOTER);d.writeLong(total);d.writeLong(stored);d.writeLong(lost);d.writeUTF(terminal);
            digest.on(false);d.write(hash.digest());d.flush();fileOut.getFD().sync();
            long size=file.length();synchronized(this){bytes=size;finished=true;}
        }catch(Exception e){
            synchronized(this){if(inFlight)dropped++;stop("IO_ERROR",true);reason="IO_ERROR";finished=false;}
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
        }
    }
    public synchronized String report(){
        return market+" · "+reason+" · записано "+written+" / предложено "+offered+" · пропущено рекордером "+dropped+" · очередь "+queue.size()+" · "+bytes+" байт"+(finished?" · файл завершён":" · файл не подтверждён как завершённый")+" · "+file.getName();
    }
    public boolean terminated(){return !worker.isAlive();}
    @Override public void close(){
        stop("STOPPED",false);
        try{worker.join(5000);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
}
