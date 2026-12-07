package com.enaclee.enaverse.core;
import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.enaclee.enaverse.data.*;
import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.enaclee.enaverse.core.Market.MIN;
public class FrozenHoldoutDeviceTest{
    private ResearchDataset fixture(double mutation,int h){
        long start=1800000000000L;List<ResearchDataset.Row> rows=new ArrayList<>();
        for(int i=0;i<2400;i++){long t=start+i*MIN;double p=100+Math.sin(i*.15)+(i>=1900?mutation:0);rows.add(new ResearchDataset.Row(new Market.Bar(t,p,p,p,p,1),"WS_CONFIRMED",t+MIN,t+MIN,0));}
        return new ResearchDataset("linear:BTCUSDT",start,start+2400*MIN,start+2401*MIN,start+1400*MIN,start+1900*MIN,2,h,h,0,rows);
    }
    private DatasetArchive.Verified verified(ResearchDataset d)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();DatasetArchive.write(d,out);return DatasetArchive.read(new ByteArrayInputStream(out.toByteArray()));}
    @Test public void testPricesCannotAlterFitAndOverlappingTrialIsConsumed()throws Exception{
        ResearchDataset a=fixture(0,5),b=fixture(500,5);String h=TestStrings.repeat('a',64);
        JSONObject model=FrozenHoldout.freeze(a,h);
        assertEquals(model.toString(),FrozenHoldout.freeze(b,h).toString());
        JSONObject result=FrozenHoldout.evaluate(a,h,model);assertTrue(result.getInt("issued")>0);assertEquals(result.getInt("scheduled"),result.getJSONArray("slots").length());
        FrozenHoldout.verifyStoredMetrics(new JSONObject(result.toString()));
        model.put("selected_weight",99);try{FrozenHoldout.evaluate(a,h,model);fail();}catch(IllegalArgumentException expected){}
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="holdout-"+UUID.randomUUID()+".db";
        try{
            DatasetArchive.Verified v=verified(a);String first;
            try(HoldoutRegistry j=new HoldoutRegistry(c,name)){first=j.run(v);assertTrue(j.history().contains("SEALED_CHECKED"));}
            try(HoldoutRegistry j=new HoldoutRegistry(c,name)){
                assertTrue(j.run(v).contains("без пересчёта"));
                try{j.run(verified(fixture(500,3)));fail();}catch(IllegalStateException expected){assertTrue(expected.getMessage().contains("Пересекающийся"));}
                String payload;
                try(android.database.Cursor cursor=j.getReadableDatabase().rawQuery("SELECT result FROM trials",null)){assertTrue(cursor.moveToFirst());payload=cursor.getString(0);}
                JSONObject altered=new JSONObject(payload);
                altered.getJSONObject("metrics").getJSONObject("fixed_challenger").put("mae",123456);
                String tampered=altered.toString();
                StringBuilder hash=new StringBuilder();for(byte vbyte:java.security.MessageDigest.getInstance("SHA-256").digest(tampered.getBytes(java.nio.charset.StandardCharsets.UTF_8)))hash.append(String.format(Locale.ROOT,"%02x",vbyte&255));
                j.getWritableDatabase().execSQL("UPDATE trials SET result=?,result_sha=?",new Object[]{tampered,hash.toString()});
                assertTrue(j.history().contains("CORRUPT"));
                try{j.run(v);fail();}catch(IllegalArgumentException expected){assertTrue(expected.getMessage().contains("metrics mismatch"));}
                j.getWritableDatabase().execSQL("UPDATE trials SET result='{}'");
                assertTrue(j.history().contains("CORRUPT"));
                try{j.run(v);fail();}catch(IllegalStateException expected){assertTrue(expected.getMessage().contains("checksum"));}
            }
        }finally{c.deleteDatabase(name);}
    }
    @Test public void streamingRegistryRetainsReservationsBeyondFormerLimit()throws Exception{
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="holdout-growth-"+UUID.randomUUID()+".db";
        long start=1790000000000L/MIN*MIN;
        try(HoldoutRegistry j=new HoldoutRegistry(c,name)){
            android.database.sqlite.SQLiteDatabase db=j.getWritableDatabase();db.beginTransaction();
            try{
                for(int i=0;i<65;i++){
                    long a=start+i*2*MIN,b=a+MIN;
                    String manifest=new JSONObject().put("build",com.enaclee.enaverse.BuildConfig.SOURCE_SHA).put("fixed",new JSONObject().put("market","linear:BTCUSDT").put("dataset_sha",TestStrings.repeat('a',64)).put("test_start",a).put("test_end",b)).toString();
                    StringBuilder hash=new StringBuilder();for(byte v:java.security.MessageDigest.getInstance("SHA-256").digest(manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8)))hash.append(String.format(Locale.ROOT,"%02x",v&255));
                    db.execSQL("INSERT INTO trials(id,m,start,end,registered,manifest) VALUES(?,?,?,?,?,?)",new Object[]{hash.toString(),"linear:BTCUSDT",a,b,a,manifest});
                }
                db.setTransactionSuccessful();
            }finally{db.endTransaction();}
            db.execSQL("DROP INDEX trials_market_window");db.setVersion(1);
        }
        try(HoldoutRegistry j=new HoldoutRegistry(c,name)){
            assertEquals(2,j.getWritableDatabase().getVersion());
            assertTrue(j.history().contains("Записей 65"));assertTrue(j.history().contains("без итога 65"));
            try{j.requireUnused("linear:BTCUSDT",start,start+MIN);fail("Old reservation reusable");}catch(IllegalStateException expected){}
            DatasetArchive.Verified v=verified(fixture(0,5));j.run(v);assertTrue(j.run(v).contains("без пересчёта"));
            assertTrue(j.history().contains("Записей 66"));assertTrue(j.history().contains("проверено 1"));
        }finally{c.deleteDatabase(name);}
    }
}
