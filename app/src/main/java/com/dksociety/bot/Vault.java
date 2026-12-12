package com.dksociety.bot;
import android.content.*;import android.security.keystore.*;import android.util.Base64;import java.security.KeyStore;import javax.crypto.*;import javax.crypto.spec.GCMParameterSpec;import java.nio.charset.StandardCharsets;
final class Vault {
 static SharedPreferences p(Context c){return c.getSharedPreferences("settings",0);}
 static javax.crypto.SecretKey key() throws Exception {KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);if(!ks.containsAlias("dkbot")){KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder("dkbot",3).setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());g.generateKey();}return (javax.crypto.SecretKey)ks.getKey("dkbot",null);}
 static String token(Context c) throws Exception {return secret(c,"token");}
 static String groq(Context c) throws Exception {return secret(c,"groqSecret");}
 static String secret(Context c,String name) throws Exception {String r=p(c).getString(name,"");if(r.isEmpty())return "";String[] a=r.split(":");Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(a[0],2)));return new String(x.doFinal(Base64.decode(a[1],2)),StandardCharsets.UTF_8);}
 static void save(Context c,String t)throws Exception {saveSecret(c,"token",t);}
 static void saveGroq(Context c,String t)throws Exception {saveSecret(c,"groqSecret",t);}
 static void saveSecret(Context c,String name,String t)throws Exception {Cipher x=Cipher.getInstance("AES/GCM/NoPadding");x.init(Cipher.ENCRYPT_MODE,key());String r=Base64.encodeToString(x.getIV(),2)+":"+Base64.encodeToString(x.doFinal(t.getBytes(StandardCharsets.UTF_8)),2);if(!p(c).edit().putString(name,r).commit())throw new Exception();}
}