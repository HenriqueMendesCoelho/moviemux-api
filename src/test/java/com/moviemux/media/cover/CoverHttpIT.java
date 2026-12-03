package com.moviemux.media.cover;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.moviemux.application.spring.security.util.JWTUtil;
import com.moviemux.avatar.domain.AvatarFailure;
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
@Import(CoverHttpIT.StorageFixture.class)
class CoverHttpIT {
 private static final String SCHEMA="cover_http_test_"+UUID.randomUUID().toString().replace("-","");
 private static final ObjectMapper JSON=new ObjectMapper();
 private static String url,user,password;
 @LocalServerPort int port;
 @Autowired JdbcTemplate jdbc;
 @Autowired JWTUtil jwt;
 @Autowired FakeStorage storage;
 @Autowired CoverJournal journal;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 @TestConfiguration
 static class StorageFixture {
   @Bean @Primary FakeStorage fakeCoverStorage(){return new FakeStorage();}
 }
 static final class FakeStorage implements CoverStorage {
   final Map<UUID,byte[]> objects=new ConcurrentHashMap<>();
   volatile boolean failPut,failDelete;
   public boolean enabled(){return true;}
   public void put(CoverKind kind,UUID version,byte[] data){
     objects.put(version,data.clone());
     if(failPut)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);
   }
   public byte[] get(CoverKind kind,UUID version){var b=objects.get(version);if(b==null)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);return b.clone();}
   public void delete(CoverKind kind,UUID version){if(failDelete)throw new AvatarFailure(AvatarFailure.Reason.UNAVAILABLE);objects.remove(version);}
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
   jdbc.execute("truncate table resource_cover_object,\"user\" cascade");storage.objects.clear();storage.failPut=false;storage.failDelete=false;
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
   if(path.endsWith("/cover/image"))b.header("Accept","image/jpeg");
   var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body)).build(),HttpResponse.BodyHandlers.ofByteArray());
   return new Result(r.statusCode(),r.body(),r.headers().firstValue("Cache-Control").orElse(""),r.headers().firstValue("Content-Type").orElse(""));
 }
 void assertDeniedImage(Result result)throws Exception{
   assertThat(result.status()).isEqualTo(404);
   assertThat(result.cache()).contains("no-store");
   assertThat(result.contentType()).startsWith("application/json");
   assertThat(result.json().required("code").asText()).isEqualTo("cover.not_found");
 }
 Result json(Account a,String method,String path,String body)throws Exception{
   return request(a,method,path,body==null?null:"application/json",body==null?null:body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 byte[] png()throws Exception{
   var image=new BufferedImage(60,40,BufferedImage.TYPE_INT_RGB);
   var g=image.createGraphics();g.setColor(java.awt.Color.ORANGE);g.fillRect(0,0,60,40);g.dispose();
   try(var output=new ByteArrayOutputStream()){ImageIO.write(image,"png",output);return output.toByteArray();}
 }

 @Test void privateCollectionCoverIsOwnerOrExplicitReadAndEditGrantOnly()throws Exception{
   var owner=account();var peer=account();var outside=account();byte[] input=png();
   String ranking=json(owner,"POST","/movies/collections","{\"name\":\"Synthetic shared\",\"visibility\":\"PRIVATE\",\"admission\":\"OPEN\"}").json().required("ranking_id").asText();
   String path="/movies/collections/"+ranking+"/cover";
   assertThat(json(peer,"POST","/movies/collections/"+ranking+"/join",null).status()).isEqualTo(204);
   assertThat(request(owner,"PUT",path,"image/png",input).status()).isEqualTo(200);
   var current=json(owner,"GET",path,null).json().required("version").asText();
   assertThat(json(peer,"GET",path+"/image",null).status()).isEqualTo(200);
   assertDeniedImage(json(outside,"GET",path+"/image",null));
   String alias="/rankings/"+ranking+"/cover";
   assertDeniedImage(json(outside,"GET",alias+"/image",null));
   assertThat(json(peer,"GET",alias+"/image",null).bytes()).isEqualTo(json(peer,"GET",path+"/image",null).bytes());
   assertThat(request(peer,"PUT",path,"image/png",input).status()).isEqualTo(404);
   UUID membership=jdbc.queryForObject("select membership_id from ranking_membership where ranking_id=? and user_id=?",UUID.class,UUID.fromString(ranking),peer.id());
   String grant="/movies/collections/"+ranking+"/members/by-membership/"+membership+"/capabilities";
   assertThat(json(owner,"PUT",grant,"{\"capabilities\":[\"READ\",\"EDIT_COVER\"]}").status()).isEqualTo(204);
   assertThat(json(peer,"GET",path,null).json().required("editable").asBoolean()).isTrue();
   var replacement=request(peer,"PUT",path,"image/png",input);
   assertThat(replacement.status()).isEqualTo(200);
   assertThat(replacement.json().required("version").asText()).isNotEqualTo(current);
   assertThat(storage.objects.values()).allSatisfy(bytes->assertThat(bytes.length).isLessThanOrEqualTo(51_200));
   assertThat(json(owner,"PUT",grant,"{\"capabilities\":[\"EDIT_COVER\"]}").status()).isEqualTo(204);
   assertDeniedImage(json(peer,"GET",path+"/image",null));
   assertThat(request(peer,"PUT",path,"image/png",input).status()).isEqualTo(404);
   storage.failPut=true;assertThat(request(owner,"PUT",path,"image/png",input).status()).isEqualTo(503);
   storage.failPut=false;assertThat(json(owner,"GET",path,null).json().required("version")).isEqualTo(replacement.json().required("version"));
   assertDeniedImage(json(null,"GET","/public/movies/collections/"+ranking+"/cover/image",null));
   assertDeniedImage(json(null,"GET","/public/rankings/"+ranking+"/cover/image",null));
   jdbc.update("update ranking set visibility='PUBLIC' where id=?",UUID.fromString(ranking));
   Result publicCanonical=json(null,"GET","/public/movies/collections/"+ranking+"/cover/image",null);
   assertThat(publicCanonical.status()).isEqualTo(200);
   assertThat(json(null,"GET","/public/rankings/"+ranking+"/cover/image",null).bytes()).isEqualTo(publicCanonical.bytes());
   assertThat(json(null,"PUT","/public/rankings/"+ranking+"/cover/image",null).status()).isEqualTo(404);
   jdbc.update("update ranking set visibility='PRIVATE' where id=?",UUID.fromString(ranking));
   assertDeniedImage(json(null,"GET","/public/movies/collections/"+ranking+"/cover/image",null));
   assertThat(json(owner,"DELETE",path,null).status()).isEqualTo(200);
   assertDeniedImage(json(owner,"GET",path+"/image",null));
   jdbc.update("update resource_cover_object set staged_at=now()-interval '20 minutes',next_attempt_at=now()-interval '1 second'");
   for(int i=0;i<10&&journal.cleanupOne(storage);i++){}
   assertThat(storage.objects).isEmpty();
 }
 @Test void watchlistCoverOwnerOnlyAndShareabilityEnforced()throws Exception{
   var owner=account();var visitor=account();var id=UUID.randomUUID();
   jdbc.update("insert into user_wishlist(id,user_id,name,created_at,shareable) values(?,?,?,now(),false)",id,owner.id(),"Synthetic list");
   String path="/user/wishlist/"+id+"/cover";
   assertThat(request(owner,"PUT",path,"image/png",png()).status()).isEqualTo(200);
   assertDeniedImage(json(visitor,"GET",path+"/image",null));
   jdbc.update("update user_wishlist set shareable=true where id=?",id);
   assertThat(json(visitor,"GET",path+"/image",null).status()).isEqualTo(200);
   assertThat(request(visitor,"PUT",path,"image/png",png()).status()).isEqualTo(404);
   assertThat(json(visitor,"DELETE",path,null).status()).isEqualTo(404);
   jdbc.update("delete from user_wishlist where id=?",id);
   assertDeniedImage(json(owner,"GET",path+"/image",null));
   jdbc.update("update resource_cover_object set staged_at=now()-interval '20 minutes',next_attempt_at=now()-interval '1 second'");
   assertThat(journal.cleanupOne(storage)).isTrue();assertThat(storage.objects).isEmpty();
 }
}
