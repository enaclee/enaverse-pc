package com.enaclee.enaverse.data;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.RSAPublicKeySpec;
import java.util.*;
import org.json.*;
/** Pure protocol validation, testable without account credentials or Android. */
public final class AssistantOAuthProtocol {
    public static final String ISSUER="https://auth.openai.com", SCOPE="openid profile email offline_access resource.invoke chatgpt.tokens.use.direct";
    private static final SecureRandom RNG=new SecureRandom();
    private AssistantOAuthProtocol(){}
    public static String random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    public static String challenge(String verifier)throws Exception{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));}
    public static boolean equal(String a,String b){return a!=null&&b!=null&&MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
    public static boolean planScope(String scopes){List<String> all=Arrays.asList(scopes.trim().split("\\s+"));return all.contains("chatgpt.tokens.use.direct")&&all.contains("resource.invoke");}
    private static JSONObject decode(String p)throws Exception{return new JSONObject(new String(Base64.getUrlDecoder().decode(p),StandardCharsets.UTF_8));}
    public static JSONObject verify(String token,JSONObject jwks,String client,String nonce,long nowSeconds)throws Exception{
        if(token==null||token.length()>65536)throw new SecurityException("Invalid ID token");String[] parts=token.split("\\.",-1);if(parts.length!=3)throw new SecurityException("Invalid ID token");
        JSONObject header=decode(parts[0]),claims=decode(parts[1]);String kid=header.optString("kid","");
        if(!"RS256".equals(header.optString("alg"))||kid.isEmpty())throw new SecurityException("Invalid signature algorithm");
        JSONArray keys=jwks.getJSONArray("keys");JSONObject selected=null;
        for(int i=0;i<keys.length();i++){JSONObject k=keys.getJSONObject(i);if(kid.equals(k.optString("kid"))){if(selected!=null)throw new SecurityException("Ambiguous key");selected=k;}}
        if(selected==null||!"RSA".equals(selected.optString("kty"))||!"RS256".equals(selected.optString("alg","RS256"))||!"sig".equals(selected.optString("use","sig")))throw new SecurityException("Invalid signing key");
        if(selected.has("key_ops")){JSONArray ops=selected.getJSONArray("key_ops");boolean allowed=false;for(int i=0;i<ops.length();i++)allowed|="verify".equals(ops.optString(i));if(!allowed)throw new SecurityException("Key use");}
        BigInteger n=new BigInteger(1,Base64.getUrlDecoder().decode(selected.getString("n"))), e=new BigInteger(1,Base64.getUrlDecoder().decode(selected.getString("e")));
        if(n.bitLength()<2048||n.bitLength()>8192)throw new SecurityException("Invalid RSA size");
        Signature sig=Signature.getInstance("SHA256withRSA");sig.initVerify(KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n,e)));sig.update((parts[0]+"."+parts[1]).getBytes(StandardCharsets.US_ASCII));if(!sig.verify(Base64.getUrlDecoder().decode(parts[2])))throw new SecurityException("Invalid signature");
        if(!ISSUER.equals(claims.optString("iss"))||!equal(nonce,claims.optString("nonce",null)))throw new SecurityException("Invalid issuer or nonce");
        Object aud=claims.get("aud");boolean audience=client.equals(aud);
        if(aud instanceof JSONArray){JSONArray a=(JSONArray)aud;for(int i=0;i<a.length();i++)audience|=client.equals(a.optString(i));if(a.length()>1&&!client.equals(claims.optString("azp")))audience=false;}
        if(!audience||claims.has("azp")&&!client.equals(claims.optString("azp")))throw new SecurityException("Invalid audience");
        if(!(claims.opt("exp") instanceof Number)||!(claims.opt("iat") instanceof Number)||claims.getLong("exp")<nowSeconds-5||claims.getLong("iat")>nowSeconds+5||claims.getLong("iat")>claims.getLong("exp"))throw new SecurityException("Expired identity");
        if(claims.has("nbf")&&(!(claims.opt("nbf") instanceof Number)||claims.getLong("nbf")>nowSeconds+5))throw new SecurityException("Identity not yet valid");
        if(!(claims.opt("sub") instanceof String)||claims.getString("sub").trim().isEmpty())throw new SecurityException("Missing identity");return claims;
    }
    public static String profile(String client,String subject)throws Exception{return "chatgpt:"+Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest((client+"\n"+subject).getBytes(StandardCharsets.UTF_8)));}
    public static final class Stream {
        private final StringBuilder output=new StringBuilder();private boolean completed=false;
        public void event(String json)throws Exception{if(completed)throw new IllegalStateException("Data after completion");JSONObject e=new JSONObject(json);String type=e.optString("type");if("response.output_text.delta".equals(type)){String d=e.getString("delta");if(output.length()+d.length()>24000)throw new IllegalStateException("Answer too large");output.append(d);}else if("response.completed".equals(type))completed=true;else if("response.failed".equals(type)||"response.incomplete".equals(type)||"error".equals(type))throw new IllegalStateException("Model response did not complete");}
        public boolean completed(){return completed;}
        public String result(){if(!completed||output.toString().trim().isEmpty())throw new IllegalStateException("Incomplete or empty response");return output.toString();}
    }
}
