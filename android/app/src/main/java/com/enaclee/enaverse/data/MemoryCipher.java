package com.enaclee.enaverse.data;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.io.*;
import java.security.*;
import java.util.Arrays;
/** Password-protected envelope. Fixed parameters bound KDF work. */
public final class MemoryCipher {
    public static final int MAX_PLAIN=16*1024*1024;
    private static final byte[] MAGIC={'E','N','A','M','E','M','0','1'};
    private static final int SALT=16,NONCE=12,TAG=16,HEADER=MAGIC.length+SALT+NONCE,ITERATIONS=600000;
    private MemoryCipher(){}
    public static void validatePassword(char[] password){
        if(password==null||password.length<12||password.length>256)throw new IllegalArgumentException("Пароль: от 12 до 256 символов");
    }
    private static Cipher cipher(int mode,char[] password,byte[] header)throws GeneralSecurityException{
        PBEKeySpec p=new PBEKeySpec(password,Arrays.copyOfRange(header,MAGIC.length,MAGIC.length+SALT),ITERATIONS,256);
        byte[] key=null;
        try{
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(p).getEncoded();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(TAG*8,Arrays.copyOfRange(header,MAGIC.length+SALT,HEADER)));
            c.updateAAD(header);return c;
        }finally{p.clearPassword();if(key!=null)Arrays.fill(key,(byte)0);}
    }
    public static void encrypt(byte[] plaintext,char[] password,OutputStream out)throws Exception{
        validatePassword(password);if(plaintext.length>MAX_PLAIN)throw new IOException("Архив превышает лимит 16 МиБ");
        byte[] header=new byte[HEADER],random=new byte[SALT+NONCE];
        new SecureRandom().nextBytes(random);System.arraycopy(MAGIC,0,header,0,MAGIC.length);System.arraycopy(random,0,header,MAGIC.length,random.length);
        byte[] encrypted=cipher(Cipher.ENCRYPT_MODE,password,header).doFinal(plaintext);
        try{out.write(header);out.write(encrypted);out.flush();}finally{Arrays.fill(encrypted,(byte)0);}
    }
    public static byte[] decrypt(InputStream in,char[] password)throws Exception{
        validatePassword(password);
        byte[] header=new byte[HEADER];DataInputStream d=new DataInputStream(in);d.readFully(header);
        if(!MessageDigest.isEqual(MAGIC,Arrays.copyOf(header,MAGIC.length)))throw new IOException("Неизвестный формат архива памяти");
        ByteArrayOutputStream buf=new ByteArrayOutputStream();byte[] chunk=new byte[65536];int n;
        while((n=d.read(chunk))!=-1){if(n==0)continue;if(n>MAX_PLAIN+TAG-buf.size())throw new IOException("Архив превышает лимит 16 МиБ");buf.write(chunk,0,n);}
        if(buf.size()<TAG)throw new IOException("Неполный архив памяти");
        byte[] encrypted=buf.toByteArray();
        try{return cipher(Cipher.DECRYPT_MODE,password,header).doFinal(encrypted);}
        catch(AEADBadTagException e){throw new IOException("Неверный пароль или повреждённый архив",e);}
        finally{Arrays.fill(encrypted,(byte)0);}
    }
}
