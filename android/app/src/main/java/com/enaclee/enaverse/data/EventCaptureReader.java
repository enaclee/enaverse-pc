package com.enaclee.enaverse.data;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import org.json.*;
import com.enaclee.enaverse.core.FeedTelemetry;
/** Bounded archive verification only. No replay or live engine mutation. */
public final class EventCaptureReader {
    private static final int MAX_RAW=4*65536;
    private static final Set<String> KINDS=Collections.unmodifiableSet(new HashSet<>(Arrays.asList("CONNECT","OPEN","FRAME","SUB_REQUEST","SUB_RESULT","BOOK_RESET","DISCONNECT","REFRESH","STOP_CHANNEL","MARKET_REMOVED","PARSE_OR_PROCESS_ERROR","INGRESS_GAP","APPLY_RESULT")));
    private EventCaptureReader(){}
    public static final class Summary {
        public final String market,reason,sha256;
        public final long created,offered,written,dropped,frames,firstReceipt,lastReceipt,bytes,lastFrameSequence,applicationResults;
        public final Map<FeedTelemetry.Topic,Long> topics;
        Summary(String m,String r,String hash,long created,long offered,long written,long dropped,long frames,long first,long last,long bytes,long lastFrameSequence,long applicationResults,Map<FeedTelemetry.Topic,Long> counts){
            market=m;reason=r;sha256=hash;this.created=created;this.offered=offered;this.written=written;this.dropped=dropped;this.frames=frames;firstReceipt=first;lastReceipt=last;this.bytes=bytes;this.lastFrameSequence=lastFrameSequence;this.applicationResults=applicationResults;
            topics=Collections.unmodifiableMap(new EnumMap<>(counts));
        }
        public String report(){
            StringBuilder s=new StringBuilder(market).append(" · ").append("LIMIT".equals(reason)?"достигнут лимит":"запись завершена").append("\nПубличных сообщений: ").append(frames).append(" · служебных событий: ").append(written-frames).append("\nКадров с отметкой завершения обработки: ").append(applicationResults).append(" / ").append(frames);
            for(Map.Entry<FeedTelemetry.Topic,Long> e:topics.entrySet())s.append("\n").append(e.getKey()).append(": ").append(e.getValue());
            if(written>0)s.append("\nПервое / последнее записанное событие (UTC): ").append(java.time.Instant.ofEpochMilli(firstReceipt)).append(" / ").append(java.time.Instant.ofEpochMilli(lastReceipt));
            return s.append("\nЗаписано: ").append(written).append(" / ").append(offered).append(" · пропущено рекордером: ").append(dropped).append("\nРазмер: ").append(bytes).append(" байт\nSHA-256: ").append(sha256).append("\nЦелостность файла подтверждена; полнота биржевого потока и принятие данных ядром не доказаны.").toString();
        }
    }
    private static final class Bounded extends FilterInputStream{
        long n;long limit=EventRecorder.SESSION_BYTES;
        Bounded(InputStream in){super(in);}
        @Override public int read()throws IOException{int b=in.read();if(b!=-1&&++n>limit)throw new IOException("Capture exceeds declared limit");return b;}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            if(len==0)return 0;int got=in.read(b,off,(int)Math.min(len,limit-n+1));if(got>0&& (n+=got)>limit)throw new IOException("Capture exceeds declared limit");return got;
        }
    }
    private static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.ROOT,"%02x",x&255));return s.toString();}
    /** Internal observer; no public consumer sees unverified records. */
    interface Observer {
        void start(String market)throws IOException;
        void record(long seq,long utc,long elapsed,int generation,String kind,String raw)throws IOException;
    }
    public static Summary verify(InputStream source)throws IOException{return scan(source,null);}
    static Summary scan(InputStream source,Observer observer)throws IOException{
        Bounded bounded=new Bounded(new BufferedInputStream(source,65536));
        try{
            MessageDigest hash=MessageDigest.getInstance("SHA-256");DigestInputStream digest=new DigestInputStream(bounded,hash);DataInputStream d=new DataInputStream(digest);
            if(d.readInt()!=EventRecorder.MAGIC)throw new IOException("Unknown capture format");
            String market=d.readUTF();long created=d.readLong(),limit=d.readLong();
            if(!market.matches("(spot|linear):[A-Z0-9-]{2,45}")||created<=0||limit<1024||limit>EventRecorder.SESSION_BYTES)throw new IOException("Invalid capture header");
            bounded.limit=limit;
            if(observer!=null)observer.start(market);
            String symbol=market.substring(market.indexOf(':')+1);
            long count=0,frames=0,previous=0,first=0,last=0,lastFrameSequence=0,applicationResults=0,previousElapsed=0;
            String previousKind="";
            int generation=-1;
            EnumMap<FeedTelemetry.Topic,Long> counts=new EnumMap<>(FeedTelemetry.Topic.class);
            for(FeedTelemetry.Topic topic:FeedTelemetry.Topic.values())if(market.startsWith("linear:")||topic!=FeedTelemetry.Topic.TICKER&&topic!=FeedTelemetry.Topic.LIQUIDATIONS)counts.put(topic,0L);
            for(;;){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Capture verification interrupted");
                int tag=d.readUnsignedByte();
                if(tag==EventRecorder.FOOTER){
                    long offered=d.readLong(),written=d.readLong(),lost=d.readLong();String reason=d.readUTF();
                    if(offered<0||written!=count||lost<0||offered<written||offered-written!=lost||previous>offered||!("STOPPED".equals(reason)||"LIMIT".equals(reason)))throw new IOException("Invalid capture totals");
                    digest.on(false);byte[] expected=hash.digest(),stored=new byte[32];d.readFully(stored);
                    if(!MessageDigest.isEqual(expected,stored)||d.read()!=-1)throw new IOException("Capture checksum or trailing data mismatch");
                    return new Summary(market,reason,hex(stored),created,offered,written,lost,frames,first,last,bounded.n,lastFrameSequence,applicationResults,counts);
                }
                if(tag!=EventRecorder.RECORD)throw new IOException("Invalid capture record tag");
                long seq=d.readLong(),utc=d.readLong(),elapsed=d.readLong();int g=d.readInt();String kind=d.readUTF();int size=d.readInt();
                if(seq<=previous||utc<=0||elapsed<0||g<0||g<generation||!KINDS.contains(kind)||size<0||size>MAX_RAW||size>limit-bounded.n)throw new IOException("Invalid capture record");
                byte[] payload=new byte[size];d.readFully(payload);
                String raw=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(payload)).toString();
                if(raw.length()>65536)throw new IOException("Capture text exceeds bound");
                if("FRAME".equals(kind)){
                    JSONObject event=new JSONObject(raw);FeedTelemetry.Topic topic=FeedTelemetry.Topic.parse(event.optString("topic"),symbol);
                    if(topic==null||market.startsWith("spot:")&&(topic==FeedTelemetry.Topic.TICKER||topic==FeedTelemetry.Topic.LIQUIDATIONS))throw new IOException("Frame outside capture market scope");
                    frames++;lastFrameSequence=seq;counts.put(topic,counts.get(topic)+1);
                }else if("APPLY_RESULT".equals(kind)){
                    if(!"FRAME".equals(previousKind)||seq!=previous+1||g!=generation||elapsed<previousElapsed)throw new IOException("Unpaired application result");
                    ApplicationResult.parse(raw,previous);applicationResults++;
                }else if("BOOK_RESET".equals(kind)){
                    if(!"1".equals(raw)&&!"50".equals(raw))throw new IOException("Invalid book reset");
                }else if(!"SUB_REQUEST".equals(kind)&&!"SUB_RESULT".equals(kind)&&!raw.isEmpty())throw new IOException("Unexpected control payload");
                if(observer!=null)observer.record(seq,utc,elapsed,g,kind,raw);
                if(count==0)first=utc;last=utc;count++;previous=seq;generation=g;previousKind=kind;previousElapsed=elapsed;
            }
        }catch(EOFException e){throw new IOException("Incomplete capture",e);}
        catch(GeneralSecurityException|JSONException e){throw new IOException("Invalid capture data",e);}
    }
    static final class ApplicationResult {
        final long frame;final int applied,ignored,rejected;final boolean malformed,failure;
        private ApplicationResult(long frame,int a,int i,int r,boolean malformed,boolean failure){this.frame=frame;applied=a;ignored=i;rejected=r;this.malformed=malformed;this.failure=failure;}
        static ApplicationResult parse(String raw,long expected)throws IOException{
            String[] v=raw.split(" ",-1);if(v.length!=6)throw new IOException("Invalid application result");
            try{
                long frame=Long.parseLong(v[0]);int a=Integer.parseInt(v[1]),i=Integer.parseInt(v[2]),r=Integer.parseInt(v[3]);
                if(frame!=expected||frame<=0||a<0||i<0||r<0||a>65536||i>65536||r>65536||!("0".equals(v[4])||"1".equals(v[4]))||!("0".equals(v[5])||"1".equals(v[5])))throw new IOException("Invalid application result fields");
                return new ApplicationResult(frame,a,i,r,"1".equals(v[4]),"1".equals(v[5]));
            }catch(NumberFormatException e){throw new IOException("Invalid application result number",e);}
        }
    }
    public static File resolve(File dir,String name)throws IOException{
        if(name==null||!name.matches("capture-[A-Za-z0-9_-]{1,80}\\.enc"))throw new IOException("Invalid capture filename");
        File f=new File(dir,name);
        if(!f.isFile()||!f.getCanonicalFile().equals(new File(dir.getCanonicalFile(),name)))throw new IOException("Capture unavailable");
        if(EventRecorder.isWriting(f))throw new IOException("Capture writer still active");
        if(f.length()>EventRecorder.SESSION_BYTES)throw new IOException("Capture exceeds file limit");
        return f;
    }
    public static Summary verifyFile(File dir,String name)throws IOException{
        File f=resolve(dir,name);try(InputStream in=new FileInputStream(f)){return verify(in);}
    }
}
