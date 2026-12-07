package com.moviemux.rankingaccess;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import com.moviemux.application.spring.security.util.JWTUtil;
import com.moviemux.ranking.domain.model.RankingCapability;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Real HTTP filters, current principal, Flyway and PostgreSQL; no mocked authorization. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CollectionRealtimeHttpIT {
  private static final String SCHEMA = "collection_realtime_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final java.util.concurrent.LinkedBlockingQueue<Receipt> RECEIPTS=new java.util.concurrent.LinkedBlockingQueue<>();
  private static String databaseUrl, databaseUser, databasePassword;
  private static boolean ownsSchema;
  private static HttpServer externalStub;

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private DataSource dataSource;
  @Autowired private JWTUtil jwt;
  private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
      .followRedirects(HttpClient.Redirect.NEVER).build();

  @DynamicPropertySource
  static void isolatedDatabaseAndOutboundStub(DynamicPropertyRegistry properties) throws Exception {
    databaseUrl = System.getenv("TEST_DATABASE_URL");
    if (databaseUrl == null || !databaseUrl.matches(
        "jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*")) {
      throw new IllegalStateException("Ranking HTTP tests require a disposable loopback PostgreSQL test database");
    }
    databaseUser = System.getenv().getOrDefault("TEST_DATABASE_USER", "moviemux_test");
    databasePassword = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "moviemux_test");
    try (var connection = DriverManager.getConnection(databaseUrl, databaseUser, databasePassword);
        var statement = connection.createStatement()) {
      statement.execute("create schema " + SCHEMA);
      ownsSchema = true;
    }
    properties.add("spring.datasource.url", () -> databaseUrl);
    properties.add("spring.datasource.hikari.schema", () -> SCHEMA);
    properties.add("spring.flyway.default-schema", () -> SCHEMA);
    properties.add("spring.flyway.schemas", () -> SCHEMA);
    properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
    properties.add("spring.datasource.hikari.connection-init-sql", () -> "SET statement_timeout = '10s'");
    externalStub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    externalStub.createContext("/", exchange -> {
      RECEIPTS.add(new Receipt(exchange.getRequestMethod(),exchange.getRequestURI().getPath(),
          exchange.getRequestHeaders().getFirst("Authorization"),
          new String(exchange.getRequestBody().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));
      exchange.sendResponseHeaders(202, -1);
      exchange.close();
    });
    externalStub.start();
    String stubUrl = "http://127.0.0.1:" + externalStub.getAddress().getPort();
    for (String name : List.of("kit.url", "mail.url", "socket.io.api.url", "discord.webhook.url"))
      properties.add(name, () -> stubUrl);
    properties.add("moviemux.collection-realtime.enabled",()->true);
    properties.add("socket.io.api.key",()->"Kb.synthetic-realtime-test");
    properties.add("scheduling.enabled", () -> false);
    properties.add("send.mail", () -> false);
    properties.add("discord.webhook.execute", () -> false);
    properties.add("discord.webhook.update", () -> false);
  }

  @AfterAll
  static void releaseOwnedResources() throws Exception {
    try {
      if (ownsSchema) {
        try (var connection = DriverManager.getConnection(databaseUrl, databaseUser, databasePassword);
            var statement = connection.createStatement()) {
          statement.execute("drop schema " + SCHEMA + " cascade");
        }
      }
    } finally {
      if (externalStub != null) externalStub.stop(0);
    }
  }

  @Test void concealedParticipationPublishesWithoutExposingScoreAndUnknownDoesNot() throws Exception {
    var owner=user(false);UUID rank=ranking(owner,"PRIVATE");
    var hidden=round(rank,owner,false);var unknown=round(rank,owner,null);
    assertThat(rating("POST",rank,hidden.round,owner,"{\"score\":0}")).isEqualTo(201);expectHint(rank);
    var reader=user(false); membership(rank,reader,"READ");
    var outsider=user(false);
    String participants="/movies/collections/"+rank+"/entries/"+hidden.entry+"/rounds/"+hidden.round+"/reviews/participants";
    var response=read(participants,reader);
    assertThat(response.statusCode()).isEqualTo(200);
    var participation=JSON.readTree(response.body());
    assertThat(participation.path("revealed").booleanValue()).isFalse();
    assertThat(participation.path("total").intValue()).isEqualTo(1);
    var row=participation.path("items").get(0);
    assertThat(row.size()).isEqualTo(4);
    assertThat(row.path("display_name").textValue()).isEqualTo("Synthetic ranking account");
    assertThat(row.path("own").booleanValue()).isFalse();
    assertThat(row.path("public_code").textValue()).isNotEqualTo(owner.id().toString());
    assertThat(read(participants,outsider).statusCode()).isEqualTo(404);
    assertThat(rating("PATCH",rank,hidden.round,owner,"{\"score\":7}")).isEqualTo(200);
    assertThat(rating("POST",rank,unknown.round,owner,"{\"score\":4}")).isEqualTo(201);
    expectNoHint();
    String hiddenRating="/movies/collections/"+rank+"/rounds/"+hidden.round+"/rating/me";
    assertThat(write("DELETE",hiddenRating,owner,null)).isEqualTo(200);expectHint(rank);
    assertThat(JSON.readTree(read(participants,reader).body()).path("total").intValue()).isZero();
    assertThat(write("POST",hiddenRating+"/restore",owner,null)).isEqualTo(200);expectHint(rank);
    assertThat(JSON.readTree(read(participants,reader).body()).path("total").intValue()).isEqualTo(1);
    assertThat(write("POST","/movies/collections/"+rank+"/entries/"+hidden.entry+"/rounds/"+hidden.round+"/reveal",owner,null)).isEqualTo(200);
    expectHint(rank);
    assertThat(JSON.readTree(read(participants,reader).body()).path("total").intValue()).isZero();
    assertThat(write("POST","/movies/collections/"+rank+"/entries/"+hidden.entry+"/rounds/"+hidden.round+"/reveal",owner,null)).isEqualTo(200);
    assertThat(rating("PATCH",rank,hidden.round,owner,"{\"score\":7}")).isEqualTo(200);
    expectNoHint();
    assertThat(rating("PATCH",rank,hidden.round,owner,"{\"score\":0}")).isEqualTo(200);expectHint(rank);
    String path="/movies/collections/"+rank+"/rounds/"+hidden.round+"/rating/me";
    assertThat(write("DELETE",path,owner,null)).isEqualTo(200);expectHint(rank);
    assertThat(write("POST",path+"/restore",owner,null)).isEqualTo(200);expectHint(rank);
    var visible=round(rank,owner,true);
    assertThat(rating("POST",rank,visible.round,owner,"{\"score\":10}")).isEqualTo(201);expectHint(rank);
    expectNoHint();
  }

  private void expectHint(UUID rank)throws Exception{
    assertThat(RECEIPTS.poll(5,java.util.concurrent.TimeUnit.SECONDS))
        .isEqualTo(new Receipt("POST","/api/v1/collections/"+rank+"/invalidate","Bearer Kb.synthetic-realtime-test","{}"));
  }
  private void expectNoHint()throws Exception{assertThat(RECEIPTS.poll(300,java.util.concurrent.TimeUnit.MILLISECONDS)).isNull();}
  private int rating(String method,UUID rank,UUID round,Account owner,String body)throws Exception{
    return write(method,"/movies/collections/"+rank+"/rounds/"+round+"/rating/me",owner,body);
  }
  private HttpResponse<String> read(String path,Account user)throws Exception{
    var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith"+path))
      .timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+user.token()).GET().build();
    return http.send(request,HttpResponse.BodyHandlers.ofString());
  }
  private int write(String method,String path,Account owner,String body)throws Exception{
    var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith"+path))
      .timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+owner.token());
    if(body!=null)request.header("Content-Type","application/json");
    return http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.discarding()).statusCode();
  }
  private Round round(UUID rank,Account owner,Boolean revealed){
    UUID movie=UUID.randomUUID(),entry=UUID.randomUUID(),round=UUID.randomUUID();
    jdbc.update("insert into "+table("movie")+" (id,created_at,description,director,english_title,portuguese_title,user_id) values (?,now(),'Synthetic','Synthetic','Synthetic','Synthetic',?)",movie,owner.id());
    jdbc.update("insert into "+table("ranking_movie_entry")+" (ranking_id,entry_id,movie_id,created_at) values (?,?,?,now())",rank,entry,movie);
    jdbc.update("insert into "+table("ranking_movie_round")+" (ranking_id,entry_id,round_id,round_number,description,created_at,revealed) values (?,?,?,1,'Synthetic',now(),?)",rank,entry,round,revealed);
    return new Round(entry,round);
  }
  private Account user(boolean admin) {
    UUID id = UUID.randomUUID();
    String email = "ranking-" + id + "@example.invalid";
    jdbc.update("insert into " + table("\"user\"")
        + " (id,created_at,email,name,password) values (?,now(),?,'Synthetic ranking account','synthetic-hash')", id, email);
    jdbc.update("insert into " + table("user_statistics") + " (user_id,consecutive_failed_login_attempts) values (?,0)", id);
    jdbc.update("insert into " + table("user_preferences") + " (user_id,notify) values (?,false)", id);
    jdbc.update("insert into " + table("user_roles") + " (user_id,roles) values (?,2)", id);
    if (admin) jdbc.update("insert into " + table("user_roles") + " (user_id,roles) values (?,1)", id);
    String token = jwt.generateToken(id, email, "Synthetic ranking account",
        admin ? Set.of("ROLE_USER", "ROLE_ADM") : Set.of("ROLE_USER"));
    return new Account(id, email, token);
  }

  private UUID ranking(Account owner, String visibility) throws Exception {
    UUID id = UUID.randomUUID();
    try (var connection = dataSource.getConnection()) {
      connection.setAutoCommit(false);
      try (var rank = connection.prepareStatement("insert into " + table("ranking")
              + " (id,owner_user_id,visibility,admission,created_at) values (?,?,?,'INVITATION',now())");
          var member = connection.prepareStatement("insert into " + table("ranking_membership")
              + " (ranking_id,user_id,active,created_at) values (?,?,true,now())")) {
        rank.setObject(1, id);
        rank.setObject(2, owner.id());
        rank.setString(3, visibility);
        rank.executeUpdate();
        member.setObject(1, id);
        member.setObject(2, owner.id());
        member.executeUpdate();
        connection.commit();
      } catch (Exception error) {
        connection.rollback();
        throw error;
      }
    }
    return id;
  }

  private void membership(UUID ranking, Account account, String... capabilities) {
    jdbc.update("insert into " + table("ranking_membership")
        + " (ranking_id,user_id,active,created_at) values (?,?,true,now())", ranking, account.id());
    for (String capability : capabilities) grant(ranking, account, capability);
  }

  private void grant(UUID ranking, Account account, String capability) {
    jdbc.update("insert into " + table("ranking_membership_grant")
        + " (ranking_id,user_id,capability) values (?,?,?)", ranking, account.id(), capability);
  }

  private static String table(String name) { return SCHEMA + "." + name; }

  private record Round(UUID entry,UUID round){}
  private record Account(UUID id,String email,String token){}
  private record Receipt(String method,String path,String authorization,String body){}
}
