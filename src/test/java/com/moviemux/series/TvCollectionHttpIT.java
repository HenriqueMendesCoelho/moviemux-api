package com.moviemux.series;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.moviemux.application.spring.security.util.JWTUtil;
import com.moviemux.series.domain.repository.TvAccountHistory;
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

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties="tv.enabled=true")
@ActiveProfiles("test")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_CLASS)
class TvCollectionHttpIT {
  private static final String SCHEMA="tv_collection_http_test_"+UUID.randomUUID().toString().replace("-","");
  private static final String TV="/tv/collections",MOVIES="/movies/collections";
  private static final ObjectMapper JSON=new ObjectMapper();
  private static final AtomicInteger KIT_CALLS=new AtomicInteger();
  private static String url,user,password;private static HttpServer kit;
  @LocalServerPort int port;
  @Autowired JdbcTemplate jdbc;
  @Autowired JWTUtil jwt;
  @Autowired TvAccountHistory history;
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
      KIT_CALLS.incrementAndGet();String path=exchange.getRequestURI().getPath();String response;
      if(path.equals("/api/v1/tmdb/tv/123"))response="""
        {"id":123,"name":"Synthetic TV","poster_path":"/safe.jpg","seasons":[{"id":901,"season_number":1,"episode_count":2}]}
        """;
      else if(path.equals("/api/v1/tmdb/tv/123/season/1"))response="""
        {"id":901,"season_number":1,"episodes":[
          {"id":1001,"episode_number":1,"season_number":1,"show_id":123,"name":"Hidden spoiler","overview":"Hidden plot","still_path":"/spoiler.jpg","runtime":45},
          {"id":1002,"episode_number":2,"season_number":1,"show_id":123,"name":"Hidden spoiler 2"}]}
        """;
      else if(path.equals("/api/v1/tmdb/tv/124"))response="""
        {"id":124,"name":"Synthetic second TV","seasons":[{"id":902,"season_number":1,"episode_count":1}]}
        """;
      else if(path.equals("/api/v1/tmdb/tv/124/season/1"))response="""
        {"id":902,"season_number":1,"episodes":[{"id":1003,"episode_number":1,"season_number":1,"show_id":124}]}
        """;
      else {exchange.sendResponseHeaders(404,-1);exchange.close();return;}
      byte[] bytes=response.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,bytes.length);
      try(var out=exchange.getResponseBody()){out.write(bytes);}
    });
    kit.start();
    p.add("spring.datasource.url",()->url);p.add("spring.datasource.username",()->user);p.add("spring.datasource.password",()->password);
    p.add("spring.datasource.hikari.schema",()->SCHEMA);p.add("spring.flyway.default-schema",()->SCHEMA);
    p.add("spring.flyway.schemas",()->SCHEMA);p.add("spring.jpa.properties.hibernate.default_schema",()->SCHEMA);
    p.add("kit.url",()->"http://127.0.0.1:"+kit.getAddress().getPort());p.add("kit.key",()->"synthetic");
    p.add("ranking.creation.max-owned",()->"1");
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
  String create(Account owner,String name,String mode)throws Exception{
    return expect(owner,"POST",TV,JSON.createObjectNode().put("name",name).put("admission",mode).toString(),201).get("collection_id").asText();
  }
  String payload(String field,String value){return JSON.createObjectNode().put(field,value).toString();}
  String attachment(Account owner,String rank)throws Exception{
    var result=request(owner,"POST",TV+"/"+rank+"/entries/tmdb","{\"tmdb_id\":123}");
    assertThat(result.status()).isIn(200,201);return result.body().get("entry_id").asText();
  }

  @Test void privateTvInvitationAndEpisodeRatingRevealAreScopedAndIndependent()throws Exception{
    var owner=account(true);var member=account(false);var outsider=account(true);
    String rank=create(owner,"Episodes","INVITATION"),base=TV+"/"+rank;
    expect(outsider,"GET",base,null,404);
    expect(owner,"GET",MOVIES+"/"+rank,null,404); // no TV IDs accepted as film collections
    expect(member,"GET",base+"/admission",null,404);
    expect(member,"POST",base+"/join",null,404);
    expect(member,"POST",base+"/invitations/email",payload("email",member.email()),404);
    for(String email:List.of(member.email(),"absent@example.invalid",member.email())){
      var r=request(owner,"POST",base+"/invitations/email",payload("email",email));
      assertThat(r.status()).isEqualTo(202);assertThat(r.raw()).isEmpty();
    }
    assertThat(expect(outsider,"GET",TV+"/invitations/incoming",null,200).size()).isZero();
    var invites=expect(member,"GET",TV+"/invitations/incoming",null,200);
    assertThat(invites.size()).isEqualTo(1);String invitation=invites.get(0).get("invitation_id").asText();
    expect(outsider,"POST",base+"/invitations/"+invitation+"/accept",null,404);
    expect(member,"POST",base+"/invitations/"+invitation+"/accept",null,204);
    expect(member,"POST",base+"/invitations/"+invitation+"/accept",null,204);
    assertThat(expect(member,"GET",base,null,200).get("capabilities").toString()).contains("READ","RATE_OWN").doesNotContain("ADD_ENTRY");
    assertThat(history.hasProtectedHistory(owner.id())).isTrue();assertThat(history.hasProtectedHistory(member.id())).isTrue();

    String entry=attachment(owner,rank),entryBase=base+"/entries/"+entry;
    assertThat(attachment(owner,rank)).isEqualTo(entry);assertThat(KIT_CALLS.get()).isEqualTo(1);
    expect(member,"POST",base+"/entries/tmdb","{\"tmdb_id\":123}",404);
    var seasons=expect(member,"GET",entryBase+"/seasons",null,200);assertThat(seasons.size()).isEqualTo(1);
    String season=seasons.get(0).get("season_id").asText();assertThat(seasons.get(0).get("synced").asBoolean()).isFalse();
    expect(member,"POST",entryBase+"/seasons/"+season+"/sync",null,404);
    expect(owner,"POST",entryBase+"/seasons/"+season+"/sync",null,204);assertThat(KIT_CALLS.get()).isEqualTo(2);
    var episodes=expect(member,"GET",entryBase+"/seasons/"+season+"/episodes",null,200);
    assertThat(episodes.size()).isEqualTo(2);assertThat(episodes.toString()).doesNotContain("Hidden spoiler","Hidden plot","still_path");
    String ep=episodes.get(0).get("episode_id").asText(),second=episodes.get(1).get("episode_id").asText();
    String episode=entryBase+"/episodes/"+ep;
    expect(owner,"PUT",episode+"/rating/me","{\"score\":8}",200);
    expect(member,"PUT",episode+"/rating/me","{\"score\":0}",200);
    expect(member,"PUT",episode+"/rating/me","{\"score\":0}",200);
    assertThat(jdbc.queryForObject("select count(*) from tv_episode_rating",Integer.class)).isEqualTo(2);
    assertThat(jdbc.queryForObject("select xp_units from progression_account where account_id=?",Long.class,member.id())).isEqualTo(30L);
    assertThat(jdbc.queryForObject("select xp_units from progression_account where account_id=?",Long.class,owner.id())).isEqualTo(30L);
    var hidden=expect(member,"GET",episode,null,200);assertThat(hidden.get("own_score").asInt()).isZero();
    assertThat(hidden.get("review_count").isNull()).isTrue();assertThat(hidden.get("total_score").isNull()).isTrue();
    assertThat(hidden.get("average_rating").isNull()).isTrue();
    assertThat(expect(member,"GET",episode+"/reviews",null,200).get("reviews").size()).isZero();
    expect(outsider,"GET",episode,null,404);
    expect(member,"POST",episode+"/reveal",null,404);
    jdbc.update("insert into progression_legacy_badge(account_id,granted,updated_at,updated_by) values (?,true,now(),?)",member.id(),owner.id());
    var roster=expect(owner,"GET",base+"/members",null,200);
    assertThat(roster.toString()).contains("\"legacy_badge\":true","\"highest_level_badge\":null");
    String handle=null;for(var row:roster)if(!row.get("owned").asBoolean())handle=row.get("membership_id").asText();
    assertThat(handle).isNotNull();assertThat(roster.toString()).doesNotContain(member.email(),member.id().toString());
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"REVEAL_OWN_ENTRY\"]}",204);
    expect(member,"POST",episode+"/reveal",null,404); // author owns a different account
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"REVEAL_ENTRY\"]}",204);
    expect(member,"POST",episode+"/reveal",null,200);expect(member,"POST",episode+"/reveal",null,200);
    var shown=expect(member,"GET",episode,null,200);assertThat(shown.get("review_count").asInt()).isEqualTo(2);
    assertThat(shown.get("total_score").asInt()).isEqualTo(8);assertThat(shown.get("average_rating").asDouble()).isEqualTo(4.0);
    var reviews=expect(member,"GET",episode+"/reviews",null,200).get("reviews");
    assertThat(reviews.size()).isEqualTo(2);
    var zero=java.util.stream.StreamSupport.stream(reviews.spliterator(),false).filter(row->row.get("score").asInt()==0).findFirst().orElseThrow();
    assertThat(zero.required("progression_badge").required("legacy_badge").asBoolean()).isTrue();
    assertThat(zero.required("progression_badge").required("highest_level_badge").isNull()).isTrue();
    jdbc.update("update progression_legacy_badge set granted=false where account_id=?",member.id());
    assertThat(expect(member,"GET",episode+"/reviews",null,200).toString()).doesNotContain("\"legacy_badge\":true");
    expect(outsider,"GET",episode+"/reviews",null,404);
    expect(member,"PUT",episode+"/rating/me","{\"score\":5}",200);
    assertThat(jdbc.queryForObject("select xp_units from progression_account where account_id=?",Long.class,member.id())).isEqualTo(30L);
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\"]}",204);
    expect(member,"POST",entryBase+"/episodes/"+second+"/reveal",null,404);
    expect(owner,"POST",entryBase+"/episodes/"+second+"/reveal",null,200);
    // OWN reveal is a separate current grant, never inferred from ADD_ENTRY or creator identity.
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"ADD_ENTRY\",\"REVEAL_OWN_ENTRY\"]}",204);
    var ownEntry=expect(member,"POST",base+"/entries/tmdb","{\"tmdb_id\":124}",201).get("entry_id").asText();
    String ownBase=base+"/entries/"+ownEntry;
    String ownSeason=expect(member,"GET",ownBase+"/seasons",null,200).get(0).get("season_id").asText();
    expect(member,"POST",ownBase+"/seasons/"+ownSeason+"/sync",null,204);
    String ownEpisode=expect(member,"GET",ownBase+"/seasons/"+ownSeason+"/episodes",null,200).get(0).get("episode_id").asText();
    assertThat(expect(member,"GET",ownBase+"/episodes/"+ownEpisode,null,200).get("can_reveal").asBoolean()).isTrue();
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"ADD_ENTRY\"]}",204);
    expect(member,"POST",ownBase+"/episodes/"+ownEpisode+"/reveal",null,404);
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"ADD_ENTRY\",\"REVEAL_OWN_ENTRY\"]}",204);
    expect(member,"POST",ownBase+"/episodes/"+ownEpisode+"/reveal",null,200);


    String other=create(owner,"Another TV","OPEN"),otherBase=TV+"/"+other;
    expect(member,"GET",otherBase+"/admission",null,200);
    expect(member,"POST",otherBase+"/join",null,204);
    String otherEntry=attachment(owner,other);
    var independent=expect(member,"GET",otherBase+"/entries/"+otherEntry+"/episodes/"+ep,null,200);
    assertThat(independent.get("revealed").asBoolean()).isFalse();assertThat(independent.get("own_score").isNull()).isTrue();
    expect(member,"PUT",otherBase+"/entries/"+otherEntry+"/episodes/"+ep+"/rating/me","{\"score\":10}",200);
    assertThat(jdbc.queryForObject("select xp_units from progression_account where account_id=?",Long.class,member.id())).isEqualTo(30L);
    assertThat(jdbc.queryForObject("select count(*) from progression_claim where account_id=? and event_kind='EPISODE_RATING'",Long.class,member.id())).isEqualTo(1L);
    expect(owner,"GET",otherBase+"/entries/"+entry+"/episodes/"+ep,null,404); // old entry in new collection
  }

  @Test void seriesSeasonEpisodeOpinionsHaveIndependentManualDisclosureAndNoNewXp()throws Exception{
    var owner=account(true);var member=account(false);var outsider=account(true);
    String rank=create(owner,"Independent","OPEN"),base=TV+"/"+rank;
    expect(member,"POST",base+"/join",null,204);
    String entry=attachment(owner,rank),series=base+"/entries/"+entry;
    String seasonId=expect(member,"GET",series+"/seasons",null,200).get(0).get("season_id").asText();
    String season=series+"/seasons/"+seasonId;
    expect(owner,"POST",season+"/sync",null,204);
    String ep=expect(member,"GET",season+"/episodes",null,200).get(0).get("episode_id").asText();
    String episode=series+"/episodes/"+ep;
    assertThat(expect(member,"GET",series+"/rating",null,200).get("own_score").isNull()).isTrue();
    assertThat(expect(member,"GET",season,null,200).get("own_score").isNull()).isTrue();
    assertThat(expect(owner,"PUT",series+"/rating/me","{\"score\":8,\"comment\":\"Owner series opinion\"}",200).get("entry_id").asText()).isEqualTo(entry);
    assertThat(expect(member,"PUT",series+"/rating/me","{\"score\":0,\"comment\":\"Member series opinion\"}",200).get("score").asInt()).isZero();
    assertThat(expect(member,"PUT",season+"/rating/me","{\"score\":6,\"comment\":\"Member season opinion\"}",200).get("season_id").asText()).isEqualTo(seasonId);
    expect(owner,"PUT",season+"/rating/me","{\"score\":4}",200);
    expect(member,"PUT",episode+"/rating/me","{\"score\":3,\"comment\":\"Member episode opinion\"}",200);
    var at=jdbc.queryForObject("select updated_at from tv_series_rating where user_id=?",java.time.OffsetDateTime.class,member.id());
    expect(member,"PUT",series+"/rating/me","{\"score\":0}",200);
    assertThat(jdbc.queryForObject("select updated_at from tv_series_rating where user_id=?",java.time.OffsetDateTime.class,member.id())).isEqualTo(at);
    assertThat(expect(member,"GET",series+"/rating",null,200).get("own_comment").asText()).isEqualTo("Member series opinion");
    assertThat(expect(member,"GET",season,null,200).get("own_comment").asText()).isEqualTo("Member season opinion");
    assertThat(expect(member,"GET",episode,null,200).get("own_comment").asText()).isEqualTo("Member episode opinion");
    expect(member,"PUT",series+"/rating/me","{\"score\":0,\"comment\":42}",400);
    expect(member,"PUT",series+"/rating/me","{\"score\":0,\"comment\":\""+ "x".repeat(501)+"\"}",400);
    expect(member,"PUT",series+"/rating/me","{\"score\":11}",400);
    expect(member,"PUT",season+"/rating/me","{\"score\":1.5}",400);
    expect(member,"PUT",season+"/rating/me","{\"score\":1,\"user_id\":\"x\"}",400);
    expect(outsider,"GET",series+"/rating",null,404);
    expect(outsider,"GET",season+"/reviews",null,404);
    expect(member,"POST",series+"/reveal",null,404);
    expect(member,"POST",season+"/reveal",null,404);
    expect(owner,"POST",episode+"/reveal",null,200);
    for(String detail:List.of(series+"/rating",season)){
      var hidden=expect(member,"GET",detail,null,200);
      assertThat(hidden.get("revealed").asBoolean()).isFalse();
      for(String field:List.of("review_count","total_score","average_rating"))assertThat(hidden.get(field).isNull()).isTrue();
    }
    assertThat(expect(member,"GET",series+"/rating",null,200).get("own_score").asInt()).isZero();
    assertThat(expect(member,"GET",season,null,200).get("own_score").asInt()).isEqualTo(6);
    assertThat(expect(member,"GET",episode,null,200).get("own_score").asInt()).isEqualTo(3);
    assertThat(expect(member,"GET",series+"/reviews",null,200).get("reviews").size()).isZero();
    assertThat(expect(member,"GET",season+"/reviews",null,200).get("reviews").size()).isZero();
    expect(owner,"POST",series+"/reveal",null,200);expect(owner,"POST",series+"/reveal",null,200);
    var seriesShown=expect(member,"GET",series+"/rating",null,200);
    assertThat(seriesShown.get("review_count").asInt()).isEqualTo(2);
    assertThat(seriesShown.get("total_score").asInt()).isEqualTo(8);
    assertThat(seriesShown.get("average_rating").asDouble()).isEqualTo(4.0);
    var seriesReviews=expect(member,"GET",series+"/reviews",null,200).get("reviews");
    assertThat(seriesReviews.size()).isEqualTo(2);
    assertThat(seriesReviews.toString()).contains("Owner series opinion","Member series opinion").doesNotContain("Member season opinion","Member episode opinion");
    expect(member,"PUT",series+"/rating/me","{\"score\":0,\"comment\":null}",200);
    assertThat(expect(member,"GET",series+"/rating",null,200).get("own_comment").isNull()).isTrue();
    assertThat(expect(member,"GET",season,null,200).get("own_comment").asText()).isEqualTo("Member season opinion");
    assertThat(expect(member,"GET",season,null,200).get("revealed").asBoolean()).isFalse();
    String handle=null;for(var row:expect(owner,"GET",base+"/members",null,200))if(!row.get("owned").asBoolean())handle=row.get("membership_id").asText();
    assertThat(handle).isNotNull();
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"ADD_ENTRY\",\"REVEAL_OWN_ENTRY\"]}",204);
    expect(member,"POST",season+"/reveal",null,404);
    String otherEntry=expect(member,"POST",base+"/entries/tmdb","{\"tmdb_id\":124}",201).get("entry_id").asText();
    String other=base+"/entries/"+otherEntry;
    String otherSeason=other+"/seasons/"+expect(member,"GET",other+"/seasons",null,200).get(0).get("season_id").asText();
    expect(member,"GET",other+"/seasons/"+seasonId,null,404);
    expect(member,"PUT",other+"/seasons/"+seasonId+"/rating/me","{\"score\":10}",404);
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"ADD_ENTRY\"]}",204);
    expect(member,"POST",other+"/reveal",null,404);expect(member,"POST",otherSeason+"/reveal",null,404);
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\",\"RATE_OWN\",\"REVEAL_ENTRY\"]}",204);
    expect(member,"POST",season+"/reveal",null,200);expect(member,"POST",season+"/reveal",null,200);
    assertThat(expect(member,"GET",season,null,200).get("average_rating").asDouble()).isEqualTo(5.0);
    assertThat(expect(member,"GET",season+"/reviews",null,200).get("reviews").size()).isEqualTo(2);
    expect(owner,"PUT",base+"/members/"+handle+"/capabilities","{\"capabilities\":[\"READ\"]}",204);
    expect(member,"PUT",season+"/rating/me","{\"score\":10}",404);
    expect(member,"POST",season+"/reveal",null,404);
    String next=create(owner,"Second Collection","OPEN"),nextBase=TV+"/"+next;
    expect(member,"POST",nextBase+"/join",null,204);
    String nextEntry=attachment(owner,next),nextSeries=nextBase+"/entries/"+nextEntry;
    assertThat(expect(member,"GET",nextSeries+"/rating",null,200).get("own_score").isNull()).isTrue();
    assertThat(expect(member,"GET",nextSeries+"/seasons/"+seasonId,null,200).get("revealed").asBoolean()).isFalse();
    expect(member,"GET",nextBase+"/entries/"+entry+"/rating",null,404);
    assertThat(jdbc.queryForObject("select xp_units from progression_account where account_id=?",Long.class,member.id())).isEqualTo(30L);
    assertThat(jdbc.queryForObject("select count(*) from progression_claim",Long.class)).isEqualTo(1L);
    assertThat(jdbc.queryForObject("select count(*) from tv_series_rating",Long.class)).isEqualTo(2L);
    assertThat(jdbc.queryForObject("select count(*) from tv_season_rating",Long.class)).isEqualTo(2L);
    assertThat(KIT_CALLS.get()).isEqualTo(3);
  }

  @Test void ownedQuotaIsSharedAcrossFilmAndTvModes()throws Exception{
    var first=account(false);var second=account(false);
    create(first,"One TV","OPEN");
    expect(first,"POST",MOVIES,"{\"name\":\"Film\",\"visibility\":\"PRIVATE\",\"admission\":\"INVITATION\"}",409);
    var film=expect(second,"POST",MOVIES,"{\"name\":\"Film\",\"visibility\":\"PRIVATE\",\"admission\":\"INVITATION\"}",201);
    expect(second,"POST",TV,"{\"name\":\"TV\",\"admission\":\"OPEN\"}",409);
    expect(second,"GET",TV+"/"+film.get("ranking_id").asText(),null,404);
  }
}
