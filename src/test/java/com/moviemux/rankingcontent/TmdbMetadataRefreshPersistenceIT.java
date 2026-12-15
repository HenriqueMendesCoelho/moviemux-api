package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.rankingcontent.adapter.repository.postgres.TmdbMetadataRefreshPostgresAdapter;
import com.moviemux.rankingcontent.domain.model.TmdbMovieCandidate;
import java.time.LocalDate;
import java.util.UUID;
import java.sql.Connection;
import java.sql.DriverManager;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

class TmdbMetadataRefreshPersistenceIT {
  @Test void migrationClaimsProtectionAndCooldownRemainDurable() throws Exception {
    String url=System.getenv("TEST_DATABASE_URL");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*(\\?.*)?");
    String user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");
    String password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
    String schema="metadata_refresh_test_"+UUID.randomUUID().toString().replace("-","");
    try(var connection=DriverManager.getConnection(url,user,password)) {
      connection.createStatement().execute("create schema "+schema);
    }
    try {
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
          .createSchemas(false).target("49.1").load().migrate();
      var ds=new DriverManagerDataSource(url,user,password) {
        @Override public Connection getConnection() throws java.sql.SQLException {
          var connection=super.getConnection(); connection.setSchema(schema); return connection;
        }
      };
      var jdbc=new JdbcTemplate(ds);
      var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
      UUID first=new UUID(0,1), edited=new UUID(0,2), manual=new UUID(0,3), pending=new UUID(0,4);
      insert(jdbc,first,101L,"/old.jpg",false);
      insert(jdbc,edited,102L,"/manual.jpg",true);
      insert(jdbc,manual,null,"/local.jpg",false);
      insert(jdbc,pending,103L,"https://custom.invalid/custom.jpg",false);
      assertThat(Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
          .createSchemas(false).load().migrate().migrationsExecuted).isEqualTo(4);
      assertThat(jdbc.queryForObject("select description from movie where id=?",String.class,first)).isEqualTo("Antigo");
      assertThat(jdbc.queryForObject("select metadata_manual_override from movie where id=?",Boolean.class,edited)).isTrue();
      var store=new TmdbMetadataRefreshPostgresAdapter(new NamedParameterJdbcTemplate(ds));
      var claim=tx.execute(status->store.claim(24)).orElseThrow();
      assertThat(claim.movieId()).isEqualTo(first);
      assertThat(tx.<java.util.Optional<TmdbMetadataRefreshPostgresAdapter.Claim>>execute(status->store.claim(24))).isEmpty();
      var fresh=candidate(101L,"Novo","New");
      assertThat(tx.<Boolean>execute(status->store.succeed(claim,fresh,60))).isTrue();
      assertThat(jdbc.queryForObject("select description from movie where id=?",String.class,first)).isEqualTo("Novo");
      assertThat(jdbc.queryForObject("select description_en from movie where id=?",String.class,first)).isEqualTo("New");
      assertThat(jdbc.queryForObject("select url_image from movie where id=?",String.class,first))
          .isEqualTo("https://image.tmdb.org/t/p/original/new.jpg");
      assertThat(jdbc.queryForObject("select metadata_manual_override from movie where id=?",Boolean.class,first)).isFalse();
      assertThat(jdbc.queryForObject("select metadata_next_refresh_at > now()+interval '59 days' from movie where id=?",Boolean.class,first)).isTrue();
      assertThat(tx.<java.util.Optional<TmdbMetadataRefreshPostgresAdapter.Claim>>execute(status->store.claim(24))).isEmpty(); // two-minute global pace survives release.
      openBudget(jdbc);
      var second=tx.execute(status->store.claim(24)).orElseThrow();
      assertThat(second.movieId()).isEqualTo(edited);
      assertThat(tx.<Boolean>execute(status->store.succeed(second,candidate(102L,"Not allowed","English"),60))).isTrue();
      assertThat(jdbc.queryForObject("select description from movie where id=?",String.class,edited)).isEqualTo("Antigo");
      assertThat(jdbc.queryForObject("select description_en from movie where id=?",String.class,edited)).isEqualTo("English");
      assertThat(jdbc.queryForObject("select url_image from movie where id=?",String.class,edited)).isEqualTo("/manual.jpg");
      openBudget(jdbc);
      var third=tx.execute(status->store.claim(24)).orElseThrow();
      assertThat(third.movieId()).isEqualTo(pending);
      // A concurrent administrative edit after the claim wins over fetched metadata.
      jdbc.update("update movie set description='Editado agora' where id=?",pending);
      assertThat(tx.<Boolean>execute(status->store.succeed(third,candidate(103L,"Not allowed","English"),60))).isTrue();
      assertThat(jdbc.queryForObject("select description from movie where id=?",String.class,pending)).isEqualTo("Editado agora");
      assertThat(jdbc.queryForObject("select url_image from movie where id=?",String.class,pending)).isEqualTo("https://custom.invalid/custom.jpg");
      assertThat(jdbc.queryForObject("select description_en from movie where id=?",String.class,manual)).isNull();

      jdbc.update("update movie set metadata_next_refresh_at=null where id=?",first);
      openBudget(jdbc);
      var fourth=tx.execute(status->store.claim(24)).orElseThrow();
      tx.executeWithoutResult(status->store.fail(fourth,7200,7200));
      assertThat(jdbc.queryForObject("select next_attempt_at>now()+interval '119 minutes' from movie_metadata_refresh_budget",Boolean.class)).isTrue();
      assertThat(tx.<java.util.Optional<TmdbMetadataRefreshPostgresAdapter.Claim>>execute(status->store.claim(24))).isEmpty();
      openBudget(jdbc);
      jdbc.update("update movie_metadata_refresh_budget set attempts=24");
      assertThat(tx.<java.util.Optional<TmdbMetadataRefreshPostgresAdapter.Claim>>execute(status->store.claim(100))).isEmpty();
      jdbc.update("update movie_metadata_refresh_budget set budget_day=budget_day-1");
      jdbc.update("update movie set metadata_next_refresh_at=null where id=?",first);
      var afterRestart=new TmdbMetadataRefreshPostgresAdapter(new NamedParameterJdbcTemplate(ds));
      var newDay=tx.execute(status->afterRestart.claim(24)).orElseThrow();
      assertThat(jdbc.queryForObject("select attempts from movie_metadata_refresh_budget",Integer.class)).isEqualTo(1);
      // Lease expiry prevents an old provider response from applying to a later claim.
      jdbc.update("update movie_metadata_refresh_budget set lease_until=now()-interval '1 second'");
      assertThat(tx.<Boolean>execute(status->store.succeed(newDay,candidate(101L,"Stale","Stale"),60))).isFalse();
      assertThat(jdbc.queryForObject("select description from movie where id=?",String.class,first)).isEqualTo("Novo");
    } finally {
      try(var connection=DriverManager.getConnection(url,user,password)) {
        connection.createStatement().execute("drop schema "+schema+" cascade");
      }
    }
  }

  private static void insert(JdbcTemplate jdbc,UUID movie,Long tmdb,String poster,boolean edited) {
    jdbc.update("""
        insert into movie(id,created_at,updated_at,tmdb_id,portuguese_title,english_title,director,
          description,url_image,show_notes)
        values (?,now()-interval '1 day',case when ? then now() else null end,?,'PT','EN','Director','Antigo',?,false)
        """,movie,edited,tmdb,poster);
  }
  private static void openBudget(JdbcTemplate jdbc) {
    jdbc.update("update movie_metadata_refresh_budget set next_attempt_at=now()-interval '1 second'");
  }
  private static TmdbMovieCandidate candidate(long id,String pt,String en) {
    return new TmdbMovieCandidate(id,null,"New PT","New EN","Original","Director",
        "https://image.tmdb.org/t/p/original/new.jpg",null,null,pt,LocalDate.of(2025,1,1),90,pt,en);
  }
}
