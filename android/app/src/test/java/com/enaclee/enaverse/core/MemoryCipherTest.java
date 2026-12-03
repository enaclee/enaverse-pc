package com.enaclee.enaverse.core;
import com.enaclee.enaverse.data.MemoryCipher;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;
public class MemoryCipherTest {
    @Test public void authenticatedRoundtripAndTamperRejection()throws Exception{
        char[] pass="test-password-1234".toCharArray();byte[] payload="Приватный диалог 漢字".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream a=new ByteArrayOutputStream(),b=new ByteArrayOutputStream();
        MemoryCipher.encrypt(payload,pass,a);MemoryCipher.encrypt(payload,pass,b);
        assertFalse(Arrays.equals(a.toByteArray(),b.toByteArray()));
        assertArrayEquals(payload,MemoryCipher.decrypt(new ByteArrayInputStream(a.toByteArray()),pass));
        byte[] bad=a.toByteArray();bad[bad.length-1]^=1;
        try{MemoryCipher.decrypt(new ByteArrayInputStream(bad),pass);fail();}catch(IOException expected){}
        try{MemoryCipher.decrypt(new ByteArrayInputStream(a.toByteArray()),"wrong-password-1234".toCharArray());fail();}catch(IOException expected){}
        try{MemoryCipher.decrypt(new ByteArrayInputStream(Arrays.copyOf(a.toByteArray(),20)),pass);fail();}catch(IOException expected){}
        try{MemoryCipher.validatePassword("short".toCharArray());fail();}catch(IllegalArgumentException expected){}
    }
}
