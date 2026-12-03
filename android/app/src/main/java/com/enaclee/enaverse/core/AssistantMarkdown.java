package com.enaclee.enaverse.core;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import java.util.regex.*;
/** Small native formatter. No HTML execution, links or web views. */
public final class AssistantMarkdown {
    private static final Pattern TOKEN=Pattern.compile("(?s)```[^\\n]*\\n(.*?)```|\\*\\*([^*\\n]+)\\*\\*|`([^`\\n]+)`");
    private AssistantMarkdown(){}
    public static CharSequence render(String source){
        SpannableStringBuilder out=new SpannableStringBuilder();Matcher m=TOKEN.matcher(source);int last=0;
        while(m.find()){out.append(source.substring(last,m.start()));int start=out.length();String value=m.group(1)!=null?m.group(1):m.group(2)!=null?m.group(2):m.group(3);out.append(value);
            if(out.length()>start)out.setSpan(m.group(2)!=null?new StyleSpan(Typeface.BOLD):new TypefaceSpan("monospace"),start,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);last=m.end();}
        out.append(source.substring(last));return out;
    }
}
