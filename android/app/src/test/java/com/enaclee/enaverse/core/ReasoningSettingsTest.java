package com.enaclee.enaverse.core;
import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;
public class ReasoningSettingsTest {
 @Test public void actualPayloadAndDefault()throws Exception{
  JSONObject p=new JSONObject();ReasoningSettings.apply(p,"gpt-6.2-sol","high");assertEquals("high",p.getJSONObject("reasoning").getString("effort"));
  JSONObject d=new JSONObject();ReasoningSettings.apply(d,"unknown","auto");assertFalse(d.has("reasoning"));assertFalse(ReasoningSettings.options("gpt-6.2-sol").contains("none"));assertEquals("auto",ReasoningSettings.normalize("unknown","high"));
 }
 @Test public void familyCompatibility(){assertTrue(ReasoningSettings.options("gpt-6-sol").contains("none"));assertTrue(ReasoningSettings.options("gpt-5.6-sol").contains("max"));assertFalse(ReasoningSettings.options("gpt-5.5").contains("max"));assertFalse(ReasoningSettings.options("gpt-5.4-pro").contains("none"));}
 @Test(expected=IllegalArgumentException.class) public void rejectsUnsupported()throws Exception{ReasoningSettings.apply(new JSONObject(),"unknown","max");}
}
