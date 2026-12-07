package com.moviemux.migration;

import static org.assertj.core.api.Assertions.assertThat;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ScopedEntryExpiryMigrationIT {
  @Test void restrictedRuntimeCanExpireOnlyTheDueScopedEntryWithoutLedgerWriteGrant() throws Exception {
    String url=System.getenv("TEST_DATABASE_URL");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
    String user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test"),password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
    String schema="scoped_expiry_test_"+UUID.randomUUID().toString().replace("-","");
    try(var c=DriverManager.getConnection(url,user,password);var st=c.createStatement()){
      try(var rs=st.executeQuery("select count(*) from pg_roles where rolname='moviemux_runtime'")){rs.next();assertThat(rs.getInt(1)).isZero();}
      st.execute("create role moviemux_runtime login password 'synthetic-expiry-fixture'");
      try {
        st.execute("create schema "+schema);
        st.execute("grant usage on schema "+schema+" to moviemux_runtime");
        Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).load().migrate();
        var ownerSource=new DriverManagerDataSource(url,user,password);
        ownerSource.setSchema(schema);
        var runtimeSource=new DriverManagerDataSource(url,"moviemux_runtime","synthetic-expiry-fixture");
        runtimeSource.setSchema(schema);
        var jdbc=new JdbcTemplate(ownerSource);var runtime=new JdbcTemplate(runtimeSource);
        UUID owner=UUID.randomUUID(),rank=UUID.randomUUID(),legacy=UUID.randomUUID();
        new TransactionTemplate(new DataSourceTransactionManager(ownerSource)).executeWithoutResult(status->{
          jdbc.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic','synthetic')",owner,owner+"@example.invalid");
          jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",owner);
          for(UUID id:List.of(rank,legacy)){
            jdbc.update("insert into ranking(id,owner_user_id,visibility,admission,created_at) values (?,?,'PRIVATE','INVITATION',now())",id,owner);
            jdbc.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values (?,?,true,now())",id,owner);
          }
          jdbc.update("insert into legacy_ranking_migration(migration_key,ranking_id,owner_user_id,algorithm_version,source_fingerprint,target_fingerprint,source_users,source_movies,source_ratings,completed_at) values ('legacy-movies-v1',?,?,1,repeat('a',64),repeat('b',64),1,0,0,now())",legacy,owner);
          jdbc.update("update legacy_board_cutover set phase='FENCED',owner_user_id=?,ranking_id=?,runtime_roles_digest=repeat('c',64),fenced_at=now() where singleton",owner,legacy);
          jdbc.update("update legacy_board_cutover set phase='ACTIVE',activated_at=now() where singleton");
        });
        UUID expired=UUID.randomUUID(),recent=UUID.randomUUID(),active=UUID.randomUUID();
        for(UUID e:List.of(expired,recent,active)){
          UUID movie=UUID.randomUUID(),round=UUID.randomUUID();
          jdbc.update("insert into movie(id,created_at,description,director,english_title,portuguese_title,legacy_eligible) values (?,now(),'Synthetic','Synthetic','Synthetic','Synthetic',false)",movie);
          jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at) values (?,?,?,now())",rank,e,movie);
          jdbc.update("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values (?,?,?,1,now(),false)",rank,e,round);
        }
        jdbc.update("update ranking_movie_entry set removed_at=now()-interval '25 hours',removal_token=? where entry_id=?",UUID.randomUUID(),expired);
        jdbc.update("update ranking_movie_entry set removed_at=now()-interval '1 hour',removal_token=? where entry_id=?",UUID.randomUUID(),recent);
        assertThat(runtime.queryForObject("select has_table_privilege(current_user,'legacy_ranking_migration','UPDATE')",Boolean.class)).isFalse();
        for(UUID e:List.of(recent,active))assertThat(runtime.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,rank,e)).isFalse();
        assertThat(runtime.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,legacy,expired)).isFalse();
        assertThat(runtime.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,rank,expired)).isTrue();
        assertThat(runtime.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,rank,expired)).isFalse();
        assertThat(jdbc.queryForObject("select count(*) from ranking_movie_entry where ranking_id=?",Integer.class,rank)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from movie",Integer.class)).isEqualTo(3);
        UUID mappedMovie=UUID.randomUUID(),mappedEntry=UUID.randomUUID(),mappedRound=UUID.randomUUID();
        jdbc.update("insert into movie(id,created_at,description,director,english_title,portuguese_title,legacy_eligible) values (?,now(),'Synthetic','Synthetic','Synthetic','Synthetic',false)",mappedMovie);
        jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at,removed_at,removal_token) values (?,?,?,now(),now()-interval '25 hours',?)",legacy,mappedEntry,mappedMovie,UUID.randomUUID());
        jdbc.update("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values (?,?,?,1,now(),false)",legacy,mappedEntry,mappedRound);
        jdbc.update("insert into legacy_ranking_movie_map(migration_key,ranking_id,legacy_movie_id,entry_id,round_id,live_entry_id,live_round_id) values ('legacy-movies-v1',?,?,?,?,?,?)",legacy,mappedMovie,mappedEntry,mappedRound,mappedEntry,mappedRound);
        assertThat(runtime.queryForObject("select expire_collection_entry_if_due(?,?)",Boolean.class,legacy,mappedEntry)).isTrue();
        assertThat(jdbc.queryForObject("select replay_closed_at is not null from legacy_ranking_migration",Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from legacy_ranking_movie_map where entry_id=? and round_id=? and live_entry_id is null and live_round_id is null and purged_at is not null",Integer.class,mappedEntry,mappedRound)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from movie where id=?",Integer.class,mappedMovie)).isEqualTo(1);

      } finally {
        st.execute("drop schema if exists "+schema+" cascade");
        st.execute("drop role moviemux_runtime");
      }
    }
  }
}
