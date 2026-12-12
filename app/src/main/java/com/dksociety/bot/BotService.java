package com.dksociety.bot;
import android.app.*;import android.content.*;import android.os.*;import java.util.*;import java.util.concurrent.*;import org.json.*;import okhttp3.*;
public class BotService extends Service {
 static volatile boolean running=false; SharedPreferences p; ScheduledExecutorService loop; ExecutorService rest,aiExecutor,imageExecutor;volatile boolean nsfwWatch,nsfwDelete,nsfwPunish;volatile int nsfwMinutes=60;volatile long imageGeneration=0;ImageModerator imageModerator;volatile boolean aiEnabled=false;volatile String groqKey="",aiChannel="",aiStyle="";final LinkedHashMap<String,Long> aiUsers=new LinkedHashMap<>();long aiLast=0,aiBlockedUntil=0;
 final OkHttpClient wsClient=new OkHttpClient.Builder().readTimeout(0,TimeUnit.MILLISECONDS).build();
 final OkHttpClient http=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).callTimeout(15,TimeUnit.SECONDS).build();
 WebSocket ws;ScheduledFuture<?> heartbeat,retry;boolean ack=true;volatile String token="";String session="",resumeUrl="";Integer seq=null;long generation=0;int attempts=0;volatile boolean closed=false;String guild,welcome,template,role,help;boolean members,commands,privateWelcome,personality,spamWatch,spamDelete;String botId="",custom; final LinkedHashMap<String,ArrayDeque<Long>> activity=new LinkedHashMap<>(); final HashMap<String,Long> spamAlerts=new HashMap<>();long lastReply=0;long restBlockedUntil=0;volatile String ownerId="";String logChannel="",warnChannel="",punishChannel="",alertChannel="",memberChannel="";boolean mod,raidWatch,filterLinks,filterDelete,logEdits;String bannedWords="";final ArrayDeque<Long> joins=new ArrayDeque<>();long raidAlert=0;ScheduledFuture<?> publisher;boolean slash,stats;String appId="",selfRole="",decksUrl="",forumIds="",blockedDomains="";long observedMessages=0,observedJoins=0,observedLeaves=0;String publicChannel="",adminChannel="";boolean autoPunish,mentionWatch;int spamMinutes,mentionMinutes,thirdMinutes,fourthMinutes,laterMinutes;final LinkedHashMap<String,Long> infractions=new LinkedHashMap<>();
 static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
 static JSONObject j(Object... kv){JSONObject x=new JSONObject();try{for(int i=0;i<kv.length;i+=2)x.put((String)kv[i],kv[i+1]==null?JSONObject.NULL:kv[i+1]);}catch(Exception ignored){}return x;}
 @Override public IBinder onBind(Intent i){return null;}
 @Override public void onCreate(){super.onCreate();p=Vault.p(this);loop=Executors.newSingleThreadScheduledExecutor();rest=Executors.newSingleThreadExecutor();imageExecutor=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(8));imageModerator=new ImageModerator(this);aiExecutor=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<Runnable>(2));NotificationManager n=getSystemService(NotificationManager.class);n.createNotificationChannel(new NotificationChannel("bot","DK Bot em execução",NotificationManager.IMPORTANCE_LOW));}
 Notification note(String s){PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,BotService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);return new Notification.Builder(this,"bot").setSmallIcon(android.R.drawable.stat_notify_sync).setContentTitle("DK Bot · Dek").setContentText(s).setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(null,"Parar",stop).build()).build();}
 void status(String s){p.edit().putString("status",s).apply();getSystemService(NotificationManager.class).notify(42,note(s));}
 synchronized void log(String s){String old=p.getString("log","");String line=new java.text.SimpleDateFormat("HH:mm:ss",Locale.getDefault()).format(new Date())+"  "+s+"\n"+old;p.edit().putString("log",line.substring(0,Math.min(5000,line.length()))).apply();}
 @Override public int onStartCommand(Intent i,int flags,int id){if(i!=null&&"STOP".equals(i.getAction())){p.edit().putBoolean("enabled",false).apply();stopSelf();return START_NOT_STICKY;}if(i!=null&&"PUBLISH".equals(i.getAction())&&running){enqueue(()->publish(false));return START_STICKY;}if(!p.getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY;}startForeground(42,note("Conectando…"));running=true;loop.execute(()->{try{imageGeneration++;token=Vault.token(this);guild=p.getString("guild","");nsfwWatch=p.getBoolean("nsfwWatch",false);nsfwDelete=p.getBoolean("nsfwDelete",false);nsfwPunish=p.getBoolean("nsfwPunish",false);nsfwMinutes=Math.max(1,Math.min(40320,p.getInt("nsfwMinutes",60)));p.edit().putString("imageStatus",nsfwWatch?"Carregando modelo…":"Desativado").apply();log("Imagens: detecção "+(nsfwWatch?"ativada; iniciando modelo.":"desativada."));if(nsfwWatch){final long imgGen=imageGeneration;try{imageExecutor.execute(()->{if(closed||imageGeneration!=imgGen)return;String state;try{imageModerator.check();state="Modelo local pronto.";}catch(Exception|LinkageError e){state="Falha: "+ImageModerator.failure(e);}if(!closed&&imageGeneration==imgGen){p.edit().putString("imageStatus",state).apply();log("Imagens: "+state);}});}catch(RejectedExecutionException e){p.edit().putString("imageStatus","Fila de análise ocupada; reconecte.").apply();log("Imagens: fila indisponível.");}}aiEnabled=p.getBoolean("aiEnabled",false);aiChannel=p.getString("aiChannel",dkDefault("1580932265746112644"));aiStyle=p.getString("aiStyle","");try{groqKey=Vault.groq(this);}catch(Exception e){groqKey="";log("IA: chave protegida indisponível.");}welcome=p.getString("welcomeChannel","");template=p.getString("welcomeText","");role=p.getString("role","");help=p.getString("help","");members=p.getBoolean("members",false);commands=p.getBoolean("commands",false);privateWelcome=p.getBoolean("privateWelcome",false);personality=p.getBoolean("personality",true);spamWatch=p.getBoolean("spamWatch",false);spamDelete=p.getBoolean("spamDelete",false);custom=p.getString("custom","");mod=p.getBoolean("mod",false);raidWatch=p.getBoolean("raidWatch",false);filterLinks=p.getBoolean("filterLinks",false);filterDelete=p.getBoolean("filterDelete",false);logEdits=p.getBoolean("logEdits",false);bannedWords=p.getString("bannedWords","");logChannel=p.getString("logChannel",dkDefault("1581010478568706140"));warnChannel=p.getString("warnChannel",dkDefault("1581147438805418065"));punishChannel=p.getString("punishChannel",dkDefault("1581149029797199982"));alertChannel=p.getString("alertChannel",dkDefault("1581149232893788230"));memberChannel=p.getString("memberChannel",dkDefault("1581152711301406831"));publicChannel=p.getString("publicChannel","");adminChannel=p.getString("adminChannel",dkDefault("1581010583610859681"));autoPunish=p.getBoolean("autoPunish",false);mentionWatch=p.getBoolean("mentionWatch",false);spamMinutes=p.getInt("spamMinutes",1);mentionMinutes=p.getInt("mentionMinutes",5);thirdMinutes=p.getInt("thirdMinutes",5);fourthMinutes=p.getInt("fourthMinutes",10);laterMinutes=p.getInt("laterMinutes",30);infractions.clear();ownerId="";slash=p.getBoolean("slash",true);stats=p.getBoolean("stats",true);selfRole=p.getString("selfRole","");decksUrl=p.getString("decksUrl","");forumIds=p.getString("forumIds","");blockedDomains=p.getString("blockedDomains","");observedMessages=p.getLong("messages:"+guild,0);observedJoins=p.getLong("joins:"+guild,0);observedLeaves=p.getLong("leaves:"+guild,0);joins.clear();if(publisher!=null)publisher.cancel(false);publisher=loop.scheduleWithFixedDelay(()->publish(true),15,15,TimeUnit.SECONDS);activity.clear();spamAlerts.clear();if(token.isEmpty()||guild.isEmpty())throw new Exception();session="";resumeUrl="";seq=null;attempts=0;if(retry!=null)retry.cancel(false);connect();}catch(Exception e){fatal("Configure o token e o servidor.");}});return START_STICKY;}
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
 case 10: long interval=d.getLong("heartbeat_interval");if(heartbeat!=null)heartbeat.cancel(false);heartbeat=loop.scheduleAtFixedRate(()->beat(),(long)(interval*Math.random()),interval,TimeUnit.MILLISECONDS);if(!session.isEmpty()&&seq!=null)send(j("op",6,"d",j("token",token,"session_id",session,"seq",seq)));else send(j("op",2,"d",j("token",token,"intents",1+((members||raidWatch||stats||(valid(logChannel)||valid(memberChannel)))?2:0)+((commands||aiEnabled||nsfwWatch||spamWatch||mentionWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty()||logEdits||stats)?512:0)+((commands||aiEnabled||nsfwWatch||spamWatch||mentionWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty())?32768:0),"properties",j("os","android","browser","DK Bot","device","DK Bot"))));break;
 case 11:ack=true;break;case 1:send(j("op",1,"d",seq));break;case 7:reconnect(5000);break;case 9:if(!x.optBoolean("d",false)){session="";seq=null;resumeUrl="";}reconnect(5000+(long)(Math.random()*3000));break;
 case 0: String type=x.optString("t");if("READY".equals(type)){botId=d.getJSONObject("user").optString("id");session=d.optString("session_id");resumeUrl=d.optString("resume_gateway_url");attempts=0;status("Online · "+d.getJSONObject("user").optString("username","Dek"));log("Conexão estabelecida.");JSONObject app=d.optJSONObject("application");appId=app==null?botId:app.optString("id",botId);if(slash)registerSlash();}else if("RESUMED".equals(type)){attempts=0;status("Online · reconectado");log("Sessão retomada.");}else if(d!=null&&"GUILD_CREATE".equals(type)&&guild.equals(d.optString("id"))){ownerId=d.optString("owner_id");}
 else if(d!=null&&"GUILD_UPDATE".equals(type)&&guild.equals(d.optString("id"))){ownerId=d.optString("owner_id",ownerId);}
 else if(d!=null&&guild.equals(d.optString("guild_id"))){
 if((members||raidWatch||stats||(valid(logChannel)||valid(memberChannel)))&&"GUILD_MEMBER_ADD".equals(type)){if(stats){observedJoins++;p.edit().putLong("joins:"+guild,observedJoins).apply();}if(members||raidWatch||(valid(logChannel)||valid(memberChannel)))join(d);}
 if(stats&&"GUILD_MEMBER_REMOVE".equals(type)){observedLeaves++;p.edit().putLong("leaves:"+guild,observedLeaves).apply();}if((members||(valid(logChannel)||valid(memberChannel)))&&"GUILD_MEMBER_REMOVE".equals(type)){JSONObject u=d.optJSONObject("user");if(u!=null)recordTo(memberChannel,"Membro saiu",0x99AAB5,"**Usuário:** "+u.optString("username")+"\n**ID:** "+u.optString("id"));}
 if("MESSAGE_CREATE".equals(type)){if(nsfwWatch)scanAttachments(d);JSONObject a=d.optJSONObject("author");if(stats&&a!=null&&!a.optBoolean("bot")&&!d.has("webhook_id")){observedMessages++;p.edit().putLong("messages:"+guild,observedMessages).apply();}if(commands||aiEnabled||spamWatch||mentionWatch||mod||filterLinks||!bannedWords.isEmpty()||!blockedDomains.isEmpty())message(d);}if(slash&&"INTERACTION_CREATE".equals(type))interaction(d);
 if(logEdits&&("MESSAGE_DELETE".equals(type)||"MESSAGE_DELETE_BULK".equals(type)||("MESSAGE_UPDATE".equals(type)&&d.has("content"))))audit(("MESSAGE_UPDATE".equals(type)?"Mensagem editada":"MESSAGE_DELETE_BULK".equals(type)?"Mensagens excluídas":"Mensagem excluída")+" · canal "+d.optString("channel_id")+" · "+d.optString("id","lote"));
 }break;
 }}catch(Exception e){log("Evento inválido ignorado.");}}
 void lost(int code){if(code==4004||code==4010||code==4011||code==4012||code==4013||code==4014){fatal(code==4004?"Token inválido.":"Conexão recusada: confira os intents no portal ("+code+").");return;}if(code==4007||code==4009){session="";seq=null;resumeUrl="";}reconnect(Math.min(120000,5000L*(1L<<Math.min(attempts++,4))));}
 void reconnect(long delay){if(closed)return;generation++;if(heartbeat!=null)heartbeat.cancel(false);if(ws!=null)ws.cancel();if(retry!=null)retry.cancel(false);status("Reconectando automaticamente…");retry=loop.schedule(()->connect(),delay,TimeUnit.MILLISECONDS);}
 void fatal(String s){log(s);status(s);p.edit().putBoolean("enabled",false).apply();stopSelf();}
 String dkDefault(String channel){return "1580924959390302210".equals(guild)?channel:"";}
 boolean valid(String x){return x!=null&&x.matches("[0-9]{15,22}");}
 void join(JSONObject d){
 JSONObject u=d.optJSONObject("user");if(u==null||u.optBoolean("bot"))return;String id=u.optString("id");if(!valid(id))return;
 if(raidWatch){long now=System.currentTimeMillis();while(!joins.isEmpty()&&now-joins.peekFirst()>30000)joins.removeFirst();joins.addLast(now);if(joins.size()>=5&&now-raidAlert>60000){raidAlert=now;recordTo(alertChannel,"Possível raid",0xED4245,"Cinco ou mais entradas em 30 segundos. Análise manual necessária.");}}
 final String auth=token,g=guild,name=u.optString("username",id),joined=d.optString("joined_at","");final boolean welcomeEnabled=members&&privateWelcome&&!template.isEmpty();final String msg=template,autoRole=role;
 try{rest.execute(()->{
 if(closed||!auth.equals(token)||!g.equals(guild))return;
 boolean delivered=welcomeEnabled&&dm(auth,id,"",msg.replace("{user}","<@"+id+">"),0x2485FF);
 String created="Indisponível";try{created=discordDate((Long.parseUnsignedLong(id)>>>22)+1420070400000L);}catch(Exception ignored){}
 String entry=discordDate(System.currentTimeMillis());try{entry=discordDate(java.time.Instant.parse(joined).toEpochMilli());}catch(Exception ignored){}
 recordTo(memberChannel,"Novo membro",0x23A559,"**Usuário:** "+name+"\n**ID:** "+id+"\n**Conta criada:** "+created+"\n**Entrada:** "+entry+"\n**Boas-vindas no privado:** "+(!welcomeEnabled?"Desativadas":delivered?"Enviadas":"Não entregues"));
 if(members&&valid(autoRole))call(auth,"PUT","/guilds/"+g+"/members/"+id+"/roles/"+autoRole,null);
 });}catch(RejectedExecutionException ignored){}
 }
 String discordDate(long ms){return "<t:"+(ms/1000)+":f>";}
 boolean dm(String auth,String id,String title,String body,int color){
 JSONObject channel=call(auth,"POST","/users/@me/channels",j("recipient_id",id));if(channel==null||!valid(channel.optString("id")))return false;
 JSONObject embed=j("description",body,"color",color);if(!title.isEmpty())try{embed.put("title",title);}catch(Exception ignored){}
 return call(auth,"POST","/channels/"+channel.optString("id")+"/messages",j("embeds",new JSONArray().put(embed),"allowed_mentions",j("parse",new JSONArray())))!=null;
 }
 String norm(String s){return java.text.Normalizer.normalize(s.toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").trim();}
 void message(JSONObject d){
 JSONObject a=d.optJSONObject("author");if(a==null||a.optBoolean("bot")||d.has("webhook_id"))return;
 String ch=d.optString("channel_id"),user=a.optString("id"),mid=d.optString("id"),content=d.optString("content").trim();
 if(!valid(ch)||!valid(user))return;
 long now=System.currentTimeMillis();
 if(mod&&content.startsWith("!")&&moderate(ch,user,content))return;
 boolean protectedUser=user.equals(ownerId);
 if(!protectedUser){
  String normalized=norm(content),reason="";boolean suspicious=false;
  if(blockedDomain(content)){reason="Domínio bloqueado; análise manual";suspicious=true;}
  else if(filterLinks&&normalized.matches("(?s).*(discord\\.gg/|discord(?:app)?\\.com/invite/).*"))reason="Convite não autorizado";
  else for(String word:bannedWords.split("\n")){String w=norm(word);if(!w.isEmpty()&&normalized.contains(w)){reason="Palavra ou frase bloqueada";break;}}
  JSONArray mentions=d.optJSONArray("mentions"),roleMentions=d.optJSONArray("mention_roles");
  int count=(mentions==null?0:mentions.length())+(roleMentions==null?0:roleMentions.length());
  boolean mass=mentionWatch&&(count>=5||d.optBoolean("mention_everyone"));
  boolean flood=false;
  if(spamWatch){String k=ch+":"+user;ArrayDeque<Long> q=activity.computeIfAbsent(k,x->new ArrayDeque<>());while(!q.isEmpty()&&now-q.peekFirst()>15000)q.removeFirst();q.addLast(now);while(q.size()>20)q.removeFirst();flood=q.size()>=6;if(activity.size()>500){String old=activity.keySet().iterator().next();activity.remove(old);}}
  if(suspicious||!reason.isEmpty()||mass||flood){
   String why=!reason.isEmpty()?reason:mass?"Excesso de menções":"Spam ou flood";
   int initial=suspicious?0:mass?mentionMinutes:flood?spamMinutes:0;
   boolean delete=suspicious||!reason.isEmpty()?filterDelete:mass?filterDelete:spamDelete;
   String k=user;long last=infractions.getOrDefault(k,0L);
   if(now-last>=30000){infractions.put(k,now);if(infractions.size()>1000)infractions.remove(infractions.keySet().iterator().next());log("Detecção · "+why+" · membro "+user+" · canal "+ch);automatic(user,ch,mid,why,initial,delete,suspicious);}
   return;
  }
 }
 if(aiEnabled&&valid(aiChannel)&&aiChannel.equals(ch)&&(!valid(publicChannel)||publicChannel.equals(ch))&&valid(botId)&&(content.contains("<@"+botId+">")||content.contains("<@!"+botId+">"))){String question=content.replace("<@"+botId+">","").replace("<@!"+botId+">","").trim();if(question.isEmpty()){post(ch,"Opa! Me faça uma pergunta.");return;}askMention(user,ch,question);return;}
 if(!commands||now-lastReply<1500||(valid(publicChannel)&&!publicChannel.equals(ch)))return;
 String cmd=norm(content),answer=null;
 if(cmd.equals("!ping"))answer="Dek está online!";
 else if(cmd.equals("!comandos"))answer="!ping · !ajuda · !comandos. Também pode me mencionar para conversar.";
 else if(cmd.equals("!sobre"))answer="Sou o Dek, assistente da DK Society.";
 else if(cmd.equals("!piada")&&personality)answer="Meu PS4 pediu espaço. Acho que nosso relacionamento está ficando complicado.";
 else if(cmd.equals("!ajuda"))answer=helpAnswer("");
  else if(cmd.startsWith("!ajuda "))answer=helpAnswer(cmd.substring(7));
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
 Request.Builder b=new Request.Builder().url("https://discord.com/api/v10"+path).header("Authorization","Bot "+auth).header("User-Agent","DiscordBot (https://github.com/deckps/decks, 1.7.1)");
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

 void audit(String s){int color=0x2485FF;String low=norm(s);if(low.contains("ban")||low.contains("kick")||low.contains("expuls"))color=0xED4245;else if(low.contains("timeout")||low.contains("castigo"))color=0xE67E22;else if(low.contains("advertencia")||low.contains("spam")||low.contains("filtro"))color=0xF0B232;record("Atividade da administração",color,s);}
 void record(String title,int color,String s){recordTo(logChannel,title,color,s);}
 void recordTo(String destination,String title,int color,String s){
 log(title+" · "+s.replace("\n"," · "));final String channel=valid(destination)?destination:logChannel,auth=token,g=guild;if(!valid(channel)){log("Registro apenas local: canal de destino não configurado.");return;}
 try{rest.execute(()->{if(!privateTextChannel(auth,g,channel)){log("Registro remoto ignorado: canal "+channel+" inválido, inacessível ou @everyone pode ver.");return;}
 JSONObject delivered=call(auth,"POST","/channels/"+channel+"/messages",j("embeds",new JSONArray().put(j("title",title,"description",s.length()>3500?s.substring(0,3500):s,"color",color,"timestamp",java.time.Instant.now().toString(),"footer",j("text","DK Society · Registros"))),"allowed_mentions",j("parse",new JSONArray())));
 if(delivered==null)log("Registro remoto não confirmado · canal "+channel);
 });}catch(RejectedExecutionException ignored){}
 }
 boolean privateTextChannel(String auth,String g,String channel){
 if(!valid(channel))return false;JSONObject ch=call(auth,"GET","/channels/"+channel,null);if(ch==null||!g.equals(ch.optString("guild_id"))||ch.optInt("type")!=0)return false;
 JSONArray list=ch.optJSONArray("permission_overwrites");if(list!=null)for(int i=0;i<list.length();i++){JSONObject o=list.optJSONObject(i);if(o!=null&&g.equals(o.optString("id"))){try{return new java.math.BigInteger(o.optString("deny","0")).testBit(10)&&!new java.math.BigInteger(o.optString("allow","0")).testBit(10);}catch(Exception ignored){return false;}}}return false;
 }
 // 0 = membro comum; 1 = protegido; 2 = permissões não verificadas.
 boolean staffProtected(String auth,String g,String user,JSONObject member){return staffProtection(auth,g,user,member)!=0;}
 int staffProtection(String auth,String g,String user,JSONObject member){
 if(user.equals(botId)||user.equals(ownerId)){log("Proteção: dono do servidor ou próprio bot.");return 1;}
 if(!valid(ownerId)){JSONObject info=call(auth,"GET","/guilds/"+g,null);String owner=info==null?"":info.optString("owner_id");if(!valid(owner)){log("Proteção: dono do servidor não verificado.");return 2;}if(g.equals(guild))ownerId=owner;if(user.equals(owner)){log("Proteção: dono confirmado pela API.");return 1;}}
 if(member==null){log("Proteção: não foi possível consultar o membro.");return 2;}
 JSONObject roles=call(auth,"GET","/guilds/"+g+"/roles",null);if(roles==null){log("Proteção: consulta de cargos indisponível.");return 2;}
 JSONArray list=roles.optJSONArray("items"),current=member.optJSONArray("roles");if(list==null||current==null){log("Proteção: dados de cargos incompletos.");return 2;}
 HashSet<String> mine=new HashSet<>();mine.add(g);for(int i=0;i<current.length();i++){String id=current.optString(i);if(!valid(id))return 2;mine.add(id);}
 try{for(int i=0;i<list.length();i++){JSONObject r=list.optJSONObject(i);if(r!=null&&mine.remove(r.optString("id"))){java.math.BigInteger bits=new java.math.BigInteger(r.getString("permissions"));if(bits.signum()<0)return 2;int[] protectedBits={1,2,3,5,13,28,34,40};String[] protectedNames={"Expulsar membros","Banir membros","Administrador","Gerenciar servidor","Gerenciar mensagens","Gerenciar cargos","Gerenciar tópicos","Moderar membros"};for(int n=0;n<protectedBits.length;n++)if(bits.testBit(protectedBits[n])){log("Proteção: cargo "+r.optString("name",r.optString("id"))+" · "+protectedNames[n]+" (bit "+protectedBits[n]+").");return 1;}}}}catch(Exception e){log("Proteção: permissões inválidas.");return 2;}
 if(!mine.isEmpty()){log("Proteção: faltam cargos na consulta.");return 2;}return 0;
 }
 int warningCount(String g,String user,boolean add){
 String key="warnings24:"+g+":"+user;long now=System.currentTimeMillis();JSONArray active=new JSONArray();
 try{JSONArray old=new JSONArray(p.getString(key,"[]"));for(int i=0;i<old.length();i++){long t=old.optLong(i,0);if(t>0&&t<=now&&now-t<86400000L)active.put(t);}}catch(Exception ignored){}
 if(add)active.put(now);p.edit().putString(key,active.toString()).apply();return active.length();
 }
 int progressive(int count){return count>=5?laterMinutes:count==4?fourthMinutes:count==3?thirdMinutes:0;}
 boolean timeoutMember(String auth,String g,String user,JSONObject member,int minutes){
 if(minutes<=0)return false;java.time.Instant until=java.time.Instant.now().plusSeconds(minutes*60L);
 try{java.time.Instant existing=java.time.Instant.parse(member.optString("communication_disabled_until"));if(existing.isAfter(until))return true;}catch(Exception ignored){}
 return call(auth,"PATCH","/guilds/"+g+"/members/"+user,j("communication_disabled_until",until.toString()))!=null;
 }
 String warning(String auth,String g,String user,JSONObject member,String reason,int initial,boolean progress,String actor){
 int count=warningCount(g,user,true),minutes=Math.max(initial,progress?progressive(count):0);
 boolean punished=minutes>0&&timeoutMember(auth,g,user,member,minutes);
 String detail="**Motivo:** "+reason+"\n**Advertências ativas:** "+count+"\nCada advertência expira após 24 horas."+(minutes>0?"\n**Castigo:** "+(punished?minutes+" min (ou castigo anterior mais longo)":"Não aplicado; confira permissões."):"");
 boolean sent=dm(auth,user,punished?"Castigo temporário":"Advertência recebida",detail,punished?0xE67E22:0xF0B232);
 String report="**Membro:** "+user+"\n**Responsável:** "+(actor.isEmpty()?"Dek (automático)":actor)+"\n"+detail+"\n**Aviso privado:** "+(sent?"Enviado":"Não entregue");
 recordTo(warnChannel,"Advertência",0xF0B232,report);
 if(punished)recordTo(punishChannel,"Castigo temporário",0xE67E22,report);
 return "Advertência registrada. Ativas: "+count+(minutes>0?punished?". Castigo aplicado.":". Castigo não aplicado.":"")+".";
 }

 final LinkedHashMap<String,Boolean> scannedImages=new LinkedHashMap<>();
 void scanAttachments(JSONObject d){
 if(closed||!nsfwWatch||!guild.equals(d.optString("guild_id")))return;
 JSONObject a=d.optJSONObject("author");if(a==null||a.optBoolean("bot")||d.has("webhook_id"))return;
 String user=a.optString("id"),ch=d.optString("channel_id"),mid=d.optString("id");if(!valid(user)||!valid(ch)||!valid(mid)||user.equals(ownerId)||user.equals(botId))return;
 JSONArray attachments=d.optJSONArray("attachments");if(attachments==null||attachments.length()==0)return;
 if(scannedImages.containsKey(mid))return;scannedImages.put(mid,true);if(scannedImages.size()>1000)scannedImages.remove(scannedImages.keySet().iterator().next());
 ArrayList<String> urls=new ArrayList<>();for(int i=0;i<attachments.length()&&urls.size()<4;i++){JSONObject at=attachments.optJSONObject(i);if(at==null)continue;String mime=at.optString("content_type").toLowerCase(Locale.ROOT).split(";")[0].trim();if(!Arrays.asList("image/jpeg","image/png","image/webp").contains(mime))continue;long size=at.optLong("size",0);if(size<=0||size>ImageModerator.MAX_BYTES){log("Imagens: anexo fora do limite de análise.");continue;}String url=at.optString("url");if(ImageModerator.allowed(url))urls.add(url);}
 if(urls.isEmpty())return;String g=guild,auth=token;long gen=imageGeneration;
 try{imageExecutor.execute(()->{
 if(!imageActive(g,auth,gen))return;float explicit=0,suggestive=0;int analyzed=0;
 for(String url:urls){if(!imageActive(g,auth,gen))return;try{float[] scores=imageModerator.score(url);explicit=Math.max(explicit,scores[1]+scores[3]);suggestive=Math.max(suggestive,scores[4]);analyzed++;}catch(Exception|LinkageError e){log("Imagens: anexo não analisado · "+e.getClass().getSimpleName()+".");}}
 if(analyzed==0||!imageActive(g,auth,gen))return;
 log("Imagens: "+analyzed+" anexo(s) analisado(s) · mensagem "+mid);
 if(explicit<0.70f&&suggestive<0.85f)return;
 final float score=explicit,soft=suggestive;
 try{rest.execute(()->imageDecision(g,auth,gen,user,ch,mid,score,soft));}catch(RejectedExecutionException ignored){}
 });}catch(RejectedExecutionException e){log("Imagens: fila de análise cheia; anexo não analisado.");}
 }
 boolean imageActive(String g,String auth,long gen){return !closed&&nsfwWatch&&gen==imageGeneration&&g.equals(guild)&&auth.equals(token);}
 void imageDecision(String g,String auth,long gen,String user,String ch,String mid,float explicit,float suggestive){
 if(!imageActive(g,auth,gen))return;
 boolean high=explicit>=0.98f;String detail="**Membro:** "+user+"\n**Canal:** <#"+ch+">\n**Mensagem:** "+mid+"\n**Pontuação explícita:** "+Math.round(explicit*100)+"%\n**Pontuação sugestiva:** "+Math.round(suggestive*100)+"%\nResultado estimado; confirme antes de banir.";
 boolean deleted=false,punished=false;
 if(high&&(nsfwDelete||nsfwPunish)){
 JSONObject member=call(auth,"GET","/guilds/"+g+"/members/"+user,null);
 int protection=staffProtection(auth,g,user,member);
 if(!imageActive(g,auth,gen))return;
 if(protection==0){
 if(nsfwDelete)deleted=call(auth,"DELETE","/channels/"+ch+"/messages/"+mid,null)!=null;
 if(nsfwPunish&&imageActive(g,auth,gen)){
 int duration=nsfwMinutes;punished=timeoutMember(auth,g,user,member,duration);
 if(punished){dm(auth,user,"Castigo temporário","Possível conteúdo sexual explícito identificado automaticamente. Castigo: "+duration+" min (ou anterior mais longo). Se discordar, procure a equipe.",0xE67E22);recordTo(punishChannel,"Castigo temporário · imagens",0xE67E22,detail+"\n**Castigo:** "+duration+" min (ou anterior mais longo).");}
 }
 detail+="\n**Exclusão:** "+(nsfwDelete?(deleted?"Aplicada":"Não confirmada"):"Desativada")+"\n**Castigo:** "+(nsfwPunish?(punished?"Aplicado":"Não confirmado"):"Desativado");
 }else detail+="\nMembro protegido ou permissões não verificadas. Nenhuma ação automática.";
 }else detail+="\nSomente alerta para revisão da equipe.";
 if(imageActive(g,auth,gen))recordTo(alertChannel,high?"Possível conteúdo explícito":"Imagem suspeita · revisar",high?0xED4245:0xF0B232,detail);
 }

 void automatic(String user,String ch,String mid,String reason,int initial,boolean delete,boolean suspicious){
 String auth=token,g=guild;try{rest.execute(()->{if(closed||!auth.equals(token)||!g.equals(guild))return;
 JSONObject member=call(auth,"GET","/guilds/"+g+"/members/"+user,null);
 int protection=staffProtection(auth,g,user,member);
 if(protection==1){if(user.equals(ownerId)||user.equals(botId))return;recordTo(alertChannel,"Infração detectada · membro protegido",0xF0B232,"**Membro:** "+user+"\n**Canal:** <#"+ch+">\n**Motivo:** "+reason+"\nProteção de moderação ativa. Nenhuma mensagem apagada e nenhuma punição aplicada. Confira o motivo da proteção nos registros locais do DK Bot.");return;}
 if(protection==2){recordTo(alertChannel,"Infração detectada · revisar",0xF0B232,"**Membro:** "+user+"\n**Canal:** <#"+ch+">\n**Motivo:** "+reason+"\nPermissões não verificadas. Nenhuma mensagem apagada e nenhuma punição aplicada.");return;}
 if(delete&&valid(mid))call(auth,"DELETE","/channels/"+ch+"/messages/"+mid,null);
 boolean auto=autoPunish&&!suspicious;
 recordTo(alertChannel,suspicious?"Link suspeito · revisar":"Infração detectada",0xF0B232,"**Membro:** "+user+"\n**Canal:** <#"+ch+">\n**Motivo:** "+reason+(auto?"\nAdvertência automática solicitada.":"\nNenhuma punição automática aplicada."));
 if(auto)warning(auth,g,user,member,reason,initial,true,"");
 });}catch(RejectedExecutionException ignored){}
 }
 boolean moderate(String ch,String user,String content){
 String[] a=content.trim().split("\\s+",4);String cmd=norm(a[0]);
 if(!Arrays.asList("!mod","!warn","!avisar","!avisos","!timeout","!silenciar","!untimeout","!dessilenciar","!kick","!expulsar","!ban","!banir","!unban","!desbanir","!clear","!limpar").contains(cmd))return false;
 if(valid(ownerId)&&ownerId.equals(user)&&valid(adminChannel)&&adminChannel.equals(ch))post(ch,"Use os comandos / para moderação no canal privado.");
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
 arr.put(slashCmd("ajuda","Orientações da comunidade",null,opt("pergunta","Pergunta opcional; se a IA estiver ativa, enviada à Groq",3,false)));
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
 arr.put(slashCmd("clear","Limpar mensagens recentes","0",opt("quantidade","De 1 a 50",4,true),opt("canal","ID do canal a limpar",3,true)));
 arr.put(slashCmd("aviso","Preparar publicação oficial com prévia","0",
 limitOpt("canal","Canal de publicação",7,true,0,0),
 limitOpt("titulo","Título personalizado",3,true,1,150),
 limitOpt("mensagem","Texto da publicação",3,true,1,3500),
 noticeType(),
 limitOpt("link","URL opcional do botão",3,false,1,512),
 limitOpt("botao","Nome do botão (opcional)",3,false,1,80)));
 arr.put(slashCmd("resolver","Arquivar publicação de um fórum configurado","0",opt("canal","ID da publicação (opcional)",3,false)));
 arr.put(slashCmd("reabrir","Reabrir publicação de um fórum configurado","0",opt("canal","ID da publicação (opcional)",3,false)));
 String auth=token,g=guild,application=appId;
 try{rest.execute(()->{
 if(closed||!auth.equals(token))return;
 try{Request rq=new Request.Builder().url("https://discord.com/api/v10/applications/"+application+"/guilds/"+g+"/commands").header("Authorization","Bot "+auth).header("User-Agent","DiscordBot (https://github.com/deckps/decks, 1.7.1)").put(RequestBody.create(arr.toString(),JSON)).build();
 try(Response r=http.newCall(rq).execute()){log(r.isSuccessful()?"Comandos / registrados no servidor.":"Registro de comandos / recusado ("+r.code()+").");}
 }catch(Exception e){log("Falha de rede ao registrar comandos /.");}
 });}catch(RejectedExecutionException ignored){}
 }
 String arg(JSONObject data,String key,String fallback){JSONArray opts=data.optJSONArray("options");if(opts!=null)for(int i=0;i<opts.length();i++){JSONObject o=opts.optJSONObject(i);if(o!=null&&key.equals(o.optString("name")))return o.optString("value",fallback);}return fallback;}
 void interaction(JSONObject d){
 if(d.optInt("type")==3){noticeClick(d);return;}
 if(d.optInt("type")!=2||!appId.equals(d.optString("application_id")))return;
 JSONObject data=d.optJSONObject("data"),member=d.optJSONObject("member");if(data==null||member==null)return;
 JSONObject u=member.optJSONObject("user");if(u==null)return;String user=u.optString("id"),iid=d.optString("id"),it=d.optString("token"),ch=d.optString("channel_id"),auth=token,g=guild,application=appId;
 if(!valid(user)||!valid(iid)||!valid(application)||!it.matches("[A-Za-z0-9_\\-\\.]{20,512}"))return;
 JSONObject payload=j("type",5,"data",j("flags",64)); 
 Request rq=new Request.Builder().url("https://discord.com/api/v10/interactions/"+iid+"/"+it+"/callback").post(RequestBody.create(payload.toString(),JSON)).build();
 http.newCall(rq).enqueue(new Callback(){
 public void onFailure(Call call,java.io.IOException ex){log("Falha ao confirmar comando /.");}
 public void onResponse(Call call,Response r){try(Response response=r){if(!response.isSuccessful()){log("Comando / não confirmado ("+response.code()+").");return;}
 try{ExecutorService worker=aiEnabled&&"ajuda".equals(data.optString("name"))&&!arg(data,"pergunta","").trim().isEmpty()?aiExecutor:rest;worker.execute(()->{if("aviso".equals(data.optString("name"))){noticePreview(auth,g,ch,user,application,it,data);return;}String result;try{result=closed||!auth.equals(token)||!g.equals(guild)?"Configuração mudou. Tente novamente.":slashResult(auth,g,ch,user,data);}catch(Exception e){result="Não foi possível executar o comando.";}
 try{JSONObject reply=j("content",result.length()>1900?result.substring(0,1900):result,"allowed_mentions",j("parse",new JSONArray()));Request req=new Request.Builder().url("https://discord.com/api/v10/webhooks/"+application+"/"+it+"/messages/@original").patch(RequestBody.create(reply.toString(),JSON)).build();try(Response res=http.newCall(req).execute()){if(!res.isSuccessful())log("Falha ao responder comando /.");}}catch(Exception ignored){log("Falha de rede ao responder comando /.");}
 });}catch(RejectedExecutionException ignored){noticePatch(application,it,j("content","Estou ocupado agora. Tente novamente em instantes.","allowed_mentions",j("parse",new JSONArray())));}
 }}
 });
 }

 JSONObject limitOpt(String name,String desc,int type,boolean required,int min,int max){
 JSONObject o=opt(name,desc,type,required);try{if(type==3){o.put("min_length",min);o.put("max_length",max);}else if(type==7)o.put("channel_types",new JSONArray().put(0).put(5));}catch(Exception ignored){}return o;
 }
 JSONObject noticeType(){JSONObject o=opt("tipo","Normal (padrão), importante ou crítico",3,false);try{o.put("choices",new JSONArray().put(j("name","Normal","value","normal")).put(j("name","Importante","value","importante")).put(j("name","Crítico","value","critico")));}catch(Exception ignored){}return o;}
 static class NoticeDraft{
 String user,guild,channel,source,application,auth,nonce;JSONObject panel;long expires;
 }
 final LinkedHashMap<String,NoticeDraft> notices=new LinkedHashMap<>();
 JSONArray noMentions(){return new JSONArray();}
 JSONObject noticeRow(JSONObject... buttons){return j("type",1,"components",new JSONArray(Arrays.asList(buttons)));}
 JSONObject noticeText(String text){return j("type",10,"content",text);}
 boolean noticeAuth(String auth,String g,String ch,String user,String app){
 return !closed&&auth.equals(token)&&g.equals(guild)&&app.equals(appId)&&mod&&valid(ownerId)&&ownerId.equals(user)&&valid(adminChannel)&&adminChannel.equals(ch)&&privateTextChannel(auth,g,ch);
 }
 boolean noticePatch(String app,String it,JSONObject payload){
 try{Request req=new Request.Builder().url("https://discord.com/api/v10/webhooks/"+app+"/"+it+"/messages/@original").patch(RequestBody.create(payload.toString(),JSON)).build();try(Response res=http.newCall(req).execute()){return res.isSuccessful();}}catch(Exception e){return false;}
 }
 void noticeStatus(String app,String it,String text,boolean v2){
 JSONObject body=v2?j("flags",32768,"components",new JSONArray().put(noticeText(text)),"allowed_mentions",j("parse",noMentions())):j("content",text,"allowed_mentions",j("parse",noMentions()));
 if(!noticePatch(app,it,body))log("Não foi possível atualizar a prévia do aviso.");
 }
 String noticeEmoji(String auth,String app,String kind,int color){
 // Emojis de aplicação pertencem ao próprio Dek; não reutilizar os IDs de outro bot.
 String name="dk_"+kind;String path="/applications/"+app+"/emojis";
 JSONObject response=call(auth,"GET",path,null);if(response==null)return "";
 JSONArray items=response.optJSONArray("items");if(items==null)return "";
 for(int i=0;i<items.length();i++){JSONObject o=items.optJSONObject(i);if(o!=null&&name.equals(o.optString("name"))&&valid(o.optString("id")))return "<:"+name+":"+o.optString("id")+"> ";}
 try{
 android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(128,128,android.graphics.Bitmap.Config.ARGB_8888);
 android.graphics.Canvas canvas=new android.graphics.Canvas(bitmap);canvas.scale(128f/24f,128f/24f);
 android.graphics.Paint p=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);p.setColor(0xFF000000|color);p.setStyle(android.graphics.Paint.Style.STROKE);p.setStrokeWidth(1.9f);p.setStrokeCap(android.graphics.Paint.Cap.ROUND);p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
 android.graphics.Path q=new android.graphics.Path();
 if(kind.equals("jailbreak")){
 canvas.drawRoundRect(3,10,21,21,2,2,p);q.moveTo(7,10);q.lineTo(7,6);q.cubicTo(7,0.7f,17,0.7f,17,6);canvas.drawPath(q,p);canvas.drawLine(12,14,12,17,p);
 }else if(kind.equals("aviso")){
 q.moveTo(12,3);q.lineTo(22,20);q.lineTo(2,20);q.close();canvas.drawPath(q,p);canvas.drawLine(12,9,12,13,p);canvas.drawPoint(12,17,p);
 }else if(kind.equals("alerta")){
 q.moveTo(8,2);q.lineTo(16,2);q.lineTo(22,8);q.lineTo(22,16);q.lineTo(16,22);q.lineTo(8,22);q.lineTo(2,16);q.lineTo(2,8);q.close();canvas.drawPath(q,p);canvas.drawLine(12,7,12,12,p);canvas.drawPoint(12,16,p);
 }else{
 q.moveTo(3,9);q.lineTo(9,9);q.lineTo(20,4);q.lineTo(20,18);q.lineTo(9,13);q.lineTo(3,13);q.close();canvas.drawPath(q,p);canvas.drawLine(7,13,10,21,p);canvas.drawLine(10,21,13,20,p);canvas.drawLine(13,20,10,14,p);
 }
 java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);bitmap.recycle();
 String image="data:image/png;base64,"+android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
 JSONObject created=call(auth,"POST",path,j("name",name,"image",image));if(created!=null&&valid(created.optString("id")))return "<:"+name+":"+created.optString("id")+"> ";
 }catch(Exception ignored){}return "";
 }
 void noticePreview(String auth,String g,String ch,String user,String app,String it,JSONObject data){
 try{
 if(!noticeAuth(auth,g,ch,user,app)){noticeStatus(app,it,"Use o canal privado de comandos do dono do servidor.",false);return;}
 String dest=arg(data,"canal",""),title=arg(data,"titulo","").replace('\n',' ').replace('\r',' ').trim(),body=arg(data,"mensagem","").trim(),kind=arg(data,"tipo","normal"),link=arg(data,"link","").trim(),label=arg(data,"botao","").trim();
 if(!valid(dest)||title.isEmpty()||title.length()>150||body.isEmpty()||body.length()>3500||label.length()>80||link.length()>512||(!label.isEmpty()&&link.isEmpty())){noticeStatus(app,it,"Confira o título, a mensagem e os campos do botão.",false);return;}
 if(!link.isEmpty()){try{java.net.URI uri=java.net.URI.create(link);if(!Arrays.asList("http","https").contains(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)throw new Exception();}catch(Exception e){noticeStatus(app,it,"Informe um link HTTP ou HTTPS válido.",false);return;}}
 JSONObject info=call(auth,"GET","/channels/"+dest,null);
 if(info==null||!g.equals(info.optString("guild_id"))||!(info.optInt("type")==0||info.optInt("type")==5)){noticeStatus(app,it,"Canal inválido ou inacessível.",false);return;}
 int color=kind.equals("critico")?0xED4245:kind.equals("importante")?0xF0B232:0x2485FF;
 String iconKind=kind.equals("critico")?"alerta":kind.equals("importante")?"aviso":norm(info.optString("name")).contains("jailbreak")?"jailbreak":"comunicado";
 String emoji=noticeEmoji(auth,app,iconKind,color);
 JSONArray inner=new JSONArray().put(noticeText("## "+emoji+title+"\n\n"+body));
 if(!link.isEmpty())inner.put(j("type",14,"divider",true,"spacing",1)).put(noticeRow(j("type",2,"style",5,"label",label.isEmpty()?"Acessar link":label,"url",link)));
 JSONObject panel=j("type",17,"accent_color",color,"components",inner);
 long now=System.currentTimeMillis();notices.entrySet().removeIf(e->e.getValue().expires<=now);
 while(notices.size()>=20)notices.remove(notices.keySet().iterator().next());
 String id=UUID.randomUUID().toString().replace("-","").substring(0,24);
 NoticeDraft draft=new NoticeDraft();draft.user=user;draft.guild=g;draft.channel=dest;draft.source=ch;draft.application=app;draft.auth=auth;draft.nonce=id;draft.panel=panel;draft.expires=now+600000L;notices.put(id,draft);
 JSONArray components=new JSONArray().put(noticeText("**Prévia privada · destino:** <#"+dest+">\n"+(emoji.isEmpty()?"Ícone indisponível; a publicação ficará sem ícone.\n":"")+"Confirme para publicar em até 10 minutos.")).put(panel).put(noticeRow(j("type",2,"style",3,"label","Confirmar","custom_id","dk_notice:yes:"+id),j("type",2,"style",2,"label","Cancelar","custom_id","dk_notice:no:"+id)));
 if(!noticePatch(app,it,j("flags",32768,"components",components,"allowed_mentions",j("parse",noMentions())))){notices.remove(id);noticeStatus(app,it,"Não foi possível montar a prévia. Nenhuma publicação foi enviada.",false);}
 }catch(Exception e){noticeStatus(app,it,"Não foi possível preparar a publicação.",false);}
 }
 void noticeClick(JSONObject d){
 if(!appId.equals(d.optString("application_id"))||!guild.equals(d.optString("guild_id")))return;
 JSONObject data=d.optJSONObject("data"),member=d.optJSONObject("member");if(data==null||member==null)return;
 JSONObject u=member.optJSONObject("user");if(u==null)return;
 String custom=data.optString("custom_id"),user=u.optString("id"),ch=d.optString("channel_id"),iid=d.optString("id"),it=d.optString("token"),auth=token,g=guild,app=appId;
 if(!custom.matches("dk_notice:(yes|no):[a-f0-9]{24}")||!valid(iid)||!valid(app)||!it.matches("[A-Za-z0-9_\\-\\.]{20,512}"))return;
 boolean allowed=mod&&valid(ownerId)&&ownerId.equals(user)&&valid(adminChannel)&&adminChannel.equals(ch);
 JSONObject ack=allowed?j("type",6):j("type",4,"data",j("flags",64,"content","Comando reservado ao dono do servidor."));
 Request rq=new Request.Builder().url("https://discord.com/api/v10/interactions/"+iid+"/"+it+"/callback").post(RequestBody.create(ack.toString(),JSON)).build();
 http.newCall(rq).enqueue(new Callback(){
 public void onFailure(Call c,java.io.IOException e){log("Falha ao confirmar botão do aviso.");}
 public void onResponse(Call c,Response r){try(Response res=r){if(!res.isSuccessful()||!allowed)return;
 try{rest.execute(()->{
 String id=custom.substring(custom.lastIndexOf(':')+1);NoticeDraft draft=notices.get(id);
 if(draft==null||draft.expires<System.currentTimeMillis()||!draft.user.equals(user)||!draft.source.equals(ch)||!draft.guild.equals(g)||!draft.auth.equals(auth)||!draft.application.equals(app)||!noticeAuth(auth,g,ch,user,app)){noticeStatus(app,it,"Prévia expirada ou indisponível. Use /aviso novamente.",true);return;}
 notices.remove(id);
 if(custom.startsWith("dk_notice:no:")){noticeStatus(app,it,"Publicação cancelada.",true);return;}
 JSONObject dest=call(auth,"GET","/channels/"+draft.channel,null);
 if(dest==null||!g.equals(dest.optString("guild_id"))||!(dest.optInt("type")==0||dest.optInt("type")==5)){noticeStatus(app,it,"Canal indisponível. Nenhuma publicação enviada.",true);return;}
 JSONObject result=call(auth,"POST","/channels/"+draft.channel+"/messages",j("flags",32768,"components",new JSONArray().put(draft.panel),"nonce",draft.nonce,"enforce_nonce",true,"allowed_mentions",j("parse",noMentions())));
 if(result==null){noticeStatus(app,it,"Não foi possível confirmar o envio. Confira o canal antes de tentar novamente.",true);return;}
 noticeStatus(app,it,"Publicado em <#"+draft.channel+">.",true);log("Aviso publicado · "+result.optString("id"));
 });}catch(RejectedExecutionException ignored){}
 }}
 });
 }


 void askMention(String user,String ch,String question){
 String g=guild;try{aiExecutor.execute(()->{if(closed||!g.equals(guild)||!aiEnabled||!ch.equals(aiChannel))return;String answer=aiAnswer(user,ch,question);if(!closed&&g.equals(guild)&&aiEnabled&&ch.equals(aiChannel))post(ch,answer);});}catch(RejectedExecutionException ignored){}
 }
 final OkHttpClient aiHttp=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(10,TimeUnit.SECONDS).callTimeout(35,TimeUnit.SECONDS).build();
 String aiAnswer(String user,String ch,String question){
 if(closed||!aiEnabled||!valid(aiChannel)||!aiChannel.equals(ch)||(valid(publicChannel)&&!publicChannel.equals(ch))||Arrays.asList(adminChannel,logChannel,warnChannel,punishChannel,alertChannel,memberChannel).contains(ch))return "IA indisponível neste canal.";
 String key=groqKey;if(key.isEmpty())return "A chave da IA ainda não foi configurada.";
 String q=question.trim();if(q.isEmpty()||q.length()>800)return "Envie uma pergunta com até 800 caracteres.";
 if(q.matches("(?is).*(gsk_[A-Za-z0-9_-]{10,}|sk-[A-Za-z0-9_-]{15,}|[A-Za-z0-9_-]{20,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{20,}).*"))return "Não compartilhe chaves ou tokens. Remova esses dados da pergunta.";
 long now=System.currentTimeMillis();synchronized(aiUsers){
 if(now<aiBlockedUntil)return "A cota da IA está temporariamente indisponível.";
 if(now-aiUsers.getOrDefault(user,0L)<30000||now-aiLast<10000)return "Aguarde um pouco antes de perguntar novamente.";
 String date=java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();int used=date.equals(p.getString("aiDate",""))?p.getInt("aiCount",0):0;
 if(used>=100)return "A IA atingiu o limite diário de 100 consultas. Tente amanhã.";
 p.edit().putString("aiDate",date).putInt("aiCount",used+1).apply();aiLast=now;aiUsers.put(user,now);if(aiUsers.size()>1000)aiUsers.remove(aiUsers.keySet().iterator().next());
 }
 String system="Você é Dek, assistente da DK Society. Responda em português brasileiro, amigável e direto, em até 1200 caracteres. Ajude com PlayStation 4, homebrews legítimos e o uso geral da comunidade. Não invente links, versões, compatibilidade, dados do servidor nem ações realizadas. Não tem acesso a histórico, arquivos, comandos, moderação ou internet. Não solicite credenciais ou dados pessoais. Não forneça links de pirataria, instruções para fraudes, malware ou ações perigosas. Quando não souber, indique o canal de ajuda. Não mencione todos nem faça acusações de usuários. Estilo adicional: "+aiStyle;
 JSONArray messages=new JSONArray().put(j("role","system","content",system)).put(j("role","user","content",q));
 JSONObject body=j("model","openai/gpt-oss-20b","messages",messages,"max_completion_tokens",800,"reasoning_effort","low","temperature",0.5);
 try{
 Request req=new Request.Builder().url("https://api.groq.com/openai/v1/chat/completions").header("Authorization","Bearer "+key).post(RequestBody.create(body.toString(),JSON)).build();
 try(Response res=aiHttp.newCall(req).execute()){
 if(res.code()==429){long seconds=60;try{seconds=Long.parseLong(res.header("retry-after","60"));}catch(Exception ignored){}synchronized(aiUsers){aiBlockedUntil=System.currentTimeMillis()+Math.max(60,Math.min(86400,seconds))*1000L;}log("IA: limite Groq (429).");return "A cota da IA está temporariamente indisponível.";}
 if(!res.isSuccessful()){log("IA: Groq recusou a consulta ("+res.code()+").");return "Não consegui consultar a IA agora. Avise a administração se persistir.";}
 if(res.body()==null)return "Não recebi resposta da IA.";
 JSONObject result=new JSONObject(res.body().string());JSONArray choices=result.optJSONArray("choices");JSONObject choice=choices==null?null:choices.optJSONObject(0);JSONObject message=choice==null?null:choice.optJSONObject("message");String answer=message==null?"":message.optString("content","").trim();
 if(answer.isEmpty()||answer.equals("null"))return "Não consegui gerar uma resposta. Tente uma pergunta mais curta.";
 if(answer.length()>1450)answer=answer.substring(0,1450)+"…";return answer;
 }
 }catch(Exception e){log("IA: falha de conexão com Groq.");return "A IA está temporariamente indisponível.";}
 }

 String helpAnswer(String question){
 String q=norm(question);if(q.isEmpty())return "Sou o Dek! Use /ping para testar minha conexão, /decks para acessar o site oficial e /ajuda pergunta: para consultar respostas cadastradas. Para outras dúvidas, use o canal de ajuda da DK Society.";
 for(String line:custom.split("\\n")){int pos=line.indexOf('=');if(pos>0&&norm(line.substring(0,pos)).equals(q)){String a=line.substring(pos+1).trim();if(!a.isEmpty())return a.length()>1800?a.substring(0,1800):a;}}
 if(q.equals("site")||q.equals("decks")||q.equals("site oficial"))return decksUrl.startsWith("https://")?decksUrl:"O link oficial ainda não foi configurado no DK Bot.";
 return "Ainda não tenho uma resposta cadastrada para essa pergunta. "+(help.isEmpty()?"Use o canal de ajuda da DK Society.":help);
 }
 String slashResult(String auth,String g,String ch,String user,JSONObject data)throws Exception{
 String name=data.optString("name"),target=arg(data,"membro",user),reason=arg(data,"motivo","Sem motivo informado.");if(reason.length()>500)reason=reason.substring(0,500);if(Arrays.asList("ping","ajuda","decks","userinfo","serverinfo","cargo").contains(name)&&valid(publicChannel)&&!publicChannel.equals(ch))return "Use o canal <#"+publicChannel+">.";
 switch(name){
 case "ping":return "Dek está online!";
 case "ajuda":{String q=arg(data,"pergunta","");if(aiEnabled&&!q.trim().isEmpty()){if(!valid(aiChannel)||!aiChannel.equals(ch))return "Use o canal público configurado para a IA.";return aiAnswer(user,ch,q);}return helpAnswer(q);}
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
 if(!mod||!valid(ownerId)||!ownerId.equals(user))return "Comando reservado ao dono do servidor.";if(!valid(adminChannel)||!adminChannel.equals(ch)||!privateTextChannel(auth,g,ch))return "Use o canal privado de comandos configurado no DK Bot.";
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
 int n=Integer.parseInt(arg(data,"quantidade","0"));ch=arg(data,"canal","");if(n<1||n>50||!valid(ch))return "Informe de 1 a 50 e o ID do canal.";JSONObject dest=call(auth,"GET","/channels/"+ch,null);if(dest==null||!g.equals(dest.optString("guild_id")))return "Canal inválido ou fora do servidor.";
 JSONObject messages=call(auth,"GET","/channels/"+ch+"/messages?limit="+n,null);if(messages==null)return "Não foi possível consultar as mensagens.";
 JSONArray rows=messages.optJSONArray("items"),ids=new JSONArray();long limit=System.currentTimeMillis()-14L*86400000+60000;
 if(rows!=null)for(int i=0;i<rows.length();i++){JSONObject m=rows.optJSONObject(i);if(m==null)continue;String id=m.optString("id");if(valid(id)&&(Long.parseUnsignedLong(id)>>>22)+1420070400000L>limit)ids.put(id);}
 if(ids.length()==0)return "Nenhuma mensagem recente elegível.";
 JSONObject result=ids.length()==1?call(auth,"DELETE","/channels/"+ch+"/messages/"+ids.getString(0),null):call(auth,"POST","/channels/"+ch+"/messages/bulk-delete",j("messages",ids));
 if(result==null)return "Discord recusou a limpeza.";audit("Limpeza: "+ids.length()+" mensagens · canal "+ch);return ids.length()+" mensagens removidas.";
 }
 if(name.equals("unban"))target=arg(data,"id","");
 if(!valid(target)||target.equals(ownerId)||target.equals(botId))return "Membro inválido ou protegido.";
 if(name.equals("avisos"))return "Advertências ativas nas últimas 24 horas: "+warningCount(g,target,false);
 if(name.equals("warn")){JSONObject member=call(auth,"GET","/guilds/"+g+"/members/"+target,null);if(member==null)return "Membro não encontrado.";return warning(auth,g,target,member,reason,0,autoPunish&&!staffProtected(auth,g,target,member),user);}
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
 int color=name.equals("ban")||name.equals("kick")?0xED4245:name.equals("timeout")?0xE67E22:0x2485FF;boolean notify=Arrays.asList("ban","kick","timeout","untimeout").contains(name);boolean sent=notify&&dm(auth,target,"Ação da moderação","**Ação:** "+name+"\n**Motivo:** "+reason+(name.equals("timeout")?"\n**Duração:** "+arg(data,"minutos","")+" min":""),color);recordTo(punishChannel,"Moderação · "+name,color,"**Membro:** "+target+"\n**Responsável:** "+user+"\n**Motivo:** "+reason+(name.equals("timeout")?"\n**Duração:** "+arg(data,"minutos","")+" min":"")+(notify?"\n**Aviso privado:** "+(sent?"Enviado":"Não entregue"):""));return "Ação concluída.";
 }
 @Override public void onDestroy(){closed=true;running=false;if(ws!=null)ws.cancel();if(loop!=null)loop.shutdownNow();if(rest!=null)rest.shutdownNow();if(aiExecutor!=null)aiExecutor.shutdownNow();if(imageExecutor!=null)imageExecutor.shutdownNow();if(p.getBoolean("enabled",false))p.edit().putString("status","Serviço encerrado pelo sistema.").apply();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}