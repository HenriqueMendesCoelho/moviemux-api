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
class RecommendationRealtimeHttpIT {
  private static final String SCHEMA = "recommendation_realtime_test_" + UUID.randomUUID().toString().replace("-", "");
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
    properties.add("moviemux.recommendations.realtime.enabled",()->true);
    properties.add("socket.io.api.key",()->"Kb.synthetic-recommendation-test");
    properties.add("scheduling.enabled", () -> false);
    properties.add("ranking.creation.max-owned", () -> "300");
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

  @Test void onlyActualCommittedRecommendationStateChangesNotifyAffectedOwnAccounts() throws Exception {
    var sender=user(false);var recipient=user(false);var outsider=user(false);
    UUID rank=ranking(sender,"PRIVATE");membership(rank,recipient,"READ");
    UUID handle=UUID.randomUUID();
    UUID low=sender.id().toString().compareTo(recipient.id().toString())<0?sender.id():recipient.id();
    UUID high=low.equals(sender.id())?recipient.id():sender.id();
    jdbc.update("insert into "+table("friendship_pair")+"(id,low_id,high_id,state,requested_by,requested_at,state_at) values (?,?,?,'ACCEPTED',?,now(),now())",
      handle,low,high,sender.id());
    String payload=JSON.createObjectNode().put("recipient_id",handle.toString())
      .put("media_type","MOVIE").put("tmdb_id",123).put("title","Synthetic").put("poster_path","/safe.jpg").put("message","Watch").toString();
    var sent=rec(sender,"POST","",payload);assertThat(sent.status()).isEqualTo(201);
    String id=sent.body().required("recommendation_id").asText();
    expectHints(sender.id(),recipient.id());
    assertThat(rec(recipient,"GET","?direction=INCOMING",null).status()).isEqualTo(200);
    assertThat(rec(sender,"POST","/"+id+"/read",null).status()).isEqualTo(204);
    assertThat(rec(outsider,"POST","/"+id+"/read",null).status()).isEqualTo(404);
    expectNone();
    assertThat(rec(recipient,"POST","/"+id+"/read",null).status()).isEqualTo(204);
    expectHints(recipient.id());
    assertThat(rec(recipient,"POST","/"+id+"/read",null).status()).isEqualTo(204);expectNone();
    String reply=JSON.createObjectNode().put("response","Thanks").toString();
    assertThat(rec(recipient,"POST","/"+id+"/respond",reply).status()).isEqualTo(200);
    expectHints(recipient.id(),sender.id());
    assertThat(rec(recipient,"POST","/"+id+"/respond",reply).status()).isEqualTo(200);
    assertThat(rec(recipient,"POST","/"+id+"/respond",JSON.createObjectNode().put("response","Other").toString()).status()).isEqualTo(409);
    expectNone();
    assertThat(rec(sender,"POST","/"+id+"/read",null).status()).isEqualTo(204);expectHints(sender.id());
    assertThat(rec(sender,"POST","/"+id+"/read",null).status()).isEqualTo(204);expectNone();
  }
  private void expectHints(UUID... accounts)throws Exception{
    var expected=java.util.Arrays.stream(accounts).map(id->new Receipt("POST","/api/v1/recommendations/accounts/"+id+"/invalidate","Bearer Kb.synthetic-recommendation-test","{}")).toList();
    var actual=new ArrayList<Receipt>();
    for(var ignored:accounts)actual.add(RECEIPTS.poll(5,java.util.concurrent.TimeUnit.SECONDS));
    assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
  }
  private void expectNone()throws Exception{assertThat(RECEIPTS.poll(300,java.util.concurrent.TimeUnit.MILLISECONDS)).isNull();}
  private ApiResponse rec(Account actor,String method,String suffix,String body)throws Exception{
    var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith/recommendations"+suffix))
      .timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+actor.token());
    if(body!=null)request.header("Content-Type","application/json");
    var result=http.send(request.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    return new ApiResponse(result.statusCode(),result.body().isBlank()?NullNode.instance:JSON.readTree(result.body()));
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

  private record Account(UUID id,String email,String token){}
  private record ApiResponse(int status,JsonNode body){}
  private record Receipt(String method,String path,String authorization,String body){}
}
