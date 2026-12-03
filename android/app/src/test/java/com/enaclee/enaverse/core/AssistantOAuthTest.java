package com.enaclee.enaverse.core;
import com.enaclee.enaverse.data.AssistantOAuthProtocol;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
public class AssistantOAuthTest{
    private static String b(byte[] data){return Base64.getUrlEncoder().withoutPadding().encodeToString(data);}
    private static String b(String data){return b(data.getBytes(StandardCharsets.UTF_8));}
    @Test public void pkceAndScope()throws Exception{assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",AssistantOAuthProtocol.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));assertTrue(AssistantOAuthProtocol.planScope(AssistantOAuthProtocol.SCOPE));assertFalse(AssistantOAuthProtocol.planScope("openid profile chatgpt.tokens.use.direct"));}
    @Test public void signedIdentityAndNonce()throws Exception{
        KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA");gen.initialize(2048);KeyPair pair=gen.generateKeyPair();RSAPublicKey pub=(RSAPublicKey)pair.getPublic();long now=10000;
        JSONObject key=new JSONObject().put("kty","RSA").put("kid","fixture").put("alg","RS256").put("n",b(pub.getModulus().toByteArray())).put("e",b(pub.getPublicExponent().toByteArray()));JSONObject keys=new JSONObject().put("keys",new JSONArray().put(key));
        String claims=new JSONObject().put("iss",AssistantOAuthProtocol.ISSUER).put("aud","oaiapp_test").put("sub","test").put("nonce","nonce").put("iat",now-1).put("exp",now+60).toString();
        String unsigned=b("{\"alg\":\"RS256\",\"kid\":\"fixture\"}")+"."+b(claims);Signature signature=Signature.getInstance("SHA256withRSA");signature.initSign(pair.getPrivate());signature.update(unsigned.getBytes(StandardCharsets.US_ASCII));String token=unsigned+"."+b(signature.sign());
        assertEquals("test",AssistantOAuthProtocol.verify(token,keys,"oaiapp_test","nonce",now).getString("sub"));
        try{AssistantOAuthProtocol.verify(token,keys,"oaiapp_test","wrong",now);fail();}catch(SecurityException expected){}
        try{AssistantOAuthProtocol.verify(token,keys,"other","nonce",now);fail();}catch(SecurityException expected){}
        try{AssistantOAuthProtocol.verify(token,keys,"oaiapp_test","nonce",now+100);fail();}catch(SecurityException expected){}
    }
    @Test public void streamMustComplete()throws Exception{AssistantOAuthProtocol.Stream s=new AssistantOAuthProtocol.Stream();s.event("{\"type\":\"response.output_text.delta\",\"delta\":\"ok\"}");try{s.result();fail();}catch(IllegalStateException expected){}s.event("{\"type\":\"response.completed\"}");assertEquals("ok",s.result());}
}
