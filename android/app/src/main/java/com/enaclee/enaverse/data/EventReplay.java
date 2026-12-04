package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.*;
import java.io.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** Isolated prefix replay. File integrity is verified before any result is returned.
 * Local offer sequence is the decision boundary; no future frame can mutate the prefix.
 * This is observed-input reconstruction, not original Engine application parity. */
public final class EventReplay {
    private EventReplay(){}
    public static final String VERSION="enc1-prefix-v2";
    public static final class Result {
        public final String market,archiveSha256,inputSha256,snapshotSha256;
        public final FeatureFrame microFeatures;
        public final long sequence,utc,elapsed,frames,applied,ignored,rejected,gaps,resets,tradeRows,unsupportedFrames,applicationResults,recordedApplied,recordedIgnored,recordedRejected,applicationErrors;
        public final int generation;
        public final Market.Quote l1,l50,quote;
        public final DerivativeState.Snapshot derivatives;
        public final double buyNotional,sellNotional,blockNotional;
        public final NavigableMap<Long,Market.Bar> closedBars;
        public final long candleConflicts;
        public final int observedFlowMinutes,settledFlowMinutes,partialFlowMinutes;
        public final Liquidations.Result liquidations;
        Result(State s,String hash){
            market=s.market;archiveSha256=hash;inputSha256=s.inputHash();sequence=s.cutoff;utc=s.utc;elapsed=s.elapsed;generation=s.generation;
            frames=s.frames;applied=s.applied;ignored=s.ignored;rejected=s.rejected;gaps=s.gaps;resets=s.resets;tradeRows=s.tradeRows;unsupportedFrames=s.unsupportedFrames;applicationResults=s.applicationResults;recordedApplied=s.recordedApplied;recordedIgnored=s.recordedIgnored;recordedRejected=s.recordedRejected;applicationErrors=s.applicationErrors;
            l1=fresh(s.q1,utc,elapsed);l50=fresh(s.q50,utc,elapsed);quote=Market.Quote.prefer(l50,l1,utc,elapsed);
            derivatives=s.derivatives.snapshot(utc);
            closedBars=Collections.unmodifiableNavigableMap(new TreeMap<>(s.bars));candleConflicts=s.candleConflicts;liquidations=s.liq.result(utc);
            double b=0,a=0,block=0;
            // Deliberately partial observed current segment, bounded by OrderFlow's own retention.
            List<OrderFlow.Candle> flow=s.flow.snapshot(utc,s.bars);
            for(OrderFlow.Candle c:flow){b+=c.buy;a+=c.sell;block+=c.block;}
            buyNotional=b;sellNotional=a;blockNotional=block;
            observedFlowMinutes=flow.size();settledFlowMinutes=s.flow.settled(utc,s.bars).size();
            partialFlowMinutes=observedFlowMinutes-settledFlowMinutes;
            snapshotSha256=snapshotHash(flow);
            String[] identity=market.split(":",2);
            Market instrument=new Market("REPLAY",identity[0],identity[1],false);
            FeatureFrame.Builder features=new FeatureFrame.Builder(market,"REPLAY_OBSERVED_MICRO",utc,inputSha256);
            MicroFeatures.add(features,instrument,utc,elapsed,l1,l50,s.book.depth(utc,elapsed),s.book.flow(utc,elapsed),flow,s.flow.thresholdSamples(),s.flow.threshold(),s.profile.result(utc),derivatives,liquidations,closedBars,true);
            microFeatures=features.finish();
        }
        /** Deterministic fingerprint of returned diagnostic state, not the full original engine/model. */
        private String snapshotHash(List<OrderFlow.Candle> flow){
            try{
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(DataOutputStream d=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},hash))){
                    d.writeUTF(VERSION);d.writeUTF(market);d.writeUTF(inputSha256);d.writeLong(sequence);d.writeLong(utc);d.writeLong(elapsed);d.writeInt(generation);
                    for(long n:new long[]{frames,applied,ignored,rejected,gaps,resets,tradeRows,unsupportedFrames,applicationResults,recordedApplied,recordedIgnored,recordedRejected,applicationErrors,candleConflicts})d.writeLong(n);
                    for(Market.Quote q:new Market.Quote[]{l1,l50,quote}){
                        d.writeBoolean(q!=null);if(q!=null){d.writeLong(q.publishedAt);d.writeLong(q.matchingAt);d.writeLong(q.received);d.writeLong(q.receivedElapsed);d.writeLong(q.sequence);d.writeLong(q.updateId);d.writeLong(q.sequenceResetAt);d.writeDouble(q.bid);d.writeDouble(q.ask);d.writeDouble(q.imbalance);d.writeInt(q.depth);}
                    }
                    for(DerivativeState.Field f:DerivativeState.Field.values()){DerivativeState.Observation o=derivatives.get(f);d.writeUTF(f.name());d.writeUTF(o.quality.name());d.writeLong(o.publishedAt);d.writeLong(o.receivedAt);d.writeDouble(o.value);}
                    d.writeInt(closedBars.size());for(Market.Bar b:closedBars.values()){d.writeLong(b.t);d.writeDouble(b.o);d.writeDouble(b.h);d.writeDouble(b.l);d.writeDouble(b.c);d.writeDouble(b.v);}
                    d.writeBoolean(liquidations!=null);if(liquidations!=null){d.writeDouble(liquidations.longs);d.writeDouble(liquidations.shorts);d.writeInt(liquidations.count);d.writeBoolean(liquidations.partial);}
                    d.writeInt(observedFlowMinutes);d.writeInt(settledFlowMinutes);d.writeInt(partialFlowMinutes);
                    for(OrderFlow.Candle c:flow){d.writeLong(c.t);d.writeDouble(c.buy);d.writeDouble(c.sell);d.writeDouble(c.block);d.writeDouble(c.base);d.writeInt(c.count);d.writeBoolean(c.partial);}
                }
                StringBuilder s=new StringBuilder();for(byte b:hash.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();
            }catch(IOException|GeneralSecurityException ex){throw new IllegalStateException("Snapshot fingerprint failed",ex);}
        }
        private static Market.Quote fresh(Market.Quote q,long now,long elapsed){return q!=null&&q.fresh(now,elapsed)?q:null;}
        private static String quoteText(Market.Quote q){return q==null?"нет доступной котировки":String.format(Locale.ROOT,"bid %.10g / ask %.10g · imbalance %.5f",q.bid,q.ask,q.imbalance);}
        public String report(){
            StringBuilder s=new StringBuilder(market).append("\n").append(VERSION).append(" · запись №").append(sequence).append(" · ").append(java.time.Instant.ofEpochMilli(utc))
                .append("\nL1: ").append(quoteText(l1)).append("\nL50: ").append(quoteText(l50))
                .append("\nКадров до границы: ").append(frames).append(" · обработано строк/снимков: ").append(applied).append(" · пропущено обработчиком: ").append(ignored).append(" · отклонено: ").append(rejected)
                .append("\nОтметки завершения live-обработки: ").append(applicationResults).append(" / ").append(frames)
                .append(" · live applied/ignored/rejected: ").append(recordedApplied).append("/").append(recordedIgnored).append("/").append(recordedRejected).append(" · ошибок ").append(applicationErrors)
                .append("\nКадров неподдерживаемых типов: ").append(unsupportedFrames)
                .append("\nПропуски записи до границы: ").append(gaps).append(" · сбросы состояния: ").append(resets)
                .append("\nСделок принято с начала префикса: ").append(tradeRows)
                .append("\nМинутный поток method=1: наблюдалось ").append(observedFlowMinutes).append(" · сверено по правилам OrderFlow ").append(settledFlowMinutes).append(" · неполных/несверенных ").append(partialFlowMinutes)
                .append("\nЧастичный наблюдаемый поток текущего сегмента (price × size): buy ").append(buyNotional).append(" / sell ").append(sellNotional).append(" / block ").append(blockNotional);
            for(DerivativeState.Field f:DerivativeState.Field.values()){DerivativeState.Observation o=derivatives.get(f);s.append("\n").append(f).append(": ").append(o.quality).append(o.quality==DerivativeState.Quality.FRESH?" "+o.value:"");}
            s.append("\nЗакрытых M1 текущего сегмента: ").append(closedBars.size()).append(" · конфликтов: ").append(candleConflicts);
            if(liquidations!=null)s.append("\nЛиквидации, частичный наблюдаемый поток (price × size): ").append(liquidations.count).append(" · Buy ").append(liquidations.longs).append(" / Sell ").append(liquidations.shorts);
            else s.append("\nЛиквидации: нет наблюдений");
            return s.append("\nТолько сохранённые входные события до выбранной записи. Отметки live-обработки — диагностические, не доказательство точного снимка модели. Replay использует входы по получению, не точное время публикации результата ядра. Не доказана полнота биржевого потока или единицы контракта. Ликвидации не имеют гарантированного уникального ID; возможны дубликаты.\nSHA-256 архива: ").append(archiveSha256).append("\nSHA-256 входного префикса: ").append(inputSha256).append("\nSHA-256 диагностического состояния: ").append(snapshotSha256).append("\n\n").append(microFeatures.report()).toString();
        }
    }
    private static final class State implements EventCaptureReader.Observer {
        final long cutoff;String market,symbol;long previous,utc,elapsed,lastFrameUtc,lastFrameElapsed,frames,applied,ignored,rejected,gaps,resets,tradeRows,unsupportedFrames,applicationResults,recordedApplied,recordedIgnored,recordedRejected,applicationErrors;int generation=-1;boolean found;
        final TopBook top=new TopBook();final Book book=new Book();final OrderFlow flow=new OrderFlow();final DerivativeState derivatives=new DerivativeState();
        Market.Quote q1,q50;
        final Liquidations liq=new Liquidations();
        final VolumeProfile profile=new VolumeProfile();
        final NavigableMap<Long,Market.Bar> bars=new TreeMap<>();
        final Set<Long> conflicts=new HashSet<>();
        long candleConflicts;
        final MessageDigest input;
        final DataOutputStream fingerprint;
        State(long cutoff){
            this.cutoff=cutoff;
            try{input=MessageDigest.getInstance("SHA-256");}
            catch(GeneralSecurityException ex){throw new IllegalStateException(ex);}
            fingerprint=new DataOutputStream(new DigestOutputStream(new OutputStream(){public void write(int b){}public void write(byte[] b,int off,int len){}},input));
        }
        @Override public void start(String m)throws IOException{
            market=m;symbol=m.substring(m.indexOf(':')+1);
            fingerprint.writeUTF(VERSION);fingerprint.writeUTF(m);fingerprint.writeLong(cutoff);
        }
        String inputHash(){StringBuilder s=new StringBuilder();for(byte b:input.digest())s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
        void reset(long now){top.reset();book.reset();flow.reset(now);derivatives.reset();liq.reset();profile.reset();bars.clear();conflicts.clear();q1=q50=null;resets++;}
        void resetBook(boolean one){if(one){top.resetForRepair();q1=null;}else{book.resetForRepair();q50=null;}}
        @Override public void record(long seq,long received,long monotonic,int g,String kind,String raw)throws IOException{
            if(seq>cutoff)return;
            byte[] data=raw.getBytes(StandardCharsets.UTF_8);
            fingerprint.writeLong(seq);fingerprint.writeLong(received);fingerprint.writeLong(monotonic);fingerprint.writeInt(g);fingerprint.writeUTF(kind);fingerprint.writeInt(data.length);fingerprint.write(data);
            // Receipt order and application/control order are distinct with bounded ingress.
            boolean isFrame="FRAME".equals(kind),newGeneration=generation!=-1&&generation!=g;
            if(newGeneration){lastFrameUtc=lastFrameElapsed=0;}
            boolean discontinuity=seq!=previous+1||newGeneration||isFrame&&lastFrameUtc>0&&(received<lastFrameUtc||monotonic<lastFrameElapsed);
            if(isFrame){lastFrameUtc=received;lastFrameElapsed=monotonic;}
            if(seq>previous+1)gaps+=seq-previous-1;
            if(discontinuity)reset(received);
            previous=seq;utc=received;elapsed=monotonic;generation=g;found=seq==cutoff;
            if(!"FRAME".equals(kind)){
                switch(kind){
                    case "CONNECT":case "OPEN":case "DISCONNECT":case "REFRESH":case "STOP_CHANNEL":case "MARKET_REMOVED":case "PARSE_OR_PROCESS_ERROR":reset(received);break;
                    case "INGRESS_GAP":gaps++;reset(received);break;
                    case "BOOK_RESET":resetBook("1".equals(raw));break;
                    case "APPLY_RESULT":{
                        EventCaptureReader.ApplicationResult a=EventCaptureReader.ApplicationResult.parse(raw,seq-1);
                        applicationResults++;recordedApplied+=a.applied;recordedIgnored+=a.ignored;recordedRejected+=a.rejected;
                        if(a.malformed||a.failure)applicationErrors++;
                        break;
                    }
                    default:break;
                }return;
            }
            frames++;
            FeedTelemetry.Topic topic=null;
            try{
                JSONObject j=new JSONObject(raw);topic=FeedTelemetry.Topic.parse(j.getString("topic"),symbol);
                switch(topic){
                    case L1:case L50:{
                        JSONObject x=j.getJSONObject("data");String type=j.getString("type");boolean one=topic==FeedTelemetry.Topic.L1;
                        if(!symbol.equals(x.getString("s"))||!("snapshot".equals(type)||!one&&"delta".equals(type)))throw new JSONException("Invalid book envelope");
                        long published=j.getLong("ts"),matching=j.optLong("cts",0);
                        // Conservative replay policy: exchange timestamps later than recorded receipt are not usable.
                        if(published>received||matching>received)throw new JSONException("Future book time");
                        Market.Quote old=one?q1:q50;
                        if(old!=null&&!old.fresh(received,monotonic))resetBook(one);
                        double[][] b=levels(x.getJSONArray("b")),a=levels(x.getJSONArray("a"));
                        Market.Quote q=one?top.apply(x.getLong("u"),x.optLong("seq",0),published,matching,received,monotonic,b,a):book.apply("snapshot".equals(type),x.getLong("u"),x.optLong("seq",0),published,matching,received,monotonic,b,a);
                        if(q==null)ignored++;else{if(one)q1=q;else q50=q;applied++;}break;
                    }
                    case TRADES:{
                        JSONArray rows=j.getJSONArray("data");
                        for(int i=0;i<rows.length();i++)try{
                            JSONObject x=rows.getJSONObject(i);String side=x.getString("S");long t=x.getLong("T");
                            if(!symbol.equals(x.getString("s"))||!("Buy".equals(side)||"Sell".equals(side))||t>received){rejected++;continue;}
                            double price=num(x,"p"),size=num(x,"v");String tradeId=x.getString("i");boolean block=x.optBoolean("BT",false);
                            if(flow.add(t,price,size,"Buy".equals(side),tradeId,block,received)){if(!block)profile.add(t,price,size,"Buy".equals(side),tradeId,received);tradeRows++;applied++;}else ignored++;
                        }catch(JSONException|IllegalArgumentException ex){rejected++;}
                        break;
                    }
                    case TICKER:{
                        JSONObject x=j.getJSONObject("data");String type=j.getString("type");long published=j.getLong("ts");
                        if(published>received||!("snapshot".equals(type)||"delta".equals(type))||("snapshot".equals(type)||x.has("symbol"))&&!symbol.equals(x.optString("symbol")))throw new JSONException("Invalid ticker envelope");
                        if(derivatives.accept("snapshot".equals(type),published,received,j.optLong("cs",0),optional(x,"markPrice"),optional(x,"indexPrice"),optional(x,"fundingRate"),optional(x,"openInterest")))applied++;else ignored++;
                        break;
                    }
                    case M1:{
                        long published=j.getLong("ts");if(published<=0||published>received)throw new JSONException("Invalid candle publication");
                        JSONArray rows=j.getJSONArray("data");
                        for(int i=0;i<rows.length();i++)try{
                            JSONObject x=rows.getJSONObject(i);if(!x.getBoolean("confirm")){ignored++;continue;}
                            Market.Bar b=new Market.Bar(x.getLong("start"),num(x,"open"),num(x,"high"),num(x,"low"),num(x,"close"),num(x,"volume"));
                            if(b.t>received-Market.MIN||b.t>published-Market.MIN){rejected++;continue;}
                            if(conflicts.contains(b.t)){ignored++;continue;}
                            Market.Bar old=bars.get(b.t);
                            if(old!=null){
                                if(old.o==b.o&&old.h==b.h&&old.l==b.l&&old.c==b.c&&old.v==b.v){ignored++;continue;}
                                bars.remove(b.t);conflicts.add(b.t);candleConflicts++;rejected++;
                                if(conflicts.size()>20160){reset(received);}
                            }else{bars.put(b.t,b);applied++;while(bars.size()>20160)bars.pollFirstEntry();}
                        }catch(JSONException|IllegalArgumentException ex){rejected++;}
                        break;
                    }
                    case LIQUIDATIONS:{
                        JSONArray rows=j.getJSONArray("data");
                        for(int i=0;i<rows.length();i++)try{
                            JSONObject x=rows.getJSONObject(i);long t=x.getLong("T");
                            if(!symbol.equals(x.getString("s"))||t>received){rejected++;continue;}
                            if(liq.add(t,x.getString("S"),num(x,"v"),num(x,"p"),received))applied++;else ignored++;
                        }catch(JSONException|IllegalArgumentException ex){rejected++;}
                        break;
                    }
                }
            }catch(JSONException|IllegalArgumentException ex){
                rejected++;
                if(topic==FeedTelemetry.Topic.L1||topic==FeedTelemetry.Topic.L50)resetBook(topic==FeedTelemetry.Topic.L1);
                else if(topic==FeedTelemetry.Topic.TICKER)derivatives.reset();
            }
        }
    }
    private static double num(JSONObject x,String key)throws JSONException{return Double.parseDouble(x.getString(key));}
    private static Double optional(JSONObject x,String key){if(!x.has(key))return null;try{double n=num(x,key);return Double.isFinite(n)?n:Double.NaN;}catch(Exception e){return Double.NaN;}}
    private static double[][] levels(JSONArray a)throws JSONException{
        if(a.length()>200)throw new JSONException("Too many levels");
        double[][] out=new double[a.length()][2];for(int i=0;i<a.length();i++){JSONArray r=a.getJSONArray(i);if(r.length()!=2)throw new JSONException("Invalid level");out[i][0]=Double.parseDouble(r.getString(0));out[i][1]=Double.parseDouble(r.getString(1));}return out;
    }
    public static Result replay(InputStream in,long sequence)throws IOException{
        if(sequence<=0)throw new IllegalArgumentException("Invalid decision sequence");
        State state=new State(sequence);
        EventCaptureReader.Summary summary=EventCaptureReader.scan(in,state);
        if(!state.found)throw new IOException("Выбранная запись отсутствует или была пропущена");
        return new Result(state,summary.sha256);
    }
    public static Result replayFile(File dir,String name,long sequence)throws IOException{
        File f=EventCaptureReader.resolve(dir,name);try(InputStream in=new FileInputStream(f)){return replay(in,sequence);}
    }
}
