package com.moviemux.avatar;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.avatar.adapter.storage.AvatarStorageConfig;
import com.moviemux.avatar.adapter.storage.R2AvatarStorage;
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
   try(var off=config.avatarStorage(false,"","","","");var missing=config.avatarStorage(true,"","","","")){
     assertThat(off.enabled()).isFalse();assertThat(missing.enabled()).isFalse();
     assertThatThrownBy(()->off.get(UUID.randomUUID())).isInstanceOf(AvatarFailure.class);
   }
 }
 @Test void actualS3SdkUsesOnlySyntheticPrivateBucketAndVersionKey()throws Exception{
   var payloads=new ConcurrentHashMap<String,byte[]>();var calls=new AtomicInteger();
   var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
   server.createContext("/synthetic-avatar/",x->{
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
   try(var storage=new R2AvatarStorage(AvatarStorageConfig.client(URI.create("http://127.0.0.1:"+server.getAddress().getPort()),
      "synthetic-access","synthetic-secret"),"synthetic-avatar")){
     UUID id=UUID.randomUUID();byte[] processed;
     try(var in=getClass().getResourceAsStream("/avatar/ordinary-exif.jpg.b64")){
       processed=new com.moviemux.avatar.adapter.image.AvatarImageProcessor().process("image/jpeg",Base64.getMimeDecoder().decode(in.readAllBytes()));
     }
     storage.put(id,processed);
     assertThat(payloads).containsOnlyKeys("/synthetic-avatar/avatars/"+id+".jpg");
     assertThat(storage.get(id)).isEqualTo(processed);
     storage.delete(id);storage.delete(id);
     assertThat(payloads).isEmpty();assertThat(calls.get()).isEqualTo(4);
   }finally{server.stop(0);}
 }
}
