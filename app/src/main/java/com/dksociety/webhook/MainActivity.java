package com.dksociety.webhook;
import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.webkit.*;
import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import java.security.KeyStore;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import okhttp3.*;

public class MainActivity extends Activity {
 private WebView web;
 private final ExecutorService executor = Executors.newSingleThreadExecutor();
 private final OkHttpClient client = new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(30,TimeUnit.SECONDS).build();
 @Override public void onCreate(Bundle b) {
  super.onCreate(b);
  getWindow().setStatusBarColor(Color.rgb(8,11,17)); getWindow().setNavigationBarColor(Color.rgb(8,11,17));
  web=new WebView(this); web.setBackgroundColor(Color.rgb(8,11,17)); setContentView(web);
  if(android.os.Build.VERSION.SDK_INT>=35) web.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets bars=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return i;});
  WebSettings s=web.getSettings(); s.setJavaScriptEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setDomStorageEnabled(false); s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){@Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}});
  web.setWebChromeClient(new WebChromeClient()); web.requestApplyInsets();
  web.addJavascriptInterface(new Bridge(),"DK"); web.loadUrl("file:///android_asset/index.html");
 }
 private javax.crypto.SecretKey key() throws Exception {
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(!ks.containsAlias("dk_webhook_v1")){
   KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
   gen.init(new KeyGenParameterSpec.Builder("dk_webhook_v1",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());gen.generateKey();
  }
  return (javax.crypto.SecretKey)ks.getKey("dk_webhook_v1",null);
 }
 class Bridge {
  @JavascriptInterface public String load(){
   try{
    String raw=getSharedPreferences("vault",0).getString("data",null);
    if(raw==null)return "{}";
    String[] p=raw.split(":"); Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
    c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p[0],Base64.NO_WRAP)));
    return new String(c.doFinal(Base64.decode(p[1],Base64.NO_WRAP)),java.nio.charset.StandardCharsets.UTF_8);
   }catch(Exception e){return "{\"storageError\":true}";}
  }
  @JavascriptInterface public boolean save(String json){
   try{
    Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
    String data=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP);
    return getSharedPreferences("vault",0).edit().putString("data",data).commit();
   }catch(Exception e){return false;}
  }
  @JavascriptInterface public void request(String id,String url,String method,String payload,String messageId){
   executor.execute(()->{
    JSONObject result=new JSONObject();
    try{
     if(!url.matches("https://discord\\.com/api(?:/v[0-9]+)?/webhooks/[0-9]{15,22}/[A-Za-z0-9_\\-]{20,200}/?")) throw new IllegalArgumentException("URL de webhook inválida. Use discord.com/api/webhooks/...");
     String base=url.replaceAll("/$","");
     if(!method.equals("POST")&&!method.equals("PATCH")&&!method.equals("DELETE"))throw new IllegalArgumentException("Método inválido.");
     if(!method.equals("POST")&&!messageId.matches("[0-9]{15,22}"))throw new IllegalArgumentException("ID da mensagem inválido.");
     String target=method.equals("POST")?base+"?wait=true":base+"/messages/"+messageId;
     Request.Builder req=new Request.Builder().url(target);
     if(method.equals("DELETE"))req.delete();else{
      JSONObject obj=new JSONObject(payload); obj.put("allowed_mentions",new JSONObject().put("parse",new JSONArray()));
      req.method(method,RequestBody.create(obj.toString(),MediaType.get("application/json; charset=utf-8")));
     }
     try(Response resp=client.newCall(req.build()).execute()){
      String body=resp.body()==null?"":resp.body().string();result.put("ok",resp.isSuccessful());result.put("code",resp.code());
      if(resp.isSuccessful()&&body.length()>0){JSONObject obj=new JSONObject(body);result.put("messageId",obj.optString("id",""));}
      else if(!resp.isSuccessful()){String msg="Discord retornou "+resp.code();try{JSONObject j=new JSONObject(body);msg=j.optString("message",msg);if(resp.code()==429)msg="Limite temporário do Discord. Aguarde "+j.optDouble("retry_after",1)+" s.";}catch(Exception ignored){}result.put("error",msg);}
     }
    }catch(IllegalArgumentException e){try{result.put("ok",false);result.put("error",e.getMessage());}catch(Exception ignored){}}
    catch(Exception e){try{result.put("ok",false);result.put("error","Falha na conexão ou resposta inválida. Confira a internet e o webhook.");}catch(Exception ignored){}}
    String js="window.dkResult("+JSONObject.quote(id)+","+result.toString()+")";runOnUiThread(()->web.evaluateJavascript(js,null));
   });
  }
 }
 @Override protected void onDestroy(){executor.shutdownNow();super.onDestroy();}
}
