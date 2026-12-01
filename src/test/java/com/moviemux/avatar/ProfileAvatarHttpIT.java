package com.moviemux.avatar;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moviemux.application.spring.security.util.JWTUtil;
import com.moviemux.avatar.adapter.repository.postgres.AvatarJournal;
import com.moviemux.avatar.domain.AvatarFailure;
import com.moviemux.avatar.domain.AvatarStorage;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.net.URI;
import java.net.http.*;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
@Import(ProfileAvatarHttpIT.StorageFixture.class)
class ProfileAvatarHttpIT {
 private static final String SCHEMA="avatar_http_test_"+UUID.randomUUID().toString().replace("-","");
 private static final ObjectMapper JSON=new ObjectMapper();
 private static String url,user,password;
 @LocalServerPort int port;
 @Autowired JdbcTemplate jdbc;
 @Autowired JWTUtil jwt;
 @Autowired FakeStorage storage;
 @Autowired AvatarJournal journal;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 @TestConfiguration
 static class StorageFixture {
   @Bean @Primary FakeStorage fakeAvatarStorage(){return new FakeStorage();}
 }
 static final class FakeStorage implements AvatarStorage {
   final Map<UUID,byte[]> objects=new ConcurrentHashMap<>();
   volatile boolean failPut,failDelete;
   public boolean enabled(){return true;}
   public void put(UUID version,byte[] data){
     objects.put(version,data.clone());
     if(failPut)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);
   }
   public byte[] get(UUID version){var b=objects.get(version);if(b==null)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);return b.clone();}
   public void delete(UUID version){if(failDelete)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);objects.remove(version);}
 }
 @DynamicPropertySource static void props(DynamicPropertyRegistry p)throws Exception{
   url=System.getenv("TEST_DATABASE_URL");
   if(url==null||!url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
     throw new IllegalStateException("Disposable loopback test database required");
   user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
   try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){s.execute("create schema "+SCHEMA);}
   p.add("spring.datasource.url",()->url);p.add("spring.datasource.username",()->user);p.add("spring.datasource.password",()->password);
   p.add("spring.datasource.hikari.schema",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
   p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
   p.add("ranking.creation.max-owned",()->"300");
 }
 @AfterAll static void cleanup()throws Exception{
   if(url!=null)try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){s.execute("drop schema "+SCHEMA+" cascade");}
 }
 @BeforeEach void reset(){
   jdbc.execute("truncate table profile_avatar_object,\"user\" cascade");storage.objects.clear();storage.failPut=false;storage.failDelete=false;
 }
 record Account(UUID id,String token){}
 Account account(){
   UUID id=UUID.randomUUID();String email=id+"@example.invalid";
   jdbc.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic Member','synthetic')",id,email);
   jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",id);
   jdbc.update("insert into user_preferences(user_id,notify) values (?,false)",id);
   jdbc.update("insert into user_roles(user_id,roles) values (?,2)",id);
   return new Account(id,jwt.generateToken(id,email,"Synthetic Member",Set.of("ROLE_USER")));
 }
 record Result(int status,byte[] bytes,String cache,String contentType){
   JsonNode json()throws Exception{return JSON.readTree(bytes);}
 }
 Result request(Account a,String method,String path,String type,byte[] body)throws Exception{
   var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith"+path)).timeout(Duration.ofSeconds(15));
   if(a!=null)b.header("Authorization","Bearer "+a.token());
   if(type!=null)b.header("Content-Type",type);
   if(path.startsWith("/avatars/"))b.header("Accept","image/jpeg");
   var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body)).build(),HttpResponse.BodyHandlers.ofByteArray());
   return new Result(r.statusCode(),r.body(),r.headers().firstValue("Cache-Control").orElse(""),r.headers().firstValue("Content-Type").orElse(""));
 }
 Result json(Account a,String method,String path,String body)throws Exception{
   return request(a,method,path,body==null?null:"application/json",body==null?null:body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 byte[] png()throws Exception{
   var image=new BufferedImage(60,40,BufferedImage.TYPE_INT_RGB);
   var g=image.createGraphics();g.setColor(java.awt.Color.ORANGE);g.fillRect(0,0,60,40);g.dispose();
   try(var output=new ByteArrayOutputStream()){ImageIO.write(image,"png",output);return output.toByteArray();}
 }
 Result upload(Account a,byte[] bytes)throws Exception{return request(a,"PUT","/user/avatar","image/png",bytes);}
 UUID version(String path){return UUID.fromString(path.substring("/avatars/".length()));}
 @Test void atomicReplaceScopedReadsFailureCleanupAndRemove()throws Exception{
   var owner=account();var peer=account();var outside=account();byte[] input=png();
   var initial=json(owner,"GET","/user/avatar",null);
   assertThat(initial.status()).isEqualTo(200);assertThat(initial.json().required("enabled").asBoolean()).isTrue();assertThat(initial.json().required("avatar_url").isNull()).isTrue();
   var first=upload(owner,input);assertThat(first.status()).isEqualTo(200);assertThat(first.cache()).contains("no-store");
   String old=first.json().required("avatar_url").asText();UUID oldId=version(old);
   assertThat(storage.objects).containsOnlyKeys(oldId);assertThat(storage.objects.get(oldId)).isNotEqualTo(input);
   var image=json(owner,"GET",old,null);assertThat(image.status()).isEqualTo(200);assertThat(image.cache()).contains("no-store");assertThat(image.contentType()).isEqualTo("image/jpeg");
   var decoded=ImageIO.read(new ByteArrayInputStream(image.bytes()));assertThat(decoded.getWidth()).isEqualTo(256);assertThat(decoded.getHeight()).isEqualTo(256);
   assertThat(json(null,"GET",old,null).status()).isIn(401,403);
   var denied=json(outside,"GET",old,null);var unknown=json(outside,"GET","/avatars/"+UUID.randomUUID(),null);
   assertThat(denied.status()).isEqualTo(404);assertThat(unknown.status()).isEqualTo(404);
   assertThat(denied.contentType()).isEqualTo("application/json");assertThat(denied.cache()).contains("no-store","private");
   assertThat(denied.json().required("code").asText()).isEqualTo("avatar.not_found");assertThat(denied.json()).isEqualTo(unknown.json());
   var film=json(owner,"POST","/movies/collections","{\"name\":\"Synthetic shared\",\"visibility\":\"PRIVATE\",\"admission\":\"OPEN\"}");
   assertThat(film.status()).isEqualTo(201);String rank=film.json().required("ranking_id").asText();
   assertThat(json(peer,"POST","/movies/collections/"+rank+"/join",null).status()).isEqualTo(204);
   assertThat(json(peer,"GET",old,null).status()).isEqualTo(200);
   var candidates=json(owner,"GET","/friendships/candidates",null);String handle=candidates.json().at("/items/0/recipient_id").asText();
   var friendship=json(owner,"POST","/friendships/requests","{\"recipient_id\":\""+handle+"\"}").json().required("friendship_id").asText();
   assertThat(json(peer,"POST","/friendships/"+friendship+"/block",null).status()).isEqualTo(204);
   assertThat(json(peer,"GET",old,null).status()).isEqualTo(404);
   storage.failPut=true;assertThat(upload(owner,input).status()).isEqualTo(503);
   assertThat(json(owner,"GET","/user/avatar",null).json().required("avatar_url").asText()).isEqualTo(old);
   assertThat(storage.objects).containsKey(oldId);storage.failPut=false;
   var second=upload(owner,input);assertThat(second.status()).isEqualTo(200);String newer=second.json().required("avatar_url").asText();
   assertThat(newer).isNotEqualTo(old);assertThat(json(owner,"GET",old,null).status()).isEqualTo(404);
   assertThat(json(owner,"GET",newer,null).status()).isEqualTo(200);
   jdbc.update("update profile_avatar_object set staged_at=now()-interval '20 minutes',next_attempt_at=now()-interval '1 second'");
   storage.failDelete=true;assertThat(journal.cleanupOne(storage)).isTrue();assertThat(storage.objects).hasSize(3);
   storage.failDelete=false;jdbc.update("update profile_avatar_object set next_attempt_at=now()-interval '1 second'");
   for(int i=0;i<5;i++)if(!journal.cleanupOne(storage))break;
   assertThat(storage.objects).containsOnlyKeys(version(newer));
   assertThat(json(owner,"DELETE","/user/avatar",null).json().required("avatar_url").isNull()).isTrue();
   assertThat(json(owner,"DELETE","/user/avatar",null).status()).isEqualTo(200);assertThat(json(owner,"GET",newer,null).status()).isEqualTo(404);
   assertThat(journal.cleanupOne(storage)).isTrue();assertThat(storage.objects).isEmpty();
 }
 @Test void validAttemptBudgetAndAccountDeletionOrphanRemainSafe()throws Exception{
   var owner=account();byte[] input=png();
   assertThat(request(owner,"PUT","/user/avatar","image/png",new byte[1_000_001]).status()).isEqualTo(413);
   assertThat(request(owner,"PUT","/user/avatar","image/jpeg",input).status()).isEqualTo(400);
   for(int i=0;i<10;i++)assertThat(upload(owner,input).status()).isEqualTo(200);
   var rate=upload(owner,input);assertThat(rate.status()).isEqualTo(429);assertThat(rate.json().required("code").asText()).isEqualTo("avatar.rate_limit");
   assertThat(jdbc.queryForObject("select attempts from profile_avatar_upload_day where account_id=?",Integer.class,owner.id())).isEqualTo(10);
   jdbc.update("delete from user_roles where user_id=?",owner.id());
   jdbc.update("delete from user_preferences where user_id=?",owner.id());
   jdbc.update("delete from user_statistics where user_id=?",owner.id());
   jdbc.update("delete from \"user\" where id=?",owner.id());
   assertThat(jdbc.queryForObject("select count(*) from user_profile_avatar",Long.class)).isZero();
   jdbc.update("update profile_avatar_object set staged_at=now()-interval '20 minutes',next_attempt_at=now()-interval '1 second'");
   for(int i=0;i<15;i++)if(!journal.cleanupOne(storage))break;
   assertThat(storage.objects).isEmpty();assertThat(jdbc.queryForObject("select count(*) from profile_avatar_object",Long.class)).isZero();
 }
}
