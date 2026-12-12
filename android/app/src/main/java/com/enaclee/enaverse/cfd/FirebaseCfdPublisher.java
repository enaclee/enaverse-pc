package com.enaclee.enaverse.cfd;

import android.os.SystemClock;
import okhttp3.*;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** Bounded, explicitly synthetic, foreground-only publisher. Separate account, no stored credentials. */
public final class FirebaseCfdPublisher implements AutoCloseable {
    static final int LIMIT=120;
    private static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
    private final OkHttpClient client=new OkHttpClient.Builder().connectTimeout(5,TimeUnit.SECONDS).callTimeout(5,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
    private final HttpUrl db;
    private final String key;
    private final long offset;
    private final AtomicBoolean stopped=new AtomicBoolean(),started=new AtomicBoolean();
    private volatile Thread worker;
    private volatile Call pending;
    public interface Report {void update(String message,boolean done);}
    public FirebaseCfdPublisher(String url,String key,long offset){
        if(!FirebaseCfdPanel.validUrl(url)||key==null||key.isEmpty())throw new IllegalArgumentException("Invalid Firebase settings");
        this.db=HttpUrl.get(url);this.key=key;this.offset=offset;
    }
    public void start(String email,String password,Report report){
        if(!started.compareAndSet(false,true))throw new IllegalStateException("Already started");
        worker=new Thread(()->run(email,password,report),"enaverse-firebase-test-writer");
        worker.setDaemon(true);worker.start();
    }
    private void check()throws InterruptedException{if(stopped.get()||Thread.currentThread().isInterrupted())throw new InterruptedException();}
    private JSONObject execute(Request request)throws Exception{
        check();Call c=client.newCall(request);pending=c;
        try{
            check();
            try(Response r=c.execute()){
                check();
                if(!r.isSuccessful())throw new IOException("HTTP "+r.code());
                if(r.body()==null)throw new IOException("Empty response");
                return new JSONObject(r.body().string());
            }
        }finally{pending=null;}
    }
    static JSONObject frame(long t,int i)throws org.json.JSONException{
        if(t<=0||i<0||i>=LIMIT)throw new IllegalArgumentException("Invalid test frame");
        double mid=2500+Math.sin(i*.22)*1.5+i*.008;
        double bid=Math.round((mid-.1)*100)/100.0;
        double ask=Math.round((mid+.1)*100)/100.0;
        return new JSONObject().put("schema",1).put("symbol","XAUUSD.s").put("source","synthetic")
            .put("seq",t).put("eventMs",t).put("publishedMs",new JSONObject().put(".sv","timestamp"))
            .put("bid",bid).put("ask",ask);
    }
    private void run(String email,String password,Report report){
        int sent=0;
        try{
            HttpUrl login=HttpUrl.get("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword").newBuilder().addQueryParameter("key",key).build();
            JSONObject credentials=new JSONObject().put("email",email).put("password",password).put("returnSecureToken",true);
            JSONObject auth=execute(new Request.Builder().url(login).post(RequestBody.create(credentials.toString(),JSON)).build());
            String token=auth.getString("idToken");
            if(token.isEmpty())throw new IOException("Empty token");
            HttpUrl target=db.newBuilder().addPathSegments("cfd_test/v1/latest.json").addQueryParameter("auth",token).build();
            long previous=0;
            for(int i=0;i<LIMIT;i++){
                check();long startedAt=SystemClock.elapsedRealtime();
                long now=System.currentTimeMillis()+offset;
                if(now<=previous)throw new IOException("Clock moved backwards");
                JSONObject f=frame(now,i);
                JSONObject ack=execute(new Request.Builder().url(target).put(RequestBody.create(f.toString(),JSON)).build());
                if(ack.optLong("seq",-1)!=now||!"synthetic".equals(ack.optString("source")))throw new IOException("Invalid acknowledgment");
                previous=now;sent++;
                report.update("Firebase подтвердил "+sent+" / "+LIMIT+" · тестовые данные",false);
                if(i+1<LIMIT)Thread.sleep(Math.max(100,1000-(SystemClock.elapsedRealtime()-startedAt)));
            }
            report.update("Отправлено и подтверждено "+sent+" / "+LIMIT+". Сравни со счётчиком приёмника.",true);
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(Exception e){if(!stopped.get()){String reason=e instanceof IOException&&e.getMessage()!=null&&e.getMessage().matches("HTTP [0-9]{3}")?e.getMessage():"ошибка сети, времени или ответа";report.update("Тест остановлен: "+reason+" · подтверждено "+sent, true);}}
        finally{client.dispatcher().executorService().shutdown();client.connectionPool().evictAll();}
    }
    @Override public void close(){stopped.set(true);Call c=pending;if(c!=null)c.cancel();Thread t=worker;if(t!=null)t.interrupt();}
}
