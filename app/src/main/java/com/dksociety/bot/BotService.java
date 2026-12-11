package com.dksociety.bot;
import android.app.*;import android.content.*;import android.os.*;import java.util.*;import java.util.concurrent.*;import org.json.*;import okhttp3.*;
public class BotService extends Service {
 static volatile boolean running=false; SharedPreferences p; ScheduledExecutorService loop; ExecutorService rest;
 final OkHttpClient wsClient=new OkHttpClient.Builder().readTimeout(0,TimeUnit.MILLISECONDS).build();
 final OkHttpClient http=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(15,TimeUnit.SECONDS).build();
 WebSocket ws;ScheduledFuture<?> heartbeat,retry;boolean ack=true;volatile String token="";String session="",resumeUrl="";Integer seq=null;long generation=0;int attempts=0;volatile boolean closed=false;String guild,welcome,template,role,help;boolean members,commands,privateWelcome,personality,spamWatch,spamDelete;String botId="",custom; final LinkedHashMap<String,ArrayDeque<Long>> activity=new LinkedHashMap<>(); final HashMap<String,Long> spamAlerts=new HashMap<>();long lastReply=0;long restBlockedUntil=0;String ownerId="";String logChannel="";boolean mod,raidWatch,filterLinks,filterDelete,logEdits;String bannedWords="";final ArrayDeque<Long> joins=new ArrayDeque<>();long raidAlert=0;ScheduledFuture<?> publisher;boolean slash,stats;String appId="",selfRole="",decksUrl="",forumIds="",blockedDomains="";long observedMessages=0,observedJoins=0,observedLeaves=0;
 static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
 static JSONObject j(Object... kv){JSONObject x=new JSONObject();try{for(int i=0;i<kv.length;i+=2)x.put((String)kv[i],kv[i+1]==null?JSONObject.NULL:kv[i+1]);}catch(Exception ignored){}return x;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();p=Vault.p(this);loop=Executors.newSingleThreadScheduledExecutor();rest=Executors.newSingleThreadExecutor();NotificationManager n=getSystemService(NotificationManager.class);n.createNotificationChannel(new NotificationChannel("bot","DK Bot em execução",NotificationManager.IMPORTANCE_LOW));}
 Notification note(String s){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,BotService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,"bot").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("DK Bot · Dek").setContentText(s).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Parar",stop).build()).build();}
 void status(String s){p.edit().putString("status",s).apply();getSystemService(NotificationManager.class).notify(42,note(s));}
 synchronized void log(String s){String old=p.getString("log","");String line=new java.text.SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(new Date())+"  "+s+"\n"+old;p.edit().putString("log",line.substring(0,Math.min(5000,line.length()))).apply();}
 @Override public int onStartCommand(Intent i,int flags,int id){if(i!=null&&"STOP".equals(i.getAction())){p.edit().putBoolean("enabled",false).apply();stopSelf();return START_NOT_STICKY;}if(i!=null&&"PUBLISH".equals(i.getAction())&&running){enqueue(()->publish(false));return START_STICKY;}if(!p.getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY;}startForeground(42,note("Conectando…"));running=true;loop.execute(()->{try{token=Vault.token(this);guild=p.getString("guild","");welcome=p.getString("welcomeChannel","");template=p.getString("welcomeText","");role=p.getString("role","");help=p.getString("help","");members=p.getBoolean("members",false);commands=p.getBoolean("commands",false);privateWelcome=p.getBoolean("privateWelcome",false);personality=p.getBoolean("personality",true);spamWatch=p.getBoolean("spamWatch",false);spamDelete=p.getBoolean("spamDelete",false);custom=p.getString("custom","");mod=p.getBoolean("mod",false);raidWatch=p.getBoolean("raidWatch",false);filterLinks=p.getBoolean("filterLinks",false);filterDelete=p.getBoolean("filterDelete",false);logEdits=p.getBoolean("logEdits",false);bannedWords=p.getString("bannedWords","");logChannel=p.getString("logChannel","");ownerId="";slash=p.getBoolean("slash",true);stats=p.getBoolean("stats",true);selfRole=p.getString("selfRole","");decksUrl=p.getString("decksUrl","");forumIds=p.getString("forumIds","");blockedDomains=p.getString("blockedDomains","");observedMessages=p.getLong("messages:"+guild,0);observedJoins=p.getLong("joins:"+guild,0);observedLeaves=p.getLong("leaves:"+guild,0);joins.clear();if(publisher!=null)publisher.cancel(false);publisher=loop.scheduleWithFixedDelay(()->publish(true),15,15,TimeUnit.SECONDS);activity.clear();spamAlerts.clear();if(token.isEmpty()||guild.isEmpty())throw new Exception();session="";resumeUrl="";seq=null;attempts=0;if(retry!=null)retry.cancel(false);connect();}catch(Exception e){fatal("Configure o token e o servidor.");}});return START_STICKY;}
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
 case 10: long interval=d.getLong("heartbeat_interval");if(heartbeat!=null)heartbeat.cancel(false);heartbeat=loop.scheduleAtFixedRate(()->beat(),(long)(interval*Math.random()),interval,TimeUnit.MILLISECONDS);if(!session.isEmpty()&&seq!=null)send(j("op",6,"d",j("token",token,"session_id",session,"seq",seq)));else send(j("op",2,"d",j("token",token,"intents",1+((members||raidWatch||stats)?2:0)+((commands||spamWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty()||logEdits||stats)?512:0)+((commands||spamWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty())?32768:0),"properties",j("os","android","browser","DK Bot","device","DK Bot"))));break;
 case 11:ack=true;break;case 1:send(j("op",1,"d",seq));break;case 7:reconnect(5000);break;case 9:if(!x.optBoolean("d",false)){session="";seq=null;resumeUrl="";}reconnect(5000+(long)(Math.random()*3000));break;
 case 0: String type=x.optString("t");if("READY".equals(type)){botId=d.getJSONObject("user").optString("id");session=d.optString("session_id");resumeUrl=d.optString("resume_gateway_url");attempts=0;status("Online · "+d.getJSONObject("user").optString("username","Dek"));log("Conexão estabelecida.");JSONObject app=d.optJSONObject("application");appId=app==null?botId:app.optString("id",botId);if(slash)registerSlash();}else if("RESUMED".equals(type)){attempts=0;status("Online · reconectado");log("Sessão retomada.");}else if(d!=null&&"GUILD_CREATE".equals(type)&&guild.equals(d.optString("id"))){ownerId=d.optString("owner_id");}
 else if(d!=null&&"GUILD_UPDATE".equals(type)&&guild.equals(d.optString("id"))){ownerId=d.optString("owner_id",ownerId);}
 else if(d!=null&&guild.equals(d.optString("guild_id"))){
 if((members||raidWatch||stats)&&"GUILD_MEMBER_ADD".equals(type)){if(stats){observedJoins++;p.edit().putLong("joins:"+guild,observedJoins).apply();}if(members||raidWatch)join(d);}
 if(stats&&"GUILD_MEMBER_REMOVE".equals(type)){observedLeaves++;p.edit().putLong("leaves:"+guild,observedLeaves).apply();}if(members&&"GUILD_MEMBER_REMOVE".equals(type)){JSONObject u=d.optJSONObject("user");audit("Membro saiu: "+(u==null?"?":u.optString("id")));}
 if("MESSAGE_CREATE".equals(type)){JSONObject a=d.optJSONObject("author");if(stats&&a!=null&&!a.optBoolean("bot")&&!d.has("webhook_id")){observedMessages++;p.edit().putLong("messages:"+guild,observedMessages).apply();}if(commands||spamWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty())message(d);}if(slash&&"INTERACTION_CREATE".equals(type))interaction(d);
 if(logEdits&&("MESSAGE_DELETE".equals(type)||"MESSAGE_DELETE_BULK".equals(type)||("MESSAGE_UPDATE".equals(type)&&d.has("content"))))audit(("MESSAGE_UPDATE".equals(type)?"Mensagem editada":"MESSAGE_DELETE_BULK".equals(type)?"Mensagens excluídas":"Mensagem excluída")+" · canal "+d.optString("channel_id")+" · "+d.optString("id","lote"));
 }break;
 }}catch(Exception e){log("Evento inválido ignorado.");}}
 void lost(int code){if(code==4004||code==4010||code==4011||code==4012||code==4013||code==4014){fatal(code==4004?"Token inválido.":"Conexão recusada: confira os intents no portal ("+code+").");return;}if(code==4007||code==4009){session="";seq=null;resumeUrl="";}reconnect(Math.min(120000,5000L*(1L<<Math.min(attempts++,4))));}
 void reconnect(long delay){if(closed)return;generation++;if(heartbeat!=null)heartbeat.cancel(false);if(ws!=null)ws.cancel();if(retry!=null)retry.cancel(false);status("Reconectando automaticamente…");retry=loop.schedule(()->connect(),delay,TimeUnit.MILLISECONDS);}
 void fatal(String s){log(s);status(s);p.edit().putBoolean("enabled",false).apply();stopSelf();}
 boolean valid(String x){return x!=null&&x.matches("[0-9]{15,22}");}
 void join(JSONObject d){
 JSONObject u=d.optJSONObject("user");if(u==null||u.optBoolean("bot"))return;String id=u.optString("id");if(!valid(id))return;audit("Novo membro: "+id);
 if(raidWatch){long now=System.currentTimeMillis();while(!joins.isEmpty()&&now-joins.peekFirst()>30000)joins.removeFirst();joins.addLast(now);if(joins.size()>=5&&now-raidAlert>60000){raidAlert=now;audit("Alerta de possível raid: cinco ou mais entradas em 30 segundos.");}}
 if(members&&privateWelcome&&!template.isEmpty()){
  String text=template.replace("{user}","<@"+id+">");
  final String auth=token;
  try{rest.execute(()->{if(closed||!auth.equals(token))return;JSONObject dm=call(auth,"POST","/users/@me/channels",j("recipient_id",id));
   if(dm==null||!valid(dm.optString("id"))){log("Boas-vindas privadas não entregues.");return;}
   JSONObject sent=call(auth,"POST","/channels/"+dm.optString("id")+"/messages",j("embeds",new JSONArray().put(j("description",text,"color",31743)),"allowed_mentions",j("parse",new JSONArray())));
   log(sent!=null?"Boas-vindas privadas enviadas.":"Boas-vindas privadas não entregues.");
  });}catch(RejectedExecutionException ignored){}
 }
 if(members&&valid(role))api("PUT","/guilds/"+guild+"/members/"+id+"/roles/"+role,null);
 }
 String norm(String s){return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").trim();}
 void message(JSONObject d){
 JSONObject a=d.optJSONObject("author");if(a==null||a.optBoolean("bot")||d.has("webhook_id"))return;
 String ch=d.optString("channel_id"),user=a.optString("id"),mid=d.optString("id"),content=d.optString("content").trim();
 if(!valid(ch)||!valid(user))return;
 long now=System.currentTimeMillis();
 if(mod&&content.startsWith("!")&&moderate(ch,user,content))return;
 boolean protectedUser=user.equals(ownerId)||!valid(ownerId);
 if(!protectedUser&&(filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty())){
 String normalized=norm(content);boolean match=filterLinks&&normalized.matches("(?s).*(discord\\.gg/|discord(?:app)?\\.com/invite/).*");
 if(blockedDomain(content))match=true;
 for(String word:bannedWords.split("\n")){String w=norm(word);if(!w.isEmpty()&&normalized.contains(w)){match=true;break;}}
 if(match){audit("Filtro acionado · usuário "+user+" · canal "+ch);if(filterDelete&&valid(mid)){api("DELETE","/channels/"+ch+"/messages/"+mid,null);return;}}
 }
 if(spamWatch&&!protectedUser){
  String k=ch+":"+user;ArrayDeque<Long> q=activity.computeIfAbsent(k,x->new ArrayDeque<>());
  while(!q.isEmpty()&&now-q.peekFirst()>8000)q.removeFirst();q.addLast(now);
  if(q.size()>=6&&now-spamAlerts.getOrDefault(k,0L)>30000){spamAlerts.put(k,now);audit("Possível spam · usuário "+user+" · canal "+ch);}
  if(activity.size()>500){String old=activity.keySet().iterator().next();activity.remove(old);spamAlerts.remove(old);}
  if(spamDelete&&q.size()>=6&&valid(mid)){api("DELETE","/channels/"+ch+"/messages/"+mid,null);return;}
 }
 if(!commands||now-lastReply<1500)return;
 String cmd=norm(content),answer=null;
 if(cmd.equals("!ping"))answer="Dek está online!";
 else if(cmd.equals("!comandos"))answer="!ping · !ajuda · !comandos. Também pode me mencionar para conversar.";
 else if(cmd.equals("!sobre"))answer="Sou o Dek, assistente da DK Society.";
 else if(cmd.equals("!piada")&&personality)answer="Meu PS4 pediu espaço. Acho que nosso relacionamento está ficando complicado.";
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
 Request.Builder b=new Request.Builder().url("https://discord.com/api/v10"+path).header("Authorization","Bot "+auth).header("User-Agent","DiscordBot (https://github.com/deckps/decks, 1.2.0)");
 b.method(method,method.equals("DELETE")||method.equals("GET")?null:RequestBody.create(body==null?"":body.toString(),JSON));
 try(Response r=http.newCall(b.build()).execute()){
 String raw=r.body()==null?"":r.body().string();
 if(r.code()==429){long delay=10000;try{delay=(long)(new JSONObject(raw).optDouble("retry_after",10)*1000);}catch(Exception ignored){}restBlockedUntil=System.currentTimeMillis()+Math.max(1000,delay);log("Limite temporário da API. Ação ignorada.");return null;}
 if(!r.isSuccessful()){log("Ação recusada pelo Discord ("+r.code()+").");return null;}
 return raw.isEmpty()?new JSONObject():raw.trim().startsWith("[")?j("items",new JSONArray(raw)):new JSONObject(raw);
 }
 }catch(Exception e){log("Falha de rede durante uma ação.");return null;}
 }
 void api(String method,String path,JSONObject body){String auth=token;try{rest.execute(()->{if(call(auth,method,path,body)!=null)log("Ação executada.");});}catch(RejectedExecutionException ignored){}}

 void audit(String s){
 log(s);final String channel=logChannel,auth=token,g=guild;
 if(!valid(channel))return;
 try{rest.execute(()->{JSONObject ch=call(auth,"GET","/channels/"+channel,null);
 if(ch==null||!g.equals(ch.optString("guild_id")))return;
 JSONArray overwrites=ch.optJSONArray("permission_overwrites");boolean denied=false;
 if(overwrites!=null)for(int i=0;i<overwrites.length();i++){JSONObject o=overwrites.optJSONObject(i);if(o!=null&&g.equals(o.optString("id"))){try{denied=new java.math.BigInteger(o.optString("deny","0")).testBit(10);}catch(Exception ignored){}}}
 if(!denied){log("Registro remoto ignorado: negue Ver canal a @everyone no canal privado.");return;}
 call(auth,"POST","/channels/"+channel+"/messages",j("content",s,"allowed_mentions",j("parse",new JSONArray())));
 });}catch(RejectedExecutionException ignored){}
 }
 String memberId(String raw){String s=raw.replace("<@!","").replace("<@","").replace(">","");return valid(s)?s:"";}
 boolean moderate(String ch,String user,String content){
 String[] a=content.trim().split("\\s+",4);String cmd=norm(a[0]);
 if(!Arrays.asList("!mod","!warn","!avisar","!avisos","!timeout","!silenciar","!untimeout","!dessilenciar","!kick","!expulsar","!ban","!banir","!unban","!desbanir","!clear","!limpar").contains(cmd))return false;
 if(!valid(ownerId)||!ownerId.equals(user))return true;
 if(cmd.equals("!mod")){post(ch,"Comandos do dono: !warn @membro motivo | !avisos @membro | !timeout @membro minutos motivo | !untimeout @membro | !kick @membro motivo | !ban @membro motivo | !unban ID | !clear quantidade (1–50).");return true;}
 boolean clear=cmd.equals("!clear")||cmd.equals("!limpar");String target=a.length>1?memberId(a[1]):"";
 if(!clear&&(!valid(target)||target.equals(ownerId)||target.equals(botId))){post(ch,"Informe um membro válido, diferente do dono e do bot.");return true;}
 String reason=a.length>2?a[2]+(a.length>3?" "+a[3]:""):"Sem motivo informado.";
 String auth=token,g=guild;
 try{rest.execute(()->{
 try{
 if(clear){
 int n=Integer.parseInt(a.length>1?a[1]:"0");if(n<1||n>50){post(ch,"Informe de 1 a 50 mensagens.");return;}
 JSONObject data=call(auth,"GET","/channels/"+ch+"/messages?limit="+n,null);if(data==null)return;
 JSONArray rows=data.optJSONArray("items"),ids=new JSONArray();long limit=System.currentTimeMillis()-14L*86400000+60000;
 if(rows!=null)for(int k=0;k<rows.length();k++){JSONObject m=rows.optJSONObject(k);if(m==null)continue;String id=m.optString("id");if(valid(id)&&(Long.parseUnsignedLong(id)>>>22)+1420070400000L>limit)ids.put(id);}
 JSONObject done=ids.length()==0?null:ids.length()==1?call(auth,"DELETE","/channels/"+ch+"/messages/"+ids.getString(0),null):call(auth,"POST","/channels/"+ch+"/messages/bulk-delete",j("messages",ids));
 if(done!=null)audit("Limpeza: "+ids.length()+" mensagens · canal "+ch);else post(ch,"Não foi possível limpar mensagens recentes.");return;
 }
 String key="warn:"+g+":"+target;
 if(cmd.equals("!avisos")){post(ch,"Advertências registradas para "+target+": "+p.getInt(key,0));return;}
 if(cmd.equals("!warn")||cmd.equals("!avisar")){
 if(call(auth,"GET","/guilds/"+g+"/members/"+target,null)==null){post(ch,"Membro não encontrado.");return;}
 int count=p.getInt(key,0)+1;p.edit().putInt(key,count).apply();audit("Advertência "+count+" · membro "+target+" · "+reason);post(ch,"Advertência registrada. Total: "+count+".");return;
 }
 JSONObject result=null;
 if(cmd.equals("!timeout")||cmd.equals("!silenciar")){int mins=Integer.parseInt(a.length>2?a[2]:"0");if(mins<1||mins>40320){post(ch,"Use de 1 a 40320 minutos.");return;}result=call(auth,"PATCH","/guilds/"+g+"/members/"+target,j("communication_disabled_until",java.time.Instant.now().plusSeconds(mins*60L).toString()));}
 else if(cmd.equals("!untimeout")||cmd.equals("!dessilenciar"))result=call(auth,"PATCH","/guilds/"+g+"/members/"+target,j("communication_disabled_until",JSONObject.NULL));
 else if(cmd.equals("!kick")||cmd.equals("!expulsar"))result=call(auth,"DELETE","/guilds/"+g+"/members/"+target,null);
 else if(cmd.equals("!ban")||cmd.equals("!banir"))result=call(auth,"PUT","/guilds/"+g+"/bans/"+target,j("delete_message_seconds",0));
 else if(cmd.equals("!unban")||cmd.equals("!desbanir"))result=call(auth,"DELETE","/guilds/"+g+"/bans/"+target,null);
 if(result!=null){audit("Moderação "+cmd+" · membro "+target+" · "+reason);post(ch,"Ação concluída.");}else post(ch,"Discord recusou a ação. Confira permissões e hierarquia dos cargos.");
 }catch(Exception ex){post(ch,"Confira o formato do comando. Use !mod.");}
 });}catch(RejectedExecutionException ignored){}
 return true;
 }
 void publish(boolean scheduled){
 long at=p.getLong("publishAt",0);
 if(scheduled&&(at<=0||System.currentTimeMillis()<at))return;
 if(!scheduled&&at>0){log("Cancele o agendamento antes de enviar agora.");return;}
 String ch=p.getString("publishChannel",""),title=p.getString("publishTitle",""),body=p.getString("publishBody",""),footer=p.getString("publishFooter",""),hex=p.getString("publishColor","2485FF"),image=p.getString("publishImage","");
 if(scheduled){p.edit().remove("publishAt").apply();}
 if(!valid(ch)||body.isEmpty()){log("Publicação inválida.");return;}
 String auth=token,g=guild;
 try{rest.execute(()->{
 JSONObject info=call(auth,"GET","/channels/"+ch,null);
 if(info==null||!g.equals(info.optString("guild_id"))){log("Publicação recusada: canal fora do servidor ou inacessível.");return;}
 try{JSONObject embed=j("description",body,"color",Integer.parseInt(hex.replace("#",""),16));if(!title.isEmpty())embed.put("title",title);if(!footer.isEmpty())embed.put("footer",j("text",footer));if(!image.isEmpty())embed.put("image",j("url",image));
 JSONObject result=call(auth,"POST","/channels/"+ch+"/messages",j("embeds",new JSONArray().put(embed),"allowed_mentions",j("parse",new JSONArray())));
 log(result!=null?"Publicação enviada · "+result.optString("id"):"Publicação não enviada; confira o canal e permissões. Reenvio manual necessário.");
 }catch(Exception ex){log("Publicação inválida.");}
 });}catch(RejectedExecutionException ignored){}
 }

 boolean blockedDomain(String content){
 if(blockedDomains.trim().isEmpty())return false;
 java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?i)https?://[^\\s<>]+").matcher(content);
 while(m.find()){try{String host=java.net.URI.create(m.group()).getHost();if(host==null)continue;host=host.toLowerCase(Locale.ROOT).replaceAll("\\.$","");
 for(String line:blockedDomains.split("[\\r\\n]+")){String domain=line.trim().toLowerCase(Locale.ROOT).replaceAll("\\.$","");if(!domain.isEmpty()&&(host.equals(domain)||host.endsWith("."+domain)))return true;}
 }catch(Exception ignored){}}
 return false;
 }
 JSONObject opt(String name,String desc,int type,boolean required){return j("name",name,"description",desc,"type",type,"required",required);}
 JSONObject slashCmd(String name,String desc,String perm,JSONObject... options){JSONObject out=j("name",name,"description",desc,"type",1,"options",new JSONArray(Arrays.asList(options)));if(perm!=null)try{out.put("default_member_permissions",perm);}catch(Exception ignored){}return out;}
 void registerSlash(){
 if(!valid(appId)||!valid(guild))return;
 JSONArray arr=new JSONArray();
 arr.put(slashCmd("ping","Verificar conexão do Dek",null));
 arr.put(slashCmd("ajuda","Orientações da comunidade",null));
 arr.put(slashCmd("decks","Link oficial do aplicativo",null));
 arr.put(slashCmd("userinfo","Informações do membro",null,opt("membro","Membro do servidor",6,false)));
 arr.put(slashCmd("serverinfo","Informações do servidor",null));
 arr.put(slashCmd("cargo","Escolher ou remover cargo opcional",null));
 arr.put(slashCmd("warn","Registrar advertência","0",opt("membro","Membro",6,true),opt("motivo","Motivo",3,true)));
 arr.put(slashCmd("avisos","Consultar advertências","0",opt("membro","Membro",6,true)));
 arr.put(slashCmd("timeout","Silenciar temporariamente","0",opt("membro","Membro",6,true),opt("minutos","De 1 a 40320 minutos",4,true),opt("motivo","Motivo",3,false)));
 arr.put(slashCmd("untimeout","Remover silenciamento","0",opt("membro","Membro",6,true)));
 arr.put(slashCmd("kick","Expulsar membro","0",opt("membro","Membro",6,true),opt("motivo","Motivo",3,false)));
 arr.put(slashCmd("ban","Banir membro","0",opt("membro","Membro",6,true),opt("motivo","Motivo",3,false)));
 arr.put(slashCmd("unban","Desbanir membro","0",opt("id","ID do usuário",3,true)));
 arr.put(slashCmd("clear","Limpar mensagens recentes","0",opt("quantidade","De 1 a 50",4,true)));
 arr.put(slashCmd("resolver","Arquivar publicação de um fórum configurado","0",opt("canal","ID da publicação (opcional)",3,false)));
 arr.put(slashCmd("reabrir","Reabrir publicação de um fórum configurado","0",opt("canal","ID da publicação (opcional)",3,false)));
 String auth=token,g=guild,application=appId;
 try{rest.execute(()->{
 if(closed||!auth.equals(token))return;
 try{Request rq=new Request.Builder().url("https://discord.com/api/v10/applications/"+application+"/guilds/"+g+"/commands").header("Authorization","Bot "+auth).header("User-Agent","DiscordBot (https://github.com/deckps/decks, 1.3.0)").put(RequestBody.create(arr.toString(),JSON)).build();
 try(Response r=http.newCall(rq).execute()){log(r.isSuccessful()?"Comandos / registrados no servidor.":"Registro de comandos / recusado ("+r.code()+").");}
 }catch(Exception e){log("Falha de rede ao registrar comandos /.");}
 });}catch(RejectedExecutionException ignored){}
 }
 String arg(JSONObject data,String key,String fallback){JSONArray opts=data.optJSONArray("options");if(opts!=null)for(int i=0;i<opts.length();i++){JSONObject o=opts.optJSONObject(i);if(o!=null&&key.equals(o.optString("name")))return o.optString("value",fallback);}return fallback;}
 void interaction(JSONObject d){
 if(d.optInt("type")!=2||!appId.equals(d.optString("application_id")))return;
 JSONObject data=d.optJSONObject("data"),member=d.optJSONObject("member");if(data==null||member==null)return;
 JSONObject u=member.optJSONObject("user");if(u==null)return;String user=u.optString("id"),iid=d.optString("id"),it=d.optString("token"),ch=d.optString("channel_id"),auth=token,g=guild,application=appId;
 if(!valid(user)||!valid(iid)||!valid(application)||!it.matches("[A-Za-z0-9_\\-\\.]{20,512}"))return;
 JSONObject payload=j("type",5,"data",j("flags",64)); 
 Request rq=new Request.Builder().url("https://discord.com/api/v10/interactions/"+iid+"/"+it+"/callback").post(RequestBody.create(payload.toString(),JSON)).build();
 http.newCall(rq).enqueue(new Callback(){
 public void onFailure(Call call,java.io.IOException ex){log("Falha ao confirmar comando /.");}
 public void onResponse(Call call,Response r){try(Response response=r){if(!response.isSuccessful()){log("Comando / não confirmado ("+response.code()+").");return;}
 try{rest.execute(()->{String result;try{result=closed||!auth.equals(token)||!g.equals(guild)?"Configuração mudou. Tente novamente.":slashResult(auth,g,ch,user,data);}catch(Exception e){result="Não foi possível executar o comando.";}
 try{JSONObject reply=j("content",result.length()>1900?result.substring(0,1900):result,"allowed_mentions",j("parse",new JSONArray()));Request req=new Request.Builder().url("https://discord.com/api/v10/webhooks/"+application+"/"+it+"/messages/@original").patch(RequestBody.create(reply.toString(),JSON)).build();try(Response res=http.newCall(req).execute()){if(!res.isSuccessful())log("Falha ao responder comando /.");}}catch(Exception ignored){log("Falha de rede ao responder comando /.");}
 });}catch(RejectedExecutionException ignored){}
 }}
 });
 }
 String slashResult(String auth,String g,String ch,String user,JSONObject data)throws Exception{
 String name=data.optString("name"),target=arg(data,"membro",user),reason=arg(data,"motivo","Sem motivo informado.");
 switch(name){
 case "ping":return "Dek está online!";
 case "ajuda":return help.isEmpty()?"Confira o fórum de ajuda da comunidade.":help;
 case "decks":return decksUrl.startsWith("https://")?decksUrl:"O link oficial ainda não foi configurado no DK Bot.";
 case "userinfo":{
 if(!valid(target))return "Membro inválido.";JSONObject m=call(auth,"GET","/guilds/"+g+"/members/"+target,null);if(m==null)return "Membro não encontrado.";JSONObject u=m.optJSONObject("user");return "Usuário: "+(u==null?target:u.optString("username",target))+"\nID: "+target+"\nEntrada: "+m.optString("joined_at","Não disponível");}
 case "serverinfo":{
 JSONObject info=call(auth,"GET","/guilds/"+g+"?with_counts=true",null);if(info==null)return "Não foi possível consultar o servidor.";
 return info.optString("name","Servidor")+"\nMembros (aproximado): "+info.optString("approximate_member_count","indisponível")+(stats?"\nDesde que o monitoramento foi ativado neste aparelho:\nMensagens observadas: "+p.getLong("messages:"+g,0)+"\nEntradas: "+p.getLong("joins:"+g,0)+"\nSaídas: "+p.getLong("leaves:"+g,0):"");}
 case "cargo":{
 if(!valid(selfRole)||selfRole.equals(g))return "Nenhum cargo opcional configurado.";
 JSONObject roles=call(auth,"GET","/guilds/"+g+"/roles",null),m=call(auth,"GET","/guilds/"+g+"/members/"+user,null);if(roles==null||m==null)return "Não foi possível consultar os cargos.";
 JSONArray list=roles.optJSONArray("items"),current=m.optJSONArray("roles");JSONObject chosen=null;
 if(list!=null)for(int i=0;i<list.length();i++){JSONObject o=list.optJSONObject(i);if(o!=null&&selfRole.equals(o.optString("id")))chosen=o;}
 if(chosen==null||chosen.optBoolean("managed")||!new java.math.BigInteger(chosen.optString("permissions","0")).equals(java.math.BigInteger.ZERO))return "Cargo opcional precisa ser não gerenciado e sem permissões gerais.";
 boolean has=false;if(current!=null)for(int i=0;i<current.length();i++)if(selfRole.equals(current.optString(i)))has=true;
 if(call(auth,has?"DELETE":"PUT","/guilds/"+g+"/members/"+user+"/roles/"+selfRole,null)==null)return "Discord recusou a alteração do cargo.";
 return has?"Cargo removido.":"Cargo adicionado.";
 }
 }
 if(!mod||!valid(ownerId)||!ownerId.equals(user))return "Comando reservado ao dono do servidor.";
 if(name.equals("resolver")||name.equals("reabrir")){
 String thread=arg(data,"canal",ch);if(!valid(thread))return "Informe o ID da publicação.";
 JSONObject info=call(auth,"GET","/channels/"+thread,null);if(info==null||!g.equals(info.optString("guild_id"))||info.optInt("type")!=11)return "Use em uma publicação válida.";
 String parent=info.optString("parent_id");boolean allowed=false;for(String id:forumIds.split("[\\s,]+"))if(valid(id)&&id.equals(parent))allowed=true;
 if(!allowed)return "Fórum não configurado no DK Bot.";
 JSONObject forum=call(auth,"GET","/channels/"+parent,null);if(forum==null||forum.optInt("type")!=15)return "Canal não é um fórum.";
 if(call(auth,"PATCH","/channels/"+thread,j("archived",name.equals("resolver"),"locked",name.equals("resolver")))==null)return "Discord recusou a ação.";
 audit("Fórum: "+name+" · publicação "+thread);return "Publicação "+(name.equals("resolver")?"arquivada.":"reaberta.");
 }
 if(name.equals("clear")){
 int n=Integer.parseInt(arg(data,"quantidade","0"));if(n<1||n>50||!valid(ch))return "Informe de 1 a 50.";
 JSONObject messages=call(auth,"GET","/channels/"+ch+"/messages?limit="+n,null);if(messages==null)return "Não foi possível consultar as mensagens.";
 JSONArray rows=messages.optJSONArray("items"),ids=new JSONArray();long limit=System.currentTimeMillis()-14L*86400000+60000;
 if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject m=rows.optJSONObject(i);if(m==null)continue;String id=m.optString("id");if(valid(id)&&(Long.parseUnsignedLong(id)>>>22)+1420070400000L>limit)ids.put(id);}
 if(ids.length()==0)return "Nenhuma mensagem recente elegível.";
 JSONObject result=ids.length()==1?call(auth,"DELETE","/channels/"+ch+"/messages/"+ids.getString(0),null):call(auth,"POST","/channels/"+ch+"/messages/bulk-delete",j("messages",ids));
 if(result==null)return "Discord recusou a limpeza.";audit("Limpeza: "+ids.length()+" mensagens · canal "+ch);return ids.length()+" mensagens removidas.";
 }
 if(name.equals("unban"))target=arg(data,"id","");
 if(!valid(target)||target.equals(ownerId)||target.equals(botId))return "Membro inválido ou protegido.";
 String key="warn:"+g+":"+target;
 if(name.equals("avisos"))return "Advertências: "+p.getInt(key,0);
 if(name.equals("warn")){
 if(call(auth,"GET","/guilds/"+g+"/members/"+target,null)==null)return "Membro não encontrado.";
 int count=p.getInt(key,0)+1;p.edit().putInt(key,count).apply();audit("Advertência "+count+" · membro "+target+" · "+reason);return "Advertência registrada. Total: "+count;}
 JSONObject result=null;
 switch(name){
 case "timeout":int min=Integer.parseInt(arg(data,"minutos","0"));if(min<1||min>40320)return "Use de 1 a 40320 minutos.";result=call(auth,"PATCH","/guilds/"+g+"/members/"+target,j("communication_disabled_until",java.time.Instant.now().plusSeconds(min*60L).toString()));break;
 case "untimeout":result=call(auth,"PATCH","/guilds/"+g+"/members/"+target,j("communication_disabled_until",JSONObject.NULL));break;
 case "kick":result=call(auth,"DELETE","/guilds/"+g+"/members/"+target,null);break;
 case "ban":result=call(auth,"PUT","/guilds/"+g+"/bans/"+target,j("delete_message_seconds",0));break;
 case "unban":result=call(auth,"DELETE","/guilds/"+g+"/bans/"+target,null);break;
 default:return "Comando desconhecido.";
 }
 if(result==null)return "Discord recusou a ação. Confira as permissões e a hierarquia.";
 audit("Moderação /"+name+" · membro "+target+" · "+reason);return "Ação concluída.";
 }
 @Override public void onDestroy(){closed=true;running=false;if(ws!=null)ws.cancel();if(loop!=null)loop.shutdownNow();if(rest!=null)rest.shutdownNow();if(p.getBoolean("enabled",false))p.edit().putString("status","Serviço encerrado pelo sistema.").apply();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}