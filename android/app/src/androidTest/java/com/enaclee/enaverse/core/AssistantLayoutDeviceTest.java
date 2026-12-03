package com.enaclee.enaverse.core;
import android.app.Instrumentation;
import android.content.Intent;
import android.view.View;
import android.widget.LinearLayout;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.AssistantActivity;
import org.junit.Test;
import static org.junit.Assert.*;

/** UI-only state fixture. No OAuth token, no fake model response, no network inference. */
public class AssistantLayoutDeviceTest {
    @Test public void loginDisappearsAndTranscriptFillsSpace() throws Exception {
        Instrumentation inst=InstrumentationRegistry.getInstrumentation();
        Intent intent=new Intent(inst.getTargetContext(),AssistantActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("dark",true);
        AssistantActivity activity=(AssistantActivity)inst.startActivitySync(intent);
        try {
            View root=activity.findViewById(android.R.id.content);
            View login=root.findViewWithTag("assistant-login-panel");
            View chat=root.findViewWithTag("assistant-chat-panel");
            View transcript=root.findViewWithTag("assistant-transcript");
            View composer=root.findViewWithTag("assistant-composer");
            View send=root.findViewWithTag("assistant-send");
            assertNotNull(login);assertNotNull(chat);assertNotNull(transcript);assertNotNull(composer);assertNotNull(send);
            // Wait for the real local session-restore job on the fresh test installation.
            java.lang.reflect.Field restored=AssistantActivity.class.getDeclaredField("restored");
            restored.setAccessible(true);
            java.util.concurrent.atomic.AtomicBoolean ready=new java.util.concurrent.atomic.AtomicBoolean();
            long until=android.os.SystemClock.elapsedRealtime()+5000;
            while(!ready.get()&&android.os.SystemClock.elapsedRealtime()<until){
                inst.runOnMainSync(()->{try{ready.set(restored.getBoolean(activity));}catch(Exception e){throw new AssertionError(e);}});
                if(!ready.get())android.os.SystemClock.sleep(50);
            }
            assertTrue("session restore not finished",ready.get());
            inst.runOnMainSync(()->{
                assertEquals(View.VISIBLE,login.getVisibility());assertEquals(View.GONE,chat.getVisibility());
                try {
                    // Exercise layout state only; no auth/session state is created in AssistantOpenAI.
                    java.lang.reflect.Field connected=AssistantActivity.class.getDeclaredField("connected");connected.setAccessible(true);connected.setBoolean(activity,true);
                    java.lang.reflect.Method update=AssistantActivity.class.getDeclaredMethod("updateButtons");update.setAccessible(true);update.invoke(activity);
                }catch(Exception e){throw new AssertionError(e);}
                assertEquals(View.GONE,login.getVisibility());assertEquals(View.VISIBLE,chat.getVisibility());
                assertEquals(1f,((LinearLayout.LayoutParams)transcript.getLayoutParams()).weight,0f);
                assertFalse("send without an authorized model",send.isEnabled());
            });
            inst.waitForIdleSync();
            inst.runOnMainSync(()->{assertTrue("transcript height",transcript.getHeight()>composer.getHeight());assertTrue("composer after transcript",composer.getTop()>=transcript.getBottom());});
        } finally {inst.runOnMainSync(activity::finish);inst.waitForIdleSync();}
    }
}
