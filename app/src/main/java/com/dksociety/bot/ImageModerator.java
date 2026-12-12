package com.dksociety.bot;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;

final class ImageModerator implements AutoCloseable {
 static final int MAX_BYTES=8*1024*1024, SIDE=224;
 private final Context context;
 private Interpreter interpreter;
 private final OkHttpClient http=new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).connectTimeout(8,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS).build();
 ImageModerator(Context c){context=c.getApplicationContext();}
 static boolean allowed(String url){
 HttpUrl u=HttpUrl.parse(url);
 return u!=null&&u.isHttps()&&u.port()==443&&u.username().isEmpty()&&u.password().isEmpty()&&("cdn.discordapp.com".equals(u.host())||"media.discordapp.net".equals(u.host()))&&u.encodedPath().startsWith("/attachments/");
 }
 synchronized void check() throws IOException {
 if(interpreter!=null)return;
 try(AssetFileDescriptor afd=context.getAssets().openFd("nsfw.tflite");FileInputStream in=new FileInputStream(afd.getFileDescriptor())){
 ByteBuffer model=in.getChannel().map(FileChannel.MapMode.READ_ONLY,afd.getStartOffset(),afd.getDeclaredLength());
 Interpreter candidate=new Interpreter(model,new Interpreter.Options().setNumThreads(2));
 try{
 if(candidate.getInputTensorCount()!=1||candidate.getOutputTensorCount()!=1||candidate.getInputTensor(0).dataType()!=DataType.FLOAT32||candidate.getOutputTensor(0).dataType()!=DataType.FLOAT32||!Arrays.equals(candidate.getInputTensor(0).shape(),new int[]{1,SIDE,SIDE,3})||!Arrays.equals(candidate.getOutputTensor(0).shape(),new int[]{1,5}))throw new IOException("Unsupported model");
 float[][] probe=new float[1][5];candidate.run(ByteBuffer.allocateDirect(SIDE*SIDE*3*4).order(ByteOrder.nativeOrder()),probe);validate(probe[0]);interpreter=candidate;
 }catch(Exception|LinkageError e){candidate.close();throw e;}
 }
 }
 public synchronized void close(){if(interpreter!=null){interpreter.close();interpreter=null;}}
 static String failure(Throwable e){String msg=e.getMessage();if(msg==null||msg.trim().isEmpty())return e.getClass().getSimpleName();msg=msg.replaceAll("[\\r\\n]+"," ");return e.getClass().getSimpleName()+": "+msg.substring(0,Math.min(180,msg.length()));}
 private static void validate(float[] scores)throws IOException{
 float sum=0;for(float v:scores){if(Float.isNaN(v)||Float.isInfinite(v)||v<0||v>1.001f)throw new IOException("Invalid score");sum+=v;}if(Math.abs(sum-1)>0.02f)throw new IOException("Invalid probabilities");
 }
 synchronized float[] score(String url)throws IOException {
 check();if(!allowed(url))throw new IOException("Unexpected attachment host");
 byte[] bytes;
 try(Response r=http.newCall(new Request.Builder().url(url).get().build()).execute()){
 if(!r.isSuccessful()||r.body()==null||r.body().contentLength()>MAX_BYTES)throw new IOException("Attachment unavailable");
 try(InputStream in=r.body().byteStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] chunk=new byte[8192];int n,total=0;while((n=in.read(chunk))!=-1){total+=n;if(total>MAX_BYTES)throw new IOException("Too large");out.write(chunk,0,n);}bytes=out.toByteArray();}
 }
 BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
 if(o.outWidth<=0||o.outHeight<=0||o.outWidth>16000||o.outHeight>16000||(long)o.outWidth*o.outHeight>50000000L||!Arrays.asList("image/jpeg","image/png","image/webp").contains(o.outMimeType))throw new IOException("Unsupported image");
 // Animated WebP and APNG are outside the first version's scope.
 if("image/webp".equals(o.outMimeType)&&bytes.length>20&&bytes[12]=='V'&&bytes[13]=='P'&&bytes[14]=='8'&&bytes[15]=='X'&&(bytes[20]&2)!=0)throw new IOException("Animated image");
 if("image/png".equals(o.outMimeType)){for(int off=8;off+12<=bytes.length;){long len=((bytes[off]&255L)<<24)|((bytes[off+1]&255L)<<16)|((bytes[off+2]&255L)<<8)|(bytes[off+3]&255L);if(len>bytes.length-off-12)break;if(bytes[off+4]=='a'&&bytes[off+5]=='c'&&bytes[off+6]=='T'&&bytes[off+7]=='L')throw new IOException("Animated image");off+=(int)len+12;}}
 o.inJustDecodeBounds=false;o.inSampleSize=1;while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>896)o.inSampleSize*=2;o.inPreferredConfig=Bitmap.Config.ARGB_8888;
 Bitmap source=BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);if(source==null)throw new IOException("Cannot decode image");
 Bitmap scaled=null;try{
 scaled=Bitmap.createScaledBitmap(source,SIDE,SIDE,true);int[] pixels=new int[SIDE*SIDE];scaled.getPixels(pixels,0,SIDE,0,0,SIDE,SIDE);
 ByteBuffer input=ByteBuffer.allocateDirect(SIDE*SIDE*3*4).order(ByteOrder.nativeOrder());for(int p:pixels){input.putFloat(((p>>16)&255)/255f);input.putFloat(((p>>8)&255)/255f);input.putFloat((p&255)/255f);}input.rewind();
 float[][] output=new float[1][5];interpreter.run(input,output);validate(output[0]);return output[0];
 }finally{if(scaled!=null&&scaled!=source)scaled.recycle();source.recycle();}
 }
}
