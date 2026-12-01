package com.moviemux.avatar.adapter.storage;

import com.moviemux.avatar.domain.AvatarFailure;
import static com.moviemux.avatar.domain.AvatarFailure.Reason.DISABLED;
import com.moviemux.avatar.domain.AvatarStorage;
import com.moviemux.media.adapter.storage.R2MediaSettings;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AvatarStorageConfig {
 @Bean(destroyMethod="close")
 public AvatarStorage avatarStorage(@Value("${profile.avatar.enabled:false}") boolean requested,R2MediaSettings settings){
   if(!requested)return disabled();
   if(!settings.configured()){
     LoggerFactory.getLogger(AvatarStorageConfig.class).warn("Profile avatars disabled: incomplete or invalid R2 configuration");
     return disabled();
   }
   return new R2AvatarStorage(settings.openClient(),settings.bucket());
 }
 private static AvatarStorage disabled(){
   return new AvatarStorage(){
     public boolean enabled(){return false;}
     public void put(UUID v,byte[] b){throw new AvatarFailure(DISABLED);}
     public byte[] get(UUID v){throw new AvatarFailure(DISABLED);}
     public void delete(UUID v){throw new AvatarFailure(DISABLED);}
   };
 }
}
