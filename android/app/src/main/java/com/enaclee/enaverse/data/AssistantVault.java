package com.enaclee.enaverse.data;
import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
/** Only authentication records live here; AES-GCM with an Android Keystore non-exportable key. */
public final class AssistantVault {
    private static final String ALIAS="enaverse-assistant-oauth-v1";
    private final SharedPreferences preferences;
    public AssistantVault(Context c){preferences=c.getSharedPreferences("assistant-auth-v1",Context.MODE_PRIVATE);}
    public synchronized String host(){String id=preferences.getString("host",null);if(id==null){id="urn:uuid:"+UUID.randomUUID();if(!preferences.edit().putString("host",id).commit())throw new IllegalStateException("Host storage failed");}return id;}
    private SecretKey key()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        java.security.Key existing=ks.getKey(ALIAS,null);if(existing instanceof SecretKey)return (SecretKey)existing;
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());return kg.generateKey();
    }
    public synchronized JSONObject read()throws Exception{
        String raw=preferences.getString("record",null);if(raw==null)return null;
        byte[] all=Base64.getDecoder().decode(raw);if(all.length<29)throw new SecurityException("Invalid stored session");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,all,0,12));
        c.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new JSONObject(new String(c.doFinal(all,12,all.length-12),java.nio.charset.StandardCharsets.UTF_8));
    }
    public synchronized void write(JSONObject record)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());c.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] iv=c.getIV(), encrypted=c.doFinal(record.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));if(iv.length!=12)throw new SecurityException("Invalid IV");
        byte[] all=new byte[iv.length+encrypted.length];System.arraycopy(iv,0,all,0,iv.length);System.arraycopy(encrypted,0,all,iv.length,encrypted.length);
        if(!preferences.edit().putString("record",Base64.getEncoder().encodeToString(all)).commit())throw new IllegalStateException("Session storage failed");
    }
    public synchronized void clear(){if(!preferences.edit().remove("record").commit())throw new IllegalStateException("Session cleanup failed");}
}
