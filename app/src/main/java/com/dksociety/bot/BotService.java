package com.dksociety.bot;
import android.app.*;import android.content.*;import android.os.*;import java.util.*;import java.util.concurrent.*;import org.json.*;import okhttp3.*;
public class BotService extends Service {
 static volatile boolean running=false; SharedPreferences p; ScheduledExecutorService loop; ExecutorService rest;
 final OkHttpClient wsClient=new OkHttpClient.Builder().readTimeout(0,TimeUnit.MILLISECONDS).build();
 final OkHttpClient http=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(15,TimeUnit.SECONDS).build();
 WebSocket ws;ScheduledFuture<?> heartbeat,retry;boolean ack=true;volatile String token="";String session="",resumeUrl="";Integer seq=null;long generation=0;int attempts=0;volatile boolean closed=false;String guild,welcome,template,role,help;boolean members,commands,privateWelcome,personality,spamWatch,spamDelete;String botId="",custom; final LinkedHashMap<String,ArrayDeque<Long>> activity=new LinkedHashMap<>(); final HashMap<String,Long> spamAlerts=new HashMap<>();long lastReply=0;long restBlockedUntil=0;
 static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
 static JSONObject j(Object... kv){JSONObject x=new JSONObject();try{for(int i=0;i<kv.length;i+=2)x.put((String)kv[i],kv[i+1]==null?JSONObject.NULL:kv[i+1]);}catch(Exception ignored){}return x;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();p=Vault.p(this);loop=Executors.newSingleThreadScheduledExecutor();rest=Executors.newSingleThreadExecutor();NotificationManager n=getSystemService(NotificationManager.class);n.createNotificationChannel(new NotificationChannel("bot","DK Bot em execução",NotificationManager.IMPORTANCE_LOW));}
 Notification note(String s){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,BotService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,"bot").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("DK Bot · Dek").setContentText(s).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Parar",stop).build()).build();}
 void status(String s){p.edit().putString("status",s).apply();getSystemService(NotificationManager.class).notify(42,note(s));}
 synchronized void log(String s){String old=p.getString("log","");String line=new java.text.SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(new Date())+"  "+s+"\n"+old;p.edit().putString("log",line.substring(0,Math.min(5000,line.length()))).apply();}
 @Override public int onStartCommand(Intent i,int flags,int id){if(i!=null&&"STOP".equals(i.getAction())){p.edit().putBoolean("enabled",false).apply();stopSelf();return START_NOT_STICKY;}if(!p.getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY;}startForeground(42,note("Conectando…"));running=true;loop.execute(()->{try{token=Vault.token(this);guild=p.getString("guild","");welcome=p.getString("welcomeChannel","");template=p.getString("welcomeText","");role=p.getString("role","");help=p.getString("help","");members=p.getBoolean("members",false);commands=p.getBoolean("commands",false);privateWelcome=p.getBoolean("privateWelcome",false);personality=p.getBoolean("personality",true);spamWatch=p.getBoolean("spamWatch",false);spamDelete=p.getBoolean("spamDelete",false);custom=p.getString("custom","");activity.clear();spamAlerts.clear();if(token.isEmpty()||guild.isEmpty())throw new Exception();session="";resumeUrl="";seq=null;attempts=0;if(retry!=null)retry.cancel(false);connect();}catch(Exception e){fatal("Configure o token e o servidor.");}});return START_STICKY;}
 void enqueue(Runnable r){try{loop.execute(r);}catch(RejectedExecutionException ignored){}}
 void connect(){if(closed)return;generation++;long g=generation;if(heartbeat!=null)heartbeat.cancel(false);if(ws!=null)ws.cancel();ack=true;status("Conectando ao Discord…");String base=resumeUrl.startsWith("wss://")&&UriHost.valid(resumeUrl)?resumeUrl:"wss://gateway.discord.gg";String url=base.split("\\?")[0]+"/?v=10&encoding=json";url=url.replace(".gg//",".gg/");ws=wsClient.newWebSocket(new Request.Builder().url(url).build(),new WebSocketListener(){
 @Override public void onMessage(WebSocket w,String text){enqueue(()->{if(g==generation&&!closed)handle(text);});}
 @Override public void onClosing(WebSocket w,int code,String reason){w.close(code,null);}
 @Override public void onClosed(WebSocket w,int code,String reason){enqueue(()->{if(g==generation&&!closed)lost(code);});}
 @Override public void onFailure(WebSocket w,Throwable t,Response r){enqueue(()->{if(g==generation&&!closed)lost(0);});}
 });}
 static class UriHost{static boolean valid(String s){try{String h=java.net.URI.create(s).getHost();return h!=null&&(h.equals("gateway.discord.gg")||h.endsWith(".discord.gg"));}catch(Exception e){return false;}}}
 void send(JSONObject x){if(ws!=null)ws.send(x.toString());}
 void beat(){if(!ack){reconnect(5000);return;}ack=false;send(j("op",1,"d",seq));}
 void handle(String text){try{JSONObject x=new JSONObject(text);int op=x.optInt("op",-1);if(!x.isNull("s"))seq=x.optInt("s");JSONObject d=x.optJSONObject("d");switch(op){
 case 10: long interval=d.getLong("heartbeat_interval");if(heartbeat!=null)heartbeat.cancel(false);heartbeat=loop.scheduleAtFixedRate(()->beat(),(long)(interval*Math.random()),interval,TimeUnit.MILLISECONDS);if(!session.isEmpty()&&seq!=null)send(j("op",6,"d",j("token",token,"session_id",session,"seq",seq)));else send(j("op",2,"d",j("token",token,"intents",1+(members?2:0)+((commands||spamWatch)?(512+32768):0),"properties",j("os","android","browser","DK Bot","device","DK Bot"))));break;
 case 11:ack=true;break;case 1:send(j("op",1,"d",seq));break;case 7:reconnect(5000);break;case 9:if(!x.optBoolean("d",false)){session="";seq=null;resumeUrl="";}reconnect(5000+(long)(Math.random()*3000));break;
 case 0: String type=x.optString("t");if("READY".equals(type)){botId=d.getJSONObject("user").optString("id");session=d.optString("session_id");resumeUrl=d.optString("resume_gateway_url");attempts=0;status("Online · "+d.getJSONObject("user").optString("username","Dek"));log("Conexão estabelecida.");}else if("RESUMED".equals(type)){attempts=0;status("Online · reconectado");log("Sessão retomada.");}else if(d!=null&&guild.equals(d.optString("guild_id"))){if(members&&"GUILD_MEMBER_ADD".equals(type))join(d);if(members&&"GUILD_MEMBER_REMOVE".equals(type))log("Um membro saiu.");if((commands||spamWatch)&&"MESSAGE_CREATE".equals(type))message(d);}break;
 }}catch(Exception e){log("Evento inválido ignorado.");}}
 void lost(int code){if(code==4004||code==4010||code==4011||code==4012||code==4013||code==4014){fatal(code==4004?"Token inválido.":"Conexão recusada: confira os intents no portal ("+code+").");return;}if(code==4007||code==4009){session="";seq=null;resumeUrl="";}reconnect(Math.min(120000,5000L*(1L<<Math.min(attempts++,4))));}
 void reconnect(long delay){if(closed)return;generation++;if(heartbeat!=null)heartbeat.cancel(false);if(ws!=null)ws.cancel();if(retry!=null)retry.cancel(false);status("Reconectando automaticamente…");retry=loop.schedule(()->connect(),delay,TimeUnit.MILLISECONDS);}
 void fatal(String s){log(s);status(s);p.edit().putBoolean("enabled",false).apply();stopSelf();}
 boolean valid(String x){return x!=null&&x.matches("[0-9]{15,22}");}
 void join(JSONObject d){
 JSONObject u=d.optJSONObject("user");if(u==null||u.optBoolean("bot"))return;String id=u.optString("id");if(!valid(id))return;log("Novo membro entrou.");
 if(privateWelcome&&!template.isEmpty()){
  String text=template.replace("{user}","<@"+id+">");
  final String auth=token;
  try{rest.execute(()->{if(closed||!auth.equals(token))return;JSONObject dm=call(auth,"POST","/users/@me/channels",j("recipient_id",id));
   if(dm==null||!valid(dm.optString("id"))){log("Boas-vindas privadas não entregues.");return;}
   JSONObject sent=call(auth,"POST","/channels/"+dm.optString("id")+"/messages",j("embeds",new JSONArray().put(j("description",text,"color",31743)),"allowed_mentions",j("parse",new JSONArray())));
   log(sent!=null?"Boas-vindas privadas enviadas.":"Boas-vindas privadas não entregues.");
  });}catch(RejectedExecutionException ignored){}
 }
 if(valid(role))api("PUT","/guilds/"+guild+"/members/"+id+"/roles/"+role,null);
 }
 String norm(String s){return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").trim();}
 void message(JSONObject d){
 JSONObject a=d.optJSONObject("author");if(a==null||a.optBoolean("bot")||d.has("webhook_id"))return;
 String ch=d.optString("channel_id"),user=a.optString("id"),mid=d.optString("id"),content=d.optString("content").trim();
 if(!valid(ch)||!valid(user))return;
 long now=System.currentTimeMillis();
 if(spamWatch){
  String k=ch+":"+user;ArrayDeque<Long> q=activity.computeIfAbsent(k,x->new ArrayDeque<>());
  while(!q.isEmpty()&&now-q.peekFirst()>8000)q.removeFirst();q.addLast(now);
  if(q.size()>=6&&now-spamAlerts.getOrDefault(k,0L)>30000){spamAlerts.put(k,now);log("Possível spam detectado no canal "+ch+".");}
  if(activity.size()>500){String old=activity.keySet().iterator().next();activity.remove(old);spamAlerts.remove(old);}
  if(spamDelete&&q.size()>=6&&valid(mid)){api("DELETE","/channels/"+ch+"/messages/"+mid,null);return;}
 }
 if(!commands||now-lastReply<1500)return;
 String cmd=norm(content),answer=null;
 if(cmd.equals("!ping"))answer="Dek está online!";
 else if(cmd.equals("!ajuda"))answer=help;
 else{
  boolean mentioned=valid(botId)&&(content.contains("<@"+botId+">")||content.contains("<@!"+botId+">"));
  if(mentioned)cmd=norm(content.replace("<@"+botId+">","").replace("<@!"+botId+">",""));
  if(mentioned&&cmd.isEmpty())answer="Opa, em que posso ajudar?";
  if(answer==null&&!cmd.isEmpty()&&(mentioned||cmd.startsWith("!")))for(String line:custom.split("\n")){int pos=line.indexOf('=');if(pos>0&&norm(line.substring(0,pos)).equals(cmd)){answer=line.substring(pos+1).trim();break;}}
  if(answer==null&&mentioned&&personality){
   if(cmd.contains("piada")){String[] jokes={"Meu maior medo é alguém atualizar o PS4 sem querer.","O PS4 pediu espaço. Acho que nosso relacionamento está ficando complicado.","Meu jogo favorito? Aquele que não pede atualização."};answer=jokes[new Random().nextInt(jokes.length)];}
   else if(cmd.contains("tudo bem"))answer="Tudo tranquilo, só trabalhando de graça mesmo.";
   else if(cmd.contains("dorme"))answer="Dormir? Meu desenvolvedor nem me deu essa opção.";
   else if(cmd.contains("voce joga"))answer="Até jogaria, mas aparentemente só sirvo pra moderar esse servidor.";
   else if(cmd.contains("bom dia"))answer="Bom dia! Já ligou o PS4 hoje?";
   else if(cmd.contains("boa noite"))answer="Boa noite! Eu fico de plantão por aqui.";
  }
  if(answer==null&&mentioned)answer=help.isEmpty()?"Não sei responder isso ainda. Pergunte no fórum de ajuda.":help;
 }
 if(answer!=null&&!answer.isEmpty()){lastReply=now;post(ch,answer.length()>1900?answer.substring(0,1900):answer);}
 }
 void post(String channel,String text){api("POST","/channels/"+channel+"/messages",j("content",text,"allowed_mentions",j("parse",new JSONArray())));}
 JSONObject call(String auth,String method,String path,JSONObject body){
 if(closed||!auth.equals(token)||System.currentTimeMillis()<restBlockedUntil)return null;
 try{
 Request.Builder b=new Request.Builder().url("https://discord.com/api/v10"+path).header("Authorization","Bot "+auth).header("User-Agent","DiscordBot (https://github.com/deckps/decks, 1.1.0)");
 b.method(method,method.equals("DELETE")||method.equals("GET")?null:RequestBody.create(body==null?"":body.toString(),JSON));
 try(Response r=http.newCall(b.build()).execute()){
 String raw=r.body()==null?"":r.body().string();
 if(r.code()==429){long delay=10000;try{delay=(long)(new JSONObject(raw).optDouble("retry_after",10)*1000);}catch(Exception ignored){}restBlockedUntil=System.currentTimeMillis()+Math.max(1000,delay);log("Limite temporário da API. Ação ignorada.");return null;}
 if(!r.isSuccessful()){log("Ação recusada pelo Discord ("+r.code()+").");return null;}
 return raw.isEmpty()?new JSONObject():new JSONObject(raw);
 }
 }catch(Exception e){log("Falha de rede durante uma ação.");return null;}
 }
 void api(String method,String path,JSONObject body){String auth=token;try{rest.execute(()->{if(call(auth,method,path,body)!=null)log("Ação executada.");});}catch(RejectedExecutionException ignored){}}
 @Override public void onDestroy(){closed=true;running=false;if(ws!=null)ws.cancel();if(loop!=null)loop.shutdownNow();if(rest!=null)rest.shutdownNow();if(p.getBoolean("enabled",false))p.edit().putString("status","Serviço encerrado pelo sistema.").apply();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}