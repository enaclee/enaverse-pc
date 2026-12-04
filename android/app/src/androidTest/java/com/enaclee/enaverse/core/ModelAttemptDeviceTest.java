package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.ModelAttemptJournal;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ModelAttemptDeviceTest {
    @Test public void firstStatusIsImmutableAndTransitionsPersist(){
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="attempt-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        long t=System.currentTimeMillis()/Market.MIN*Market.MIN,now=t+1000;
        ModelInputIdentity a=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now);
        ModelInputIdentity b=ModelInputIdentity.capture(Collections.emptyMap(),Collections.emptyMap(),now+1);
        try{
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                ModelAttemptJournal.Event e=new ModelAttemptJournal.Event("FORECAST",id,"QUOTE_UNAVAILABLE","forecast-legacy",now,t,now+1,70,30,null);
                j.append(Collections.singletonList(e),a);j.append(Collections.singletonList(e),b);
                j.append(Collections.singletonList(new ModelAttemptJournal.Event("FORECAST",id,"PUBLISHED","forecast-legacy",now,t,now+2,70,30,"a".repeat(64))),a);
            }
            try(ModelAttemptJournal j=new ModelAttemptJournal(c,name)){
                String r=j.report(id,now+10);assertTrue(r.contains("QUOTE_UNAVAILABLE: 1"));assertTrue(r.contains("PUBLISHED: 1"));assertTrue(r.contains(a.sha256));assertFalse(r.contains(b.sha256));
            }
        }finally{c.deleteDatabase(name);}
    }
}
