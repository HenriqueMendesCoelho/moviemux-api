package com.moviemux.rankingquota;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.ranking.domain.exception.*;
import com.moviemux.ranking.domain.model.*;
import com.moviemux.ranking.domain.port.*;
import java.sql.DriverManager;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
class RankingParticipationQuotaIT {
  private static final String SCHEMA = "membership_quota_test_" + UUID.randomUUID().toString().replace("-", "");
  private static String url, username, password;

  @DynamicPropertySource
  static void isolatedSchema(DynamicPropertyRegistry properties) throws Exception {
    url = System.getenv("TEST_DATABASE_URL");
    if (url == null || !url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
      throw new IllegalStateException("Disposable loopback PostgreSQL required");
    username = System.getenv().getOrDefault("TEST_DATABASE_USER", "moviemux_test");
    password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "moviemux_test");
    try (var connection = DriverManager.getConnection(url, username, password)) {
      connection.createStatement().execute("create schema " + SCHEMA);
    }
    properties.add("spring.datasource.url", () -> url);
    properties.add("spring.datasource.hikari.schema", () -> SCHEMA);
    properties.add("spring.flyway.default-schema", () -> SCHEMA);
    properties.add("spring.flyway.schemas", () -> SCHEMA);
    properties.add("spring.jpa.properties.hibernate.default_schema", () -> SCHEMA);
  }

  @AfterAll static void removeOnlyOwnedSchema() throws Exception {
    if (url != null) try (var connection = DriverManager.getConnection(url, username, password)) {
      connection.createStatement().execute("drop schema " + SCHEMA + " cascade");
    }
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;
  @Autowired CreateRanking create;
  @Autowired JoinOpenRanking join;
  @Autowired RankingInvitationCommands invitations;

  private UUID account(boolean admin) {
    UUID id = UUID.randomUUID();
    jdbc.update("insert into \"user\"(id,name,email,password,created_at) values (?,?,?,?,?)",
        id,"Synthetic",id+"@example.test","synthetic-password",OffsetDateTime.now());
    jdbc.update("insert into user_roles(user_id,roles) values (?,2)", id);
    if (admin) jdbc.update("insert into user_roles(user_id,roles) values (?,1)", id);
    jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)", id);
    return id;
  }

  private UUID create(UUID owner, RankingAdmission admission, RankingCreationQuota quota) {
    return tx.execute(status -> create.create(owner, "Synthetic collection " + UUID.randomUUID(), RankingVisibility.PUBLIC,
        admission, quota).rankingId());
  }

  private void fill(UUID owner, UUID participant, int count) {
    tx.executeWithoutResult(status -> {
      jdbc.update("""
          with created as (
            insert into ranking(id,owner_user_id,name,visibility,admission,created_at)
            select gen_random_uuid(),?,'Synthetic fixture ' || n,'PUBLIC','OPEN',clock_timestamp()
            from generate_series(1,?) as n
            returning id,owner_user_id,created_at
          )
          insert into ranking_membership(ranking_id,user_id,active,created_at)
          select id,owner_user_id,true,created_at from created
          union all select id,cast(? as uuid),true,created_at from created
          """, owner, count, participant);
    });
  }

  private long active(UUID user) {
    return jdbc.queryForObject("select count(*) from ranking_membership where user_id=? and active", Long.class, user);
  }

  @Test void currentAdminIsExemptAndOrdinaryUsersKeepConfiguredCreationCap() {
    UUID admin = account(true), member = account(false), filler = account(true);
    fill(filler, admin, 301);
    assertThat(create(admin, RankingAdmission.OPEN, null)).isNotNull();
    assertThat(active(admin)).isEqualTo(302);
    create(member, RankingAdmission.OPEN, new RankingCreationQuota(1));
    assertThatThrownBy(() -> create(member, RankingAdmission.OPEN, new RankingCreationQuota(1)))
        .isInstanceOf(RankingCreationLimitException.class);
    assertThatThrownBy(() -> create(member, RankingAdmission.OPEN, null))
        .isInstanceOf(RankingCreationUnavailableException.class);
    jdbc.update("delete from user_roles where user_id=? and roles=1", admin);
    assertThatThrownBy(() -> create(admin, RankingAdmission.OPEN, new RankingCreationQuota(400)))
        .isInstanceOf(RankingMembershipLimitException.class);
    assertThat(active(admin)).isEqualTo(302);
  }

  @Test void openJoinAndInvitationAtCapAreAtomicAndExistingMembershipReplayWorks() {
    UUID owner = account(true), member = account(false);
    fill(owner, member, 299);
    UUID existing = create(owner, RankingAdmission.OPEN, null);
    assertThat(Boolean.TRUE.equals(tx.execute(status -> join.join(existing, member)))).isTrue();
    assertThat(active(member)).isEqualTo(300);
    assertThat(Boolean.TRUE.equals(tx.execute(status -> join.join(existing, member)))).isTrue();
    UUID other = create(owner, RankingAdmission.OPEN, null);
    assertThatThrownBy(() -> tx.execute(status -> join.join(other, member)))
        .isInstanceOf(RankingMembershipLimitException.class);
    assertThatThrownBy(() -> create(member, RankingAdmission.OPEN, new RankingCreationQuota(400)))
        .isInstanceOf(RankingMembershipLimitException.class);
    UUID invited = create(owner, RankingAdmission.INVITATION, null), invite = UUID.randomUUID();
    jdbc.update("""
        insert into ranking_invitation(invite_id,ranking_id,invited_by_user_id,invitee_user_id,issued_at,expires_at)
        values (?,?,?,?,statement_timestamp(),statement_timestamp()+interval '168 hours')
        """, invite, invited, owner, member);
    assertThatThrownBy(() -> tx.executeWithoutResult(status -> invitations.accept(member, invited, invite)))
        .isInstanceOf(RankingMembershipLimitException.class);
    assertThat(jdbc.queryForObject("select consumed_at is null from ranking_invitation where invite_id=?", Boolean.class, invite)).isTrue();
    assertThat(active(member)).isEqualTo(300);
    jdbc.update("update ranking_membership set active=false where ranking_id=? and user_id=?", existing, member);
    tx.executeWithoutResult(status -> invitations.accept(member, invited, invite));
    assertThat(active(member)).isEqualTo(300);
    tx.executeWithoutResult(status -> invitations.accept(member, invited, invite));
    assertThat(active(member)).isEqualTo(300);
  }

  @Test void onlyOneConcurrentAdmissionCanConsumeFinalSlotAcrossCollections() throws Exception {
    UUID owner = account(true), member = account(false);
    fill(owner, member, 299);
    UUID open = create(owner, RankingAdmission.OPEN, null);
    var start = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      Callable<Boolean> joining = () -> {
        start.await();
        try { return tx.execute(status -> join.join(open, member)); }
        catch (RankingMembershipLimitException limit) { return false; }
      };
      Callable<Boolean> creating = () -> {
        start.await();
        try { create(member, RankingAdmission.OPEN, new RankingCreationQuota(400)); return true; }
        catch (RankingMembershipLimitException limit) { return false; }
      };
      var a = executor.submit(joining);
      var b = executor.submit(creating);
      start.countDown();
      assertThat(List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(true, false);
    }
    assertThat(active(member)).isEqualTo(300);
  }
}
