package com.moviemux.rankingaccess;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.ranking.adapter.repository.postgres.PreferredCollectionSettingsPostgresAdapter;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.usecase.impl.ManagePreferredCollectionUseCaseImpl;
import java.sql.DriverManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class PreferredCollectionSettingsPersistenceIT {
  @Test void preferenceIsAccountScopedAndRequiresActiveReadPermission() throws Exception {
    String url=System.getenv("TEST_DATABASE_URL");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
    String user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test"),
      password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test"),
      schema="preference_test_"+UUID.randomUUID().toString().replace("-","");
    try(var c=DriverManager.getConnection(url,user,password)){c.createStatement().execute("create schema "+schema);}
    try {
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).createSchemas(false).load().migrate();
      var ds=new DriverManagerDataSource(url,user,password){
        @Override public Connection getConnection() throws SQLException {var c=super.getConnection();c.setSchema(schema);return c;}
      };
      var jdbc=new JdbcTemplate(ds);
      var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
      var service=new ManagePreferredCollectionUseCaseImpl(new PreferredCollectionSettingsPostgresAdapter(new NamedParameterJdbcTemplate(ds)));
      UUID owner=UUID.randomUUID(), outsider=UUID.randomUUID(), ranking=UUID.randomUUID(), other=UUID.randomUUID();
      for(UUID id:new UUID[]{owner,outsider}){
        jdbc.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic','synthetic')",id,id+"@example.invalid");
        jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",id);
      }
      tx.executeWithoutResult(status->{ for(UUID id:new UUID[]{ranking,other}){
        jdbc.update("insert into ranking(id,owner_user_id,visibility,admission,created_at) values (?,?,'PRIVATE','INVITATION',now())",id,owner);
        for(UUID account:new UUID[]{owner,outsider})
          jdbc.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values (?,?,true,now())",id,account);
      }
      });
      var actor=new RankingActor(owner,true); var member=new RankingActor(outsider,true);
      assertThat(tx.<UUID>execute(status->service.current(actor))).isNull();
      assertThatThrownBy(()->tx.<UUID>execute(status->service.set(member,ranking))).isInstanceOf(RankingAccessDeniedException.class);
      assertThat(tx.<UUID>execute(status->service.set(actor,ranking))).isEqualTo(ranking);
      assertThat(tx.<UUID>execute(status->service.current(actor))).isEqualTo(ranking);
      assertThat(tx.<UUID>execute(status->service.current(member))).isNull();
      jdbc.update("insert into ranking_membership_grant(ranking_id,user_id,capability) values (?,?,'READ')",ranking,outsider);
      assertThat(tx.<UUID>execute(status->service.set(member,ranking))).isEqualTo(ranking);
      assertThat(tx.<UUID>execute(status->service.set(actor,other))).isEqualTo(other);
      assertThat(tx.<UUID>execute(status->service.current(member))).isEqualTo(ranking);
      jdbc.update("delete from ranking_membership_grant where ranking_id=? and user_id=?",ranking,outsider);
      assertThat(tx.<UUID>execute(status->service.current(member))).isNull();
      tx.executeWithoutResult(status->service.clear(actor));
      assertThat(tx.<UUID>execute(status->service.current(actor))).isNull();
    } finally {
      try(var c=DriverManager.getConnection(url,user,password)){c.createStatement().execute("drop schema "+schema+" cascade");}
    }
  }
}
