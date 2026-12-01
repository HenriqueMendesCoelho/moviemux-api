package com.moviemux.series;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.moviemux.application.spring.security.util.JWTUtil;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class TvUnavailableHttpIT {
  private static final String SCHEMA="tv_disabled_http_test_"+UUID.randomUUID().toString().replace("-","");
  private static final String TV="/tv/collections",MOVIES="/movies/collections";
  private static final ObjectMapper JSON=new ObjectMapper();
  private static final AtomicInteger KIT_CALLS=new AtomicInteger();
  private static String url,user,password;private static HttpServer kit;
  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JWTUtil jwt;

  private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry p)throws Exception{
    url=System.getenv("TEST_DATABASE_URL");
    if(url==null||!url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
      throw new IllegalStateException("Disposable loopback test database required");
    user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");
    password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
    try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){s.execute("create schema "+SCHEMA);}
    kit=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    kit.createContext("/",exchange->{
      KIT_CALLS.incrementAndGet();exchange.sendResponseHeaders(404,-1);exchange.close();
    });
    kit.start();
    p.add("spring.datasource.url",()->url);p.add("spring.datasource.username",()->user);p.add("spring.datasource.password",()->password);
    p.add("spring.datasource.hikari.schema",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
    p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
    p.add("kit.url",()->"http://127.0.0.1:"+kit.getAddress().getPort());p.add("kit.key",()->"synthetic");
    p.add("ranking.creation.max-owned",()->"300");
  }
  @AfterAll static void teardown()throws Exception{
    if(kit!=null)kit.stop(0);
    if(url!=null)try(var c=DriverManager.getConnection(url,user,password);var s=c.createStatement()){s.execute("drop schema "+SCHEMA+" cascade");}
  }
  @BeforeEach void reset(){
    // Only the test-owned schema and synthetic resource tables.
    jdbc.execute("truncate table tv_series_catalog, \"user\" restart identity cascade");KIT_CALLS.set(0);
  }
  record Account(UUID id,String email,String token){}
  Account account(boolean admin){
    UUID id=UUID.randomUUID();String email=id+"@example.invalid";
    jdbc.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic member','synthetic')",id,email);
    jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",id);
    jdbc.update("insert into user_preferences(user_id,notify) values (?,false)",id);
    jdbc.update("insert into user_roles(user_id,roles) values (?,2)",id);
    if(admin)jdbc.update("insert into user_roles(user_id,roles) values (?,1)",id);
    return new Account(id,email,jwt.generateToken(id,email,"Synthetic member",admin?Set.of("ROLE_USER","ROLE_ADM"):Set.of("ROLE_USER")));
  }
  record Result(int status,JsonNode body,String raw){}
  Result request(Account account,String method,String path,String body)throws Exception{
    var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith"+path)).timeout(Duration.ofSeconds(10));
    if(account!=null)b.header("Authorization","Bearer "+account.token());
    if(body!=null)b.header("Content-Type","application/json");
    var r=http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),
      HttpResponse.BodyHandlers.ofString());
    return new Result(r.statusCode(),r.body().isBlank()?NullNode.instance:JSON.readTree(r.body()),r.body());
  }
  JsonNode expect(Account a,String method,String path,String body,int status)throws Exception{
    var r=request(a,method,path,body);assertThat(r.status()).as(method+" "+path+" "+r.raw()).isEqualTo(status);return r.body();
  }

  @Test void defaultOffDoesNotContactKitOrMutateTvAndKeepsMovieRecommendations()throws Exception{
    var owner=account(false); var filmPeer=account(false);var televisionPeer=account(false);
    UUID television=UUID.randomUUID(),ownerHandle=UUID.randomUUID(),tvHandle=UUID.randomUUID();
    // Synthetic pre-existing TV history, inserted as an atomic deferred-owner membership fixture.
    new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())))
       .executeWithoutResult(tx->{
         jdbc.update("insert into tv_collection(id,owner_user_id,name,admission,created_at) values (?,?,'Synthetic retained TV','OPEN',now())",television,owner.id());
         jdbc.update("insert into tv_collection_membership(collection_id,user_id,membership_id,active,created_at) values (?,?,?,true,now()),(?,?,?,true,now())",
             television,owner.id(),ownerHandle,television,televisionPeer.id(),tvHandle);
         jdbc.update("insert into tv_collection_grant(collection_id,user_id,capability) values (?,?,'READ')",television,televisionPeer.id());
       });
    UUID historical=UUID.randomUUID();
    jdbc.update("insert into recommendation_message(id,sender_id,recipient_id,media_type,tmdb_id,title) values (?,?,?,'TV',123,'Retained TV card')",
        historical,owner.id(),televisionPeer.id());
    String base=TV+"/"+television;
    for(String path:List.of("/tv/catalog/search?query=Synthetic","/tv/catalog/123","/tv/catalog/123/seasons/1",TV,base,base+"/entries",base+"/members"))
      assertThat(expect(owner,"GET",path,null,404).get("code").asText()).isEqualTo("tv.disabled");
    expect(owner,"POST",TV,"{\"name\":\"No new TV\",\"admission\":\"OPEN\"}",404);
    expect(owner,"POST",base+"/entries/tmdb","{\"tmdb_id\":123}",404);
    expect(televisionPeer,"POST",base+"/join",null,404);
    String entry=base+"/entries/"+UUID.randomUUID(),season=entry+"/seasons/"+UUID.randomUUID();
    for(String path:List.of(entry+"/rating",entry+"/reviews",season,season+"/reviews"))
      expect(owner,"GET",path,null,404);
    for(String path:List.of(entry,season)){
      expect(owner,"PUT",path+"/rating/me","{\"score\":0}",404);
      expect(owner,"POST",path+"/reveal",null,404);
    }

    assertThat(KIT_CALLS.get()).isZero();
    assertThat(jdbc.queryForObject("select count(*) from tv_collection",Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from tv_collection_entry",Integer.class)).isZero();
    var film=expect(owner,"POST",MOVIES,"{\"name\":\"Synthetic movie\",\"visibility\":\"PRIVATE\",\"admission\":\"OPEN\"}",201);
    String rank=film.get("ranking_id").asText();
    expect(filmPeer,"POST",MOVIES+"/"+rank+"/join",null,204);
    assertThat(expect(owner,"GET",MOVIES,null,200).toString()).contains(rank);
    assertThat(expect(owner,"GET","/recommendations/recipients",null,200).get("items").size()).isZero();
    var peers=expect(owner,"GET","/friendships/candidates",null,200).get("items");
    assertThat(peers.size()).isEqualTo(1);
    String filmHandle=peers.get(0).get("recipient_id").asText();
    assertThat(filmHandle).isNotEqualTo(tvHandle.toString());
    var requested=expect(owner,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",filmHandle).toString(),201);
    String friendship=requested.get("friendship_id").asText();
    expect(filmPeer,"POST","/friendships/"+friendship+"/accept",null,204);
    var movieBody=JSON.createObjectNode().put("recipient_id",friendship).put("media_type","MOVIE").put("tmdb_id",456)
      .put("title","Synthetic movie").putNull("poster_path").putNull("message");
    assertThat(expect(owner,"POST","/recommendations",movieBody.deepCopy().put("media_type","TV").toString(),503).get("code").asText())
      .isEqualTo("recommendation.tv_disabled");
    expect(owner,"POST","/recommendations",movieBody.deepCopy().put("recipient_id",tvHandle.toString()).toString(),404);
    var movie=expect(owner,"POST","/recommendations",movieBody.toString(),201);
    assertThat(movie.get("media_type").asText()).isEqualTo("MOVIE");
    var movieId=movie.get("recommendation_id").asText();
    expect(filmPeer,"POST","/recommendations/"+movieId+"/respond","{\"response\":\"Movie reply\"}",200);
    assertThat(expect(televisionPeer,"GET","/recommendations?direction=INCOMING",null,200).get("items").get(0).get("recommendation_id").asText())
      .isEqualTo(historical.toString());
    expect(televisionPeer,"POST","/recommendations/"+historical+"/read",null,204);
    expect(televisionPeer,"POST","/recommendations/"+historical+"/respond","{\"response\":\"TV reply\"}",404);
    assertThat(jdbc.queryForObject("select count(*) from recommendation_message",Integer.class)).isEqualTo(2);
    assertThat(KIT_CALLS.get()).isZero();
  }
}
