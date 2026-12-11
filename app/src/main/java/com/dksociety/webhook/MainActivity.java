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
import java.io.*;
import java.util.*;
import android.net.Uri;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;
import okhttp3.*;

public class MainActivity extends Activity {
 private WebView web;
 private static final int PICK_IMAGE=42, MAX_IMAGE=8*1024*1024;
 private File imageDir(){File d=new File(getFilesDir(),"embed-images");d.mkdirs();return d;}
 private File localImage(String name){
  if(!name.matches("dk-[a-f0-9-]{36}\\.(png|jpg|gif|webp)"))throw new IllegalArgumentException("Imagem local inválida.");
  File f=new File(imageDir(),name);if(!f.isFile())throw new IllegalArgumentException("Imagem local não encontrada. Selecione novamente.");return f;
 }
 private String mime(String name){return name.endsWith(".png")?"image/png":name.endsWith(".gif")?"image/gif":name.endsWith(".webp")?"image/webp":"image/jpeg";}
 private void imageResult(String name,String error){runOnUiThread(()->web.evaluateJavascript("window.dkImageResult("+JSONObject.quote(name)+","+JSONObject.quote(error)+")",null));}
 @Override protected void onActivityResult(int request,int result,Intent data){
  super.onActivityResult(request,result,data);
  if(request!=PICK_IMAGE||result!=RESULT_OK||data==null||data.getData()==null)return;
  Uri uri=data.getData();
  executor.execute(()->{
   File file=null;
   try{
    String type=getContentResolver().getType(uri);
    String ext="image/png".equals(type)?"png":"image/jpeg".equals(type)?"jpg":"image/gif".equals(type)?"gif":"image/webp".equals(type)?"webp":null;
    if(ext==null)throw new IllegalArgumentException("Escolha uma imagem PNG, JPG, GIF ou WebP.");
    String name="dk-"+UUID.randomUUID()+"."+ext;file=new File(imageDir(),name);
    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(file)){
     if(in==null)throw new IOException();byte[] buffer=new byte[16384];int count,total=0;
     while((count=in.read(buffer))!=-1){total+=count;if(total>MAX_IMAGE)throw new IllegalArgumentException("A imagem deve ter até 8 MB.");out.write(buffer,0,count);}
     if(total==0)throw new IOException();
    }
    imageResult(name,"");
   }catch(Exception e){if(file!=null)file.delete();imageResult("",e instanceof IllegalArgumentException?e.getMessage():"Não foi possível abrir a imagem.");}
  });
 }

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
 private JSONObject botGet(String url,String token) throws Exception {
  Request req=new Request.Builder().url(url).header("Authorization","Bot "+token).get().build();
  try(Response resp=client.newCall(req).execute()){
   if(!resp.isSuccessful())throw new IllegalArgumentException("Não foi possível verificar a mensagem do bot (Discord "+resp.code()+"). Confira o token, canal e permissões.");
   if(resp.body()==null)throw new IOException();return new JSONObject(resp.body().string());
  }
 }
 private void collectComponentFiles(Object value, Map<String,File> files, int depth) throws JSONException {
  if(depth>20)throw new IllegalArgumentException("Componentes muito profundos.");
  if(value instanceof JSONObject){
   JSONObject o=(JSONObject)value;
   String u=o.optString("url");if(u.startsWith("attachment://")){String name=u.substring(13);files.put(name,localImage(name));}
   Iterator<String> keys=o.keys();while(keys.hasNext())collectComponentFiles(o.get(keys.next()),files,depth+1);
  }else if(value instanceof JSONArray){JSONArray a=(JSONArray)value;for(int i=0;i<a.length();i++)collectComponentFiles(a.get(i),files,depth+1);}
 }
 class Bridge {
  @JavascriptInterface public void pickImage(){runOnUiThread(()->{try{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("image/*");i.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,PICK_IMAGE);}catch(Exception e){imageResult("","Não foi possível abrir a galeria.");}});}
  @JavascriptInterface public String imagePreview(String name){
   try{File f=localImage(name);android.graphics.BitmapFactory.Options o=new android.graphics.BitmapFactory.Options();o.inJustDecodeBounds=true;android.graphics.BitmapFactory.decodeFile(f.getPath(),o);
    if(o.outWidth<1||o.outHeight<1)return "";
    o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1200)o.inSampleSize*=2;o.inJustDecodeBounds=false;
    android.graphics.Bitmap b=android.graphics.BitmapFactory.decodeFile(f.getPath(),o);if(b==null)return "";
    ByteArrayOutputStream out=new ByteArrayOutputStream();b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);b.recycle();
    return "data:image/png;base64,"+Base64.encodeToString(out.toByteArray(),Base64.NO_WRAP);
   }catch(Exception e){return "";}
  }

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
  @JavascriptInterface public void request(String id,String url,String method,String payload,String messageId){dispatch(id,url,"","",method,payload,messageId);}
  @JavascriptInterface public void requestBot(String id,String channel,String token,String method,String payload,String messageId){dispatch(id,"",channel,token,method,payload,messageId);}
  private void dispatch(String id,String url,String channel,String token,String method,String payload,String messageId){
   executor.execute(()->{
    JSONObject result=new JSONObject();
    try{
     boolean bot=!channel.isEmpty();
     if(bot){
      if(!channel.matches("[0-9]{15,22}"))throw new IllegalArgumentException("ID do canal inválido.");
      if(!token.matches("[A-Za-z0-9_.-]{30,250}"))throw new IllegalArgumentException("Token do bot inválido.");
     }else if(!url.matches("https://discord\\.com/api(?:/v[0-9]+)?/webhooks/[0-9]{15,22}/[A-Za-z0-9_\\-]{20,200}/?"))throw new IllegalArgumentException("URL de webhook inválida.");
     if(!method.equals("POST")&&!method.equals("PATCH")&&!method.equals("DELETE"))throw new IllegalArgumentException("Método inválido.");
     if(!method.equals("POST")&&!messageId.matches("[0-9]{15,22}"))throw new IllegalArgumentException("ID da mensagem inválido.");
     String base=url.replaceAll("/$","");
     String target=bot?"https://discord.com/api/v10/channels/"+channel+"/messages"+(method.equals("POST")?"":"/"+messageId):method.equals("POST")?base+"?wait=true&with_components=true":base+"/messages/"+messageId+(method.equals("PATCH")?"?with_components=true":"");
     Request.Builder req=new Request.Builder().url(target);
     if(bot){
      req.header("Authorization","Bot "+token);
      if(!method.equals("POST")){
       String ownId=botGet("https://discord.com/api/v10/users/@me",token).optString("id");
       JSONObject author=botGet(target,token).optJSONObject("author");
       if(ownId.isEmpty()||author==null||!ownId.equals(author.optString("id")))throw new IllegalArgumentException("Só é possível editar ou excluir mensagens do próprio bot.");
      }
     }
     if(method.equals("DELETE"))req.delete();else{
      JSONObject obj=new JSONObject(payload); if(bot){obj.remove("username");obj.remove("avatar_url");obj.remove("thread_name");obj.remove("applied_tags");} obj.put("allowed_mentions",new JSONObject().put("parse",new JSONArray()));
      LinkedHashMap<String,File> files=new LinkedHashMap<>();
      JSONArray embeds=obj.optJSONArray("embeds");
      if(embeds!=null)for(int k=0;k<embeds.length();k++){
       JSONObject embed=embeds.optJSONObject(k);if(embed==null)continue;
       for(String field:new String[]{"image","thumbnail"}){
        JSONObject media=embed.optJSONObject(field);if(media==null)continue;
        String u=media.optString("url");if(u.startsWith("attachment://")){String name=u.substring(13);files.put(name,localImage(name));}
       }
      }
      collectComponentFiles(obj.optJSONArray("components"),files,0);
      if(files.isEmpty())req.method(method,RequestBody.create(obj.toString(),MediaType.get("application/json; charset=utf-8")));
      else{
       if(files.size()>10)throw new IllegalArgumentException("Selecione até 10 imagens.");
       MultipartBody.Builder multi=new MultipartBody.Builder().setType(MultipartBody.FORM);
       JSONArray attachments=new JSONArray();int n=0;
       for(Map.Entry<String,File> entry:files.entrySet()){
        String name=entry.getKey();
        attachments.put(new JSONObject().put("id",n).put("filename",name));
        multi.addFormDataPart("files["+n+"]",name,RequestBody.create(entry.getValue(),MediaType.get(mime(name))));n++;
       }
       obj.put("attachments",attachments);
       multi.addFormDataPart("payload_json",obj.toString());req.method(method,multi.build());
      }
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
