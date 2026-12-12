package com.enaclee.enaverse.cfd;

import android.app.Activity;
import android.content.*;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.net.Socket;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class Mt5DeviceTest {
    @Test public void realAndroidSocketAcceptsOnlyMatchingSourceAndExpiresQuote() throws Exception {
        Mt5Protocol.Clock clock=SystemClock::elapsedRealtime;
        Mt5Bridge receiver=new Mt5Bridge("Fixture-Demo",true,clock);
        try {
            Mt5Bridge.Snapshot current, expired;
            receiver.start();await(()->receiver.snapshot().port>0);
            try(Socket s=new Socket("127.0.0.1",receiver.snapshot().port)) {
                s.setSoTimeout(2500);
                Mt5Protocol.writeLine(s.getOutputStream(),"ENA1\t"+receiver.pairingToken()+"\tFixture-Demo\tXAUUSD.s\tDEMO\tLIVE_TERMINAL\t2");
                assertEquals("P\t1",Mt5Protocol.readLine(s.getInputStream(),clock));
                Mt5Protocol.writeLine(s.getOutputStream(),"Q\t1\t1700000000000\t2000.10\t2000.30\t0");
                await(()->receiver.snapshot().accepted==1);assertTrue(receiver.snapshot().fresh);
                current=receiver.snapshot();
                assertEquals(.2,receiver.snapshot().quote.ask-receiver.snapshot().quote.bid,.00001);
                assertEquals("P\t2",Mt5Protocol.readLine(s.getInputStream(),clock));
                Mt5Protocol.writeLine(s.getOutputStream(),"Q\t2\t1700000000000\t2000.10\t2000.30\t4000");
                await(()->receiver.snapshot().duplicates==1);assertFalse(receiver.snapshot().fresh);
                expired=receiver.snapshot();
                assertEquals(1,receiver.snapshot().points.size());
            }
            await(()->!receiver.snapshot().connected);
            assertQuotePaint(current,true);
            assertQuotePaint(expired,false);
            // Same instrument on a different broker is NOT an equivalent source.
            try(Socket s=new Socket("127.0.0.1",receiver.snapshot().port)) {
                s.setSoTimeout(2500);
                Mt5Protocol.writeLine(s.getOutputStream(),"ENA1\t"+receiver.pairingToken()+"\tOther-Demo\tXAUUSD.s\tDEMO\tLIVE_TERMINAL\t2");
                assertEquals(-1,s.getInputStream().read());
            }
            assertEquals(1,receiver.snapshot().accepted);
            try(Socket s=new Socket("127.0.0.1",receiver.snapshot().port)) {
                s.setSoTimeout(2500);
                Mt5Protocol.writeLine(s.getOutputStream(),"ENA1\t"+receiver.pairingToken()+"\tFixture-Demo\tXAUUSD.s\tDEMO\tLIVE_TERMINAL\t2");
                assertEquals("P\t1",Mt5Protocol.readLine(s.getInputStream(),clock));
                assertFalse(receiver.snapshot().fresh);
                Mt5Protocol.writeLine(s.getOutputStream(),"Q\t1\t1700000005000\t2001.10\t2001.30\t0");
                await(()->receiver.snapshot().accepted==2);
                assertTrue(receiver.snapshot().fresh);
                receiver.close();
                assertFalse(receiver.snapshot().fresh);
            }
        }finally{receiver.close();assertTrue(receiver.awaitStopped(3000));}
    }
    @Test public void eligibleScenarioPaintsAndDisappearsOnStaleData() {
        CfdStudy study=new CfdStudy();
        java.util.List<CfdQuote> points=new java.util.ArrayList<>();
        double price=2000;
        for(int t=0;t<=315;t++){
            if(t>0){int i=(t-1)/15;price+=(i==20?10:i%2==0?2:1)/15.;}
            CfdQuote q=new CfdQuote(1700000000000L+t*1000L,price-.1,price+.1,t*1000L,0);
            study.observe(q);points.add(q);
        }
        for(boolean fresh:new boolean[]{true,false}){
            long now=fresh?315000:318000;
            Mt5Bridge.Snapshot s=new Mt5Bridge.Snapshot(true,true,12345,2,"",points.get(315),
                    fresh,study.view(fresh,now),316,0,20,now,points);
            assertEquals(fresh,s.study.visible);
            assertQuotePaint(s,fresh);
        }
    }
    @Test public void setupScreenShowsRuntimeStateAndNoUnverifiedForecast() throws Exception {
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();
        Context context=instrumentation.getTargetContext();
        Activity activity=instrumentation.startActivitySync(new Intent(context,Mt5Activity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(()->{
                View root=activity.getWindow().getDecorView();
                assertTrue(contains(root,"Модуль MT5"));
                assertTrue(contains(root,"AutoScalp CFD · ждём свежую котировку"));
                assertTrue(contains(root,"Bid — · Ask —"));
                Bitmap image=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
                root.draw(new Canvas(image));File dir=new File(context.getFilesDir(),"workspace-screens");assertTrue(dir.isDirectory()||dir.mkdirs());
                try(OutputStream out=new FileOutputStream(new File(dir,"mt5-setup.png"))){assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));}
                catch(IOException e){throw new AssertionError(e);}finally{image.recycle();}
            });
        }finally{instrumentation.runOnMainSync(activity::finish);}
    }
    @Test public void previewIncludesSignedArmHostAndPortableSender() throws Exception {
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();
        if(!c.getPackageName().equals("com.enaclee.enaverse.studio"))return;
        assertTrue(Mt5Runtime.packaged(c));
        assertEquals(32,Mt5Runtime.read(c,"setup.digest",32).length);
        assertTrue(Mt5Runtime.read(c,"EnaverseQuotes.ex5",262144).length>100);
        File file=Mt5Runtime.unpack(c);
        try(java.util.zip.ZipFile host=new java.util.zip.ZipFile(file)){
            assertNotNull(host.getEntry("assets/rootfs.tzst"));
            assertNotNull(host.getEntry("assets/box64/box64-0.4.4.tzst"));
            assertNotNull(host.getEntry("lib/arm64-v8a/libwinlator.so"));
            assertNotNull(host.getEntry("assets/Winlator-LICENSE.txt"));
            assertNull(host.getEntry("assets/mt5setup.exe"));
            assertEquals("content",Mt5Runtime.installer(c,file).getData().getScheme());
        } finally { assertTrue(file.delete()); }
        assertNotEquals(Mt5Runtime.State.READY,Mt5Runtime.state(c));
        try {Mt5Runtime.open(c,null);fail("No trusted host installed");} catch(IOException expected) { }
    }
    @Test public void senderAssetIsPresentWithoutTradingOrCredentials() throws Exception {
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getTargetContext().getAssets().open("mt5/EnaverseQuotes.mq5");ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] data=new byte[2048];for(int n;(n=in.read(data))!=-1;)out.write(data,0,n);String text=out.toString("UTF-8");
            assertTrue(text.contains("@TOKEN@"));assertTrue(text.contains("@SERVER@"));assertTrue(text.contains("SocketConnect(connection,\"127.0.0.1\""));
            assertFalse(text.contains("OrderSend("));assertFalse(text.contains("#import"));assertFalse(text.contains("ACCOUNT_LOGIN"));
        }
    }
    private static boolean contains(View v,String text) {
        if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return true;
        if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(contains(((ViewGroup)v).getChildAt(i),text))return true;return false;
    }
    private static void assertQuotePaint(Mt5Bridge.Snapshot snapshot,boolean fresh) {
        android.app.Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        inst.runOnMainSync(()->{
            com.enaclee.enaverse.ui.CfdChart chart=new com.enaclee.enaverse.ui.CfdChart(inst.getTargetContext(),true);
            chart.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY));
            chart.layout(0,0,720,480);chart.update(snapshot);
            Bitmap bitmap=Bitmap.createBitmap(720,480,Bitmap.Config.ARGB_8888);
            try {
                chart.draw(new Canvas(bitmap));int n=0;
                int buy=com.enaclee.enaverse.ui.DesignSystem.buy(true),sell=com.enaclee.enaverse.ui.DesignSystem.sell(true);
                int[] pixels=new int[720*480];bitmap.getPixels(pixels,0,720,0,0,720,480);
                int projections=0,accent=com.enaclee.enaverse.ui.DesignSystem.accent(true);
                for(int c:pixels){if(c==buy||c==sell)n++;if(c==accent)projections++;}
                assertEquals("Only an eligible scenario may use the forecast colour",snapshot.study.visible,projections>0);
                if(fresh)assertTrue("Observed bid/ask must paint",n>0);else assertEquals("Stale quote must lose live colours",0,n);
            }finally{bitmap.recycle();}
        });
    }
    private static void await(java.util.function.BooleanSupplier condition) throws Exception {
        long end=SystemClock.elapsedRealtime()+3000;while(!condition.getAsBoolean()&&SystemClock.elapsedRealtime()<end)Thread.sleep(10);assertTrue(condition.getAsBoolean());
    }
}
