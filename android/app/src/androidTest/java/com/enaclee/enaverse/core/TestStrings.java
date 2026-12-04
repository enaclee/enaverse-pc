package com.enaclee.enaverse.core;
import java.util.Arrays;
/** Java-8-compatible test fixture helper; keeps API-26 instrumentation free of String.repeat(). */
public final class TestStrings {
    private TestStrings(){}
    public static String repeat(char value,int count){
        if(count<0)throw new IllegalArgumentException("count");
        char[] chars=new char[count];Arrays.fill(chars,value);return new String(chars);
    }
}
