package com.moviemux.notifications;

import com.moviemux.notifications.adapter.NotificationPostgres;
import com.moviemux.notifications.domain.NotificationView;
import java.sql.DriverManager;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Disposable loopback PostgreSQL only; real migration, fan-out, current projection. */
class NotificationPostgresIT {
    private final String schema="notification_test_"+UUID.randomUUID().toString().replace("-","");
    private String url,user,password;
    private JdbcTemplate jdbc;
    private NotificationPostgres store;
    private TransactionTemplate transaction;
    @BeforeEach void setup() throws Exception {
        url=System.getenv("TEST_DATABASE_URL");
        user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");
        password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
        assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
        try(var connection=DriverManager.getConnection(url,user,password)) {
            connection.createStatement().execute("create schema "+schema);
        }
        Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
            .locations("classpath:db/migration").load().migrate();
        var ds=new DriverManagerDataSource(url+"?currentSchema="+schema,user,password);
        jdbc=new JdbcTemplate(ds);
        store=new NotificationPostgres(new NamedParameterJdbcTemplate(ds));
        transaction=new TransactionTemplate(new DataSourceTransactionManager(ds));
    }
    @AfterEach void cleanup() throws Exception {
        if(url!=null && url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
          try(var connection=DriverManager.getConnection(url,user,password)) {
            connection.createStatement().execute("drop schema if exists "+schema+" cascade");
          }
    }
    private UUID account(String name) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into \"user\"(id,created_at,email,name,password) values(?,now(),?,?,?)",
            id,id+"@example.invalid",name,"synthetic");
        jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values(?,0)",id);
        return id;
    }
    private UUID movie() {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into movie(id,created_at,description,director,english_title,portuguese_title) values(?,now(),'','Test','Film','Filme')",id);
        return id;
    }
    @Test void committedNewCollectionEntryOnlyNotifiesActiveReadersAndNeverExposesRevokedAccess() {
        UUID owner=account("Owner"),actor=account("Actor"),reader=account("Reader"),outsider=account("Outsider"),
            inactive=account("Inactive"),denied=account("Denied"),ranking=UUID.randomUUID(),author=UUID.randomUUID(),entry=UUID.randomUUID(),film=movie();
        transaction.executeWithoutResult(status->{
            jdbc.update("insert into ranking(id,owner_user_id,visibility,admission,created_at,name) values(?,?,'PRIVATE','INVITATION',now(),'QA private')",ranking,owner);
            for(UUID account:List.of(owner,actor,reader,inactive,denied))
              jdbc.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values(?,?,?,now())",ranking,account,!account.equals(inactive));
            for(UUID account:List.of(actor,reader,inactive))
              jdbc.update("insert into ranking_membership_grant(ranking_id,user_id,capability) values(?,?,'READ')",ranking,account);
            jdbc.update("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values(?,?,?,?)",ranking,author,actor,UUID.randomUUID());
            jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,added_by_author_id,created_at) values(?,?,?,?,now())",ranking,entry,film,author);
        });
        UUID historicalMovie=movie();
        jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,added_by_author_id,created_at) select ?,?,id,?,created_at from movie where id=?",ranking,UUID.randomUUID(),author,historicalMovie);
        assertThat(store.unread(owner)).isEqualTo(1);
        assertThat(store.unread(reader)).isEqualTo(1);
        for(UUID account:List.of(actor,outsider,inactive,denied))assertThat(store.unread(account)).isZero();
        var notice=store.list(reader,null,20).items().getFirst();
        assertThat(notice.kind()).isEqualTo(NotificationView.Kind.COLLECTION_MOVIE_ADDED);
        assertThat(notice.scopeId()).isEqualTo(ranking);
        assertThat(notice.targetId()).isEqualTo(entry);
        assertThat(notice.collectionName()).isEqualTo("QA private");
        assertThat(store.markRead(outsider,notice.notificationId())).isFalse();
        assertThat(store.markRead(reader,notice.notificationId())).isTrue();
        assertThat(store.markRead(reader,notice.notificationId())).isTrue();
        assertThat(store.unread(reader)).isZero();
        jdbc.update("update ranking_movie_entry set updated_at=now() where ranking_id=? and entry_id=?",ranking,entry);
        assertThat(store.list(reader,null,20).items()).hasSize(1);
        jdbc.update("delete from ranking_membership_grant where ranking_id=? and user_id=? and capability='READ'",ranking,reader);
        assertThat(store.list(reader,null,20).items()).isEmpty();
        assertThat(store.markRead(reader,notice.notificationId())).isFalse();
        store.markAllRead(reader);
        assertThat(store.unread(owner)).isEqualTo(1);
        jdbc.update("update ranking_movie_entry set removed_at=now(),removal_token=? where ranking_id=? and entry_id=?",UUID.randomUUID(),ranking,entry);
        assertThat(store.unread(owner)).isZero();
    }
    @Test void socialNotificationsAreAccountScopedAndFriendRequestExpiresOnResolution() {
        UUID sender=account("Sender"),recipient=account("Recipient"),other=account("Other"),rec=UUID.randomUUID(),pair=UUID.randomUUID(),event=UUID.randomUUID();
        UUID low=sender.toString().compareTo(recipient.toString())<0?sender:recipient;
        UUID high=low.equals(sender)?recipient:sender;
        jdbc.update("insert into recommendation_message(id,sender_id,recipient_id,media_type,tmdb_id,title,message) values(?,?,?,'MOVIE',1,'Film','Private details')",rec,sender,recipient);
        transaction.executeWithoutResult(status->{
            jdbc.update("insert into friendship_pair(id,low_id,high_id,state,requested_by,requested_at,state_at) values(?,?,?,'PENDING',?,statement_timestamp(),statement_timestamp())",pair,low,high,sender);
            jdbc.update("insert into friendship_request_event(id,pair_id,requester_id,requested_at) select ?,id,requested_by,requested_at from friendship_pair where id=?",event,pair);
        });
        assertThat(store.unread(recipient)).isEqualTo(2);
        assertThat(store.unread(sender)).isZero();
        assertThat(store.unread(other)).isZero();
        var first=store.list(recipient,null,1);
        assertThat(first.nextCursor()).isNotNull();
        var next=store.list(recipient,first.nextCursor(),1);
        assertThat(next.items()).hasSize(1);
        assertThat(next.items().getFirst().notificationId()).isNotEqualTo(first.nextCursor());
        assertThat(store.list(other,first.nextCursor(),20).items()).isEmpty();
        store.markAllRead(recipient);
        assertThat(store.unread(recipient)).isZero();
        jdbc.update("update friendship_pair set state='ACCEPTED' where id=?",pair);
        assertThat(store.list(recipient,null,20).items()).extracting(NotificationView.Item::kind)
            .containsExactly(NotificationView.Kind.RECOMMENDATION_RECEIVED);
        transaction.executeWithoutResult(status->{
            jdbc.update("insert into recommendation_message(id,sender_id,recipient_id,media_type,tmdb_id,title) values(?,?,?,'MOVIE',2,'Rollback')",UUID.randomUUID(),sender,recipient);
            status.setRollbackOnly();
        });
        assertThat(store.list(recipient,null,20).items()).hasSize(1);
        jdbc.update("update account_notification set created_at=now()-interval '31 days' where account_id=?",recipient);
        assertThat(store.list(recipient,null,20).items()).isEmpty();
        assertThat(store.deleteExpired()).isEqualTo(2);
    }
}
