package com.moviemux.avatar;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.domain.AvatarFailure;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class AvatarImageProcessorTest {
 private final AvatarImageProcessor processor=new AvatarImageProcessor();
 private byte[] fixture(String name)throws IOException{
   try(var in=getClass().getResourceAsStream("/avatar/"+name+".b64")){
     assertThat(in).isNotNull();return Base64.getMimeDecoder().decode(in.readAllBytes());
   }
 }
 private byte[] synthetic(String format,int w,int h)throws IOException{
   var image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);var g=image.createGraphics();
   g.setColor(Color.BLUE);g.fillRect(0,0,w,h);g.setColor(Color.ORANGE);g.fillOval(w/4,h/4,w/2,h/2);g.dispose();
   try(var out=new ByteArrayOutputStream()){assertThat(ImageIO.write(image,format,out)).isTrue();return out.toByteArray();}
 }
 private void valid(byte[] image)throws IOException{
   assertThat(image.length).isBetween(100,AvatarImageProcessor.MAX_OUTPUT);
   assertThat(image[0]&255).isEqualTo(255);assertThat(image[1]&255).isEqualTo(216);
   BufferedImage decoded=ImageIO.read(new ByteArrayInputStream(image));
   assertThat(decoded.getWidth()).isEqualTo(256);assertThat(decoded.getHeight()).isEqualTo(256);
   assertThat(new String(image,StandardCharsets.ISO_8859_1)).doesNotContain("Exif","Synthetic private metadata marker");
 }
 @Test void standardRasterFormatsAreResizedAndSanitized()throws Exception{
   valid(processor.process("image/png",synthetic("png",320,200)));
   valid(processor.process("image/jpeg",fixture("ordinary-exif.jpg")));
   valid(processor.process("image/gif",synthetic("gif",96,64)));
   valid(processor.process("image/bmp",synthetic("bmp",96,64)));
 }
 @Test void webpAndAvifActualDecodersProduceJavaFinalJpeg()throws Exception{
   valid(processor.process("image/webp",fixture("ordinary.webp")));
   valid(processor.process("image/avif",fixture("ordinary.avif")));
 }
 @Test void ordinaryInvalidInputAndLimitsRejectWithoutImage()throws Exception{
   assertThatThrownBy(()->processor.process("image/png",new byte[1_000_001])).isInstanceOfSatisfying(AvatarFailure.class,
      e->assertThat(e.reason()).isEqualTo(AvatarFailure.Reason.TOO_LARGE));
   assertThatThrownBy(()->processor.process("image/jpeg",synthetic("png",64,64))).isInstanceOfSatisfying(AvatarFailure.class,
      e->assertThat(e.reason()).isEqualTo(AvatarFailure.Reason.INVALID_IMAGE));
   assertThatThrownBy(()->processor.process("image/svg+xml","<svg/>".getBytes(StandardCharsets.UTF_8))).isInstanceOf(AvatarFailure.class);
   assertThatThrownBy(()->processor.process("image/png",synthetic("png",4097,1))).isInstanceOfSatisfying(AvatarFailure.class,
      e->assertThat(e.reason()).isEqualTo(AvatarFailure.Reason.INVALID_IMAGE));
 }
}
