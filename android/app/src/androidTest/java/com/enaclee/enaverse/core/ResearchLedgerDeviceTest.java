package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;
import com.enaclee.enaverse.data.ResearchLedger;
import com.enaclee.enaverse.data.EvidenceBackup;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class ResearchLedgerDeviceTest {
    @Test public void evidenceBackupRoundtripAndRejectDamage()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String a="evidence-src-"+UUID.randomUUID()+".db",b="evidence-dst-"+UUID.randomUUID()+".db",id="linear:BTCUSDT";
        try(ResearchLedger src=new ResearchLedger(c,a);ResearchLedger dst=new ResearchLedger(c,b)){
            assertTrue(src.record(id,ResearchGraph.build(id,"spot:BTCUSDT",1000,null,null,null,Collections.emptyList()),1000));
            assertTrue(src.record(id,ResearchGraph.build(id,"linear:ETHUSDT",2000,null,null,null,Collections.emptyList()),2000));
            ByteArrayOutputStream out=new ByteArrayOutputStream();assertEquals(2,EvidenceBackup.exportTo(src.getWritableDatabase(),out));byte[] valid=out.toByteArray();
            try{EvidenceBackup.restoreFrom(dst.getWritableDatabase(),new ByteArrayInputStream(Arrays.copyOf(valid,valid.length-5)));fail("Truncated archive accepted");}catch(Exception expected){}
            assertEquals(0,dst.count(id));
            byte[] damaged=new String(valid,StandardCharsets.UTF_8).replace("CONFIGURED","CHANGED").getBytes(StandardCharsets.UTF_8);
            try{EvidenceBackup.restoreFrom(dst.getWritableDatabase(),new ByteArrayInputStream(damaged));fail("Damaged archive accepted");}catch(Exception expected){}
            assertEquals(0,dst.count(id));
            // A correctly rehashed but semantically inconsistent graph must also be rejected.
            String[] lines=new String(valid,StandardCharsets.UTF_8).split("\n");
            org.json.JSONArray row=new org.json.JSONArray(lines[1]);
            org.json.JSONArray graph=new org.json.JSONArray(row.getString(4));graph.getJSONObject(0).put("state","TAMPERED");row.put(4,graph.toString());
            String body=lines[0]+"\n"+row.toString()+"\n"+lines[2]+"\n";
            String digest=com.enaclee.enaverse.data.ResearchBackup.hex(java.security.MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));
            byte[] forged=(body+new org.json.JSONObject().put("rows",2).put("sha256",digest).toString()+"\n").getBytes(StandardCharsets.UTF_8);
            try{EvidenceBackup.restoreFrom(dst.getWritableDatabase(),new ByteArrayInputStream(forged));fail("Inconsistent signature accepted");}catch(org.json.JSONException expected){}
            assertEquals(0,dst.count(id));
            assertEquals(2,EvidenceBackup.restoreFrom(dst.getWritableDatabase(),new ByteArrayInputStream(valid)));
            assertEquals(src.report(id),dst.report(id));
            try{EvidenceBackup.restoreFrom(dst.getWritableDatabase(),new ByteArrayInputStream(valid));fail("Overwrite accepted");}catch(IOException expected){}
            assertEquals(2,dst.count(id));
            assertFalse(dst.record(id,ResearchGraph.build(id,"linear:ETHUSDT",3000,null,null,null,Collections.emptyList()),3000));
            assertTrue(dst.record(id,ResearchGraph.build(id,"spot:BTCUSDT",4000,null,null,null,Collections.emptyList()),4000));
        }finally{c.deleteDatabase(a);c.deleteDatabase(b);}
    }

    @Test public void archiveOnlyStateChangesAndPreserveTransitions()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="evidence-test-"+UUID.randomUUID()+".db";
        try{try(ResearchLedger l=new ResearchLedger(c,name)){
            assertTrue(l.record("A",ResearchGraph.build("A","B",1000,null,null,null,Collections.emptyList()),1000));
            assertFalse(l.record("A",ResearchGraph.build("A","B",2000,null,null,null,Collections.emptyList()),2000));
            assertTrue(l.record("A",ResearchGraph.build("A","C",3000,null,null,null,Collections.emptyList()),3000));
            assertTrue(l.record("A",ResearchGraph.build("A","B",4000,null,null,null,Collections.emptyList()),4000));
        }try(ResearchLedger l=new ResearchLedger(c,name)){assertEquals(3,l.count("A"));assertEquals(0,l.count("B"));assertTrue(l.report("A").contains("FIXED_PEER"));}}finally{c.deleteDatabase(name);}
    }
}
