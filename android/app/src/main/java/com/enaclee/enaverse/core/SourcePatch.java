package com.enaclee.enaverse.core;
import org.json.*;
/** Exact, reviewable replacement. A model cannot choose the destination or mutate files itself. */
public final class SourcePatch {
    public final String before,after,summary,result;
    private SourcePatch(String b,String a,String s,String r){before=b;after=a;summary=s;result=r;}
    public static boolean allowed(String path){
        if(path==null||path.length()>300||path.contains("..")||!path.matches("[A-Za-z0-9_./-]+"))return false;
        return (path.startsWith("android/app/src/main/java/")&&path.endsWith(".java"))
            ||(path.startsWith("android/app/src/main/cpp/")&&(path.endsWith(".cpp")||path.endsWith(".h")||path.endsWith("/CMakeLists.txt")))
            ||(path.startsWith("android/app/src/test/java/")&&path.endsWith(".java"))
            ||(path.startsWith("android/app/src/androidTest/java/")&&path.endsWith(".java"));
    }
    public static SourcePatch parse(String original,String output)throws JSONException{
        if(original==null||original.length()>100000||output==null||output.length()>24000)throw new IllegalArgumentException("Invalid patch size");
        String raw=output.trim();if(raw.startsWith("```json")&&raw.endsWith("```"))raw=raw.substring(7,raw.length()-3).trim();
        JSONObject p=new JSONObject(raw);if(p.length()!=3||!(p.opt("old") instanceof String)||!(p.opt("new") instanceof String)||!(p.opt("summary") instanceof String))throw new IllegalArgumentException("Patch format");
        String old=p.getString("old"),next=p.getString("new"),summary=p.getString("summary").trim();
        if(old.isEmpty()||next.trim().isEmpty()||old.equals(next)||summary.isEmpty()||summary.length()>800)throw new IllegalArgumentException("Empty or unchanged patch");
        int at=original.indexOf(old);if(at<0||original.indexOf(old,at+1)>=0)throw new IllegalArgumentException("Patch must match exactly once");
        String result=original.substring(0,at)+next+original.substring(at+old.length());if(result.length()>100000)throw new IllegalArgumentException("Patch too large");
        return new SourcePatch(old,next,summary,result);
    }
}
