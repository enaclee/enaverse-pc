package com.enaclee.enaverse.core;
import java.util.*;
import org.json.*;
/** Only user-selected text from the active branch of a supported ChatGPT export. No tools, hidden content or attachments. */
public final class ChatExport {
    private ChatExport(){}
    public static final int MAX_CHATS=200,MAX_TEXT=32000;
    public static final class Entry{public final String title,text;public final boolean excerpt;Entry(String t,String b,boolean x){title=t;text=b;excerpt=x;}@Override public String toString(){return title+(excerpt?" (выдержка)":"");}}
    public static List<Entry> parse(String source)throws JSONException{
        if(source==null||source.length()>4000000)throw new JSONException("Export too large");
        Object value=new JSONTokener(source).nextValue();JSONArray list;
        if(value instanceof JSONArray)list=(JSONArray)value;else if(value instanceof JSONObject){JSONObject object=(JSONObject)value;list=object.optJSONArray("conversations");if(list==null)list=new JSONArray().put(object);}else throw new JSONException("Unsupported export");
        List<Entry> out=new ArrayList<>();
        for(int i=0;i<list.length()&&out.size()<MAX_CHATS;i++){JSONObject c=list.optJSONObject(i);if(c==null)continue;JSONObject mapping=c.optJSONObject("mapping");String node=c.optString("current_node","");if(mapping==null||node.isEmpty())continue;
            List<String> messages=new ArrayList<>();Set<String> visited=new HashSet<>();int chars=0;boolean excerpt=false;
            while(!node.isEmpty()&&visited.add(node)&&visited.size()<=10000){JSONObject n=mapping.optJSONObject(node);if(n==null)break;JSONObject msg=n.optJSONObject("message");if(msg!=null){JSONObject author=msg.optJSONObject("author"),content=msg.optJSONObject("content");String role=author==null?"":author.optString("role");JSONObject metadata=msg.optJSONObject("metadata");boolean hidden=metadata!=null&&(metadata.optBoolean("is_visually_hidden_from_conversation")||metadata.optBoolean("is_hidden"));String recipient=msg.optString("recipient","all");if(!hidden&&("all".equals(recipient)||recipient.isEmpty())&&("user".equals(role)||"assistant".equals(role))&&content!=null&&"text".equals(content.optString("content_type","text"))){JSONArray parts=content.optJSONArray("parts");StringBuilder b=new StringBuilder();if(parts!=null)for(int j=0;j<parts.length();j++){Object part=parts.opt(j);if(part instanceof String){String s=(String)part;int remaining=MAX_TEXT-b.length();if(remaining<=0){excerpt=true;break;}if(s.length()>remaining){b.append(s.substring(0,remaining));excerpt=true;break;}b.append(s);if(b.length()<MAX_TEXT)b.append('\n');}}
                    if(b.length()>0){String line=("user".equals(role)?"Пользователь: ":"Ассистент: ")+b.toString().trim()+"\n\n";if(chars+line.length()>MAX_TEXT){int remain=MAX_TEXT-chars;if(remain>100)messages.add(line.substring(Math.max(0,line.length()-remain)));excerpt=true;break;}messages.add(line);chars+=line.length();}}}node=n.isNull("parent")?"":n.optString("parent","");}
            if(!node.isEmpty())excerpt=true;Collections.reverse(messages);StringBuilder full=new StringBuilder();for(String s:messages)full.append(s);if(full.length()>0){String title=c.optString("title","Переписка "+(i+1));if(title.length()>160)title=title.substring(0,160);out.add(new Entry(title,full.toString(),excerpt));}
        }return Collections.unmodifiableList(out);
    }
}
