package com.moviemux.wishlistfollow;

import com.moviemux.notifications.adapter.NotificationPostgres;
import com.moviemux.wishlist.adapter.repository.postgres.WishlistFollowPostgres;
import java.sql.DriverManager;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.assertThat;

/** Disposable loopback database only. Tests real migration and repository queries. */
class WishlistFollowIntegrationIT {
  private final String schema = "follow_test_" + UUID.randomUUID().toString().replace("-", "");
  private String url, user, password;
  private JdbcTemplate jdbc;
  private WishlistFollowPostgres store;
  private NotificationPostgres notifications;
  private TransactionTemplate tx;

  @BeforeEach void setup() throws Exception {
    url=System.getenv("TEST_DATABASE_URL");
    user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test");
    password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
    try (var c=DriverManager.getConnection(url,user,password)) {
      c.createStatement().execute("create schema "+schema);
    }
    Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
        .locations("classpath:db/migration").load().migrate();
    var ds=new DriverManagerDataSource(url+"?currentSchema="+schema,user,password);
    jdbc=new JdbcTemplate(ds);
    var named=new NamedParameterJdbcTemplate(ds);
    store=new WishlistFollowPostgres(named, ()->false);
    notifications=new NotificationPostgres(named);
    tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }

  @AfterEach void cleanup() throws Exception {
    if (url!=null && url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"))
      try (var c=DriverManager.getConnection(url,user,password)) {
        c.createStatement().execute("drop schema if exists "+schema+" cascade");
      }
  }

  private UUID account(String name) {
    UUID id=UUID.randomUUID();
    jdbc.update("insert into \"user\"(id,created_at,email,name,password) values(?,now(),?,?,?)",
        id,id+"@example.invalid",name,"fixture");
    jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values(?,0)",id);
    return id;
  }

  private UUID list(UUID owner, boolean shared, String name) {
    UUID id=UUID.randomUUID();
    jdbc.update("insert into user_wishlist(id,user_id,name,created_at,shareable) values(?,?,?,now(),?)",
        id,owner,name,shared);
    return id;
  }
  private void movie(long id) {
    jdbc.update("insert into movie_wishlist(tmdb_id,title,title_english,url_image) values(?,'Synthetic','Synthetic','')",id);
  }
  private void add(UUID list,long id) {
    jdbc.update("insert into movie_wishlist_user_wishlist(wishlist_id,movie_id,wishlist_order) values(?,?,1)",list,id);
  }
  private com.moviemux.wishlist.domain.model.FollowedWishlist.Status follow(UUID actor,UUID list,Boolean muted) {
    return tx.execute(s->store.follow(actor,list,muted));
  }
  private void unfollow(UUID actor,UUID list) {
    tx.executeWithoutResult(s->store.unfollow(actor,list));
  }

  @Test void explicitFollowOnlyWhenSharedAndNotOwner() {
    UUID owner=account("Owner"), viewer=account("Viewer"), other=account("Other");
    UUID shared=list(owner,true,"Shared"), privateList=list(owner,false,"Private");
    assertThat(store.status(viewer,privateList)).isNull();
    assertThat(follow(viewer,privateList,null)).isNull();
    assertThat(follow(owner,shared,null)).isNull();
    assertThat(follow(viewer,UUID.randomUUID(),null)).isNull();
    assertThat(store.status(viewer,shared).following()).isFalse();
    assertThat(follow(viewer,shared,true).muted()).isTrue();
    assertThat(follow(viewer,shared,null).muted()).isTrue();
    assertThat(store.list(viewer,null,20).items()).hasSize(1);
    assertThat(store.list(other,null,20).items()).isEmpty();
    assertThat(follow(viewer,shared,false).muted()).isFalse();
    unfollow(other,shared);
    assertThat(store.status(viewer,shared).following()).isTrue();
    unfollow(viewer,shared);
    assertThat(store.status(viewer,shared).following()).isFalse();
    assertThat(store.list(viewer,null,20).items()).isEmpty();
  }

  @Test void onlyFutureAdditionsNotifyEligibleFollowersAndRevocationCleansHistory() {
    UUID owner=account("Owner"), reader=account("Reader"), muted=account("Muted"), stranger=account("Stranger");
    UUID shared=list(owner,true,"Shared");
    movie(101); movie(102); movie(103); movie(104);
    add(shared,101);
    follow(reader,shared,null); follow(muted,shared,true);
    assertThat(notifications.unread(reader)).isZero();
    add(shared,102);
    assertThat(notifications.unread(reader)).isEqualTo(1);
    assertThat(notifications.unread(muted)).isZero();
    assertThat(notifications.unread(owner)).isEqualTo(2);
    assertThat(notifications.unread(stranger)).isZero();
    var item=notifications.list(reader,null,1).items().getFirst();
    assertThat(item.kind().name()).isEqualTo("WATCHLIST_MOVIE_ADDED");
    assertThat(item.watchlistOwnerName()).isEqualTo("Owner");
    jdbc.update("update \"user\" set name=? where id=?","Renamed owner",owner);
    assertThat(notifications.list(reader,null,1).items().getFirst().watchlistOwnerName())
        .isEqualTo("Renamed owner");
    assertThat(item.scopeId()).isEqualTo(shared);
    assertThat(item.targetId()).isEqualTo(shared);
    jdbc.update("update movie_wishlist_user_wishlist set wishlist_order=3 where wishlist_id=? and movie_id=102",shared);
    assertThat(notifications.unread(reader)).isEqualTo(1);
    tx.executeWithoutResult(s->{ add(shared,103); s.setRollbackOnly(); });
    assertThat(notifications.unread(reader)).isEqualTo(1);
    jdbc.update("delete from movie_wishlist_user_wishlist where wishlist_id=? and movie_id=102",shared);
    assertThat(notifications.unread(reader)).isZero();
    add(shared,102);
    assertThat(notifications.unread(reader)).isEqualTo(1);
    follow(reader,shared,true); add(shared,104);
    assertThat(notifications.unread(reader)).isEqualTo(1);
    jdbc.update("update user_wishlist set shareable=false where id=?",shared);
    assertThat(notifications.unread(reader)).isZero();
    assertThat(store.list(reader,null,20).items()).isEmpty();
    assertThat(store.status(reader,shared)).isNull();
    jdbc.update("update user_wishlist set shareable=true where id=?",shared);
    assertThat(store.status(reader,shared).following()).isFalse();
    assertThat(notifications.unread(reader)).isZero();
  }

  @Test void followNoticesAndDirectoryAreOwnerScopedAndIdempotent() {
    UUID owner=account("Owner"), first=account("First"), second=account("Second"), other=account("Other");
    UUID shared=list(owner,true,"Shared");
    assertThat(store.followers(owner,shared,null,20).items()).isEmpty();
    assertThat(store.followers(other,shared,null,20)).isNull();
    follow(first,shared,null);
    follow(first,shared,true);
    follow(second,shared,null);
    assertThat(notifications.unread(owner)).isEqualTo(2);
    assertThat(notifications.unread(other)).isZero();
    var notices=notifications.list(owner,null,20).items();
    assertThat(notices).allSatisfy(n->{
      assertThat(n.kind().name()).isEqualTo("WATCHLIST_FOLLOWED");
      assertThat(n.watchlistOwnerName()).isNull();
      assertThat(n.targetId()).isEqualTo(shared);
      assertThat(n.scopeId()).isEqualTo(shared);
    });
    assertThat(notices).extracting(n->n.title()).containsExactlyInAnyOrder("First","Second");
    var page=store.followers(owner,shared,null,1);
    assertThat(page.items()).hasSize(1);
    assertThat(page.nextCursor()).isNotNull();
    assertThat(store.followers(owner,shared,page.nextCursor(),1).items()).hasSize(1);
    assertThat(store.followers(other,shared,page.nextCursor(),1)).isNull();
    unfollow(first,shared);
    assertThat(notifications.unread(owner)).isEqualTo(1);
    assertThat(store.followers(owner,shared,null,20).items()).hasSize(1);
    tx.executeWithoutResult(s->{ store.follow(first,shared,null); s.setRollbackOnly(); });
    assertThat(notifications.unread(owner)).isEqualTo(1);
    jdbc.update("update user_wishlist set shareable=false where id=?",shared);
    assertThat(notifications.unread(owner)).isZero();
    assertThat(store.followers(owner,shared,null,20).items()).isEmpty();
  }

  @Test void cursorAndDeletionAreAccountScoped() {
    UUID owner=account("Owner"), viewer=account("Viewer"), other=account("Other");
    UUID first=list(owner,true,"First"), second=list(owner,true,"Second");
    follow(viewer,first,null); follow(viewer,second,null);
    var page=store.list(viewer,null,1);
    assertThat(page.items()).hasSize(1);
    assertThat(page.nextCursor()).isNotNull();
    assertThat(store.list(viewer,page.nextCursor(),1).items()).hasSize(1);
    assertThat(store.list(other,page.nextCursor(),1).items()).isEmpty();
    jdbc.update("delete from user_wishlist where id=?",first);
    assertThat(store.list(viewer,null,20).items()).hasSize(1);
    assertThat(store.status(viewer,first)).isNull();
  }
}
