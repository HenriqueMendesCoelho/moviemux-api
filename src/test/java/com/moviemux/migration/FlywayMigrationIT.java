package com.moviemux.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

class FlywayMigrationIT {
    private String url;
    private String user;
    private String password;
    private String schema;
    private String historicalLocation;
    @TempDir Path temporary;

    @BeforeEach
    void createIsolatedSchemaInExplicitTestDatabase() throws Exception {
        url = System.getenv("TEST_DATABASE_URL");
        user = System.getenv().getOrDefault("TEST_DATABASE_USER", "moviemux_test");
        password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "moviemux_test");
        assertThat(url).as("TEST_DATABASE_URL must name a disposable local PostgreSQL database")
                .matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*(\\?.*)?");
        // Historical probes intentionally exercise the immutable V1 in isolation.
        // Copy the actual migration bytes rather than maintaining a second SQL baseline.
        Path historicalMigrations = Files.createDirectory(temporary.resolve("historical-v1"));
        try (var input = new ClassPathResource("db/migration/V1__initial_schema.sql").getInputStream()) {
            Files.copy(input, historicalMigrations.resolve("V1__initial_schema.sql"));
        }
        historicalLocation = "filesystem:" + historicalMigrations;
        schema = "migration_test_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection connection = connection()) { connection.createStatement().execute("create schema " + schema); }
    }

    @AfterEach
    void removeOnlyTheSchemaCreatedByThisTest() throws Exception {
        if (schema != null) try (Connection connection = connection()) {
            connection.createStatement().execute("drop schema " + schema + " cascade");
        }
    }

    @Test
    void emptyDatabaseMigratesBeforeJpaValidationAndRestartDoesNotReapply() throws Exception {
        Flyway flyway = latestFlyway();
        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(54);
        assertThat(count("select count(*) from information_schema.tables where table_schema='" + schema + "'" )).isEqualTo(75);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='1' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='2' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='3' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='4' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='5' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='6' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='7' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='8' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='9' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='10' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='11' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='12' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='13' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='14' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='15' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='16' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='17' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='18' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='19' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='20' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='21' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='22' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='23' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='24' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='25' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='26' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='27' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='28' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='29' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='30' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='31' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='32' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='33' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='34' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='35' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='36' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='37' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='38' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='39' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='40' and success")).isEqualTo(1);
        for (int version=41; version<=49; version++)
            assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='"+version+"' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='49.1' and success")).isEqualTo(1);
        validateJpa();
        List<String> before = catalog();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
        assertThat(catalog()).isEqualTo(before);
        assertThatThrownBy(flyway::clean).isInstanceOf(FlywayException.class);
    }

    @Test
    void navigationCapUpgradePreservesEarnedXpAndSameDayUsage() throws Exception {
        configuration().target("49").load().migrate();
        UUID account = UUID.randomUUID();
        try (var c = connection(); var st = c.createStatement()) {
            st.execute("set search_path to " + schema);
            st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+account
                    +"',now(),'progression@example.invalid','Synthetic','synthetic')");
            st.execute("""
                insert into progression_account(account_id,xp_units,navigation_day,navigation_units,acknowledged_level_badge)
                select id,16200,date '2026-01-02',499,10 from "user" where email='progression@example.invalid'
                """);
            assertThatThrownBy(() -> st.executeUpdate("update progression_account set navigation_units=501"))
                    .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("progression_account_navigation_units_check");

            Flyway upgraded = latestFlyway();
            assertThat(upgraded.migrate().migrationsExecuted).isEqualTo(5);
            assertThat(upgraded.info().current().getVersion().getVersion()).isEqualTo("53");
            assertThat(count("select count(*) from " + schema + ".progression_account where account_id='"+account
                    +"' and xp_units=16200 and navigation_day=date '2026-01-02' and navigation_units=499 and acknowledged_level_badge=10"))
                    .isEqualTo(1);
            assertThat(st.executeUpdate("update progression_account set navigation_units=100000")).isEqualTo(1);
            assertThatThrownBy(() -> st.executeUpdate("update progression_account set navigation_units=100001"))
                    .isInstanceOf(java.sql.SQLException.class).hasMessageContaining("progression_account_navigation_units_check");
            assertThat(upgraded.migrate().migrationsExecuted).isZero();
        }
    }

    @Test
    void pendingMigrationsGrantScopedDmlToExistingRuntimeRole() throws Exception {
        // The integration harness is restricted to an explicitly disposable local database.
        // Never alter or drop a role supplied by someone else's fixture/installation.
        assertThat(count("select count(*) from pg_roles where rolname='moviemux_runtime'")).isZero();
        String absentSchema = schema + "_absent";
        try (var c = connection(); var st = c.createStatement()) {
            st.execute("create schema " + absentSchema);
            try {
                var absent = configuration().schemas(absentSchema).defaultSchema(absentSchema).load();
                assertThat(absent.migrate().migrationsExecuted).isEqualTo(54);
                assertThat(count("select count(*) from pg_roles where rolname='moviemux_runtime'")).isZero();
                assertThat(absent.migrate().migrationsExecuted).isZero();
            } finally {
                st.execute("drop schema " + absentSchema + " cascade");
            }
        }

        assertThat(configuration().target("22").load().migrate().migrationsExecuted).isEqualTo(22);
        try (var c = connection(); var st = c.createStatement()) {
            st.execute("create role moviemux_runtime login password 'synthetic-migration-fixture'");
            try {
                st.execute("grant usage on schema " + schema + " to moviemux_runtime");
                assertThat(latestFlyway().migrate().migrationsExecuted).isEqualTo(32);
                assertThat(latestFlyway().migrate().migrationsExecuted).isZero();

                // Real login, not SET ROLE or a privileged datasource.
                try (var runtime = DriverManager.getConnection(url, "moviemux_runtime", "synthetic-migration-fixture");
                     var r = runtime.createStatement()) {
                    r.execute("set search_path to " + schema);
                    try (var who = r.executeQuery("select current_user, session_user")) {
                        assertThat(who.next()).isTrue();
                        assertThat(who.getString(1)).isEqualTo("moviemux_runtime");
                        assertThat(who.getString(2)).isEqualTo("moviemux_runtime");
                    }
                    for (String column : List.of("role_id","bot_name","mention_role_id")) {
                        String table=column.equals("mention_role_id")?"collection_integration_refresh":"collection_integration";
                        for (String privilege : List.of("SELECT","UPDATE")) {
                            try(var acl=r.executeQuery("select has_column_privilege(current_user,'"+table+"','"+column+"','"+privilege+"')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(table+"."+column+" "+privilege).isTrue();
                            }
                        }
                    }
                    for (String table : List.of("user_preferred_movie_collection", "ranking_movie_rating_recovery", "ranking_admission_request", "ranking_share_token", "account_notification", "resource_cover_object", "collection_cover", "watchlist_cover", "user_wishlist_follow")) {
                        for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE")) {
                            try (var acl = r.executeQuery("select has_table_privilege(current_user,'"
                                    + table + "','" + privilege + "')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(table + " " + privilege).isTrue();
                            }
                        }
                        for (String privilege : List.of("TRUNCATE", "REFERENCES", "TRIGGER",
                                "SELECT WITH GRANT OPTION", "INSERT WITH GRANT OPTION",
                                "UPDATE WITH GRANT OPTION", "DELETE WITH GRANT OPTION")) {
                            try (var acl = r.executeQuery("select has_table_privilege(current_user,'"
                                    + table + "','" + privilege + "')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(table + " " + privilege).isFalse();
                            }
                        }
                        try (var rows = r.executeQuery("select count(*) from " + table)) {
                            assertThat(rows.next()).isTrue();
                            assertThat(rows.getLong(1)).isZero();
                        }
                    }
                    for (String privilege : List.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER", "SELECT WITH GRANT OPTION")) {
                        try (var acl = r.executeQuery("select has_table_privilege(current_user,'resource_cover_upload_day','" + privilege + "')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).as("resource_cover_upload_day " + privilege)
                                    .isEqualTo(List.of("SELECT", "INSERT", "UPDATE").contains(privilege));
                        }
                    }
                    for (String table : List.of("tv_collection","tv_collection_membership","tv_collection_grant","tv_collection_invitation","tv_collection_entry","tv_episode_disclosure","tv_episode_rating")) {
                        var allowed = new java.util.HashSet<>(List.of("SELECT","INSERT"));
                        if(List.of("tv_collection","tv_collection_invitation","tv_episode_disclosure","tv_episode_rating").contains(table)) allowed.add("UPDATE");
                        if(table.equals("tv_collection_grant")) allowed.add("DELETE");
                        for(String privilege:List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","SELECT WITH GRANT OPTION")) {
                            try(var acl=r.executeQuery("select has_table_privilege(current_user,'"+table+"','"+privilege+"')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(table+" "+privilege).isEqualTo(allowed.contains(privilege));
                            }
                        }
                    }
                    for (String table : List.of("tv_series_catalog","tv_season_catalog","tv_episode_catalog","tv_series_rating","tv_series_disclosure","tv_season_rating","tv_season_disclosure")) {
                        for (String privilege : List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","SELECT WITH GRANT OPTION")) {
                            try (var acl=r.executeQuery("select has_table_privilege(current_user,'"+table+"','"+privilege+"')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(table+" "+privilege).isEqualTo(List.of("SELECT","INSERT","UPDATE").contains(privilege));
                            }
                        }
                    }
                    for (var entry : Map.of("progression_account",List.of("SELECT","INSERT","UPDATE"),
                            "progression_claim",List.of("SELECT","INSERT"),
                            "progression_xp_event",List.of("SELECT","INSERT","UPDATE"),
                            "progression_navigation_recent",List.of("SELECT","INSERT","UPDATE","DELETE"),
                            "progression_legacy_badge",List.of("SELECT","INSERT","UPDATE"),
                            "progression_legacy_badge_audit",List.of("SELECT","INSERT"),
                            "recommendation_message",List.of("SELECT","INSERT","UPDATE"),
                            "friendship_pair",List.of("SELECT","INSERT","UPDATE"),
                            "friendship_request_event",List.of("SELECT","INSERT")).entrySet()) {
                        for (String privilege : List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","SELECT WITH GRANT OPTION")) {
                            try (var acl=r.executeQuery("select has_table_privilege(current_user,'"+entry.getKey()+"','"+privilege+"')")) {
                                assertThat(acl.next()).isTrue();
                                assertThat(acl.getBoolean(1)).as(entry.getKey()+" "+privilege).isEqualTo(entry.getValue().contains(privilege));
                            }
                        }
                    }
                    for(String table : List.of("profile_avatar_object","user_profile_avatar","profile_avatar_upload_day")) {
                        var allowed=table.equals("profile_avatar_upload_day")?List.of("SELECT","INSERT","UPDATE"):List.of("SELECT","INSERT","UPDATE","DELETE");
                        for(String privilege:List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","SELECT WITH GRANT OPTION")) {
                            try(var acl=r.executeQuery("select has_table_privilege(current_user,'"+table+"','"+privilege+"')")){
                                assertThat(acl.next()).isTrue();assertThat(acl.getBoolean(1)).as(table+" "+privilege).isEqualTo(allowed.contains(privilege));
                            }
                        }
                    }
                    for(String table : List.of("friendship_username","friendship_username_lookup_day")) {
                        for(String privilege:List.of("SELECT","INSERT","UPDATE","DELETE","TRUNCATE","REFERENCES","TRIGGER","SELECT WITH GRANT OPTION")) {
                            try(var acl=r.executeQuery("select has_table_privilege(current_user,'"+table+"','"+privilege+"')")){
                                assertThat(acl.next()).isTrue();assertThat(acl.getBoolean(1)).as(table+" "+privilege).isEqualTo(List.of("SELECT","INSERT","UPDATE").contains(privilege));
                            }
                        }
                    }
                    for(String column:List.of("acknowledged_level_badge","acknowledged_legacy_badge")) {
                        try (var acl=r.executeQuery("select has_column_privilege(current_user,'progression_account','"+column+"','SELECT'), "
                             +"has_column_privilege(current_user,'progression_account','"+column+"','UPDATE'), "
                             +"has_column_privilege(current_user,'progression_account','"+column+"','UPDATE WITH GRANT OPTION')")) {
                            assertThat(acl.next()).isTrue();assertThat(acl.getBoolean(1)).isTrue();
                            assertThat(acl.getBoolean(2)).isTrue();assertThat(acl.getBoolean(3)).isFalse();
                        }
                    }
                    // Receipt rows must support actual locking but not broad UPDATE.
                    for (String privilege : List.of("SELECT","INSERT","DELETE","UPDATE","TRUNCATE",
                            "REFERENCES","TRIGGER","SELECT WITH GRANT OPTION","INSERT WITH GRANT OPTION",
                            "DELETE WITH GRANT OPTION","UPDATE WITH GRANT OPTION")) {
                        try (var acl = r.executeQuery("select has_table_privilege(current_user,'ranking_rating_copy_receipt','" + privilege + "')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).as("receipt " + privilege)
                                    .isEqualTo(List.of("SELECT","INSERT","DELETE").contains(privilege));
                        }
                    }
                    for (String column : List.of("operation_id","ranking_id","round_id","author_id","expires_at")) {
                        try (var acl = r.executeQuery("select has_column_privilege(current_user,'ranking_rating_copy_receipt','" + column + "','UPDATE'), "
                                + "has_column_privilege(current_user,'ranking_rating_copy_receipt','" + column + "','UPDATE WITH GRANT OPTION')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).as("receipt column " + column).isEqualTo(column.equals("expires_at"));
                            assertThat(acl.getBoolean(2)).isFalse();
                        }
                    }
                    try (var locked = r.executeQuery("select operation_id from ranking_rating_copy_receipt for update skip locked")) {
                        assertThat(locked.next()).isFalse();
                    }
                    try (var locked = r.executeQuery("select operation_id from ranking_rating_copy_receipt for share")) {
                        assertThat(locked.next()).isFalse();
                    }
                    for (String privilege : List.of("SELECT", "INSERT", "UPDATE")) {
                        try (var acl = r.executeQuery("select has_column_privilege(current_user,'ranking_movie_entry','entry_description','" + privilege + "')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).isTrue();
                        }
                    }
                    // Actual current-rating creation, recovery and expiry require INSERT/DELETE,
                    // but the only legitimate edit changes score, comment and updated_at.
                    for (String privilege : List.of("SELECT", "INSERT", "DELETE", "UPDATE", "TRUNCATE",
                            "REFERENCES", "TRIGGER", "SELECT WITH GRANT OPTION", "INSERT WITH GRANT OPTION",
                            "DELETE WITH GRANT OPTION", "UPDATE WITH GRANT OPTION")) {
                        try (var acl = r.executeQuery("select has_table_privilege(current_user,'ranking_movie_rating','"
                                + privilege + "')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).as("current rating " + privilege)
                                    .isEqualTo(List.of("SELECT", "INSERT", "DELETE").contains(privilege));
                        }
                    }
                    for (String column : List.of("ranking_id", "round_id", "author_id", "score",
                            "comment", "created_at", "updated_at")) {
                        try (var acl = r.executeQuery("select has_column_privilege(current_user,'ranking_movie_rating','"
                                + column + "','UPDATE'), has_column_privilege(current_user,'ranking_movie_rating','"
                                + column + "','UPDATE WITH GRANT OPTION')")) {
                            assertThat(acl.next()).isTrue();
                            assertThat(acl.getBoolean(1)).as("current rating column " + column)
                                    .isEqualTo(List.of("score", "comment", "updated_at").contains(column));
                            assertThat(acl.getBoolean(2)).isFalse();
                        }
                    }
                    try (var acl = r.executeQuery("select has_schema_privilege(current_user,current_schema(),'CREATE'), "
                            + "has_table_privilege(current_user,'flyway_schema_history','INSERT,UPDATE,DELETE'), "
                            + "has_table_privilege(current_user,'legacy_board_cutover','INSERT,UPDATE,DELETE')")) {
                        assertThat(acl.next()).isTrue();
                        for (int column = 1; column <= 3; column++) assertThat(acl.getBoolean(column)).isFalse();
                    }
                }
                assertThat(count("select count(*) from pg_class c join pg_namespace n on n.oid=c.relnamespace "
                        + "cross join lateral aclexplode(coalesce(c.relacl,acldefault('r',c.relowner))) a "
                        + "where n.nspname='" + schema + "' and c.relname in "
                        + "('user_preferred_movie_collection','ranking_movie_rating_recovery') and a.grantee=0")).isZero();
            } finally {
                // Dropping only this test schema removes its own dependent grants.
                st.execute("drop schema " + schema + " cascade");
                st.execute("drop role moviemux_runtime");
                schema = null;
            }
        }
    }

    @Test
    void v38PreservesFriendshipsAndDoesNotDeriveUsernames() throws Exception{
        assertThat(configuration().target("37").load().migrate().migrationsExecuted).isEqualTo(37);
        UUID one=UUID.randomUUID(),two=UUID.randomUUID(),pair=UUID.randomUUID();
        UUID low=one.toString().compareTo(two.toString())<0?one:two,high=low.equals(one)?two:one;
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            for(UUID account:List.of(one,two))st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+account+"',now(),'"+account+"@example.invalid','Synthetic display','synthetic')");
            st.execute("insert into friendship_pair(id,low_id,high_id,state,requested_by,requested_at,state_at) values ('"+pair+"','"+low+"','"+high+"','ACCEPTED','"+one+"',now(),now())");
        }
        assertThat(configuration().target("38").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(configuration().target("38").load().migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from "+schema+".friendship_pair where id='"+pair+"' and state='ACCEPTED'")).isEqualTo(1);
        assertThat(count("select count(*) from "+schema+".friendship_username")).isZero();
        assertThat(count("select count(*) from "+schema+".friendship_username_lookup_day")).isZero();
    }

    @Test
    void v37PreservesV36EpisodeRatingsAndDisclosureWithoutBackfill() throws Exception {
        assertThat(configuration().target("36").load().migrate().migrationsExecuted).isEqualTo(36);
        UUID actor=UUID.randomUUID(), collection=UUID.randomUUID(), entry=UUID.randomUUID(),
             series=UUID.randomUUID(), season=UUID.randomUUID(), episode=UUID.randomUUID();
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+actor+"',now(),'"+actor+"@example.invalid','Synthetic','synthetic')");
            st.execute("insert into tv_series_catalog(id,tmdb_id,name,fetched_at) values ('"+series+"',123,'Synthetic',now())");
            st.execute("insert into tv_season_catalog(id,series_id,tmdb_id,season_number,fetched_at) values ('"+season+"','"+series+"',124,1,now())");
            st.execute("insert into tv_episode_catalog(id,series_id,season_id,tmdb_id,episode_number,fetched_at) values ('"+episode+"','"+series+"','"+season+"',125,1,now())");
            c.setAutoCommit(false);
            st.execute("insert into tv_collection(id,owner_user_id,name,admission,created_at) values ('"+collection+"','"+actor+"','Synthetic','OPEN',now())");
            st.execute("insert into tv_collection_membership(collection_id,user_id,membership_id,active,created_at) values ('"+collection+"','"+actor+"','"+UUID.randomUUID()+"',true,now())");
            c.commit();c.setAutoCommit(true);
            st.execute("insert into tv_collection_entry(collection_id,entry_id,series_id,creator_user_id,created_at) values ('"+collection+"','"+entry+"','"+series+"','"+actor+"',now())");
            st.execute("insert into tv_episode_rating(collection_id,entry_id,series_id,episode_id,user_id,score,created_at,updated_at) values ('"+collection+"','"+entry+"','"+series+"','"+episode+"','"+actor+"',0,now(),now())");
            st.execute("insert into tv_episode_disclosure(collection_id,entry_id,series_id,episode_id,revealed) values ('"+collection+"','"+entry+"','"+series+"','"+episode+"',true)");
            st.execute("insert into progression_account(account_id,xp_units) values ('"+actor+"',30)");
        }
        var v37=configuration().target("37").load();
        assertThat(v37.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(v37.migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from "+schema+".tv_episode_rating where episode_id='"+episode+"' and user_id='"+actor+"' and score=0")).isEqualTo(1);
        assertThat(count("select count(*) from "+schema+".tv_episode_disclosure where episode_id='"+episode+"' and revealed")).isEqualTo(1);
        assertThat(count("select count(*) from "+schema+".progression_account where account_id='"+actor+"' and xp_units=30")).isEqualTo(1);
        for(String table:List.of("tv_series_rating","tv_series_disclosure","tv_season_rating","tv_season_disclosure")){
            assertThat(count("select count(*) from "+schema+"."+table)).isZero();
        }
    }

    @Test
    void v34PreservesV33XpAndAddsUnacknowledgedDefaultsWithoutMinting() throws Exception {
        assertThat(configuration().target("33").load().migrate().migrationsExecuted).isEqualTo(33);
        UUID account=UUID.randomUUID();
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+account+"',now(),'"+account+"@example.invalid','Synthetic','synthetic')");
            st.execute("insert into progression_account(account_id,xp_units) values ('"+account+"',53200)");
            st.execute("insert into progression_legacy_badge(account_id,granted,updated_at,updated_by) values ('"+account+"',true,now(),'"+account+"')");
        }
        assertThat(configuration().target("34").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(configuration().target("34").load().migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from "+schema+".progression_account where account_id='"+account+
            "' and xp_units=53200 and acknowledged_level_badge is null and not acknowledged_legacy_badge")).isEqualTo(1);
        assertThat(count("select count(*) from "+schema+".progression_legacy_badge where account_id='"+account+"' and granted")).isEqualTo(1);
        assertThat(count("select count(*) from "+schema+".progression_claim")).isZero();
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            for(int bad:List.of(0,9,11,110,1100))
                assertThatThrownBy(()->st.execute("update progression_account set acknowledged_level_badge="+bad+
                    " where account_id='"+account+"'")).isInstanceOf(java.sql.SQLException.class);
            st.execute("update progression_account set acknowledged_level_badge=20,acknowledged_legacy_badge=true where account_id='"+account+"'");
        }
        assertThat(count("select count(*) from "+schema+".progression_account where account_id='"+account+
            "' and xp_units=53200 and acknowledged_level_badge=20 and acknowledged_legacy_badge")).isEqualTo(1);
    }

    @Test
    void v30ReservesHistoricalContextualRatingsAndInclusionsWithoutAwardingXp() throws Exception {
        assertThat(configuration().target("29").load().migrate().migrationsExecuted).isEqualTo(29);
        UUID owner=UUID.randomUUID(), rank=UUID.randomUUID(), film=UUID.randomUUID(), entry=UUID.randomUUID(), author=UUID.randomUUID(), round=UUID.randomUUID();
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+owner+"',now(),'"+owner+"@example.invalid','Synthetic','synthetic')");
            c.setAutoCommit(false);
            st.execute("insert into ranking(id,owner_user_id,visibility,admission,created_at) values ('"+rank+"','"+owner+"','PRIVATE','INVITATION',now())");
            st.execute("insert into ranking_membership(ranking_id,user_id,active,created_at) values ('"+rank+"','"+owner+"',true,now())");
            c.commit();c.setAutoCommit(true);
            st.execute("insert into movie(id,created_at,legacy_eligible,english_title) values ('"+film+"',now(),false,'Synthetic')");
            st.execute("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values ('"+rank+"','"+author+"','"+owner+"','"+UUID.randomUUID()+"')");
            st.execute("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,added_by_author_id,created_at) values ('"+rank+"','"+entry+"','"+film+"','"+author+"',now())");
            st.execute("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values ('"+rank+"','"+entry+"','"+round+"',1,now(),false)");
            st.execute("insert into ranking_movie_rating(ranking_id,round_id,author_id,score,created_at) values ('"+rank+"','"+round+"','"+author+"',7,now())");
        }
        var v30=configuration().target("30").load();
        assertThat(v30.migrate().migrationsExecuted).isEqualTo(1);
        assertThat(v30.migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from "+schema+".progression_claim where account_id='"+owner+"' and item_id='"+film+"' and units=0")).isEqualTo(2);
        assertThat(count("select count(*) from "+schema+".progression_account")).isZero();
        assertThat(count("select score from "+schema+".ranking_movie_rating where round_id='"+round+"'")).isEqualTo(7);
    }

    @Test
    void v25PreservesV24EntriesAndConstrainsOnlyNewNullableNote() throws Exception {
        assertThat(configuration().target("24").load().migrate().migrationsExecuted).isEqualTo(24);
        UUID owner=UUID.randomUUID(), rank=UUID.randomUUID(), film=UUID.randomUUID(), entry=UUID.randomUUID();
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+owner+"',now(),'"+owner+"@example.invalid','Synthetic','synthetic')");
            c.setAutoCommit(false);
            st.execute("insert into ranking(id,owner_user_id,visibility,admission,created_at) values ('"+rank+"','"+owner+"','PRIVATE','INVITATION',now())");
            st.execute("insert into ranking_membership(ranking_id,user_id,active,created_at) values ('"+rank+"','"+owner+"',true,now())");
            c.commit();c.setAutoCommit(true);
            st.execute("insert into movie(id,created_at,legacy_eligible,english_title) values ('"+film+"',now(),false,'Synthetic')");
            st.execute("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at) values ('"+rank+"','"+entry+"','"+film+"',now())");
        }
        assertThat(configuration().target("25").load().migrate().migrationsExecuted).isEqualTo(1);
        assertThat(configuration().target("25").load().migrate().migrationsExecuted).isZero();
        assertThat(count("select count(*) from "+schema+".ranking_movie_entry where entry_id='"+entry+"' and movie_id='"+film+"' and entry_description is null")).isEqualTo(1);
        try(var c=connection();var st=c.createStatement()){
            st.execute("set search_path to "+schema);
            assertThat(st.executeUpdate("update ranking_movie_entry set entry_description=repeat('x',500) where entry_id='"+entry+"'")).isEqualTo(1);
            assertThatThrownBy(()->st.executeUpdate("update ranking_movie_entry set entry_description=repeat('x',501) where entry_id='"+entry+"'"))
                .isInstanceOf(java.sql.SQLException.class).satisfies(error->assertThat(((java.sql.SQLException)error).getSQLState()).isEqualTo("23514"));
            assertThat(st.executeUpdate("update ranking_movie_entry set entry_description=null where entry_id='"+entry+"'")).isEqualTo(1);
        }
    }

    @Test
    void v26GrantsOwnAndAnyOnlyToEligibleExistingMembersOnce() throws Exception {
      assertThat(configuration().target("25").load().migrate().migrationsExecuted).isEqualTo(25);
      UUID owner=UUID.randomUUID(), contributor=UUID.randomUUID(), full=UUID.randomUUID(),
          reader=UUID.randomUUID(), inactive=UUID.randomUUID(), rank=UUID.randomUUID();
      try(var c=connection();var st=c.createStatement()){
        st.execute("set search_path to "+schema);
        for(UUID userId:List.of(owner,contributor,full,reader,inactive))
          st.execute("insert into \"user\"(id,created_at,email,name,password) values ('"+userId+"',now(),'"+userId+"@example.invalid','Synthetic','synthetic')");
        c.setAutoCommit(false);
        st.execute("insert into ranking(id,owner_user_id,visibility,admission,created_at) values ('"+rank+"','"+owner+"','PRIVATE','INVITATION',now())");
        for(UUID userId:List.of(owner,contributor,full,reader,inactive))
          st.execute("insert into ranking_membership(ranking_id,user_id,active,created_at) values ('"+rank+"','"+userId+"',"+!userId.equals(inactive)+",now())");
        for(UUID userId:List.of(contributor,inactive)) for(String grant:List.of("READ","ADD_ENTRY"))
          st.execute("insert into ranking_membership_grant(ranking_id,user_id,capability) values ('"+rank+"','"+userId+"','"+grant+"')");
        st.execute("insert into ranking_membership_grant(ranking_id,user_id,capability) values ('"+rank+"','"+reader+"','READ')");
        for(String grant:List.of("READ","RATE_OWN","ADD_ENTRY","REMOVE_OWN_ENTRY","REMOVE_ENTRY","INVITE_MEMBER","MANAGE_MEMBERS"))
          st.execute("insert into ranking_membership_grant(ranking_id,user_id,capability) values ('"+rank+"','"+full+"','"+grant+"')");
        c.commit();c.setAutoCommit(true);
      }
      assertThat(latestFlyway().migrate().migrationsExecuted).isEqualTo(29);
      String grants=schema+".ranking_membership_grant";
      assertThat(count("select count(*) from "+grants+" where capability like 'REVEAL_%'")).isEqualTo(3);
      assertThat(count("select count(*) from "+grants+" where user_id='"+contributor+"' and capability='REVEAL_OWN_ENTRY'")).isEqualTo(1);
      assertThat(count("select count(*) from "+grants+" where user_id='"+full+"' and capability like 'REVEAL_%'")).isEqualTo(2);
      assertThat(count("select count(*) from "+grants+" where user_id in ('"+reader+"','"+inactive+"','"+owner+"') and capability like 'REVEAL_%'")).isZero();
      assertThat(count("select count(*) from "+grants+" where capability not like 'REVEAL_%'")).isEqualTo(12);
      try(var c=connection();var st=c.createStatement()){
        st.execute("delete from "+grants+" where user_id='"+contributor+"' and capability='REVEAL_OWN_ENTRY'");
      }
      assertThat(latestFlyway().migrate().migrationsExecuted).isZero();
      assertThat(count("select count(*) from "+grants+" where user_id='"+contributor+"' and capability='REVEAL_OWN_ENTRY'")).isZero();
    }

    @Test
    void completeCatalogMatchesHistoricalExportIncludingAllTwelveForeignKeys() throws Exception {
        configuration().target("1").load().migrate();
        String historical = schema + "_historical";
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("create schema " + historical);
            try {
                statement.execute("set search_path to " + historical);
                for (String ddl : SchemaExportTest.baseline().split(";")) {
                    if (!ddl.isBlank()) statement.execute(ddl);
                }
                assertThat(count("select count(*) from information_schema.tables where table_schema='" + schema
                        + "' and table_name <> 'flyway_schema_history'")).isEqualTo(13);
                assertThat(count("select count(*) from pg_constraint c join pg_namespace n on n.oid=c.connamespace where n.nspname='"
                        + schema + "' and c.contype='f'")).isEqualTo(12);
                assertThat(catalog()).containsExactlyElementsOf(catalog(historical));
            } finally {
                statement.execute("drop schema " + historical + " cascade");
            }
        }
    }

    @Test
    void sqlOwnedUserForeignKeysRejectOrphanOwnersAndRatings() throws Exception {
        flyway().migrate();
        String missingUser = UUID.randomUUID().toString();
        String movie = UUID.randomUUID().toString();
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            statement.execute("insert into movie(id,created_at,description,director,english_title,portuguese_title) values ('"
                    + movie + "',now(),'synthetic','synthetic','synthetic','synthetic')");
            for (String sql : List.of(
                    "update movie set user_id='" + missingUser + "' where id='" + movie + "'",
                    "insert into movie_note(movie_id,user_id,created_at,note) values ('" + movie + "','" + missingUser + "',now(),5)",
                    "insert into user_wishlist(id,user_id,created_at,shareable) values ('" + UUID.randomUUID() + "','" + missingUser + "',now(),false)")) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOf(java.sql.SQLException.class)
                        .satisfies(error -> assertThat(((java.sql.SQLException) error).getSQLState()).isEqualTo("23503"));
            }
            assertThat(count("select count(*) from " + schema + ".movie where user_id is null")).isEqualTo(1);
            assertThat(count("select count(*) from " + schema + ".movie_note")).isZero();
            assertThat(count("select count(*) from " + schema + ".user_wishlist")).isZero();
        }
    }

    @Test
    void existingSchemaRequiresExplicitBaselineAndPreservesRowsIdentityAndCatalog() throws Exception {
        try (Connection connection = connection()) {
            connection.createStatement().execute("set search_path to " + schema);
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/migration/V1__initial_schema.sql"));
            connection.createStatement().execute("insert into user_invites(code) values ('synthetic-invite')");
        }
        List<String> before = catalog();
        assertThatThrownBy(() -> historicalFlyway().migrate()).isInstanceOf(FlywayException.class).hasMessageContaining("non-empty");
        assertThat(count("select count(*) from " + schema + ".user_invites")).isEqualTo(1);
        historicalFlyway().baseline();
        assertThat(catalog()).isEqualTo(before);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='1' and type='BASELINE'")).isEqualTo(1);
        assertThat(historicalFlyway("classpath:db/fixture/upgrade").migrate().migrationsExecuted).isEqualTo(1);
        assertThat(count("select id from " + schema + ".user_invites where code='synthetic-invite'")).isEqualTo(1);
        assertThat(count("insert into " + schema + ".user_invites(code) values ('second-synthetic-invite') returning id")).isEqualTo(2);
        assertThat(count("select count(*) from " + schema + ".migration_probe")).isEqualTo(1);
        // That synthetic history pins the historical V1 layout and cannot start the current ORM.
        assertThatThrownBy(this::validateJpa).hasMessageContaining("description_en");
    }

    @Test
    void explicitlyAdoptedDevelopSchemaPreservesCatalogAndTranslatesOnlyKnownWishlistDuplicates() throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            ScriptUtils.executeSqlScript(connection, new org.springframework.core.io.ByteArrayResource(
                    SchemaExportTest.developLegacySchema().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            statement.execute("insert into user_invites(code) values ('synthetic-develop-invite')");
        }
        List<String> before = catalog();
        assertThat(before).anyMatch(definition -> definition.contains("ukt52x8vytfwq3vic32in8tb8y8"));
        assertThatThrownBy(() -> historicalFlyway().migrate()).isInstanceOf(FlywayException.class).hasMessageContaining("non-empty");
        historicalFlyway().baseline(); // Explicit adoption is permitted only for this inspected, disposable fixture.
        assertThat(historicalFlyway().migrate().migrationsExecuted).isZero();
        assertThat(catalog()).isEqualTo(before);
        assertThatThrownBy(this::validateJpa).hasMessageContaining("description_en");
        assertThat(latestFlyway().migrate().migrationsExecuted).isEqualTo(53);
        validateJpa();
        var upgraded = catalog();

        var app = new org.springframework.boot.SpringApplication(com.moviemux.MovieMuxApplication.class);
        try (var context = app.run("--spring.profiles.active=test", "--server.address=127.0.0.1", "--server.port=0",
                "--spring.datasource.url=" + url, "--spring.datasource.username=" + user,
                "--spring.datasource.password=" + password, "--spring.datasource.hikari.schema=" + schema,
                "--spring.flyway.default-schema=" + schema, "--spring.flyway.schemas=" + schema,
                "--spring.jpa.properties.hibernate.default_schema=" + schema)) {
            var users = context.getBean(com.moviemux.user.adapter.repository.UserRepository.class);
            var wishlists = context.getBean(com.moviemux.wishlist.domain.repository.WishlistRepository.class);
            var owner = users.saveAndFlush(com.moviemux.user.adapter.repository.postgres.entity.UserEntity.builder()
                    .name("Synthetic legacy owner").email("legacy-" + UUID.randomUUID() + "@example.invalid")
                    .password("synthetic-hash").build());
            var wishlist = com.moviemux.wishlist.domain.model.Wishlist.builder()
                    .name("Legacy duplicate").shareable(false).moviesWishlists(List.of())
                    .user(new com.moviemux.wishlist.domain.model.WishlistOwner(owner.getId(), owner.getName())).build();
            var original = wishlists.save(wishlist);
            Throwable duplicate = catchThrowable(() -> wishlists.save(wishlist));
            assertThat(duplicate).isInstanceOf(com.moviemux.wishlist.domain.exception.WishlistPersistenceConflict.class);
            Throwable cause = duplicate;
            while (cause != null && !(cause instanceof org.hibernate.exception.ConstraintViolationException)) {
                cause = cause.getCause();
            }
            assertThat(cause).isInstanceOf(org.hibernate.exception.ConstraintViolationException.class);
            var violation = (org.hibernate.exception.ConstraintViolationException) cause;
            assertThat(violation.getSQLState()).isEqualTo("23505");
            assertThat(violation.getConstraintName()).isEqualTo("ukt52x8vytfwq3vic32in8tb8y8");
            wishlist.setUser(new com.moviemux.wishlist.domain.model.WishlistOwner(UUID.randomUUID(), "Missing owner"));
            assertThatThrownBy(() -> wishlists.save(wishlist))
                    .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                    .isNotInstanceOf(com.moviemux.wishlist.domain.exception.WishlistPersistenceConflict.class);
            assertThat(wishlists.findByUserIdOrderByCreatedAtDesc(owner.getId()))
                    .extracting(com.moviemux.wishlist.domain.model.Wishlist::getId).containsExactly(original.getId());
        }
        assertThat(catalog()).isEqualTo(upgraded);
        assertThat(count("select id from " + schema + ".user_invites where code='synthetic-develop-invite'")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='1' and type='BASELINE' and success")).isEqualTo(1);
    }

    @Test
    void legacyMembershipUniqueCanBeReportedBeforePrimaryKey() throws Exception {
        flyway().migrate();
        String owner = UUID.randomUUID().toString();
        String wishlist = UUID.randomUUID().toString();
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            // Equivalent final constraints, with the legacy UNIQUE created first. PostgreSQL
            // may report either equivalent index; error translation must not rely on their order.
            statement.execute("alter table movie_wishlist_user_wishlist drop constraint movie_wishlist_user_wishlist_pkey");
            statement.execute("alter table movie_wishlist_user_wishlist add constraint ukmdk01guha2tx3rf192hcny1gm unique (wishlist_id, movie_id)");
            statement.execute("alter table movie_wishlist_user_wishlist add constraint movie_wishlist_user_wishlist_pkey primary key (movie_id, wishlist_id)");
            statement.execute("insert into \"user\"(id,created_at,email,name,password) values ('" + owner
                    + "',now(),'synthetic-membership@example.invalid','Synthetic','synthetic-hash')");
            statement.execute("insert into user_wishlist(id,created_at,name,shareable,user_id) values ('" + wishlist
                    + "',now(),'Synthetic',false,'" + owner + "')");
            statement.execute("insert into movie_wishlist(tmdb_id,url_image) values (900001,'synthetic')");
            String insert = "insert into movie_wishlist_user_wishlist(movie_id,wishlist_id) values (900001,'" + wishlist + "')";
            statement.execute(insert);
            Throwable duplicate = catchThrowable(() -> statement.execute(insert));
            assertThat(duplicate).isInstanceOf(org.postgresql.util.PSQLException.class);
            var violation = (org.postgresql.util.PSQLException) duplicate;
            assertThat(violation.getSQLState()).isEqualTo("23505");
            assertThat(violation.getServerErrorMessage().getConstraint()).isEqualTo("ukmdk01guha2tx3rf192hcny1gm");
        }
    }

    @Test
    void changedAppliedMigrationChecksumFailsWithoutRepair() throws Exception {
        latestFlyway().migrate();
        Path changedMigrations = Files.createDirectory(temporary.resolve("changed-migrations"));
        // Keep every applied version present so checksum mismatch is the only intended drift.
        for (var resource : new org.springframework.core.io.support.PathMatchingResourcePatternResolver()
                .getResources("classpath*:db/migration/V*__*.sql")) {
            try (var input = resource.getInputStream()) {
                Files.copy(input, changedMigrations.resolve(java.util.Objects.requireNonNull(resource.getFilename())));
            }
        }
        Path v1 = changedMigrations.resolve("V1__initial_schema.sql");
        String migration = Files.readString(v1);
        assertThat(migration).contains("varchar(100)");
        Files.writeString(v1, migration.replace("varchar(100)", "varchar(101)"));
        Flyway changed = configuration().locations("filesystem:" + changedMigrations).load();
        assertThatThrownBy(changed::migrate).isInstanceOf(FlywayException.class).hasMessageContaining("checksum mismatch");
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where success")).isEqualTo(54);
    }

    @Test
    void nonexistentSchemaIsNotCreatedImplicitly() {
        Flyway wrong = configuration().schemas(schema + "_wrong").defaultSchema(schema + "_wrong").load();
        assertThatThrownBy(wrong::migrate).isInstanceOf(FlywayException.class);
        assertThatCode(() -> {
            assertThat(count("select count(*) from information_schema.schemata where schema_name='" + schema + "_wrong'")).isZero();
        }).doesNotThrowAnyException();
    }

    @Test
    void catalogComparisonDetectsConstraintDriftThatMigrationHistoryDoesNot() throws Exception {
        flyway().migrate();
        List<String> expected = catalog();
        try (Connection connection = connection()) {
            connection.createStatement().execute("alter table " + schema + ".\"user\" alter column name drop not null");
        }
        assertThatCode(() -> flyway().validate()).doesNotThrowAnyException();
        assertThat(catalog()).isNotEqualTo(expected);
        assertThatThrownBy(() -> assertCatalogMatches(expected)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Schema drift");
    }

    @Test
    void missingSqlOwnedForeignKeyIsDetectedEvenWhenFlywayAndJpaValidate() throws Exception {
        flyway().migrate();
        List<String> expected = catalog();
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("alter table " + schema + ".movie drop constraint FKgga7gitf0nti7b7dh2nn9sb7");
        }
        assertThatCode(() -> flyway().validate()).doesNotThrowAnyException();
        assertThatCode(this::validateJpa).doesNotThrowAnyException();
        assertThatThrownBy(() -> assertCatalogMatches(expected)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Schema drift");
    }

    @Test
    void missingMappedColumnFailsJpaValidationAfterFlyway() throws Exception {
        flyway().migrate();
        try (Connection connection = connection()) {
            connection.createStatement().execute("alter table " + schema + ".\"user\" drop column name");
        }
        assertThatCode(() -> flyway().validate()).doesNotThrowAnyException();
        assertThatThrownBy(this::validateJpa).hasMessageContaining("missing column");
    }

    @Test
    void failedLaterMigrationKeepsEarlierCommitButRollsBackItsOwnDdl() throws Exception {
        assertThatThrownBy(() -> historicalFlyway("classpath:db/fixture/upgrade", "classpath:db/fixture/failure").migrate())
                .isInstanceOf(FlywayException.class);
        assertThat(count("select count(*) from " + schema + ".migration_probe")).isEqualTo(1);
        assertThat(count("select count(*) from information_schema.tables where table_schema='" + schema + "' and table_name='must_rollback'")).isZero();
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where success")).isEqualTo(2);
        assertThat(historicalFlyway("classpath:db/fixture/upgrade").migrate().migrationsExecuted).isZero();
    }

    @Test
    void deferredConstraintFailureAtCommitRollsBackMigration() throws Exception {
        historicalFlyway().migrate();
        assertThatThrownBy(() -> historicalFlyway("classpath:db/fixture/commit-failure").migrate()).isInstanceOf(FlywayException.class);
        assertThat(count("select count(*) from information_schema.tables where table_schema='" + schema + "' and table_name='commit_parent'")).isZero();
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where success")).isEqualTo(1);
    }

    @Test
    void concurrentStartersApplyVersionOnlyOnce() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        var first = CompletableFuture.supplyAsync(() -> migrateAfter(start));
        var second = CompletableFuture.supplyAsync(() -> migrateAfter(start));
        start.countDown();
        assertThat(first.get(30, TimeUnit.SECONDS) + second.get(30, TimeUnit.SECONDS)).isEqualTo(54);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='1' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='2' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='3' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='4' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='5' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='6' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='7' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='8' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='9' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='10' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='11' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='12' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='13' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='14' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='15' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='16' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='17' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='18' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='19' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='20' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='21' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='22' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='23' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='24' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='25' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='26' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='27' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='28' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='29' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='30' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='31' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='32' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='33' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='34' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='35' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='36' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='37' and success")).isEqualTo(1);
        for (int version=38; version<=49; version++)
            assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='"+version+"' and success")).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='49.1' and success")).isEqualTo(1);
    }

    @Test
    void lockContentionFailsWithinConfiguredRetryBudgetWithoutPartialHistory() throws Exception {
        historicalFlyway().migrate();
        CountDownLatch lockHeld = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Callback pause = new Callback() {
            public boolean supports(Event event, Context context) { return event == Event.BEFORE_EACH_MIGRATE; }
            public boolean canHandleInTransaction(Event event, Context context) { return true; }
            public String getCallbackName() { return "synthetic-lock-holder"; }
            public void handle(Event event, Context context) {
                lockHeld.countDown();
                try { if (!release.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("Test lock timed out"); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
            }
        };
        var first = CompletableFuture.supplyAsync(() -> configuration().locations(historicalLocation, "classpath:db/fixture/upgrade")
                .callbacks(pause).load().migrate().migrationsExecuted);
        try {
            assertThat(lockHeld.await(15, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> configuration().locations(historicalLocation, "classpath:db/fixture/upgrade")
                    .lockRetryCount(0).load().migrate()).isInstanceOf(FlywayException.class).hasMessageContaining("lock");
        } finally { release.countDown(); }
        assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(1);
        assertThat(count("select count(*) from " + schema + ".flyway_schema_history where version='2' and success")).isEqualTo(1);
    }

    @Test
    void migrationFailurePreventsApplicationReadinessAndJpaCreation() throws Exception {
        try (Connection connection = connection()) {
            connection.createStatement().execute("create table " + schema + ".legacy_sentinel(id integer)");
            connection.createStatement().execute("insert into " + schema + ".legacy_sentinel values (42)");
        }
        var ready = new java.util.concurrent.atomic.AtomicBoolean();
        var app = new org.springframework.boot.SpringApplication(com.moviemux.MovieMuxApplication.class);
        app.addListeners((org.springframework.context.ApplicationListener<org.springframework.boot.context.event.ApplicationReadyEvent>)
                event -> ready.set(true));
        assertThatThrownBy(() -> app.run("--spring.profiles.active=test", "--server.port=0",
                "--spring.datasource.url=" + url, "--spring.datasource.username=" + user,
                "--spring.datasource.password=" + password, "--spring.flyway.default-schema=" + schema,
                "--spring.flyway.schemas=" + schema, "--spring.jpa.properties.hibernate.default_schema=" + schema))
                .hasStackTraceContaining("non-empty");
        assertThat(ready).isFalse();
        assertThat(count("select id from " + schema + ".legacy_sentinel")).isEqualTo(42);
        assertThat(count("select count(*) from information_schema.tables where table_schema='" + schema + "' and table_name='flyway_schema_history'")).isZero();
    }

    private int migrateAfter(CountDownLatch start) {
        try { if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start latch timed out"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        return latestFlyway().migrate().migrationsExecuted;
    }

    private org.flywaydb.core.api.configuration.FluentConfiguration configuration() {
        return Flyway.configure().dataSource(url, user, password).schemas(schema).defaultSchema(schema)
                .createSchemas(false).cleanDisabled(true).baselineOnMigrate(false).baselineVersion("1")
                .validateOnMigrate(true).outOfOrder(false).ignoreMigrationPatterns(new String[0]).failOnMissingLocations(true).validateMigrationNaming(true).locations("classpath:db/migration");
    }

    private Flyway flyway() {
        return configuration().load();
    }

    private Flyway historicalFlyway(String... additional) {
        List<String> locations = new ArrayList<>(); locations.add(historicalLocation); locations.addAll(List.of(additional));
        return configuration().locations(locations.toArray(String[]::new)).load();
    }

    private Flyway latestFlyway() {
        return configuration().locations("classpath:db/migration").load();
    }

    private Connection connection() throws Exception { return DriverManager.getConnection(url, user, password); }

    private long count(String sql) throws Exception {
        try (Connection connection = connection(); var statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue(); return result.getLong(1);
        }
    }

    private void validateJpa() throws Exception {
        Map<String, Object> settings = SchemaMetadata.settings();
        settings.put("hibernate.connection.url", url); settings.put("hibernate.connection.username", user);
        settings.put("hibernate.connection.password", password); settings.put("hibernate.default_schema", schema);
        settings.put("hibernate.hbm2ddl.auto", "validate");
        try (var registry = new StandardServiceRegistryBuilder().applySettings(settings).build()) {
            SchemaManagementToolCoordinator.process(SchemaMetadata.metadata(registry), registry, settings, action -> {});
        }
    }

    private void assertCatalogMatches(List<String> expected) throws Exception {
        if (!catalog().equals(expected)) throw new IllegalStateException("Schema drift requires review before baseline");
    }

    private List<String> catalog() throws Exception { return catalog(schema); }

    private List<String> catalog(String schema) throws Exception {
        List<String> definitions = new ArrayList<>();
        try (Connection connection = connection(); var statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            for (String query : List.of(
                    "select table_name || ':' || column_name || ':' || data_type || ':' || udt_name || ':' || coalesce(character_maximum_length::text,'') || ':' || is_nullable || ':' || coalesce(column_default,'') || ':' || is_identity || ':' || coalesce(identity_generation,'') from information_schema.columns where table_schema='" + schema + "' and table_name <> 'flyway_schema_history' order by table_name,ordinal_position",
                    "select c.relname || ':' || con.conname || ':' || pg_get_constraintdef(con.oid) from pg_constraint con join pg_class c on c.oid=con.conrelid join pg_namespace n on n.oid=c.relnamespace where n.nspname='" + schema + "' and c.relname <> 'flyway_schema_history' order by c.relname,con.conname",
                    "select tablename || ':' || indexname || ':' || indexdef from pg_indexes where schemaname='" + schema + "' and tablename <> 'flyway_schema_history' order by tablename,indexname")) {
                try (ResultSet result = statement.executeQuery(query)) { while (result.next()) definitions.add(result.getString(1).replace(schema + ".", "<schema>.")); }
            }
        }
        return definitions;
    }
}
