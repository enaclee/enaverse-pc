package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Model-specific documented effort values. Unknown account slugs keep server defaults. */
public final class ReasoningSettings {
    private ReasoningSettings(){}
    public static final String DEFAULT="auto";
    public static List<String> options(String model){
        List<String> out=new ArrayList<>();out.add(DEFAULT);
        if(Arrays.asList("gpt-6.2-astra","gpt-6.2-sol","gpt-6.1-terra","gpt-6-luna","gpt-6.1-sol","gpt-6-sol","gpt-6-astra","gpt-5.6","gpt-5.6-sol","gpt-5.6-terra","gpt-5.6-luna").contains(model)){
            if(Arrays.asList("gpt-6.1-terra","gpt-6-luna","gpt-6-sol","gpt-5.6","gpt-5.6-sol","gpt-5.6-terra","gpt-5.6-luna").contains(model))out.add("none");
            out.addAll(Arrays.asList("low","medium","high","xhigh","max"));
        }else if(Arrays.asList("gpt-5.5","gpt-5.5-2026-04-23","gpt-5.4").contains(model)){
            out.addAll(Arrays.asList("none","low","medium","high","xhigh"));
        }else if("gpt-5.4-pro".equals(model)){
            out.addAll(Arrays.asList("medium","high","xhigh"));
        }
        return Collections.unmodifiableList(out);
    }
    public static String normalize(String model,String requested){return options(model).contains(requested)?requested:DEFAULT;}
    public static String label(String effort){switch(effort){case "none":return "Без рассуждения";case "low":return "Низкое";case "medium":return "Среднее";case "high":return "Высокое";case "xhigh":return "Очень высокое";case "max":return "Максимальное";default:return "По умолчанию";}}
    public static void apply(JSONObject payload,String model,String effort)throws JSONException{
        if(!options(model).contains(effort))throw new IllegalArgumentException("Unsupported reasoning effort");
        if(!DEFAULT.equals(effort))payload.put("reasoning",new JSONObject().put("effort",effort));
    }
}
