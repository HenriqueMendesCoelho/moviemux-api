package com.moviemux.miniprofile;

import com.moviemux.miniprofile.adapter.MiniProfilePostgres;
import com.moviemux.miniprofile.adapter.MiniProfileController;
import java.util.List;
import org.springframework.security.core.userdetails.User;
import com.fasterxml.jackson.databind.*;
import java.sql.DriverManager;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class MiniProfilePostgresIT {
  static void check(boolean condition,String message) {
    if (!condition) throw new AssertionError(message);
  }
  static UUID account(JdbcTemplate db,String name) {
    UUID id=UUID.randomUUID();
    db.update("insert into \"user\"(id,created_at,email,name,password) values(?, '2025-01-17T12:00:00Z',?,?,?)",
        id,id+"@example.invalid",name,"fixture");
    db.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values(?,0)",id);
    return id;
  }
  @Test void profileRespectsCurrentContextAndListsOnlyPublicWatchlists() throws Exception {
    String url = System.getenv("TEST_DATABASE_URL");
    String user = System.getenv().getOrDefault("TEST_DATABASE_USER", "moviemux_test");
    String password = System.getenv().getOrDefault("TEST_DATABASE_PASSWORD", "moviemux_test");
    check(url != null && url.matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*"), "disposable local database required");
    String schema = "mini_profile_" + UUID.randomUUID().toString().replace("-", "");
    try {
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema)
          .locations("classpath:db/migration").load().migrate();
      exercise(new DriverManagerDataSource(url+"?currentSchema="+schema,user,password));
    } finally {
      try (var connection = DriverManager.getConnection(url,user,password);
           var statement = connection.createStatement()) {
        statement.execute("drop schema if exists " + schema + " cascade");
      }
    }
  }

  private void exercise(DriverManagerDataSource ds) {
    var db=new JdbcTemplate(ds);
    var store=new MiniProfilePostgres(new NamedParameterJdbcTemplate(ds),()->false);
    var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    UUID viewer=account(db,"Dina"),author=account(db,"Caio"),stranger=account(db,"Other");
    UUID collection=UUID.randomUUID(),entry=UUID.randomUUID(),round=UUID.randomUUID(),identity=UUID.randomUUID();
    UUID reference=UUID.randomUUID(),film=UUID.randomUUID(),publicList=UUID.randomUUID(),privateList=UUID.randomUUID();
    tx.executeWithoutResult(status->{
      db.update("insert into ranking(id,owner_user_id,visibility,admission,created_at,name) values(?,?,'PRIVATE','INVITATION',now(),'QA private')",collection,viewer);
      db.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values(?,?,true,now())",collection,viewer);
      db.update("insert into ranking_membership(ranking_id,user_id,membership_id,active,created_at) values(?,?,?,true,now())",collection,author,reference);
      db.update("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values(?,?,?,?)",collection,identity,author,UUID.randomUUID());
      db.update("insert into movie(id,created_at,description,director,english_title,portuguese_title) values(?,now(),'','Test','Film','Filme')",film);
      db.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,added_by_author_id,created_at) values(?,?,?,?,now())",collection,entry,film,identity);
      db.update("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values(?,?,?,1,now(),false)",collection,entry,round);
      db.update("insert into ranking_movie_rating(ranking_id,round_id,author_id,score,created_at,comment) values(?,?,?,9,now(),'hidden-review')",collection,round,identity);
      db.update("insert into user_wishlist(id,user_id,name,created_at,shareable) values(?,?,'Public list',now(),true),(?,?,'Secret list',now(),false)",publicList,author,privateList,author);
    });
    var profile=store.movieReview(viewer,collection,entry,round,reference).orElseThrow();
    check(profile.displayName().equals("Caio") && profile.memberSince().equals("2025-01"),"identity and member month");
    check(profile.publicWatchlists().size()==1 && profile.publicWatchlists().getFirst().id().equals(publicList),"public only");
    var mapper=new ObjectMapper().setSerializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL).setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    var controller=new MiniProfileController(store);
    var principal=new User("fixture","fixture",List.of());
    var response=controller.get(collection,entry,round,reference,viewer,principal,false);
    check(response.getStatusCode().value()==200 && "no-store".equals(response.getHeaders().getCacheControl()),"private response");
    check(controller.get(collection,entry,round,reference,stranger,principal,false).getStatusCode().value()==404,"outsider HTTP contract");
    JsonNode wire=mapper.valueToTree(response.getBody());
    check(wire.has("avatar_url") && wire.path("avatar_url").isNull()
        && wire.path("progression_badge").path("highest_level_badge").isNull(),"explicit nullable wire fields");
    check(wire.size()==7&&!wire.has("score")&&!wire.has("comment")&&!wire.has("account_id")&&!wire.has("email"),"only projected properties");
    check(!wire.toString().contains("hidden-review")&&!wire.toString().contains("Secret list"),"no private contents");
    check(store.movieReview(stranger,collection,entry,round,reference).isEmpty(),"outsider rejected");
    check(store.movieReview(viewer,collection,entry,round,author).isEmpty(),"raw account ID rejected");
    check(store.movieReview(viewer,collection,entry,UUID.randomUUID(),reference).isEmpty(),"other round rejected");
    UUID followedList=UUID.randomUUID(), otherPublicList=UUID.randomUUID();
    db.update("insert into user_wishlist(id,user_id,name,created_at,shareable) values(?,?,'Viewer list',now(),true),(?,?,'Another public list',now(),true)",
        followedList,viewer,otherPublicList,author);
    db.update("insert into user_wishlist_follow(wishlist_id,follower_id,muted) values(?,?,false),(?,?,false),(?,?,true)",
        followedList,author,publicList,stranger,otherPublicList,stranger);
    var followerResponse=controller.watchlistFollower(followedList,author,viewer,principal,true);
    check(followerResponse.getStatusCode().value()==200, "list owner reads active follower profile");
    JsonNode counted=mapper.valueToTree(followerResponse.getBody());
    check(counted.size()==8 && counted.path("watchlist_follower_count").asLong()==1, "deduplicates across public lists including muted");
    check(store.watchlistFollower(stranger,followedList,author,true).isEmpty(), "not list owner");
    check(store.watchlistFollower(viewer,followedList,stranger,true).isEmpty(), "not a follower of this list");
    db.update("delete from user_wishlist_follow where wishlist_id=? and follower_id=?",followedList,author);
    check(store.watchlistFollower(viewer,followedList,author,true).isEmpty(), "unfollowing revokes profile");
    db.update("update user_wishlist set shareable=false where id in (?,?)",publicList,otherPublicList);
    check(store.movieReview(viewer,collection,entry,round,reference,true).orElseThrow().watchlistFollowerCount()==0,
        "private lists do not count");
    check(store.movieReview(viewer,collection,entry,round,reference).orElseThrow().publicWatchlists().isEmpty(),"revoking public list");
    UUID pair=UUID.randomUUID(), rec=UUID.randomUUID();
    UUID low=viewer.toString().compareTo(author.toString())<0 ? viewer : author;
    UUID high=low.equals(viewer) ? author : viewer;
    db.update("insert into friendship_pair(id,low_id,high_id,state,state_at,requested_by,requested_at) values(?,?,?,'ACCEPTED',now(),?,now())",pair,low,high,viewer);
    db.update("insert into recommendation_message(id,sender_id,recipient_id,media_type,tmdb_id,title) values(?,?,?,'MOVIE',1,'Fixture')",rec,author,viewer);
    check(store.friend(viewer,pair).orElseThrow().displayName().equals("Caio"),"friend scope");
    check(store.recommendation(viewer,rec).orElseThrow().displayName().equals("Caio"),"recommendation incoming scope");
    check(store.recommendation(author,rec).orElseThrow().displayName().equals("Dina"),"recommendation outgoing scope");
    check(store.friend(stranger,pair).isEmpty() && store.recommendation(stranger,rec).isEmpty(),"social outsider rejected");
    db.update("update friendship_pair set state='NONE',low_blocked=true,requested_by=null,requested_at=null where id=?",pair);
    check(store.friend(viewer,pair).isEmpty() && store.recommendation(viewer,rec).isEmpty(),"blocked identities rejected");
    check(store.movieReview(viewer,collection,entry,round,reference).isEmpty(),"blocked review identity rejected");
    db.update("update friendship_pair set low_blocked=false where id=?",pair);
    db.update("update user_statistics set consecutive_failed_login_attempts=10 where user_id=?",author);
    check(store.movieReview(viewer,collection,entry,round,reference).isEmpty(),"disabled account rejected");
  }
}
