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
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = "tv.enabled=true")
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OwnRoundRatingHttpIT {
  private static final String SCHEMA = "own_round_rating_test_" + UUID.randomUUID().toString().replace("-", "");
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final AtomicInteger OUTBOUND = new AtomicInteger();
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
      OUTBOUND.incrementAndGet();
      exchange.getRequestBody().readAllBytes();
      exchange.sendResponseHeaders(500, -1);
      exchange.close();
    });
    externalStub.start();
    String stubUrl = "http://127.0.0.1:" + externalStub.getAddress().getPort();
    for (String name : List.of("kit.url", "mail.url", "socket.io.api.url", "discord.webhook.url"))
      properties.add(name, () -> stubUrl);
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

  @BeforeEach
  void cleanOnlyOwnedSchema() {
    jdbc.execute("truncate table " + table("\"user\"") + " restart identity cascade");
    OUTBOUND.set(0);
  }

  @AfterEach
  void accessReadsNeverCallProvidersOrPublishEvents() {
    assertThat(OUTBOUND.get()).isZero();
  }


  @Test void ownCreatePatchAndDuplicateNeverChangeOtherAuthorsGlobalHistoryOrRoundMetadata() throws Exception {
    var owner=user(false);var actor=user(false);UUID rank=ranking(owner,"PRIVATE");membership(rank,actor,"RATE_OWN");
    UUID round=round(rank,owner,null),otherAuthor=author(rank,owner);rating(rank,round,otherAuthor,99);
    var stable=unrelatedRows();var history=ratingRows(otherAuthor);
    assertRating(send("POST",rank,round,actor.token(),"{\"score\":0}"),201,round,0);
    UUID own=jdbc.queryForObject("select author_id from "+table("ranking_author_identity")+" where ranking_id=? and account_id=?",UUID.class,rank,actor.id());
    var created=jdbc.queryForObject("select created_at from "+table("ranking_movie_rating")+" where author_id=?",java.sql.Timestamp.class,own);
    assertError(send("POST",rank,round,actor.token(),"{\"score\":10}"),409,"ranking.rating_exists");
    assertThat(jdbc.queryForObject("select score from "+table("ranking_movie_rating")+" where author_id=?",Integer.class,own)).isZero();
    assertRating(send("PATCH",rank,round,actor.token(),"{\"score\":10}"),200,round,10);
    assertThat(jdbc.queryForObject("select created_at from "+table("ranking_movie_rating")+" where author_id=?",java.sql.Timestamp.class,own)).isEqualTo(created);
    assertThat(jdbc.queryForObject("select updated_at from "+table("ranking_movie_rating")+" where author_id=?",java.sql.Timestamp.class,own)).isNotNull();
    var ownBeforeRetry=ratingRows(own);
    assertRating(send("PATCH",rank,round,actor.token(),"{\"score\":10}"),200,round,10);
    assertThat(ratingRows(own)).containsExactlyElementsOf(ownBeforeRetry);
    assertThat(ratingRows(otherAuthor)).containsExactlyElementsOf(history);assertThat(unrelatedRows()).containsExactlyElementsOf(stable);
  }

  @Test void contextualIdentityAndGrantsNeverCrossRankingsOrGiveGlobalAdminOverride() throws Exception {
    var owner=user(false);var other=user(false);var actor=user(false);var admin=user(true);
    UUID a=ranking(owner,"PRIVATE"),b=ranking(other,"PUBLIC"),roundA=round(a,owner,false),roundB=round(b,other,true);
    membership(a,actor,"RATE_OWN");membership(b,actor,"READ");
    assertRating(send("POST",a,roundA,actor.token(),"{\"score\":4}"),201,roundA,4);
    assertError(send("POST",b,roundB,actor.token(),"{\"score\":4}"),404,"ranking.not_found");
    assertError(send("POST",a,roundB,actor.token(),"{\"score\":4}"),404,"ranking.not_found");
    assertError(send("POST",b,roundA,other.token(),"{\"score\":4}"),404,"ranking.not_found");
    assertError(send("POST",a,roundA,admin.token(),"{\"score\":4}"),404,"ranking.not_found");
    assertRating(send("POST",a,roundA,owner.token(),"{\"score\":7}"),201,roundA,7);
    grant(b,actor,"RATE_OWN");assertRating(send("POST",b,roundB,actor.token(),"{\"score\":9}"),201,roundB,9);
    assertThat(jdbc.queryForList("select author_id from "+table("ranking_author_identity")+" where account_id=?",UUID.class,actor.id())).hasSize(2).doesNotHaveDuplicates();
    assertThat(jdbc.queryForObject("select score from "+table("ranking_movie_rating")+" r join "+table("ranking_author_identity")+" a using(ranking_id,author_id) where r.ranking_id=? and a.account_id=?",Integer.class,a,actor.id())).isEqualTo(4);
  }

  @Test void missingOwnPatchAndNewLateMemberPreserveNullAndOutlierHistory() throws Exception {
    var owner=user(false);var late=user(false);UUID rank=ranking(owner,"PRIVATE");
    UUID nullRound=round(rank,owner,null),revealedRound=round(rank,owner,true),hiddenRound=round(rank,owner,false);
    UUID original=author(rank,owner);rating(rank,nullRound,original,null);rating(rank,revealedRound,original,-13);rating(rank,hiddenRound,original,123);
    var before=ratingRows(original);var metadata=unrelatedRows();membership(rank,late,"RATE_OWN");
    assertError(send("PATCH",rank,revealedRound,late.token(),"{\"score\":3}"),404,"ranking.not_found");
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_author_identity")+" where account_id=?",Integer.class,late.id())).isZero();
    for(UUID round:List.of(nullRound,revealedRound,hiddenRound))assertRating(send("POST",rank,round,late.token(),"{\"score\":3}"),201,round,3);
    assertThat(ratingRows(original)).containsExactlyElementsOf(before);
    assertThat(unrelatedRows()).containsExactlyElementsOf(metadata);
    assertError(send("POST",rank,nullRound,owner.token(),"{\"score\":2}"),409,"ranking.rating_exists");
    assertRating(send("PATCH",rank,nullRound,owner.token(),"{\"score\":2}"),200,nullRound,2);
    assertThat(jdbc.queryForObject("select score from "+table("ranking_movie_rating")+" where round_id=? and author_id=?",Integer.class,revealedRound,original)).isEqualTo(-13);
  }

  @Test void strictJsonRejectsMissingNullOutOfRangeFractionsStringsAndBooleansWithoutMutation() throws Exception {
    var owner=user(false);UUID rank=ranking(owner,"PRIVATE"),round=round(rank,owner,false);
    var before=targetRows();
    for(String method:List.of("POST","PATCH"))for(String body:List.of("{}","null","{\"score\":null}","{\"score\":-1}","{\"score\":11}",
        "{\"score\":1.5}","{\"score\":1.0}","{\"score\":\"5\"}","{\"score\":true}","{\"score\":[]}","{\"score\":{}}","{\"score\":2147483648}","{\"score\":1e0}","{"))
      assertError(send(method,rank,round,owner.token(),body),400,"ranking.invalid_rating");
    assertThat(targetRows()).containsExactlyElementsOf(before);
  }

  @Test void archivedRevokedInactiveAndBlockedActorsCannotWrite() throws Exception {
    var owner=user(false);var actor=user(false);UUID rank=ranking(owner,"PRIVATE"),round=round(rank,owner,false);membership(rank,actor,"RATE_OWN");
    assertRating(send("POST",rank,round,actor.token(),"{\"score\":6}"),201,round,6);
    jdbc.update("delete from "+table("ranking_membership_grant")+" where ranking_id=? and user_id=?",rank,actor.id());
    assertError(send("PATCH",rank,round,actor.token(),"{\"score\":7}"),404,"ranking.not_found");grant(rank,actor,"RATE_OWN");
    jdbc.update("update "+table("ranking_membership")+" set active=false where ranking_id=? and user_id=?",rank,actor.id());
    assertError(send("PATCH",rank,round,actor.token(),"{\"score\":7}"),404,"ranking.not_found");
    jdbc.update("update "+table("ranking")+" set archived_at=now() where id=?",rank);
    assertError(send("POST",rank,round,owner.token(),"{\"score\":7}"),409,"ranking.archived_read_only");
    var stable=targetRows();
    jdbc.update("update "+table("user_statistics")+" set consecutive_failed_login_attempts=10 where user_id=?",owner.id());
    assertThat(send("POST",rank,round,owner.token(),"{\"score\":7}").status()).isIn(401,403);
    assertThat(send("POST",rank,round,null,"{\"score\":7}").status()).isIn(401,403);
    assertThat(targetRows()).containsExactlyElementsOf(stable);
  }

  @Test void committedRevocationWhilePostWaitsOnRankingLockDeniesWithoutAllocatingAuthor() throws Exception {
    var owner=user(false);var actor=user(false);UUID rank=ranking(owner,"PRIVATE"),round=round(rank,owner,false);membership(rank,actor,"RATE_OWN");
    try(var blocker=dataSource.getConnection()) {
      blocker.setAutoCommit(false);lockRanking(blocker,rank);
      var pending=http.sendAsync(writeRequest("POST",rank,round,actor.token(),"{\"score\":8}"),HttpResponse.BodyHandlers.ofString());
      awaitBlockedRequests(blocker,1);
      try(var revoke=blocker.prepareStatement("delete from "+table("ranking_membership_grant")+" where ranking_id=? and user_id=? and capability='RATE_OWN'")) {
        revoke.setObject(1,rank);revoke.setObject(2,actor.id());revoke.executeUpdate();
      }
      blocker.commit();assertError(response(pending.get(15,java.util.concurrent.TimeUnit.SECONDS)),404,"ranking.not_found");
    }
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_movie_rating"),Integer.class)).isZero();
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_author_identity"),Integer.class)).isZero();
  }

  @Test void concurrentCreatesHaveExactlyOneWinnerWithoutOverwritingItsScore() throws Exception {
    var owner=user(false);UUID rank=ranking(owner,"PRIVATE"),round=round(rank,owner,false);
    try(var blocker=dataSource.getConnection()) {
      blocker.setAutoCommit(false);lockRanking(blocker,rank);
      var first=http.sendAsync(writeRequest("POST",rank,round,owner.token(),"{\"score\":2}"),HttpResponse.BodyHandlers.ofString());
      var second=http.sendAsync(writeRequest("POST",rank,round,owner.token(),"{\"score\":8}"),HttpResponse.BodyHandlers.ofString());
      awaitBlockedRequests(blocker,2);blocker.commit();
      var a=response(first.get(15,java.util.concurrent.TimeUnit.SECONDS));var b=response(second.get(15,java.util.concurrent.TimeUnit.SECONDS));
      assertThat(List.of(a.status(),b.status())).containsExactlyInAnyOrder(201,409);
      var winner=a.status()==201?a:b;var loser=a.status()==409?a:b;
      assertRating(winner,201,round,a.status()==201?2:8);assertError(loser,409,"ranking.rating_exists");
      assertThat(jdbc.queryForObject("select score from "+table("ranking_movie_rating"),Integer.class)).isEqualTo(winner.body().required("score").asInt());
    }
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_movie_rating"),Integer.class)).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_author_identity"),Integer.class)).isEqualTo(1);
  }

  @Test void ratingSqlFailureRollsBackNewAuthorAndRatingAndNeverExposesDatabaseDetails() throws Exception {
    var owner=user(false);var actor=user(false);UUID rank=ranking(owner,"PRIVATE"),round=round(rank,owner,false);
    membership(rank,actor,"RATE_OWN");var before=targetRows();var sources=unrelatedRows();
    jdbc.execute("create function "+table("synthetic_rating_failure")+"() returns trigger language plpgsql as $$ begin raise exception 'synthetic private rating SQL failure'; end; $$");
    jdbc.execute("create trigger synthetic_rating_failure before insert on "+table("ranking_movie_rating")+" for each row execute function "+table("synthetic_rating_failure")+"()");
    try {
      var failed=send("POST",rank,round,actor.token(),"{\"score\":5}");
      assertError(failed,500,"ranking.operation_failed");
      assertThat(failed.body().toString()).doesNotContain("synthetic","SQL",SCHEMA,actor.id().toString(),actor.email());
      assertThat(targetRows()).containsExactlyElementsOf(before);assertThat(unrelatedRows()).containsExactlyElementsOf(sources);
      assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_author_identity")+" where account_id=?",Integer.class,actor.id())).isZero();
    } finally {
      jdbc.execute("drop trigger synthetic_rating_failure on "+table("ranking_movie_rating"));
      jdbc.execute("drop function "+table("synthetic_rating_failure")+"()");
    }
    assertRating(send("POST",rank,round,actor.token(),"{\"score\":5}"),201,round,5);
  }

  @Test void forgedBodyIdentityAndScopeCannotRedirectCreateOrPatch() throws Exception {
    var owner=user(false);var other=user(false);var actor=user(false);
    UUID a=ranking(owner,"PRIVATE"),b=ranking(other,"PRIVATE"),roundA=round(a,owner,false),roundB=round(b,other,true);
    membership(a,actor,"RATE_OWN");UUID authorA=author(a,owner),authorB=author(b,other);
    rating(a,roundA,authorA,9);rating(b,roundB,authorB,1);
    var originalA=ratingRows(authorA);var originalB=ratingRows(authorB);var metadata=unrelatedRows();
    String extras=",\"actor_id\":\""+owner.id()+"\",\"user_id\":\""+other.id()
        +"\",\"author_id\":\""+authorA+"\",\"ranking_id\":\""+b+"\",\"round_id\":\""+roundB+"\"}";
    assertRating(send("POST",a,roundA,actor.token(),"{\"score\":4"+extras),201,roundA,4);
    assertRating(send("PATCH",a,roundA,actor.token(),"{\"score\":7"+extras),200,roundA,7);
    assertError(send("POST",b,roundB,actor.token(),"{\"score\":7,"+"\"ranking_id\":\""+a+"\",\"round_id\":\""+roundA+"\"}"),404,"ranking.not_found");
    assertThat(ratingRows(authorA)).containsExactlyElementsOf(originalA);assertThat(ratingRows(authorB)).containsExactlyElementsOf(originalB);
    assertThat(unrelatedRows()).containsExactlyElementsOf(metadata);
    assertThat(jdbc.queryForObject("select r.score from "+table("ranking_movie_rating")+" r join "+table("ranking_author_identity")+" a using(ranking_id,author_id) where r.ranking_id=? and r.round_id=? and a.account_id=?",Integer.class,a,roundA,actor.id())).isEqualTo(7);
    assertThat(jdbc.queryForObject("select count(*) from "+table("ranking_author_identity")+" where ranking_id=? and account_id=?",Integer.class,b,actor.id())).isZero();
  }

  @Test void progressionAwardsFirstRatingAndBoundedNavigationOnly() throws Exception {
    var owner=user(false); var actor=user(false); UUID rank=ranking(owner,"PRIVATE"), round=round(rank,owner,false);
    membership(rank,actor,"READ","RATE_OWN");
    assertThat(progress(actor,null).body().required("total_xp").asText()).isEqualTo("0.0");
    assertRating(send("POST",rank,round,actor.token(),"{\"score\":0}"),201,round,0);
    assertRating(send("PATCH",rank,round,actor.token(),"{\"score\":10}"),200,round,10);
    assertThat(progress(actor,null).body().required("total_xp").asText()).isEqualTo("10.0");
    String collection="{\"action\":\"OPEN_COLLECTION\",\"collection_id\":\""+rank+"\"}";
    assertThat(progress(actor,collection).body().required("total_xp").asText()).isEqualTo("20.0");
    assertThat(progress(actor,collection).body().required("total_xp").asText()).isEqualTo("20.0");
    jdbc.update("update "+table("progression_navigation_recent")+" set awarded_at=clock_timestamp()-interval '61 seconds' where account_id=?",actor.id());
    assertThat(progress(actor,collection).body().required("total_xp").asText()).isEqualTo("30.0");
    jdbc.update("update "+table("progression_account")+" set navigation_units=950 where account_id=?", actor.id());
    assertThat(progress(actor,"{\"action\":\"OPEN_DISCOVER\"}").body().required("total_xp").asText()).isEqualTo("35.0");
    assertThat(progress(actor,"{\"action\":\"OPEN_PROFILE\"}").body().required("total_xp").asText()).isEqualTo("35.0");
    assertThat(jdbc.queryForObject("select navigation_units from "+table("progression_account")+" where account_id=?", Integer.class, actor.id())).isEqualTo(1000);
    assertThat(progress(actor,"{\"action\":\"OPEN_PROFILE\",\"xp\":100}").status()).isEqualTo(400);
    assertThat(progress(user(false),collection).status()).isEqualTo(404);
    jdbc.update("update "+table("progression_account")+" set navigation_day=navigation_day-1 where account_id=?",actor.id());
    assertThat(progress(actor,"{\"action\":\"OPEN_PROFILE\"}").body().required("total_xp").asText()).isEqualTo("45.0");
  }
  private ApiResponse progress(Account actor,String body) throws Exception {
    var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith/progression/me"+(body==null?"":"/navigation")))
       .timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+actor.token()).header("Content-Type","application/json");
    if(body==null)b.GET();else b.POST(HttpRequest.BodyPublishers.ofString(body));
    return response(http.send(b.build(),HttpResponse.BodyHandlers.ofString()));
  }

  @Test void legacyMedalIsExplicitAndAuditedByGlobalAdminOnly() throws Exception {
    var owner=user(false); var admin=user(true); var subject=user(false);
    var initial=progress(subject,null).body();
    assertThat(initial.required("legacy_badge").asBoolean()).isFalse();
    assertThat(initial.required("highest_level_badge").isNull()).isTrue();
    assertThat(legacy(owner,subject,null).status()).isEqualTo(404);
    assertThat(legacy(owner,subject,"{\"granted\":true}").status()).isEqualTo(404);
    assertThat(legacy(admin,subject,null).body().required("granted").asBoolean()).isFalse();
    assertThat(legacy(admin,subject,"{\"granted\":true,\"xp\":10}").status()).isEqualTo(400);
    assertThat(legacy(admin,subject,"{\"granted\":true}").status()).isEqualTo(204);
    assertThat(legacy(admin,subject,"{\"granted\":true}").status()).isEqualTo(204);
    var granted=progress(subject,null).body();
    assertThat(granted.required("legacy_badge").asBoolean()).isTrue();
    assertThat(granted.required("total_xp").asText()).isEqualTo(initial.required("total_xp").asText());
    assertThat(legacy(admin,subject,"{\"granted\":false}").status()).isEqualTo(204);
    assertThat(progress(subject,null).body().required("legacy_badge").asBoolean()).isFalse();
    assertThat(jdbc.queryForList("select granted from "+table("progression_legacy_badge_audit")+" where account_id=? and actor_id=? order by occurred_at",Boolean.class,subject.id(),admin.id())).containsExactly(true,false);
    jdbc.update("delete from "+table("user_roles")+" where user_id=? and roles=1",admin.id());
    assertThat(legacy(admin,subject,"{\"granted\":true}").status()).isIn(401,403,404);
    assertThat(progress(subject,null).body().required("legacy_badge").asBoolean()).isFalse();
  }
  @Test void earnedBadgeAcknowledgementIsPrivateMonotonicDurableAndNeverAwardsXp() throws Exception {
    var admin=user(true);var actor=user(false);var outsider=user(false);
    var initial=progress(actor,null).body();
    assertThat(initial.required("acknowledged_level_badge").isNull()).isTrue();
    assertThat(initial.required("acknowledged_legacy_badge").asBoolean()).isFalse();
    for(String invalid:List.of("{}", "{\"highest_level_badge\":null,\"legacy_badge\":false}",
        "{\"highest_level_badge\":10,\"legacy_badge\":false}",
        "{\"highest_level_badge\":null,\"legacy_badge\":true}",
        "{\"highest_level_badge\":11,\"legacy_badge\":false}",
        "{\"highest_level_badge\":10.0,\"legacy_badge\":false}",
        "{\"highest_level_badge\":null,\"legacy_badge\":\"true\"}",
        "{\"highest_level_badge\":10,\"highest_level_badge\":20,\"legacy_badge\":false}",
        "{\"highest_level_badge\":null,\"legacy_badge\":true,\"account_id\":\""+outsider.id()+"\"}"))
      assertError(ack(actor,invalid),400,"progression.invalid_acknowledgement");
    assertThat(jdbc.queryForObject("select count(*) from "+table("progression_account")+" where account_id=?",Integer.class,actor.id())).isZero();
    jdbc.update("insert into "+table("progression_account")+"(account_id,xp_units) values (?,53200)",actor.id());
    assertThat(legacy(admin,actor,"{\"granted\":true}").status()).isEqualTo(204);
    var before=progress(actor,null).body();
    assertThat(before.required("highest_level_badge").asInt()).isEqualTo(20);
    assertThat(ack(outsider,"{\"highest_level_badge\":20,\"legacy_badge\":false}").status()).isEqualTo(400);
    var first=java.util.concurrent.CompletableFuture.supplyAsync(()->uncheckedAck(actor,"{\"highest_level_badge\":10,\"legacy_badge\":true}"));
    var second=java.util.concurrent.CompletableFuture.supplyAsync(()->uncheckedAck(actor,"{\"highest_level_badge\":20,\"legacy_badge\":false}"));
    assertThat(first.get(20,java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo(200);
    assertThat(second.get(20,java.util.concurrent.TimeUnit.SECONDS).status()).isEqualTo(200);
    var acknowledged=progress(actor,null).body();
    assertThat(acknowledged.required("acknowledged_level_badge").asInt()).isEqualTo(20);
    assertThat(acknowledged.required("acknowledged_legacy_badge").asBoolean()).isTrue();
    assertThat(acknowledged.required("total_xp")).isEqualTo(before.required("total_xp"));
    var replay=ack(actor,"{\"highest_level_badge\":10,\"legacy_badge\":true}");
    assertNoStore(replay);assertThat(replay.status()).isEqualTo(200);assertThat(replay.body()).isEqualTo(acknowledged);
    assertThat(ack(actor,"{\"highest_level_badge\":30,\"legacy_badge\":false}").status()).isEqualTo(400);
    assertThat(legacy(admin,actor,"{\"granted\":false}").status()).isEqualTo(204);
    var revoked=progress(actor,null).body();
    assertThat(revoked.required("legacy_badge").asBoolean()).isFalse();
    assertThat(revoked.required("acknowledged_legacy_badge").asBoolean()).isTrue();
    assertThat(ack(actor,"{\"highest_level_badge\":null,\"legacy_badge\":true}").status()).isEqualTo(200);
    assertThat(legacy(admin,actor,"{\"granted\":true}").status()).isEqualTo(204);
    assertThat(progress(actor,null).body().required("acknowledged_legacy_badge").asBoolean()).isTrue();
    assertThat(progress(outsider,null).body().required("acknowledged_level_badge").isNull()).isTrue();
    assertThat(progress(outsider,null).body().required("acknowledged_legacy_badge").asBoolean()).isFalse();
    assertThat(jdbc.queryForObject("select count(*) from "+table("progression_claim")+" where account_id=?",Integer.class,actor.id())).isZero();
    assertThat(ack(null,"{\"highest_level_badge\":20,\"legacy_badge\":true}").status()).isIn(401,403);
  }
  private ApiResponse uncheckedAck(Account actor,String body) {
    try{return ack(actor,body);}catch(Exception e){throw new RuntimeException(e);}
  }
  private ApiResponse ack(Account actor,String body)throws Exception {
    var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith/progression/me/badges/acknowledge"))
        .timeout(Duration.ofSeconds(15)).header("Content-Type","application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body));
    if(actor!=null)b.header("Authorization","Bearer "+actor.token());
    return response(http.send(b.build(),HttpResponse.BodyHandlers.ofString()));
  }

  @Test void privateRecommendationsPersistScopedInboxReplyUnreadAndRateLimits() throws Exception {
    var owner=user(false);var peer=user(false);var outsider=user(true);
    UUID rank=ranking(owner,"PRIVATE");membership(rank,peer,"READ","RATE_OWN");
    UUID handle=jdbc.queryForObject("select membership_id from "+table("ranking_membership")+
        " where ranking_id=? and user_id=?",UUID.class,rank,peer.id());
    jdbc.update("insert into "+table("progression_account")+"(account_id,xp_units) values (?,16200)",owner.id());
    jdbc.update("insert into "+table("progression_legacy_badge")+"(account_id,granted,updated_at,updated_by) values (?,true,now(),?)",owner.id(),owner.id());
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isZero();
    assertError(recommend(owner,"POST","",recBody(handle,"MOVIE",123)),404,"recommendation.not_found");
    UUID friendship=befriend(owner,peer,handle);
    var recipients=recommend(owner,"GET","/recipients",null);
    assertThat(recipients.status()).isEqualTo(200);assertNoStore(recipients);
    assertThat(recipients.body().required("items").size()).isEqualTo(1);
    assertThat(recipients.body().at("/items/0/recipient_id").asText()).isEqualTo(friendship.toString());
    assertThat(recipients.body().toString()).doesNotContain(owner.id().toString(),peer.id().toString(),rank.toString(),"@");
    assertThat(recommend(outsider,"GET","/recipients",null).body().required("items").size()).isZero();
    String movie=recBody(friendship,"MOVIE",123);
    assertError(recommend(outsider,"POST","",movie),404,"recommendation.not_found");
    assertError(recommend(owner,"POST","",recBody(UUID.randomUUID(),"MOVIE",123)),404,"recommendation.not_found");
    assertError(recommend(owner,"POST","",movie.replace("/safe.jpg","https://example.invalid/a.jpg")),400,"recommendation.invalid_request");
    var sent=recommend(owner,"POST","",movie);
    assertThat(sent.status()).isEqualTo(201);assertNoStore(sent);
    String id=sent.body().required("recommendation_id").asText();
    assertThat(sent.body().required("direction").asText()).isEqualTo("OUTGOING");
    assertThat(sent.body().required("unread").asBoolean()).isFalse();
    assertThat(sent.body().required("response").isNull()).isTrue();
    assertThat(recommend(peer,"GET","/unread-count",null).body().required("count").asInt()).isEqualTo(1);
    var incoming=recommend(peer,"GET","?direction=INCOMING",null).body().at("/items/0");
    assertThat(incoming.required("recommendation_id").asText()).isEqualTo(id);
    assertThat(incoming.at("/counterpart/progression_badge/highest_level_badge").asInt()).isEqualTo(10);
    assertThat(incoming.at("/counterpart/progression_badge/legacy_badge").asBoolean()).isTrue();
    assertThat(incoming.at("/counterpart/avatar_url").isNull()).isTrue();
    assertThat(incoming.toString()).doesNotContain(owner.id().toString(),peer.id().toString(),rank.toString(),"@");
    assertError(recommend(outsider,"POST","/"+id+"/read",null),404,"recommendation.not_found");
    assertError(recommend(owner,"POST","/"+id+"/respond","{\"response\":\"x\"}"),404,"recommendation.not_found");
    assertThat(recommend(peer,"POST","/"+id+"/read",null).status()).isEqualTo(204);
    assertThat(recommend(peer,"POST","/"+id+"/read",null).status()).isEqualTo(204);
    assertThat(recommend(peer,"GET","/unread-count",null).body().required("count").asInt()).isZero();
    String reply="{\"response\":\"Valeu!\"}";
    var responded=recommend(peer,"POST","/"+id+"/respond",reply);
    assertThat(responded.status()).isEqualTo(200);assertThat(responded.body().required("unread").asBoolean()).isFalse();
    assertThat(recommend(peer,"POST","/"+id+"/respond",reply).body()).isEqualTo(responded.body());
    assertError(recommend(peer,"POST","/"+id+"/respond","{\"response\":\"Different\"}"),409,"recommendation.already_responded");
    assertThat(recommend(owner,"GET","/unread-count",null).body().required("count").asInt()).isEqualTo(1);
    assertThat(recommend(owner,"POST","/"+id+"/read",null).status()).isEqualTo(204);
    assertThat(recommend(owner,"GET","/unread-count",null).body().required("count").asInt()).isZero();
    for(int i=0;i<4;i++)assertThat(recommend(owner,"POST","",recBody(friendship,"TV",200+i)).status()).isEqualTo(201);
    assertError(recommend(owner,"POST","",movie),429,"recommendation.rate_limit");
    var page=recommend(owner,"GET","?direction=OUTGOING&limit=2",null).body();
    assertThat(page.required("items").size()).isEqualTo(2);
    String cursor=page.required("next_cursor").asText();
    assertThat(cursor).isEqualTo(page.at("/items/1/recommendation_id").asText());
    var next=recommend(owner,"GET","?direction=OUTGOING&limit=2&after="+cursor,null).body();
    assertThat(next.required("items").size()).isEqualTo(2);
    assertThat(next.at("/items/0/recommendation_id").asText()).isNotEqualTo(cursor);
    String unreplied=page.at("/items/0/recommendation_id").asText();
    jdbc.update("delete from "+table("ranking_membership_grant")+" where ranking_id=? and user_id=? and capability='READ'",rank,peer.id());
    // Accepted friendship persists after collection access is lost.
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isEqualTo(1);
    assertThat(recHttp(owner,"POST","/friendships/"+friendship+"/remove",null).status()).isEqualTo(204);
    assertError(recommend(owner,"POST","",movie),404,"recommendation.not_found");
    assertError(recommend(peer,"POST","/"+unreplied+"/respond",reply),404,"recommendation.not_found");
    assertThat(recommend(peer,"GET","?direction=INCOMING",null).body().required("items").size()).isEqualTo(5);
    assertThat(recommend(outsider,"GET","?direction=INCOMING",null).body().required("items").size()).isZero();
    assertThat(jdbc.queryForObject("select count(*) from "+table("progression_claim")+" where account_id in (?,?)",Long.class,owner.id(),peer.id())).isZero();
    assertThat(recommend(null,"GET","?direction=INCOMING",null).status()).isIn(401,403);
  }
  @Test void tvSharedMembershipAndConcurrentSenderLimitRemainScoped() throws Exception {
    var owner=user(false);var peer=user(false);var outside=user(true);
    var created=recHttp(owner,"POST","/tv/collections","{\"name\":\"Synthetic private TV\",\"admission\":\"OPEN\"}");
    assertThat(created.status()).isEqualTo(201);
    String collection=created.body().required("collection_id").asText();
    assertThat(recHttp(peer,"POST","/tv/collections/"+collection+"/join",null).status()).isEqualTo(204);
    var candidates=recHttp(owner,"GET","/friendships/candidates",null).body().required("items");
    UUID friendship=befriend(owner,peer,UUID.fromString(candidates.get(0).required("recipient_id").asText()));
    var rows=recommend(owner,"GET","/recipients",null).body().required("items");
    assertThat(rows.size()).isEqualTo(1);
    assertThat(rows.toString()).doesNotContain(collection,"Synthetic private TV",peer.id().toString());
    UUID handle=UUID.fromString(rows.get(0).required("recipient_id").asText());
    assertThat(handle).isEqualTo(friendship);
    assertThat(recommend(outside,"GET","/recipients",null).body().required("items").size()).isZero();
    var requests=new java.util.ArrayList<java.util.concurrent.CompletableFuture<Integer>>();
    for(int i=0;i<6;i++){
      final int media=500+i;
      requests.add(java.util.concurrent.CompletableFuture.supplyAsync(()->{
        try{return recommend(owner,"POST","",recBody(handle,"TV",media)).status();}
        catch(Exception e){throw new RuntimeException(e);}
      }));
    }
    var statuses=new ArrayList<Integer>();
    for(var request:requests)statuses.add(request.get(30,java.util.concurrent.TimeUnit.SECONDS));
    assertThat(statuses).containsExactlyInAnyOrder(201,201,201,201,201,429);
    assertThat(recommend(peer,"GET","/unread-count",null).body().required("count").asInt()).isEqualTo(5);
    assertThat(recommend(peer,"GET","?direction=INCOMING",null).body().required("items").size()).isEqualTo(5);
    // A second mutually shared scope does not disclose duplicate account identities.
    UUID film=ranking(owner,"PRIVATE");membership(film,peer,"READ");
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isEqualTo(1);
    // Distinct recipients still share a single daily sender budget.
    for(int j=0;j<4;j++){
      var other=user(false);
      assertThat(recHttp(other,"POST","/tv/collections/"+collection+"/join",null).status()).isEqualTo(204);
      UUID otherHandle=jdbc.queryForObject("select membership_id from "+table("tv_collection_membership")+
          " where collection_id=? and user_id=?",UUID.class,UUID.fromString(collection),other.id());
      UUID otherFriendship=befriend(owner,other,otherHandle);
      if(j<3)for(int i=0;i<5;i++)
        assertThat(recommend(owner,"POST","",recBody(otherFriendship,"TV",700+j*10+i)).status()).isEqualTo(201);
      else assertError(recommend(owner,"POST","",recBody(otherFriendship,"TV",799)),429,"recommendation.rate_limit");
    }
    assertThat(recommend(owner,"GET","?direction=OUTGOING&limit=50",null).body().required("items").size()).isEqualTo(20);
  }

  private UUID befriend(Account actor,Account peer,UUID membership)throws Exception{
    var request=recHttp(actor,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",membership.toString()).toString());
    assertThat(request.status()).isEqualTo(201);
    UUID id=UUID.fromString(request.body().required("friendship_id").asText());
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/accept",null).status()).isEqualTo(204);
    return id;
  }

  @Test void friendshipRequestsAreExplicitPrivateBoundedAndBlockable()throws Exception {
    var owner=user(false);var peer=user(false);var outsider=user(true);
    UUID rank=ranking(owner,"PRIVATE");membership(rank,peer,"READ");
    UUID peerHandle=jdbc.queryForObject("select membership_id from "+table("ranking_membership")+" where ranking_id=? and user_id=?",UUID.class,rank,peer.id());
    UUID ownerHandle=jdbc.queryForObject("select membership_id from "+table("ranking_membership")+" where ranking_id=? and user_id=?",UUID.class,rank,owner.id());
    String payload=JSON.createObjectNode().put("recipient_id",peerHandle.toString()).toString();
    var candidate=recHttp(owner,"GET","/friendships/candidates?limit=1",null);
    assertThat(candidate.status()).isEqualTo(200);assertNoStore(candidate);
    assertThat(candidate.body().at("/items/0/recipient_id").asText()).isEqualTo(peerHandle.toString());
    assertThat(candidate.body().toString()).doesNotContain(rank.toString(),peer.id().toString(),"@");
    assertError(recHttp(outsider,"POST","/friendships/requests",payload),404,"friendship.not_found");
    var request=recHttp(owner,"POST","/friendships/requests",payload);assertThat(request.status()).isEqualTo(201);
    String id=request.body().required("friendship_id").asText();
    assertThat(recHttp(owner,"POST","/friendships/requests",payload).status()).isEqualTo(200);
    assertError(recHttp(peer,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",ownerHandle.toString()).toString()),409,"friendship.incoming_pending");
    assertError(recHttp(owner,"POST","/friendships/"+id+"/accept",null),409,"friendship.invalid_transition");
    assertError(recHttp(outsider,"POST","/friendships/"+id+"/accept",null),404,"friendship.not_found");
    assertThat(recHttp(peer,"GET","/friendships?view=INCOMING",null).body().at("/items/0/friendship_id").asText()).isEqualTo(id);
    assertThat(recHttp(owner,"GET","/friendships?view=OUTGOING",null).body().at("/items/0/friendship_id").asText()).isEqualTo(id);
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isZero();
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/accept",null).status()).isEqualTo(204);
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/accept",null).status()).isEqualTo(204);
    assertThat(recommend(owner,"GET","/recipients",null).body().at("/items/0/recipient_id").asText()).isEqualTo(id);
    var sent=recommend(owner,"POST","",recBody(UUID.fromString(id),"MOVIE",200));assertThat(sent.status()).isEqualTo(201);
    String card=sent.body().required("recommendation_id").asText();
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/block",null).status()).isEqualTo(204);
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/block",null).status()).isEqualTo(204);
    assertThat(recHttp(owner,"GET","/friendships?view=BLOCKED",null).body().required("items").size()).isZero();
    assertThat(recHttp(peer,"GET","/friendships?view=BLOCKED",null).body().at("/items/0/friendship_id").asText()).isEqualTo(id);
    assertError(recommend(owner,"POST","",recBody(UUID.fromString(id),"MOVIE",201)),404,"recommendation.not_found");
    assertError(recommend(peer,"POST","/"+card+"/respond","{\"response\":\"blocked\"}"),404,"recommendation.not_found");
    assertThat(recommend(peer,"GET","?direction=INCOMING",null).body().required("items").size()).isEqualTo(1);
    assertThat(recommend(peer,"POST","/"+card+"/read",null).status()).isEqualTo(204);
    assertError(recHttp(owner,"POST","/friendships/requests",payload),404,"friendship.not_found");
    assertError(recHttp(owner,"POST","/friendships/"+id+"/unblock",null),404,"friendship.not_found");
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/unblock",null).status()).isEqualTo(204);
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/unblock",null).status()).isEqualTo(204);
    assertError(recHttp(owner,"POST","/friendships/requests",payload),409,"friendship.cooldown");
    jdbc.update("update "+table("friendship_pair")+" set retry_after=now()-interval '1 sec' where id=?",UUID.fromString(id));
    assertThat(recHttp(owner,"POST","/friendships/requests",payload).status()).isEqualTo(201);
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/decline",null).status()).isEqualTo(204);
    assertThat(recHttp(peer,"POST","/friendships/"+id+"/decline",null).status()).isEqualTo(204);
    assertError(recHttp(owner,"POST","/friendships/requests",payload),409,"friendship.cooldown");
    assertThat(jdbc.queryForObject("select count(*) from "+table("friendship_request_event")+" where requester_id=?",Integer.class,owner.id())).isEqualTo(2);
  }

  @Test void friendshipNewRequestsSerializeQuotaAndReciprocalConsent()throws Exception{
    var owner=user(false);UUID rank=ranking(owner,"PRIVATE");
    var targets=new ArrayList<Account>();var handles=new ArrayList<UUID>();
    for(int i=0;i<11;i++){
      var peer=user(false);targets.add(peer);membership(rank,peer,"READ");
      handles.add(jdbc.queryForObject("select membership_id from "+table("ranking_membership")+" where ranking_id=? and user_id=?",UUID.class,rank,peer.id()));
    }
    var futures=new ArrayList<java.util.concurrent.CompletableFuture<Integer>>();
    for(UUID handle:handles)futures.add(java.util.concurrent.CompletableFuture.supplyAsync(()->{
      try{return recHttp(owner,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",handle.toString()).toString()).status();}
      catch(Exception e){throw new RuntimeException(e);}
    }));
    var statuses=new ArrayList<Integer>();
    for(var f:futures)statuses.add(f.get(30,java.util.concurrent.TimeUnit.SECONDS));
    assertThat(statuses.stream().filter(x->x==201).count()).isEqualTo(10);
    assertThat(statuses.stream().filter(x->x==429).count()).isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from "+table("friendship_request_event")+" where requester_id=?",Integer.class,owner.id())).isEqualTo(10);
    assertThat(recHttp(owner,"GET","/friendships?view=OUTGOING&limit=50",null).body().required("items").size()).isEqualTo(10);
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isZero();
    // Exact own pending replay remains valid after the quota is exhausted.
    int index=statuses.indexOf(201);UUID handle=handles.get(index);
    assertThat(recHttp(owner,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",handle.toString()).toString()).status()).isEqualTo(200);
    UUID ownerHandle=jdbc.queryForObject("select membership_id from "+table("ranking_membership")+" where ranking_id=? and user_id=?",UUID.class,rank,owner.id());
    assertError(recHttp(targets.get(index),"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",ownerHandle.toString()).toString()),409,"friendship.incoming_pending");
    // Expired request is not actionable/visible and has cooldown for seven more days.
    UUID pair=jdbc.queryForObject("select id from "+table("friendship_pair")+" where requested_by=? and (low_id=? or high_id=?)",UUID.class,owner.id(),targets.get(index).id(),targets.get(index).id());
    jdbc.update("update "+table("friendship_pair")+" set requested_at=now()-interval '31 days' where id=?",pair);
    assertError(recHttp(targets.get(index),"POST","/friendships/"+pair+"/accept",null),409,"friendship.invalid_transition");
    assertError(recHttp(owner,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",handle.toString()).toString()),409,"friendship.cooldown");
    assertThat(recHttp(owner,"GET","/friendships?view=OUTGOING&limit=50",null).body().required("items").size()).isEqualTo(9);
  }

  @Test void friendshipPendingLimitIsIndependentOfDailyQuota()throws Exception{
    var owner=user(false);UUID rank=ranking(owner,"PRIVATE");
    for(int i=0;i<20;i++){
      var peer=user(false);UUID low=owner.id().toString().compareTo(peer.id().toString())<0?owner.id():peer.id();UUID high=low.equals(owner.id())?peer.id():owner.id();
      UUID pair=UUID.randomUUID();
      jdbc.update("insert into "+table("friendship_pair")+"(id,low_id,high_id,state,requested_by,requested_at,state_at) values (?,?,?,'PENDING',?,now()-interval '2 days',now()-interval '2 days')",pair,low,high,owner.id());
      jdbc.update("insert into "+table("friendship_request_event")+"(id,pair_id,requester_id,requested_at) values (?,?,?,now()-interval '2 days')",UUID.randomUUID(),pair,owner.id());
    }
    var target=user(false);membership(rank,target,"READ");
    UUID handle=jdbc.queryForObject("select membership_id from "+table("ranking_membership")+" where ranking_id=? and user_id=?",UUID.class,rank,target.id());
    assertError(recHttp(owner,"POST","/friendships/requests",JSON.createObjectNode().put("recipient_id",handle.toString()).toString()),429,"friendship.pending_limit");
    assertThat(jdbc.queryForObject("select count(*) from "+table("friendship_pair")+" where requested_by=?",Integer.class,owner.id())).isEqualTo(20);
  }

  private ApiResponse username(Account actor,String method,String path,String raw)throws Exception{
    return recHttp(actor,method,path,raw==null?null:JSON.createObjectNode().put("username",raw).toString());
  }
  @Test void explicitUsernameIsUniqueNormalizedReservedAndEnablesOnlyPendingFriendship()throws Exception{
    var owner=user(false);var unrelated=user(false);var third=user(false);
    String self="/friendships/username/me";
    var empty=username(owner,"GET",self,null);
    assertThat(empty.status()).isEqualTo(200);assertNoStore(empty);
    assertThat(empty.body().required("username").isNull()).isTrue();
    assertThat(empty.body().required("can_change_at").isNull()).isTrue();
    var first=username(owner,"PUT",self," @Movie.Friend_1 ");
    assertThat(first.status()).isEqualTo(200);assertThat(first.body().required("username").asText()).isEqualTo("movie.friend_1");
    assertThat(first.body().required("can_change_at").isTextual()).isTrue();
    assertThat(username(owner,"PUT",self,"MOVIE.FRIEND_1").body()).isEqualTo(first.body());
    assertError(username(unrelated,"PUT",self,"Movie.Friend_1"),409,"friendship.username_unavailable");
    assertError(username(owner,"PUT",self,"another"),409,"friendship.username_cooldown");
    assertError(username(third,"PUT",self,"@bad-name"),400,"friendship.invalid_request");
    assertThat(username(unrelated,"PUT",self,"@Other.User").status()).isEqualTo(200);
    var lookup=username(owner,"POST","/friendships/lookup","@OTHER.USER");
    assertThat(lookup.status()).isEqualTo(200);assertNoStore(lookup);
    assertThat(lookup.body().required("username").asText()).isEqualTo("other.user");
    assertThat(lookup.body().toString()).doesNotContain(unrelated.id().toString(),"@example");
    assertError(username(owner,"POST","/friendships/lookup","other"),404,"friendship.not_found");
    assertError(username(owner,"POST","/friendships/lookup","movie.friend_1"),404,"friendship.not_found");
    assertThat(recommend(owner,"GET","/recipients",null).body().required("items").size()).isZero();
    var requested=username(owner,"POST","/friendships/requests/by-username","OTHER.USER");
    assertThat(requested.status()).isEqualTo(201);String id=requested.body().required("friendship_id").asText();
    assertThat(username(owner,"POST","/friendships/requests/by-username","other.user").status()).isEqualTo(200);
    assertError(username(unrelated,"POST","/friendships/requests/by-username","movie.friend_1"),409,"friendship.incoming_pending");
    assertThat(recHttp(unrelated,"POST","/friendships/"+id+"/accept",null).status()).isEqualTo(204);
    assertThat(recommend(owner,"GET","/recipients",null).body().at("/items/0/recipient_id").asText()).isEqualTo(id);
    assertThat(recommend(owner,"POST","",recBody(UUID.fromString(id),"MOVIE",321)).status()).isEqualTo(201);
    assertThat(recHttp(unrelated,"POST","/friendships/"+id+"/block",null).status()).isEqualTo(204);
    var blocked=username(owner,"POST","/friendships/lookup","other.user");
    var unknown=username(owner,"POST","/friendships/lookup","not.present");
    assertThat(blocked.status()).isEqualTo(404);assertThat(blocked.body()).isEqualTo(unknown.body());
    assertError(username(owner,"POST","/friendships/requests/by-username","other.user"),404,"friendship.not_found");
    // Synthetic elapsed cooldown retains the previous exact handle reservation on change.
    jdbc.update("update "+table("friendship_username")+" set selected_at=now()-interval '31 days' where account_id=? and current_handle",owner.id());
    assertThat(username(owner,"PUT",self,"renamed.friend").status()).isEqualTo(200);
    assertError(username(third,"PUT",self,"movie.friend_1"),409,"friendship.username_unavailable");
    assertError(username(third,"POST","/friendships/lookup","movie.friend_1"),404,"friendship.not_found");
    assertThat(username(third,"POST","/friendships/lookup","renamed.friend").status()).isEqualTo(200);
    jdbc.update("update "+table("friendship_username")+" set reserved_until=now()-interval '1 sec' where username='movie.friend_1'");
    assertThat(username(third,"PUT",self,"MOVIE.FRIEND_1").status()).isEqualTo(200);
    assertThat(jdbc.queryForObject("select count(*) from "+table("friendship_username")+" where current_handle and username='movie.friend_1'",Integer.class)).isEqualTo(1);
  }

  @Test void exactUsernameRequestsAndLookupsShareAtomicDailyBudgetAndUniqueClaim()throws Exception{
    var one=user(false);var two=user(false);var observer=user(false);
    String self="/friendships/username/me";
    var a=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return username(one,"PUT",self,"Race.Handle").status();}catch(Exception e){throw new RuntimeException(e);}});
    var b=java.util.concurrent.CompletableFuture.supplyAsync(()->{try{return username(two,"PUT",self,"race.handle").status();}catch(Exception e){throw new RuntimeException(e);}});
    assertThat(List.of(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
    var futures=new ArrayList<java.util.concurrent.CompletableFuture<Integer>>();
    for(int i=0;i<31;i++){
      final int n=i;
      futures.add(java.util.concurrent.CompletableFuture.supplyAsync(()->{
        try{return username(observer,"POST",n%2==0?"/friendships/lookup":"/friendships/requests/by-username","missing."+n).status();}
        catch(Exception e){throw new RuntimeException(e);}
      }));
    }
    var statuses=new ArrayList<Integer>();for(var f:futures)statuses.add(f.get(30,java.util.concurrent.TimeUnit.SECONDS));
    assertThat(statuses.stream().filter(n->n==404).count()).isEqualTo(30);
    assertThat(statuses.stream().filter(n->n==429).count()).isEqualTo(1);
    assertError(username(observer,"POST","/friendships/requests/by-username","race.handle"),429,"friendship.lookup_limit");
    assertThat(jdbc.queryForObject("select attempts from "+table("friendship_username_lookup_day")+" where account_id=?",Integer.class,observer.id())).isEqualTo(30);
    assertThat(jdbc.queryForObject("select count(*) from "+table("friendship_request_event")+" where requester_id=?",Integer.class,observer.id())).isZero();
    jdbc.update("update "+table("friendship_username_lookup_day")+" set lookup_day=lookup_day-1 where account_id=?",observer.id());
    assertThat(username(observer,"POST","/friendships/lookup","race.handle").status()).isEqualTo(200);
    assertThat(jdbc.queryForObject("select attempts from "+table("friendship_username_lookup_day")+" where account_id=?",Integer.class,observer.id())).isEqualTo(1);
  }

  private String recBody(UUID recipient,String media,int tmdb){
    return JSON.createObjectNode().put("recipient_id",recipient.toString()).put("media_type",media)
      .put("tmdb_id",tmdb).put("title","Synthetic").put("poster_path","/safe.jpg").put("message","Watch this").toString();
  }
  private ApiResponse recommend(Account actor,String method,String suffix,String body)throws Exception{
    return recHttp(actor,method,"/recommendations"+suffix,body);
  }
  private ApiResponse recHttp(Account actor,String method,String path,String body)throws Exception{
    var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith"+path))
      .timeout(Duration.ofSeconds(15)).header("Content-Type","application/json")
      .method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body));
    if(actor!=null)b.header("Authorization","Bearer "+actor.token());
    return response(http.send(b.build(),HttpResponse.BodyHandlers.ofString()));
  }

  private ApiResponse legacy(Account actor,Account subject,String body) throws Exception {
    var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith/progression/admin/accounts/"+subject.id()+"/legacy-badge"))
      .timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+actor.token()).header("Content-Type","application/json");
    if(body==null)b.GET();else b.PUT(HttpRequest.BodyPublishers.ofString(body));
    var result=http.send(b.build(),HttpResponse.BodyHandlers.ofString());
    if(result.statusCode()==204)return new ApiResponse(204,NullNode.instance,result.headers());
    return response(result);
  }

  private UUID round(UUID rank,Account owner,Boolean revealed) {
    UUID movie=UUID.randomUUID(),entry=UUID.randomUUID(),round=UUID.randomUUID();
    jdbc.update("insert into "+table("movie")+" (id,created_at,description,director,english_title,portuguese_title,user_id) values (?,'2020-01-01T00:00:00Z','Synthetic','Synthetic','Synthetic','Synthetic',?)",movie,owner.id());
    jdbc.update("insert into "+table("movie_note")+" (movie_id,user_id,created_at,note) values (?,?,'2020-01-01T00:00:00Z',-99)",movie,owner.id());
    jdbc.update("insert into "+table("ranking_movie_entry")+" (ranking_id,entry_id,movie_id,created_at) values (?,?,?,'2020-01-01T00:00:00Z')",rank,entry,movie);
    jdbc.update("insert into "+table("ranking_movie_round")+" (ranking_id,entry_id,round_id,round_number,description,created_at,updated_at,revealed) values (?,?,?,1,'Synthetic historical round','2020-01-01T00:00:00Z','2020-01-02T00:00:00Z',?)",rank,entry,round,revealed);return round;
  }
  private UUID author(UUID rank,Account actor) {UUID id=UUID.randomUUID();jdbc.update("insert into "+table("ranking_author_identity")+" (ranking_id,author_id,account_id,deleted_public_code) values (?,?,?,?)",rank,id,actor.id(),UUID.randomUUID());return id;}
  private void rating(UUID rank,UUID round,UUID author,Integer score) {jdbc.update("insert into "+table("ranking_movie_rating")+" (ranking_id,round_id,author_id,score,created_at,updated_at) values (?,?,?,?,'2020-01-01T00:00:00Z','2020-01-02T00:00:00Z')",rank,round,author,score);}
  private List<String> ratingRows(UUID author) {return jdbc.queryForList("select row_to_json(t)::text from "+table("ranking_movie_rating")+" t where author_id=? order by round_id",String.class,author);}
  private List<String> unrelatedRows(){return rows(List.of("movie","movie_note","ranking_movie_entry","ranking_movie_round"));}
  private List<String> targetRows(){return rows(List.of("ranking","ranking_membership","ranking_membership_grant","ranking_author_identity","ranking_movie_entry","ranking_movie_round","ranking_movie_rating"));}
  private List<String> rows(List<String> tables){var result=new ArrayList<String>();for(String name:tables)result.addAll(jdbc.queryForList("select '"+name+":'||row_to_json(t)::text from "+table(name)+" t order by row_to_json(t)::text",String.class));return result;}
  private HttpRequest writeRequest(String method,UUID rank,UUID round,String token,String body) {
    var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/monolith/rankings/"+rank+"/rounds/"+round+"/rating/me"))
        .timeout(Duration.ofSeconds(15)).header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body));
    if(token!=null)builder.header("Authorization","Bearer "+token);return builder.build();
  }
  private ApiResponse send(String method,UUID rank,UUID round,String token,String body)throws Exception{return response(http.send(writeRequest(method,rank,round,token,body),HttpResponse.BodyHandlers.ofString()));}
  private void assertRating(ApiResponse result,int status,UUID round,int score){assertThat(result.status()).isEqualTo(status);assertThat(fields(result.body())).containsExactlyInAnyOrder("round_id","score");assertThat(result.body().required("round_id").asText()).isEqualTo(round.toString());assertThat(result.body().required("score").asInt()).isEqualTo(score);assertNoStore(result);}
  private void assertError(ApiResponse result,int status,String code){assertThat(result.status()).isEqualTo(status);assertThat(fields(result.body())).containsExactly("code");assertThat(result.body().required("code").asText()).isEqualTo(code);assertNoStore(result);}
  private void assertNoStore(ApiResponse result){assertThat(result.headers().firstValue("Cache-Control")).hasValueSatisfying(v->assertThat(v).contains("no-store"));}

  private void lockRanking(java.sql.Connection connection,UUID rank) throws Exception {
    try(var statement=connection.prepareStatement("select id from "+table("ranking")+" where id=? for update")) {
      statement.setObject(1,rank);try(var result=statement.executeQuery()){assertThat(result.next()).isTrue();}
    }
  }
  private void awaitBlockedRequests(java.sql.Connection blocker,int expected) throws Exception {
    int pid;try(var statement=blocker.createStatement();var result=statement.executeQuery("select pg_backend_pid()")){result.next();pid=result.getInt(1);}
    long deadline=System.nanoTime()+Duration.ofSeconds(5).toNanos();
    while(System.nanoTime()<deadline) {
      Integer waiting=jdbc.queryForObject("""
          select count(*) from pg_stat_activity a where a.datname=current_database() and a.wait_event_type='Lock'
          and a.query like '%from ranking%for update%'
          and exists(select 1 from pg_locks l where l.pid=a.pid and l.relation=cast(? as regclass))
          and (?=any(pg_blocking_pids(a.pid)) or exists(select 1 from unnest(pg_blocking_pids(a.pid)) b(pid) where ?=any(pg_blocking_pids(b.pid))))
          """,Integer.class,table("ranking"),pid,pid);
      if(waiting!=null && waiting>=expected)return;
      Thread.sleep(20);
    }
    throw new AssertionError("Requests did not reach ranking row lock barrier");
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

  private ApiResponse response(HttpResponse<String> response) throws Exception {
    return new ApiResponse(response.statusCode(), response.body().isBlank() ? NullNode.instance : JSON.readTree(response.body()), response.headers());
  }

  private static Set<String> fields(JsonNode node) {
    var fields = new HashSet<String>();
    node.fieldNames().forEachRemaining(fields::add);
    return fields;
  }

  private record Account(UUID id, String email, String token) {}
  private record ApiResponse(int status, JsonNode body, HttpHeaders headers) {}
}
