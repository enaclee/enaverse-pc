package com.enaclee.enaverse.data;
import com.enaclee.enaverse.core.SourcePatch;
import okhttp3.*;
import okio.BufferedSource;
import org.json.*;
import java.util.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.util.concurrent.TimeUnit;
/** Fixed public repo, pinned source snapshots. Writes only to a new proposal branch after explicit UI approval. */
public final class AssistantGitHub implements AutoCloseable {
    public static final String REPO="enaclee/enaverse-pc", BASE="android-v7-native-agents";
    private static final String ROOT="https://api.github.com/repos/"+REPO;
    private final OkHttpClient http=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).connectTimeout(15,TimeUnit.SECONDS).readTimeout(30,TimeUnit.SECONDS).callTimeout(60,TimeUnit.SECONDS).build();
    private volatile boolean closed;
    public static final class Catalog {public final String commit;public final List<String> paths;Catalog(String c,List<String> p){commit=c;paths=Collections.unmodifiableList(p);}}
    public static final class Source {public final String commit,path,blob,text;Source(String c,String p,String b,String t){commit=c;path=p;blob=b;text=t;}}
    private static String sha(String value){if(value==null||!value.matches("[0-9a-f]{40}"))throw new IllegalArgumentException("Invalid SHA");return value;}
    private JSONObject request(String method,String suffix,JSONObject payload,String token)throws Exception{
        if(closed||Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
        Request.Builder b=new Request.Builder().url(ROOT+suffix).header("Accept","application/vnd.github+json").header("X-GitHub-Api-Version","2022-11-28");
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(payload!=null)b.method(method,RequestBody.create(payload.toString(),MediaType.get("application/json")));else b.get();
        try(Response r=http.newCall(b.build()).execute()){if(!r.isSuccessful())throw new IOException("GitHub HTTP "+r.code());ResponseBody body=r.body();if(body==null)throw new IOException("Empty GitHub response");BufferedSource source=body.source();if(source.request(2097153))throw new IOException("GitHub response too large");return new JSONObject(source.readUtf8());}
    }
    private String head()throws Exception{return sha(request("GET","/git/ref/heads/"+BASE,null,null).getJSONObject("object").getString("sha"));}
    public Catalog catalog()throws Exception{return inventory(false);}
    public Catalog publicInventory()throws Exception{return inventory(true);}
    public static boolean readable(String path){
        if(path==null||path.length()>300||path.contains("..")||!path.matches("[A-Za-z0-9_./-]+"))return false;
        if(SourcePatch.allowed(path))return true;
        return (path.startsWith("android/")||path.startsWith(".github/workflows/")||!path.contains("/"))&&
            (path.endsWith(".md")||path.endsWith(".java")||path.endsWith(".cpp")||path.endsWith(".h")||path.endsWith(".gradle")||path.endsWith(".xml")||path.endsWith(".py")||path.endsWith(".sh")||path.endsWith(".yml")||path.endsWith(".yaml")||path.endsWith("/CMakeLists.txt"));
    }
    private Catalog inventory(boolean full)throws Exception{
        String commit=head();JSONObject tree=request("GET","/git/trees/"+commit+"?recursive=1",null,null);if(tree.optBoolean("truncated"))throw new IOException("Incomplete source inventory");
        JSONArray a=tree.getJSONArray("tree");List<String> paths=new ArrayList<>();for(int i=0;i<a.length();i++){JSONObject x=a.getJSONObject(i);String path=x.optString("path");if("blob".equals(x.optString("type"))&&"100644".equals(x.optString("mode"))&&(full?readable(path):SourcePatch.allowed(path))&&x.optInt("size",100001)<=100000)paths.add(path);}
        Collections.sort(paths);return new Catalog(commit,paths);
    }
    public Source read(Catalog catalog,String path)throws Exception{return readSource(catalog,path,false);}
    public Source readPublic(Catalog catalog,String path)throws Exception{return readSource(catalog,path,true);}
    private Source readSource(Catalog catalog,String path,boolean full)throws Exception{
        if(!(full?readable(path):SourcePatch.allowed(path))||!catalog.paths.contains(path))throw new SecurityException("Invalid source selection");
        JSONObject f=request("GET","/contents/"+path+"?ref="+sha(catalog.commit),null,null);if(!"file".equals(f.optString("type"))||!path.equals(f.optString("path"))||!"base64".equals(f.optString("encoding"))||f.optInt("size",100001)>100000)throw new IOException("Unsupported source file");
        byte[] bytes=Base64.getDecoder().decode(f.getString("content").replaceAll("\\s",""));if(bytes.length!=f.getInt("size")||bytes.length>100000)throw new IOException("File size mismatch");
        String blob=sha(f.getString("sha"));MessageDigest digest=MessageDigest.getInstance("SHA-1");digest.update(("blob "+bytes.length+"\0").getBytes(StandardCharsets.US_ASCII));byte[] hash=digest.digest(bytes);StringBuilder actual=new StringBuilder();for(byte v:hash)actual.append(String.format(Locale.US,"%02x",v&255));if(!blob.equals(actual.toString()))throw new SecurityException("Source checksum mismatch");
        String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        return new Source(catalog.commit,path,blob,text);
    }
    public JSONObject latestBuild()throws Exception{
        JSONObject data=request("GET","/actions/runs?branch="+BASE+"&per_page=5",null,null);JSONArray runs=data.getJSONArray("workflow_runs"),out=new JSONArray();
        for(int i=0;i<runs.length();i++){JSONObject r=runs.getJSONObject(i);out.put(new JSONObject().put("id",r.getLong("id")).put("number",r.getInt("run_number")).put("commit",r.optString("head_sha")).put("status",r.optString("status")).put("conclusion",r.opt("conclusion")==null?JSONObject.NULL:r.opt("conclusion")).put("created_at",r.optString("created_at")).put("url",r.optString("html_url")));}
        return new JSONObject().put("branch",BASE).put("runs",out);
    }
    public String publish(Source src,SourcePatch patch,String credential)throws Exception{
        if(credential==null||!credential.matches("github_pat_[A-Za-z0-9_]{20,300}"))throw new IllegalArgumentException("Fine-grained GitHub token required");
        if(!SourcePatch.allowed(src.path)||!head().equals(src.commit))throw new IllegalStateException("Source changed; refresh before publishing");
        if(patch.result.getBytes(StandardCharsets.UTF_8).length>100000)throw new IllegalArgumentException("Source too large");
        String branch="assistant-proposal-"+UUID.randomUUID().toString().replace("-","");
        request("POST","/git/refs",new JSONObject().put("ref","refs/heads/"+branch).put("sha",sha(src.commit)),credential);
        try{
            JSONObject content=new JSONObject().put("message","Assistant proposal: reviewed single-file edit").put("branch",branch).put("sha",sha(src.blob)).put("content",Base64.getEncoder().encodeToString(patch.result.getBytes(StandardCharsets.UTF_8)));
            request("PUT","/contents/"+src.path,content,credential);
            JSONObject pr=request("POST","/pulls",new JSONObject().put("title","Assistant proposal: "+src.path.substring(src.path.lastIndexOf('/')+1)).put("head",branch).put("base",BASE).put("body","User-reviewed single-file proposal. Base commit: "+src.commit+". CI and manual review required; no auto-merge.").put("draft",true),credential);
            long n=pr.getLong("number");if(n<=0)throw new IOException("Invalid PR result");return "https://github.com/"+REPO+"/pull/"+n;
        }catch(Exception e){throw new IOException("Proposal branch created: "+branch+"; PR not confirmed",e);}
    }
    @Override public void close(){closed=true;http.dispatcher().cancelAll();}
}
