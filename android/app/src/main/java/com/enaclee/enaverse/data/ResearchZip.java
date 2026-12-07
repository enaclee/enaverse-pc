package com.enaclee.enaverse.data;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import org.json.*;
import com.enaclee.enaverse.BuildConfig;
/** User-directed export of allowlisted research evidence only. No imports, credentials or deletion. */
public final class ResearchZip{
    private static final long RESERVE=128L*1024*1024;
    private static final int MAX_ENTRIES=4096, MAX_MANIFEST_BYTES=4*1024*1024;
    private static final String[][] DBS={{"02_market","enacore7.db"},{"02_market",MarketObservationArchive.NAME},{"03_forecasts","model-attempts.db"},{"03_forecasts",ScenarioEventJournal.NAME},{"03_forecasts","prospective-validation.db"},{"03_forecasts","actual-model-cohort.db"},{"04_research","research-evidence.db"},{"04_research","hypothesis-research.db"},{"04_research","holdout-registry.db"},{"04_research","model-lifecycle.db"},{"04_research","regime-observed.db"},{"12_long_term",LongTermEvidence.NAME}};
    private static final String[][] DIRS={{"05_datasets","research-datasets"},{"06_reports","walk-forward"},{"06_reports","multi-market-research"},{"06_reports","hypothesis-multi"},{"07_events","event-captures"},{"08_features",AutomaticFeatureArchive.DIR},{"09_live_pressure",LivePressureArchive.DIR},{"10_learning",AutoScalpMemory.DIR},{"11_quality",MarketQualityFile.DIR}};
    private ResearchZip(){}
    private static void cancel()throws IOException{if(Thread.currentThread().isInterrupted())throw new IOException("Экспорт прерван");}
    private static String hex(byte[] b){return ResearchBackup.hex(b);}
    private static String sha(InputStream input,long expectedSize)throws Exception{MessageDigest d=MessageDigest.getInstance("SHA-256");byte[] b=new byte[65536];long n=0;for(int k;(k=input.read(b))!=-1;){cancel();n+=k;if(n>expectedSize)throw new IOException("Источник вырос");d.update(b,0,k);}if(n!=expectedSize)throw new IOException("Неполный источник");return hex(d.digest());}
    private static final class Writer{
        final ZipOutputStream out;final File disk;final JSONArray entries=new JSONArray(),missing=new JSONArray();long bytes,nextDiskCheck;
        Writer(ZipOutputStream o,File destination){out=o;disk=destination.getAbsoluteFile().getParentFile();}
        void checkSpace()throws IOException{if(disk.getUsableSpace()<RESERVE)throw new IOException("Недостаточно места для полного ZIP; исходная история сохранена");}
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
    static void build(Context c,File destination,String market,String snapshot)throws Exception{
        if(!com.enaclee.enaverse.core.Market.validId(market))throw new IOException("Некорректный рынок");
        try(ZipOutputStream out=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(destination)))){
            Writer w=new Writer(out,destination);w.checkSpace();
            w.text("00_README.txt","ENAVERSE — архив для анализа, не установочный пакет.\nВсе доступные рынки в локальных базах; выбранный рынок указан в снимке.\nSQLite базы и их WAL следует извлечь в одну папку; открывать копии, не оригиналы.\nОтсутствующие источники перечислены в manifest.json.\nНикаких ключей, настроек входа, личных заметок или внешней отправки.\nНе подтверждает точность моделей.");
            w.text("01_snapshot/market.txt",snapshot==null?"Снимок отсутствует":snapshot);
            File quality=MarketQualityFile.path(c);if(quality.isFile())w.file("01_snapshot/market-quality-last.json",quality);else w.excluded("01_snapshot/market-quality-last.json");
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
            w.text("01_snapshot/evidence-contract.json",new JSONObject().put("schema","evidence-contract-v1").put("pressure_interval_ms",5000).put("pressure_hot_target_segments",LivePressureArchive.CAP).put("cold_store","12_long_term/"+LongTermEvidence.NAME).put("cold_retention","No age deletion; free storage reserve; verified copy before removing hot source.").put("export_policy","Streaming full ZIP, disk-space guard, 4096 payload entries, 4 MiB manifest; no 512 MiB raw quota.").put("pressure_segment_bytes",LivePressureArchive.MAX_SEGMENT_BYTES).put("quality_hot_target_sessions",MarketQualityFile.CAP).put("memory_retention","Per market, no automatic count deletion").put("market_observations","Compressed SQLite, no age/count deletion; bounded queries").put("memory_bytes_per_market",AutoScalpMemory.MAX_BYTES).put("observations","Sampled and bounded, not full tick or order-book replay.").put("pending","Unresolved labels and failures are in market-quality-last.json; not scored as wins or losses.").put("chart","CPU draw and last sampled display state; not screenshot or GPU confirmation.").put("privacy","No credentials, personal notes or arbitrary private files.").toString(2));
            JSONObject manifest=new JSONObject().put("schema","enaverse-research-export-v1").put("source_sha",BuildConfig.SOURCE_SHA).put("created_utc_ms",System.currentTimeMillis()).put("market",market).put("scope","ALL_LOCAL_MARKETS_STOPPED_ANALYSIS").put("entries",w.entries).put("missing_or_excluded",w.missing).put("personal_notes_included",false).put("limits","Raw archived evidence; individual research validation and capture completeness are not certified by ZIP checksum.");
            byte[] metadata=manifest.toString(2).getBytes(StandardCharsets.UTF_8);
            if(metadata.length>MAX_MANIFEST_BYTES)throw new IOException("Манифест ZIP превышает 4 МиБ; исходная история сохранена");
            cancel();w.checkSpace();
            out.putNextEntry(new ZipEntry("manifest.json"));out.write(metadata);out.closeEntry();w.checkSpace();
        }
    }
    /** Scoped-storage Downloads, pending until the existing byte-for-byte verification succeeds. */
    @android.annotation.TargetApi(29)
    public static String exportDownloads(Context c,String market,String snapshot)throws Exception{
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
            String verified=export(c,uri,market,snapshot);
            values.clear();values.put(android.provider.MediaStore.MediaColumns.IS_PENDING,0);
            if(resolver.update(uri,values,null,null)!=1)throw new IOException("Не удалось опубликовать проверенный ZIP");
            published=true;return "Загрузки / "+name+"\n"+verified;
        }finally{if(!published)try{resolver.delete(uri,null,null);}catch(RuntimeException ignored){}}
    }
    public static String export(Context c,Uri uri,String market,String snapshot)throws Exception{
        if(c.getCacheDir().getUsableSpace()<128L*1024*1024)throw new IOException("Недостаточно места");
        File tmp=File.createTempFile("research-export-",".zip",c.getCacheDir());
        try{
            build(c,tmp,market,snapshot);String expected;try(InputStream in=new FileInputStream(tmp)){expected=sha(in,tmp.length());}
            if(c.getCacheDir().getUsableSpace()-RESERVE<tmp.length())throw new IOException("Недостаточно места для второй проверенной копии ZIP; исходная история сохранена");
            try(InputStream in=new FileInputStream(tmp);OutputStream out=c.getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("Не удалось открыть выбранный файл");byte[] b=new byte[65536];for(int n;(n=in.read(b))!=-1;){cancel();out.write(b,0,n);}out.flush();}
            try(InputStream in=c.getContentResolver().openInputStream(uri)){if(in==null||!expected.equals(sha(in,tmp.length())))throw new IOException("Копия ZIP не совпадает с исходной");}
            return "Файл повторно прочитан и проверен.\nРазмер: "+tmp.length()+" байт\nSHA-256: "+expected+"\nПапки и отсутствующие данные описаны в manifest.json.";
        }finally{tmp.delete();}
    }
}
