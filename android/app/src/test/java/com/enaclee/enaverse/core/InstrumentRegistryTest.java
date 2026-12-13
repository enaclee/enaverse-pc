package com.enaclee.enaverse.core;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class InstrumentRegistryTest {
    private static final long T=1800000000000L,E=10000;
    private JSONObject row(String symbol,String status,boolean linear)throws Exception{
        JSONObject x=new JSONObject().put("symbol",symbol).put("baseCoin","XAUT").put("quoteCoin","USDT").put("status",status).put("priceFilter",new JSONObject().put("tickSize","0.0100")).put("lotSizeFilter",linear?new JSONObject().put("qtyStep","0.001"):new JSONObject().put("basePrecision","0.000001").put("quotePrecision","0.01"));
        if(linear)x.put("settleCoin","USDT").put("contractType","LinearFutures").put("launchTime",Long.toString(T-1000)).put("deliveryTime",Long.toString(T+86400000)).put("fundingInterval",0);return x;
    }
    private JSONObject result(String category,JSONObject... rows)throws Exception{JSONArray a=new JSONArray();for(JSONObject x:rows)a.put(x);return new JSONObject().put("category",category).put("list",a);}
    @Test public void exactIdentityAndDecimalPrecision()throws Exception{
        InstrumentRegistry.Spec s=InstrumentRegistry.parseExact("spot","XAUTUSDT",result("spot",row("PAXGUSDT","Trading",false),row("XAUTUSDT","Trading",false)),T,E);
        assertEquals("spot:XAUTUSDT",s.id());assertEquals("0.0100",s.tick);assertEquals("0.000001",s.quantityStep);assertNull(s.settle);
        assertNull(InstrumentRegistry.parseExact("spot","XAUUSDT",result("spot"),T,E));
        try{InstrumentRegistry.parseExact("linear","XAUTUSDT",result("spot",row("XAUTUSDT","Trading",false)),T,E);fail();}catch(IllegalArgumentException expected){}
        try{InstrumentRegistry.parseExact("spot","XAUTUSDT",result("spot",row("XAUTUSDT","Trading",false),row("XAUTUSDT","Trading",false)),T,E);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void absentOrFailedResponseRetainsLastKnownState()throws Exception{
        InstrumentRegistry r=new InstrumentRegistry();assertFalse(r.view().blocksResearch(T));assertTrue(r.view().json(T,E).isNull("spec"));
        InstrumentRegistry.Spec s=InstrumentRegistry.parseExact("linear","XAUTUSDT",result("linear",row("XAUTUSDT","Trading",true)),T,E);
        r.update(s,InstrumentRegistry.Fetch.FOUND,T);assertTrue(r.view().confirmed(T,E));assertTrue(r.view().json(T,E).getJSONObject("spec").getBoolean("fresh"));assertFalse(r.view().blocksResearch(T));
        r.update(null,InstrumentRegistry.Fetch.NOT_RETURNED,T+1);assertSame(s,r.view().spec);assertFalse(r.view().confirmed(T+1,E+1));assertFalse(r.view().json(T+1,E+1).getJSONObject("spec").getBoolean("fresh"));
        r.update(null,InstrumentRegistry.Fetch.ERROR,T+2);assertFalse(r.view().blocksResearch(T+2));assertTrue(r.view().blocksResearch(s.delivery));
        InstrumentRegistry.Spec closed=InstrumentRegistry.parseExact("linear","XAUTUSDT",result("linear",row("XAUTUSDT","Delivering",true)),T+3,E+3);
        r.update(closed,InstrumentRegistry.Fetch.FOUND,T+3);r.update(null,InstrumentRegistry.Fetch.ERROR,T+4);assertTrue(r.view().blocksResearch(T+4));r.update(s,InstrumentRegistry.Fetch.FOUND,T);assertSame(closed,r.view().spec);
        assertFalse(s.fresh(T+1,E+InstrumentRegistry.TTL_MS+1));
    }
    @Test public void malformedPrecisionNotInvented()throws Exception{
        JSONObject x=row("XAUTUSDT","Trading",false);x.getJSONObject("priceFilter").put("tickSize","0");
        try{InstrumentRegistry.parseExact("spot","XAUTUSDT",result("spot",x),T,E);fail();}catch(IllegalArgumentException expected){}
    }
}
