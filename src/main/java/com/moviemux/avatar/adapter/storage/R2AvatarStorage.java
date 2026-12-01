package com.moviemux.avatar.adapter.storage;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.UNAVAILABLE;
import com.moviemux.avatar.domain.AvatarStorage;
import java.io.IOException;
import java.util.UUID;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.exception.SdkException;

/** Only the server-generated version key is used; never accept a caller-supplied bucket or path. */
public final class R2AvatarStorage implements AvatarStorage {
 private final S3Client client;
 private final String bucket;
 public R2AvatarStorage(S3Client client,String bucket){this.client=client;this.bucket=bucket;}
 private String key(UUID version){return "avatars/"+version+".jpg";}
 @Override public boolean enabled(){return true;}
 @Override public void put(UUID version,byte[] processed){
   if(processed==null||processed.length==0||processed.length>65_536)throw new AvatarFailure(UNAVAILABLE);
   try{client.putObject(PutObjectRequest.builder().bucket(bucket).key(key(version))
       .contentType("image/jpeg").cacheControl("private, no-store").contentLength((long)processed.length).build(),
       RequestBody.fromBytes(processed));}
   catch(SdkException denied){throw new AvatarFailure(UNAVAILABLE);}
 }
 @Override public byte[] get(UUID version){
   try(var in=client.getObject(GetObjectRequest.builder().bucket(bucket).key(key(version)).build())){
     Long length=in.response().contentLength();
     if(length==null||length<=0||length>65_536||!"image/jpeg".equalsIgnoreCase(in.response().contentType()))throw new AvatarFailure(UNAVAILABLE);
     byte[] data=in.readNBytes(65_537);
     if(data.length!=length||data.length>65_536||data.length<3||
       (data[0]&255)!=255||(data[1]&255)!=216||(data[2]&255)!=255)throw new AvatarFailure(UNAVAILABLE);
     return data;
   }catch(SdkException|IOException denied){throw new AvatarFailure(UNAVAILABLE);}
 }
 @Override public void delete(UUID version){
   try{client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key(version)).build());}
   catch(SdkException denied){throw new AvatarFailure(UNAVAILABLE);}
 }
 @Override public void close(){client.close();}
}
