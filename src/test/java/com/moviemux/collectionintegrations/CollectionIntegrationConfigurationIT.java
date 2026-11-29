package com.moviemux.collectionintegrations;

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
class CollectionIntegrationConfigurationIT {
  private static final String SCHEMA = "collection_integrations_test_" + UUID.randomUUID().toString().replace("-", "");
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
    properties.add("MOVIEMUX_COLLECTION_INTEGRATION_KEY", () -> Base64.getEncoder().encodeToString(new byte[32]));
  }

  @AfterAll static void removeOnlyOwnedSchema() throws Exception {
    if (url != null) try (var connection = DriverManager.getConnection(url, username, password)) {
      connection.createStatement().execute("drop schema " + SCHEMA + " cascade");
    }
  }

  @Autowired JdbcTemplate jdbc;
  @Autowired TransactionTemplate tx;
  @Autowired CreateRanking create;
  @Autowired com.moviemux.ranking.domain.usecase.CollectionIntegrationsUseCase integrations;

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

  @Test void ownerOnlyRedactedConfigurationAndRotationRemainScoped() {
    var a = new RankingActor(account(false), true);
    var b = new RankingActor(account(true), true, true);
    UUID first = create(a.userId(), RankingAdmission.OPEN, new RankingCreationQuota(10));
    UUID second = create(b.userId(), RankingAdmission.OPEN, null);
    String webhook = "https://discord.com/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret";
    assertThat(integrations.status(a, first).configured()).isFalse();
    assertThatThrownBy(() -> integrations.status(b, first)).isInstanceOf(RankingAccessDeniedException.class);
    assertThatThrownBy(() -> integrations.configureDiscord(b, first, webhook)).isInstanceOf(RankingAccessDeniedException.class);
    assertThat(integrations.configureDiscord(a, first, webhook).configured()).isTrue();
    assertThat(integrations.status(b, second).configured()).isFalse();
    var old = jdbc.queryForMap("select revision,encrypted_secret from collection_integration where ranking_id=?",first);
    assertThat(new String((byte[])old.get("encrypted_secret"), java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("synthetic_token");
    assertThatThrownBy(() -> integrations.configureDiscord(a, first, "invalid"))
        .isInstanceOf(CollectionIntegrationException.class);
    assertThat(jdbc.queryForObject("select revision from collection_integration where ranking_id=?", UUID.class, first))
        .isEqualTo(old.get("revision"));
    assertThat(integrations.configureDiscord(a, first, webhook).configured()).isTrue();
    assertThat(jdbc.queryForObject("select revision from collection_integration where ranking_id=?",UUID.class,first))
        .isNotEqualTo(old.get("revision"));
    assertThat(integrations.configureDiscord(b, second, webhook).configured()).isTrue();
    assertThatThrownBy(() -> integrations.disconnectDiscord(b, first)).isInstanceOf(RankingAccessDeniedException.class);
    assertThat(integrations.disconnectDiscord(a, first).configured()).isFalse();
    assertThat(integrations.disconnectDiscord(a, first).configured()).isFalse();
    assertThat(integrations.status(b, second).configured()).isTrue();
  }
}
