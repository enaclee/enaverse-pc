package com.enaclee.enaverse.core;
import org.junit.Test;
import org.json.JSONObject;
import static org.junit.Assert.*;
public class SourcePatchTest {
 private String patch(String a,String b)throws Exception{return new JSONObject().put("old",a).put("new",b).put("summary","test").toString();}
 @Test public void exactReplacementAndPathRestrictions()throws Exception{
  assertEquals("a NEW c",SourcePatch.parse("a OLD c",patch("OLD","NEW")).result);
  assertTrue(SourcePatch.allowed("android/app/src/main/java/com/enaclee/enaverse/core/Engine.java"));
  assertFalse(SourcePatch.allowed(".github/workflows/windows.yml"));assertFalse(SourcePatch.allowed("android/app/src/main/java/../secret.java"));
  try{SourcePatch.parse("OLD OLD",patch("OLD","NEW"));fail();}catch(IllegalArgumentException expected){}
  try{SourcePatch.parse("x",patch("OLD","NEW"));fail();}catch(IllegalArgumentException expected){}
  try{SourcePatch.parse("OLD",patch("OLD",""));fail();}catch(IllegalArgumentException expected){}
 }
}
