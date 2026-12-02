package com.moviemux.media.cover;

import com.moviemux.media.adapter.storage.R2MediaSettings;
import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.*;
import static com.moviemux.avatar.adapter.image.AvatarImageProcessor.COVER_MAX_OUTPUT;
import java.io.IOException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;

@Configuration
public class CoverStorageConfig {
 @Bean(destroyMethod="close")
 CoverStorage coverStorage(@Value("${cover.images.enabled:false}") boolean enabled,R2MediaSettings settings){
  if(!enabled||!settings.configured())return new CoverStorage(){
   public boolean enabled(){return false;}
   public void put(CoverKind k,UUID v,byte[] image){throw new AvatarFailure(DISABLED);}
   public byte[] get(CoverKind k,UUID v){throw new AvatarFailure(DISABLED);}
   public void delete(CoverKind k,UUID v){throw new AvatarFailure(DISABLED);}
  };
  return new R2CoverStorage(settings.openClient(),settings.bucket());
 }
 static final class R2CoverStorage implements CoverStorage{
  private final S3Client client;private final String bucket;
  R2CoverStorage(S3Client client,String bucket){this.client=client;this.bucket=bucket;}
  private String key(CoverKind kind,UUID version){return kind.prefix()+"/"+version+".jpg";}
  public boolean enabled(){return true;}
  public void put(CoverKind kind,UUID version,byte[] image){
   if(!valid(image))throw new AvatarFailure(UNAVAILABLE);
   try{client.putObject(PutObjectRequest.builder().bucket(bucket).key(key(kind,version))
     .contentType("image/jpeg").cacheControl("private, no-store").contentLength((long)image.length).build(),
     RequestBody.fromBytes(image));}
   catch(SdkException e){throw new AvatarFailure(UNAVAILABLE);}
  }
  public byte[] get(CoverKind kind,UUID version){
   try(var in=client.getObject(GetObjectRequest.builder().bucket(bucket).key(key(kind,version)).build())){
    Long length=in.response().contentLength();
    if(length==null||length<4||length>COVER_MAX_OUTPUT||!"image/jpeg".equalsIgnoreCase(in.response().contentType()))
      throw new AvatarFailure(UNAVAILABLE);
    byte[] image=in.readNBytes(COVER_MAX_OUTPUT+1);
    if(image.length!=length||!valid(image))throw new AvatarFailure(UNAVAILABLE);return image;
   }catch(SdkException|IOException e){throw new AvatarFailure(UNAVAILABLE);}
  }
  public void delete(CoverKind kind,UUID version){
   try{client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key(kind,version)).build());}
   catch(SdkException e){throw new AvatarFailure(UNAVAILABLE);}
  }
  public void close(){client.close();}
  private boolean valid(byte[] image){
   return image!=null&&image.length>=4&&image.length<=COVER_MAX_OUTPUT&&
    (image[0]&255)==255&&(image[1]&255)==216&&(image[2]&255)==255&&
    (image[image.length-2]&255)==255&&(image[image.length-1]&255)==217;
  }
 }
}
