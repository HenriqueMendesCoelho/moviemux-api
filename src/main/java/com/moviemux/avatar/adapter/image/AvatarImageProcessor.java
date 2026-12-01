package com.moviemux.avatar.adapter.image;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import javax.imageio.*;
import javax.imageio.stream.*;
import org.springframework.stereotype.Component;

@Component
public class AvatarImageProcessor {
 public static final int MAX_INPUT=1_000_000,MAX_DIMENSION=4096,MAX_PIXELS=16_000_000;
 public static final int OUTPUT_SIZE=256,MAX_OUTPUT=65_536,TARGET_OUTPUT=32_768;
 private static final Semaphore DECODES=new Semaphore(2,true);
 private enum Format { JPEG,PNG,WEBP,AVIF,GIF,BMP }
 private static AvatarFailure invalid(){return new AvatarFailure(INVALID_IMAGE);}
 public void validate(String media,byte[] data){identify(media,data);}
 private Format identify(String media,byte[] b){
   if(b==null||b.length==0)throw invalid();
   if(b.length>MAX_INPUT)throw new AvatarFailure(TOO_LARGE);
   if(media==null)throw invalid();
   var expected=switch(media.toLowerCase(Locale.ROOT)){
     case "image/jpeg"->Format.JPEG;case "image/png"->Format.PNG;case "image/webp"->Format.WEBP;
     case "image/avif"->Format.AVIF;case "image/gif"->Format.GIF;case "image/bmp"->Format.BMP;
     default->throw invalid();
   };
   boolean matches=switch(expected){
     case JPEG->prefix(b,255,216,255);
     case PNG->prefix(b,137,80,78,71,13,10,26,10);
     case WEBP->ascii(b,0,"RIFF")&&ascii(b,8,"WEBP");
     case GIF->ascii(b,0,"GIF87a")||ascii(b,0,"GIF89a");
     case BMP->ascii(b,0,"BM");
     case AVIF->avif(b);
   };
   if(!matches)throw invalid();return expected;
 }
 private static boolean prefix(byte[] b,int... expected){
   if(b.length<expected.length)return false;
   for(int i=0;i<expected.length;i++)if((b[i]&255)!=expected[i])return false;
   return true;
 }
 private static boolean ascii(byte[] b,int offset,String value){
   if(offset<0||b.length-offset<value.length())return false;
   for(int i=0;i<value.length();i++)if((b[offset+i]&255)!=value.charAt(i))return false;
   return true;
 }
 private static boolean avif(byte[] b){
   if(b.length<16||!ascii(b,4,"ftyp"))return false;
   long size=Integer.toUnsignedLong(ByteBuffer.wrap(b,0,4).getInt());
   if(size<16||size>b.length||(size-16)%4!=0)return false;
   if(ascii(b,8,"avif")||ascii(b,8,"avis"))return true;
   for(int i=16;i<size;i+=4)if(ascii(b,i,"avif")||ascii(b,i,"avis"))return true;
   return false;
 }
 private static void dimensions(int w,int h){
   if(w<1||h<1||w>MAX_DIMENSION||h>MAX_DIMENSION||(long)w*h>MAX_PIXELS)throw invalid();
 }
 public byte[] process(String media,byte[] data){
   Format format=identify(media,data);
   if(!DECODES.tryAcquire())throw new AvatarFailure(UNAVAILABLE);
   BufferedImage decoded=null;
   try{
     if(format==Format.AVIF)decoded=decodeAvif(data);
     else try(var input=new MemoryCacheImageInputStream(new ByteArrayInputStream(data))){decoded=decode(input,format);}
     dimensions(decoded.getWidth(),decoded.getHeight());
     var square=new BufferedImage(OUTPUT_SIZE,OUTPUT_SIZE,BufferedImage.TYPE_INT_RGB);
     Graphics2D g=square.createGraphics();
     try{
       g.setColor(Color.WHITE);g.fillRect(0,0,OUTPUT_SIZE,OUTPUT_SIZE);
       g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
       int size=Math.min(decoded.getWidth(),decoded.getHeight());
       int x=(decoded.getWidth()-size)/2,y=(decoded.getHeight()-size)/2;
       g.drawImage(decoded,0,0,OUTPUT_SIZE,OUTPUT_SIZE,x,y,x+size,y+size,null);
     }finally{g.dispose();}
     try{return encode(square);}finally{square.flush();}
   }catch(AvatarFailure denied){throw denied;}
    catch(IOException|RuntimeException invalid){throw new AvatarFailure(INVALID_IMAGE);}
   finally{if(decoded!=null)decoded.flush();DECODES.release();}
 }
 private BufferedImage decode(ImageInputStream input,Format format)throws IOException{
   Iterator<ImageReader> candidates=ImageIO.getImageReaders(input);
   while(candidates.hasNext()){
     ImageReader reader=candidates.next();
     try{
       String name=reader.getFormatName().toUpperCase(Locale.ROOT);
       if(!(name.equals(format.name())||(format==Format.JPEG&&name.equals("JPG"))))continue;
       reader.setInput(input,true,true);
       dimensions(reader.getWidth(0),reader.getHeight(0));
       BufferedImage image=reader.read(0);
       if(image==null)throw invalid();
       dimensions(image.getWidth(),image.getHeight());return image;
     }finally{reader.dispose();}
   }
   throw invalid();
 }
 private BufferedImage decodeAvif(byte[] data)throws IOException{
   Path executable=Path.of("/usr/bin/avifdec");
   if(!Files.isExecutable(executable))throw new AvatarFailure(UNAVAILABLE);
   Path dir=Files.createTempDirectory("moviemux-avatar-");
   Path input=dir.resolve("input.avif"),output=dir.resolve("decoded.png");
   Process process=null;
   try{
     Files.write(input,data,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
     var builder=new ProcessBuilder(executable.toString(),"--jobs","1","--size-limit",Integer.toString(MAX_PIXELS),
       "--dimension-limit",Integer.toString(MAX_DIMENSION),"--index","0","--depth","8","--ignore-icc",
       "--",input.toString(),output.toString());
     builder.directory(dir.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
     // Never give the decoder access to server credentials through inherited environment.
     builder.environment().clear();builder.environment().put("LANG","C");
     process=builder.start();
     try{
       if(!process.waitFor(8,TimeUnit.SECONDS)){process.destroyForcibly();throw new AvatarFailure(UNAVAILABLE);}
     }catch(InterruptedException interrupted){Thread.currentThread().interrupt();process.destroyForcibly();throw new AvatarFailure(UNAVAILABLE);}
     if(process.exitValue()!=0||!Files.isRegularFile(output)||Files.size(output)>70_000_000L)throw invalid();
     try(var stream=new FileImageInputStream(output.toFile())){return decode(stream,Format.PNG);}
   }finally{
     if(process!=null&&process.isAlive()){
       process.destroyForcibly();
       try{process.waitFor(2,TimeUnit.SECONDS);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
     }
     Files.deleteIfExists(output);Files.deleteIfExists(input);Files.deleteIfExists(dir);
   }
 }
 private byte[] encode(BufferedImage square)throws IOException{
   byte[] fallback=null;
   for(float quality:new float[]{.86f,.78f,.70f,.62f,.50f,.38f}){
     var it=ImageIO.getImageWritersByFormatName("JPEG");if(!it.hasNext())throw new AvatarFailure(UNAVAILABLE);
     ImageWriter writer=it.next();
     try(var bytes=new ByteArrayOutputStream();var out=new MemoryCacheImageOutputStream(bytes)){
       writer.setOutput(out);ImageWriteParam p=writer.getDefaultWriteParam();p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);p.setCompressionQuality(quality);
       writer.write(null,new IIOImage(square,null,null),p);out.flush();
       byte[] result=bytes.toByteArray();
       if(result.length<=TARGET_OUTPUT)return result;
       if(result.length<=MAX_OUTPUT&&fallback==null)fallback=result;
     }finally{writer.dispose();}
   }
   if(fallback!=null)return fallback;
   throw new AvatarFailure(UNAVAILABLE);
 }
}
