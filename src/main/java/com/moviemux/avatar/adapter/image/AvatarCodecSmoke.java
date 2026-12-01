package com.moviemux.avatar.adapter.image;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Offline container codec smoke entry point; no network, database, or persisted output. */
public final class AvatarCodecSmoke {
 private AvatarCodecSmoke(){}
 public static void main(String[] args)throws Exception{
   if(args.length!=2)throw new IllegalArgumentException("Expected synthetic AVIF and WebP fixture paths");
   var processor=new AvatarImageProcessor();
   String[] types={"image/avif","image/webp"};
   for(int i=0;i<args.length;i++){
     byte[] data;
     try(var in=Files.newInputStream(Path.of(args[i]))){data=in.readNBytes(AvatarImageProcessor.MAX_INPUT+1);}
     byte[] jpeg=processor.process(types[i],data);
     var decoded=ImageIO.read(new ByteArrayInputStream(jpeg));
     if(jpeg.length>AvatarImageProcessor.MAX_OUTPUT||decoded==null||decoded.getWidth()!=256||decoded.getHeight()!=256)
       throw new IllegalStateException("Avatar codec output invalid");
   }
   System.out.println("PASS: packaged AVIF and WebP decoded and Java re-encoded to bounded 256x256 JPEG");
 }
}
