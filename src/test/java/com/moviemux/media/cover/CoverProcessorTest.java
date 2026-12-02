package com.moviemux.media.cover;
import static org.assertj.core.api.Assertions.*;
import com.moviemux.avatar.adapter.image.AvatarImageProcessor;
import com.moviemux.avatar.domain.AvatarFailure;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.Random;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class CoverProcessorTest {
 private final AvatarImageProcessor processor=new AvatarImageProcessor();
 @Test void busyRasterMustRespectHard50KiBCapAndKeepSixteenNine()throws Exception{
  var random=new Random(42);var image=new BufferedImage(960,540,BufferedImage.TYPE_INT_RGB);
  for(int y=0;y<540;y++)for(int x=0;x<960;x++)image.setRGB(x,y,random.nextInt());
  var out=new ByteArrayOutputStream();assertThat(ImageIO.write(image,"jpeg",out)).isTrue();
  assertThat(out.size()).isLessThan(AvatarImageProcessor.MAX_INPUT);
  byte[] compressed=processor.processCover("image/jpeg",out.toByteArray());
  assertThat(compressed.length).isBetween(100,51_200);
  var decoded=ImageIO.read(new ByteArrayInputStream(compressed));
  assertThat(decoded.getWidth()*9).isEqualTo(decoded.getHeight()*16);
  assertThat(decoded.getWidth()).isBetween(320,960);
 }
 @Test void rejectsTooLargeAndNonRasterWithoutStoredBytes(){
  assertThatThrownBy(()->processor.processCover("image/png",new byte[1_000_001]))
   .isInstanceOfSatisfying(AvatarFailure.class,e->assertThat(e.reason()).isEqualTo(AvatarFailure.Reason.TOO_LARGE));
  assertThatThrownBy(()->processor.processCover("image/svg+xml","<svg/>".getBytes()))
   .isInstanceOf(AvatarFailure.class);
 }
 @Test void preservesTheSelectedAspectFrame()throws Exception{
  var frame=new BufferedImage(640,360,BufferedImage.TYPE_INT_RGB);
  for(int y=0;y<360;y++)for(int x=0;x<640;x++)frame.setRGB(x,y,x<320?0xff0000:0x0000ff);
  var bytes=new ByteArrayOutputStream();ImageIO.write(frame,"png",bytes);
  var output=ImageIO.read(new ByteArrayInputStream(processor.processCover("image/png",bytes.toByteArray())));
  assertThat(output.getWidth()).isEqualTo(640);assertThat(output.getHeight()).isEqualTo(360);
  assertThat((output.getRGB(20,100)>>16)&255).isGreaterThan(220);
  assertThat(output.getRGB(620,100)&255).isGreaterThan(220);
 }
}
