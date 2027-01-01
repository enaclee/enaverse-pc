package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.DeviceBudget;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import com.enaclee.enaverse.BuildConfig;
import com.enaclee.enaverse.core.Market;
import com.enaclee.enaverse.core.AutoScalp;
/** User-directed export of allowlisted research evidence only. No imports, credentials or deletion. */
public final class ResearchZip{
    private static final long RESERVE=128L*1024*1024;
    private static final int MAX_ENTRIES=4096, MAX_MANIFEST_BYTES=4*1024*1024;
    private static final String[][] DBS={{"02_market","enacore7.db"},{"02_market",MarketObservationArchive.NAME},{"03_forecasts","model-attempts.db"},{"03_forecasts",ScenarioEventJournal.NAME},{"03_forecasts","prospective-validation.db"},{"03_forecasts","actual-model-cohort.db"},{"04_research","research-evidence.db"},{"04_research","hypothesis-research.db"},{"04_research","holdout-registry.db"},{"04_research","model-lifecycle.db"},{"04_research",BackgroundResearch.NAME},{"04_research","regime-observed.db"},{"12_long_term",LongTermEvidence.NAME}};
    private static final String[][] DIRS={{"05_datasets","research-datasets"},{"06_reports","walk-forward"},{"06_reports","multi-market-research"},{"06_reports","hypothesis-multi"},{"07_events","event-captures"},{"08_features",AutomaticFeatureArchive.DIR},{"09_live_pressure",LivePressureArchive.DIR},{"10_learning",AutoScalpMemory.LEGACY_DIR},{"10_learning",AutoScalpMemory.PREVIOUS_DIR},{"10_learning",AutoScalpMemory.DIR},{"11_quality",MarketQualityFile.DIR},{"12_venues",VenueHistory.DIR}};
    private ResearchZip(){}
    private static void cancel()throws IOException{if(Thread.currentThread().isInterrupted())throw new IOException("Экспорт прерван");}
    private static String hex(byte[] b){return ResearchBackup.hex(b);}
    private static String sha(InputStream input,long expectedSize)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long n=0;for(int k;(k=input.read(b))!=-1;){cancel();n+=k;if(n>expectedSize)throw new IOException("Источник вырос");d.update(b,0,k);}if(n!=expectedSize)throw new IOException("Неполный источник");return hex(d.digest());}
    private static final class Writer{
        final ZipOutputStream out;final File disk;final JSONArray entries=new JSONArray(),missing=new JSONArray();long bytes,nextDiskCheck;
        Writer(ZipOutputStream o,File destination){out=o;disk=destination.getAbsoluteFile().getParentFile();}
        void checkSpace()throws IOException{if(!DeviceBudget.hasSpace(disk,RESERVE,0))throw new IOException("Недостаточно места для полного ZIP; исходная история сохранена");}
        void add(String name,InputStream input)throws Exception{
            if(entries.length()>=MAX_ENTRIES)throw new IOException("Превышен безопасный предел ZIP: "+MAX_ENTRIES+" записей; исходная история сохранена");
            if(!name.matches("[A-Za-z0-9_./-]{1,240}")||name.contains(".."))throw new IOException("Недопустимый путь ZIP");
            MessageDigest d=MessageDigest.getInstance("SHA-256");out.putNextEntry(new ZipEntry(name));byte[] b=new byte[65536];long n=0;
            for(int k;(k=input.read(b))!=-1;){cancel();bytes+=k;n+=k;if(bytes>=nextDiskCheck){checkSpace();nextDiskCheck=bytes+4L*1024*1024;}d.update(b,0,k);out.write(b,0,k);}
            out.closeEntry();checkSpace();entries.put(new JSONObject().put("path",name).put("bytes",n).put("sha256",hex(d.digest())));
        }
        void excluded(String name)throws IOException{
            if(missing.length()>=MAX_ENTRIES)throw new IOException("Превышен предел списка исключений; исходная история сохранена");
            missing.put(name);
        }
        void text(String name,String s)throws Exception{try(InputStream in=new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8))){add(name,in);}}
        void file(String name,File f)throws Exception{
            if(!f.isFile())throw new IOException("Источник исчез: "+name);
            long size=f.length(),at=f.lastModified();try(InputStream in=new BufferedInputStream(new FileInputStream(f))){add(name,in);}
            if(f.length()!=size||f.lastModified()!=at)throw new IOException("Источник изменился во время экспорта: "+name);
            try(InputStream in=new FileInputStream(f)){if(!sha(in,size).equals(entries.getJSONObject(entries.length()-1).getString("sha256")))throw new IOException("Источник изменился: "+name);}
        }
    }
    /** SQLite PERSIST leaves a nonempty journal with a zeroed 28-byte header after commit.
     * Only accept a fully zeroed header under stopped-session maintenance. Any ambiguous
     * or active journal still blocks export. Never delete or recover the original journal here.
     * https://sqlite.org/lockingv3.html and https://sqlite.org/fileformat.html */
    static boolean unresolvedJournal(File f)throws IOException{
        if(!f.exists())return false;
        if(!f.isFile())return true;
        long size=f.length(),at=f.lastModified();
        if(size==0)return false;
        if(size<28)return true;
        try(InputStream in=new FileInputStream(f)){
            for(int i=0;i<28;i++)if(in.read()!=0)return true;
        }
        return !f.isFile()||f.length()!=size||f.lastModified()!=at;
    }
    public static String estimate(Context c){
        long bytes=0;int files=0;
        for(String[] db:DBS)for(String suffix:new String[]{"","-wal"}){
            File file=c.getDatabasePath(db[1]+suffix);if(file.isFile()){bytes+=file.length();files++;}
        }
        for(String[] pair:DIRS){
            File[] items=new File(c.getFilesDir(),pair[1]).listFiles();
            if(items!=null)for(File file:items)if(file.isFile()){bytes+=file.length();files++;}
        }
        long free=DeviceBudget.usableBytes(c.getCacheDir());
        return String.format(Locale.US,"Исходные файлы ≈ %.1f МиБ · свободно %.1f МиБ",bytes/1048576d,free/1048576d)
            +(free<RESERVE||bytes>(free-RESERVE)/2?"\nДля проверки нужны две копии ZIP. Может не хватить места.":"")
            +(files+16>=MAX_ENTRIES?"\nМного файлов. Проверьте лимит архива.":"");
    }
    private static JSONObject history(Context c)throws JSONException{
        JSONObject markets=new JSONObject();
        // Copy only numeric fields of the allowlisted active-market cursors.
        for(Market m:Market.activeDefaults()){
            JSONObject row=new JSONObject();
            try{
                String raw=c.getSharedPreferences("history-checkpoints-v1",Context.MODE_PRIVATE).getString("auto14:"+m.id,null);
                if(raw==null)row.put("status","MISSING");
                else{
                    JSONObject value=new JSONObject(raw);
                    for(String k:new String[]{"floor","end","cursor","stored","requests","cached","empty"})row.put(k,value.getLong(k));
                    row.put("status","PRESENT");
                }
            }catch(RuntimeException|JSONException ex){row.put("status","UNREADABLE");}
            markets.put(m.id,row);
        }
        return markets;
    }
    static JSONObject review(JSONObject q,String expected,long now)throws JSONException{
        JSONObject audit=q.optJSONObject("autoscalp_audit");
        String session=audit==null?"":audit.optString("session");
        boolean matched=!expected.isEmpty()&&expected.equals(session);
        boolean stopped="STOPPED_SNAPSHOT".equals(q.optString("status"))&&q.optBoolean("agent_lanes_quiesced");
        long captured=q.optLong("captured_ms",-1);
        String state=session.isEmpty()?"NO_SESSION":!expected.isEmpty()&&!matched?"SESSION_MISMATCH":
            !stopped?"INCOMPLETE":matched?"CURRENT_STOPPED":"LAST_SAVED_SESSION";
        JSONObject result=new JSONObject().put("schema","session-review-v1").put("minute_lab_version",com.enaclee.enaverse.core.MinuteLab.VERSION).put("session",session)
            .put("scope",state).put("verified_stop",stopped&&matched)
            .put("source_sha",q.optString("source_sha","UNKNOWN")).put("session_started_ms",q.optLong("session_started_ms",-1))
            .put("captured_ms",captured).put("age_at_export_ms",captured>0&&now>=captured?now-captured:JSONObject.NULL)
            .put("termination",q.optString("termination_reason","UNKNOWN")).put("policy",audit==null?"UNKNOWN":audit.optString("policy","UNKNOWN"))
            .put("metrics","Errors in basis points only for ready, matured forecasts. Bias = estimate - actual. Rolling windows overlap. Ready does not imply screen exposure.")
            .put("coverage","Sampled data, not a complete tick stream. Missing, invalid and pending outcomes do not count as wins or losses.");
        JSONArray rows=new JSONArray();JSONArray learning=audit==null?null:audit.optJSONArray("markets"),feed=q.optJSONArray("markets");
        int observed=0;
        for(Market m:Market.activeDefaults()){
            JSONObject row=new JSONObject().put("market",m.id).put("learning",JSONObject.NULL).put("feed",JSONObject.NULL);
            if(learning!=null)for(int i=0;i<learning.length();i++){
                JSONObject a=learning.getJSONObject(i);
                if(m.id.equals(a.optString("market"))){row.put("learning",a);if(a.optLong("samples")>0)observed++;break;}
            }
            if(feed!=null)for(int i=0;i<feed.length();i++){
                JSONObject source=feed.getJSONObject(i);if(!m.id.equals(source.optString("market")))continue;
                JSONObject f=new JSONObject();
                for(String key:new String[]{"depth_impact","flow_context","minute_lab","bars_60m","last_closed_bar_ms","m1_disputed_cached","accepted_trade_rows","duplicate_trade_rows","ambiguous_trade_drops","trade_window_uncertain","fresh_quote","history_archive_status","autoscalp_quality","last_quote_published_ms"})
                    if(source.has(key))f.put(key,source.get(key));
                row.put("feed",f);break;
            }
            rows.put(row);
        }
        return result.put("markets",rows).put("markets_with_samples",observed)
            .put("unresolved",audit==null?JSONObject.NULL:audit.opt("unresolved_count"))
            .put("archive_failures",audit==null?JSONObject.NULL:audit.opt("failed"));
    }
    static void build(Context c,File destination,String market,String snapshot)throws Exception{
        build(c,destination,market,snapshot,"");
    }
    private static String build(Context c,File destination,String market,String snapshot,String expectedSession)throws Exception{
        if(!com.enaclee.enaverse.core.Market.validId(market))throw new IOException("Некорректный рынок");
        try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destination)))){
            Writer w=new Writer(out,destination);w.checkSpace();
            w.text("00_README.txt","ENAVERSE — архив для анализа, не установочный пакет.\nВсе доступные рынки в локальных базах; выбранный рынок указан в снимке.\nSQLite базы и их WAL следует извлечь в одну папку; открывать копии, не оригиналы.\nОтсутствующие источники перечислены в manifest.json.\nНикаких ключей, настроек входа, личных заметок или внешней отправки.\nСначала откройте 01_snapshot/session-review.json. Сверьте scope и время остановки. market.txt относится к последнему показу экрана. В nonoverlap_60s сравниваются завершённые оценки, в rolling_60s окна перекрываются. Для каждого рынка learning содержит ошибки на 15, 30 и 60 с. В feed.minute_lab результаты моделирования по закрытым M1 и проверки следующих закрытий разделены. Пропуски исключены. Архив не подтверждает точность моделей.");
            w.text("01_snapshot/market.txt",snapshot==null?"Снимок отсутствует":snapshot);
            File quality=MarketQualityFile.path(c);if(quality.isFile())w.file("01_snapshot/market-quality-last.json",quality);else w.excluded("01_snapshot/market-quality-last.json");
            JSONObject q=new JSONObject();
            if(quality.isFile()&&quality.length()<=1024*1024)try{
                q=new JSONObject(new String(java.nio.file.Files.readAllBytes(quality.toPath()),StandardCharsets.UTF_8));
            }catch(JSONException invalid){w.excluded("Invalid quality JSON, original retained");}
            JSONObject report=review(q,expectedSession,System.currentTimeMillis());
            w.text("01_snapshot/session-review.json",report.toString(2));
            w.text("01_snapshot/app-health.json",AppHealth.report(c).toString(2));
            w.text("01_snapshot/history-progress.json",history(c).toString(2));
            Long allocatable=DeviceBudget.allocatableHint(c,w.disk);
            w.text("01_snapshot/build.json",new JSONObject().put("application_id",BuildConfig.APPLICATION_ID)
                .put("version_code",BuildConfig.VERSION_CODE).put("version_name",BuildConfig.VERSION_NAME)
                .put("variant",BuildConfig.BUILD_TYPE).put("source_sha",BuildConfig.SOURCE_SHA)
                .put("sdk",android.os.Build.VERSION.SDK_INT).put("policy",AutoScalp.POLICY)
                .put("archive_free_bytes",DeviceBudget.usableBytes(w.disk))
                .put("archive_reserve_bytes",RESERVE)
                .put("archive_allocatable_hint_bytes",allocatable==null?JSONObject.NULL:allocatable)
                .put("archive_storage_scope","Local ZIP staging volume. Only free bytes count. Allocatable may include reclaimable cache.").toString(2));
            for(String[] pair:DBS){File f=c.getDatabasePath(pair[1]),wal=new File(f.getPath()+"-wal");String name=pair[0]+"/"+pair[1];if(!f.isFile()){w.excluded(name);continue;}
                File rollback=new File(f.getPath()+"-journal");if(unresolvedJournal(rollback))throw new IOException("Журнал SQLite требует проверки: "+pair[1]+". Исходная база сохранена.");
                long dbSize=f.length(),dbAt=f.lastModified(),walSize=wal.exists()?wal.length():-1,walAt=wal.lastModified();
                w.file(name,f);if(walSize>0)w.file(name+"-wal",wal);
                if(f.length()!=dbSize||f.lastModified()!=dbAt||(wal.exists()?wal.length():-1)!=walSize||wal.lastModified()!=walAt||unresolvedJournal(rollback))throw new IOException("База изменилась: "+pair[1]);
            }
            w.text("01_snapshot/evaluation-index.json",EvaluationIndex.read(c).toString(2));
            for(String[] pair:DIRS){File dir=new File(c.getFilesDir(),pair[1]);File[] files=dir.listFiles();if(files==null){if(dir.exists())throw new IOException("Не удалось прочитать "+pair[1]);w.excluded(pair[1]);continue;}
                Arrays.sort(files,Comparator.comparing(File::getName));for(File f:files){String n=f.getName();if(!f.isFile()||!n.matches("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,170}\\.(end|enmkt|enc|protocol|result|cost|json|jsonl)")||n.contains("..")){w.excluded(pair[1]+"/"+n+" (не завершён или не поддерживается)");continue;}w.file(pair[0]+"/"+pair[1]+"/"+n,f);}
            }
            w.text("01_snapshot/evidence-contract.json",new JSONObject().put("schema","evidence-contract-v1")
                .put("target_policy",com.enaclee.enaverse.core.TargetQuotes.POLICY)
                .put("specialists_version",com.enaclee.enaverse.core.MinuteSpecialists.VERSION)
                .put("specialists_scope","Live non-overlapping 60 s research. Matched errors use the same origins as current and flat. Old checkpoints are retained separately.")
                .put("cohorts","Automatic series use forecast target markets. Series, observations and sealed reports are keyed by plan in actual-model-cohort.db.")
                .put("comparison_policy",com.enaclee.enaverse.core.MinuteContest.VERSION)
                .put("comparison_scope","Live ready non-overlap 60 s only, frozen at origin. No effect on chart. Summaries by market and price regime.")
                .put("missing_inputs","input_gap records the first failed condition for a sample, not the outcome of an earlier forecast.")
                .put("flow_context","Observed order flow, same-price L50 peaks and paired 3-minute returns. Descriptive only.")
                .put("pressure_interval_ms",5000).put("pressure_hot_target_segments",LivePressureArchive.CAP).put("cold_store","12_long_term/"+LongTermEvidence.NAME).put("cold_retention","No age deletion; free storage reserve; verified copy before removing hot source.").put("export_policy","Streaming full ZIP, disk-space guard, 4096 payload entries, 4 MiB manifest; no 512 MiB raw quota.").put("pressure_segment_bytes",LivePressureArchive.MAX_SEGMENT_BYTES).put("quality_hot_target_sessions",MarketQualityFile.CAP).put("memory_retention","Per market, no automatic count deletion").put("market_observations","Compressed SQLite, no age/count deletion; bounded queries").put("memory_bytes_per_market",AutoScalpMemory.MAX_BYTES).put("observations","Sampled and bounded, not full tick or order-book replay.").put("pending","Unresolved labels and failures are in market-quality-last.json; not scored as wins or losses.").put("chart","CPU draw and last sampled display state; not screenshot or GPU confirmation.").put("privacy","No credentials, personal notes or arbitrary private files.").toString(2));
            JSONObject manifest=new JSONObject().put("schema","enaverse-research-export-v1").put("source_sha",BuildConfig.SOURCE_SHA).put("created_utc_ms",System.currentTimeMillis()).put("market",market).put("scope","ALL_LOCAL_MARKETS_STOPPED_ANALYSIS").put("session_scope",report.getString("scope")).put("payload_bytes",w.bytes).put("entries",w.entries).put("missing_or_excluded",w.missing).put("personal_notes_included",false).put("limits","Raw archived evidence; individual research validation and capture completeness are not certified by ZIP checksum.");
            byte[] metadata=manifest.toString(2).getBytes(StandardCharsets.UTF_8);
            if(metadata.length>MAX_MANIFEST_BYTES)throw new IOException("Манифест ZIP превышает 4 МиБ; исходная история сохранена");
            cancel();w.checkSpace();
            out.putNextEntry(new ZipEntry("manifest.json"));out.write(metadata);out.closeEntry();w.checkSpace();
            int rows=report.getInt("markets_with_samples");
            return "Рынков с записями за сеанс — "+rows+" из "+Market.activeDefaults().size()
                +("CURRENT_STOPPED".equals(report.getString("scope"))?"":"\nПроверьте время и статус последнего сеанса в session-review.json.");
        }
    }
    /** Scoped-storage Downloads, pending until the existing byte-for-byte verification succeeds. */
    @android.annotation.TargetApi(29)
    public static String exportDownloads(Context c,String market,String snapshot)throws Exception{
        return exportDownloads(c,market,snapshot,"");
    }
    @android.annotation.TargetApi(29)
    public static String exportDownloads(Context c,String market,String snapshot,String session)throws Exception{
        if(android.os.Build.VERSION.SDK_INT<29)throw new IOException("Требуется выбор файла");
        String name="ENAVERSE-"+new java.text.SimpleDateFormat("yyyyMMdd-HHmmss-SSS",Locale.US).format(new Date())+".zip";
        android.content.ContentValues values=new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name);
        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"application/zip");
        values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS);
        values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,1);
        android.content.ContentResolver resolver=c.getContentResolver();
        Uri uri=resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
        if(uri==null)throw new IOException("Не удалось создать ZIP в загрузках");
        boolean published=false;
        try{
            String verified=export(c,uri,market,snapshot,session);
            values.clear();values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,values,null,null)!=1)throw new IOException("Не удалось опубликовать проверенный ZIP");
            published=true;return "Загрузки / "+name+"\n"+verified;
        }finally{if(!published)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}}
    }
    public static String export(Context c,Uri uri,String market,String snapshot)throws Exception{
        return export(c,uri,market,snapshot,"");
    }
    public static String export(Context c,Uri uri,String market,String snapshot,String session)throws Exception{
        if(!DeviceBudget.hasSpace(c.getCacheDir(),RESERVE,0))throw new IOException("Недостаточно места");
        File tmp=File.createTempFile("research-export-",".zip",c.getCacheDir());
        try{
            String coverage=build(c,tmp,market,snapshot,session);String expected;try(InputStream in=new FileInputStream(tmp)){expected=sha(in,tmp.length());}
            if(!DeviceBudget.hasSpace(tmp.getParentFile(),RESERVE,tmp.length()))throw new IOException("Недостаточно места для второй проверенной копии ZIP; исходная история сохранена");
            try(InputStream in=new FileInputStream(tmp);OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Не удалось открыть выбранный файл");byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;){cancel();out.write(b,0,n);}out.flush();}
            try(InputStream in=c.getContentResolver().openInputStream(uri)){if(in==null||!expected.equals(sha(in,tmp.length())))throw new IOException("Копия ZIP не совпадает с исходной");}
            return coverage+"\nФайл повторно прочитан и проверен.\nРазмер: "+tmp.length()+" байт\nSHA-256: "+expected+"\nПапки и отсутствующие данные описаны в manifest.json.";
        }finally{tmp.delete();}
    }
}
