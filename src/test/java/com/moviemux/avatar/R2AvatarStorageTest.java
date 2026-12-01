package com.moviemux.avatar;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.avatar.adapter.storage.AvatarStorageConfig;
import com.moviemux.avatar.adapter.storage.R2AvatarStorage;
import com.moviemux.media.adapter.storage.R2MediaSettings;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import com.moviemux.avatar.domain.AvatarFailure;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class R2AvatarStorageTest {
 @Test void disabledOrInvalidConfigurationDoesNotCreateRemoteClient(){
   var config=new AvatarStorageConfig();
   var absent=new R2MediaSettings("","","","");
   var valid=new R2MediaSettings("https://00000000000000000000000000000000.r2.cloudflarestorage.com","moviemux-media","synthetic-access","synthetic-secret");
   try(var off=config.avatarStorage(false,valid);var missing=config.avatarStorage(true,absent)){
     assertThat(off.enabled()).isFalse();assertThat(missing.enabled()).isFalse();
     assertThatThrownBy(()->off.get(UUID.randomUUID())).isInstanceOf(AvatarFailure.class);
   }
 }
 @Test void sharedEnvironmentBindingsAndIndependentFlag(){
   var runner=new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
     .withUserConfiguration(R2MediaSettings.class,AvatarStorageConfig.class)
     .withPropertyValues("R2_ENDPOINT=https://00000000000000000000000000000000.r2.cloudflarestorage.com",
       "R2_BUCKET=moviemux-media","R2_ACCESS_KEY=synthetic-access","R2_SECRET_KEY=synthetic-secret");
   runner.withPropertyValues("PROFILE_AVATAR_ENABLED=false").run(ctx->{
     assertThat(ctx).hasNotFailed();assertThat(ctx.getBean(R2MediaSettings.class).configured()).isTrue();
     assertThat(ctx.getBean(R2MediaSettings.class).bucket()).isEqualTo("moviemux-media");
     assertThat(ctx.getBean(com.moviemux.avatar.domain.AvatarStorage.class).enabled()).isFalse();
   });
   runner.withPropertyValues("PROFILE_AVATAR_ENABLED=true").run(ctx->{
     assertThat(ctx).hasNotFailed();assertThat(ctx.getBean(com.moviemux.avatar.domain.AvatarStorage.class).enabled()).isTrue();
   });
   runner.withPropertyValues("PROFILE_AVATAR_ENABLED=true","R2_SECRET_KEY=").run(ctx->{
     assertThat(ctx).hasNotFailed();assertThat(ctx.getBean(R2MediaSettings.class).configured()).isFalse();
     assertThat(ctx.getBean(com.moviemux.avatar.domain.AvatarStorage.class).enabled()).isFalse();
   });
 }
 @Test void actualS3SdkUsesOnlySyntheticPrivateBucketAndVersionKey()throws Exception{
   var payloads=new ConcurrentHashMap<String,byte[]>();var calls=new AtomicInteger();
   String collection="/moviemux-media/collections/synthetic.jpg", watchlist="/moviemux-media/watchlists/synthetic.jpg";
   byte[] unrelated={1,2,3};payloads.put(collection,unrelated);payloads.put(watchlist,unrelated);
   var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   server.createContext("/moviemux-media/",x->{
     try{
       calls.incrementAndGet();String path=x.getRequestURI().getPath();
       if(x.getRequestHeaders().getFirst("Authorization")==null){x.sendResponseHeaders(403,-1);return;}
       switch(x.getRequestMethod()){
         case "PUT"->{payloads.put(path,x.getRequestBody().readAllBytes());x.sendResponseHeaders(200,-1);}
         case "GET"->{byte[] bytes=payloads.get(path);if(bytes==null){x.sendResponseHeaders(404,-1);break;}
           x.getResponseHeaders().set("Content-Type","image/jpeg");x.sendResponseHeaders(200,bytes.length);try(var out=x.getResponseBody()){out.write(bytes);}}
         case "DELETE"->{payloads.remove(path);x.sendResponseHeaders(204,-1);}
         default->x.sendResponseHeaders(405,-1);
       }
     }finally{x.close();}
   });
   server.start();
   try(var storage=new R2AvatarStorage(R2MediaSettings.client(URI.create("http://127.0.0.1:"+server.getAddress().getPort()),
      "synthetic-access","synthetic-secret"),"moviemux-media")){
     UUID id=UUID.randomUUID();byte[] processed;
     try(var in=getClass().getResourceAsStream("/avatar/ordinary-exif.jpg.b64")){
       processed=new com.moviemux.avatar.adapter.image.AvatarImageProcessor().process("image/jpeg",Base64.getMimeDecoder().decode(in.readAllBytes()));
     }
     storage.put(id,processed);
     assertThat(payloads).containsOnlyKeys("/moviemux-media/avatars/"+id+".jpg",collection,watchlist);
     assertThat(storage.get(id)).isEqualTo(processed);
     storage.delete(id);storage.delete(id);
     assertThat(payloads).containsOnlyKeys(collection,watchlist);
     assertThat(payloads.get(collection)).isEqualTo(unrelated);assertThat(payloads.get(watchlist)).isEqualTo(unrelated);
     assertThat(calls.get()).isEqualTo(4);
   }finally{server.stop(0);}
 }
}
