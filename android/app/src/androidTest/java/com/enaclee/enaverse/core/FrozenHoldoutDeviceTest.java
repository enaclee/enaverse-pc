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
        ResearchDataset a=fixture(0,5),b=fixture(500,5);String h="a".repeat(64);
        JSONObject model=FrozenHoldout.freeze(a,h);
        assertEquals(model.toString(),FrozenHoldout.freeze(b,h).toString());
        JSONObject result=FrozenHoldout.evaluate(a,h,model);assertTrue(result.getInt("issued")>0);assertEquals(result.getInt("scheduled"),result.getJSONArray("slots").length());
        model.put("selected_weight",99);try{FrozenHoldout.evaluate(a,h,model);fail();}catch(IllegalArgumentException expected){}
        Context c=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="holdout-"+UUID.randomUUID()+".db";
        try{
            DatasetArchive.Verified v=verified(a);String first;
            try(HoldoutRegistry j=new HoldoutRegistry(c,name)){first=j.run(v);assertTrue(j.history().contains("SEALED_CHECKED"));}
            try(HoldoutRegistry j=new HoldoutRegistry(c,name)){
                assertTrue(j.run(v).contains("без пересчёта"));
                try{j.run(verified(fixture(500,3)));fail();}catch(IllegalStateException expected){assertTrue(expected.getMessage().contains("Пересекающийся"));}
                j.getWritableDatabase().execSQL("UPDATE trials SET result='{}'");
                assertTrue(j.history().contains("CORRUPT"));
                try{j.run(v);fail();}catch(IllegalStateException expected){assertTrue(expected.getMessage().contains("checksum"));}
            }
        }finally{c.deleteDatabase(name);}
    }
}
