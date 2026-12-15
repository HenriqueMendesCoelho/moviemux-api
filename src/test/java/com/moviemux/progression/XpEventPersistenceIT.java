package com.moviemux.progression;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.progression.adapter.repository.postgres.*;
import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.model.NavigationXpPolicy;
import com.moviemux.progression.domain.model.SemanticNavigation;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class XpEventPersistenceIT {
  @Test void upgradeAllowsTuningAndEventsAreScopedAndNonOverlapping() throws Exception {
    String url=System.getenv("TEST_DATABASE_URL"), user=System.getenv("TEST_DATABASE_USER"), password=System.getenv("TEST_DATABASE_PASSWORD");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
    String schema="xp_events_"+UUID.randomUUID().toString().replace("-","");
    try {
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).target("49.1").load().migrate();
      var ds=new DriverManagerDataSource(url+"?currentSchema="+schema,user,password);
      var db=new JdbcTemplate(ds);
      var named=new NamedParameterJdbcTemplate(ds);
      var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
      UUID admin=account(db), member=account(db);
      db.update("insert into user_roles(user_id,roles) values (?,1)",admin);
      db.update("insert into progression_account(account_id,xp_units,navigation_day,navigation_units) values (?,1000,(now() at time zone 'UTC')::date,1000)",member);
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).load().migrate();
      var events=new XpEventPostgres(named);
      var xp=new AccountProgressionPostgresAdapter(named,new NavigationXpPolicy(150,BigDecimal.ONE),events);
      var start=db.queryForObject("select clock_timestamp()",OffsetDateTime.class).plusHours(1);
      var end=start.plusHours(1);
      var future=tx.execute(s->events.create(admin,"Fictional festival",start,end));
      assertThatThrownBy(()->tx.execute(s->events.create(member,"Unapproved",end,end.plusHours(1)))).isInstanceOf(ProgressionDeniedException.class);
      assertThatThrownBy(()->tx.execute(s->events.create(admin,"Overlap",start.plusMinutes(1),end))).isInstanceOf(XpEventPostgres.EventConflict.class);
      assertThat(events.multiplierAt(start.minusNanos(1_000_000))).isEqualTo(1);
      assertThat(events.multiplierAt(start)).isEqualTo(2);
      assertThat(events.multiplierAt(end)).isEqualTo(1);
      tx.executeWithoutResult(s->events.cancel(admin,future.id()));
      assertThat(events.multiplierAt(start)).isEqualTo(1);
      tx.executeWithoutResult(s->xp.navigate(member,new SemanticNavigation(SemanticNavigation.Action.OPEN_DISCOVER,null,null)));
      assertThat(db.queryForObject("select navigation_units from progression_account where account_id=?",Integer.class,member)).isEqualTo(1100);
      db.update("update progression_account set xp_units=1450,navigation_units=1450 where account_id=?",member);
      UUID active=UUID.randomUUID();
      db.update("""
          insert into progression_xp_event(id,title,created_by,created_at,starts_at,ends_at)
          values (?,'Current fixture',?,now()-interval '30 min',now()-interval '15 min',now()+interval '30 min')
          """,active,admin);
      tx.executeWithoutResult(s->xp.navigate(member,new SemanticNavigation(SemanticNavigation.Action.OPEN_PROFILE,null,null)));
      assertThat(db.queryForObject("select navigation_units from progression_account where account_id=?",Integer.class,member)).isEqualTo(1500);
      assertThat(events.active(member).id()).isEqualTo(active);
      UUID film=UUID.randomUUID();
      tx.executeWithoutResult(s->{
        xp.movieRated(member,film,true);
        xp.movieCommented(member,film);
        xp.watchlistMovieAdded(member,123L);
        xp.watchlistMovieAdded(member,123L);
      });
      assertThat(db.queryForObject("select xp_units from progression_account where account_id=?",BigDecimal.class,member)).isEqualByComparingTo("1860");
      assertThat(db.queryForObject("select count(*) from progression_claim where account_id=?",Integer.class,member)).isEqualTo(3);
    } finally {
      try (var c=DriverManager.getConnection(url,user,password); var s=c.createStatement()) {
        s.execute("drop schema if exists "+schema+" cascade");
      }
    }
  }

  private static UUID account(JdbcTemplate db) {
    UUID id=UUID.randomUUID();
    db.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic','fixture')",id,id+"@example.invalid");
    db.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",id);
    return id;
  }
}
