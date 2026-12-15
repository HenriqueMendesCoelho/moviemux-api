package com.moviemux.rankingaccess;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.rankingcontent.adapter.repository.postgres.CollectionLibraryPostgresAdapter;
import com.moviemux.rankingcontent.adapter.repository.postgres.CollectionRoundReviewsPostgresAdapter;
import com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionRoundReviewsUseCaseImpl;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionLibraryUseCaseImpl;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import java.util.List;
import com.moviemux.ranking.domain.model.RankingActor;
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

class CollectionLibraryPersistenceIT {
  @Test void librarySearchSortDetailAndScoresAreCollectionScoped() throws Exception {
    String url=System.getenv("TEST_DATABASE_URL");
    assertThat(url).matches("jdbc:postgresql://(localhost|127\\.0\\.0\\.1):[0-9]+/[a-zA-Z0-9_]*test[a-zA-Z0-9_]*");
    String user=System.getenv().getOrDefault("TEST_DATABASE_USER","moviemux_test"),
      password=System.getenv().getOrDefault("TEST_DATABASE_PASSWORD","moviemux_test"),
      schema="library_test_"+UUID.randomUUID().toString().replace("-","");
    try(var c=DriverManager.getConnection(url,user,password)){c.createStatement().execute("create schema "+schema);}
    try {
      Flyway.configure().dataSource(url,user,password).schemas(schema).defaultSchema(schema).createSchemas(false).load().migrate();
      var ds=new DriverManagerDataSource(url,user,password){
        @Override public Connection getConnection() throws SQLException {var c=super.getConnection();c.setSchema(schema);return c;}
      };
      var jdbc=new JdbcTemplate(ds);
      var tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
      var service=new ReadCollectionLibraryUseCaseImpl(new CollectionLibraryPostgresAdapter(new NamedParameterJdbcTemplate(ds),()->true));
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
      UUID filmA=UUID.randomUUID(),filmB=UUID.randomUUID(),entryA=UUID.randomUUID(),entryB=UUID.randomUUID();
      UUID outsiderEntry=UUID.randomUUID(),author=UUID.randomUUID();
      jdbc.update("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values (?,?,?,?)",ranking,author,owner,UUID.randomUUID());
      jdbc.update("insert into movie(id,created_at,description,director,english_title,portuguese_title,release_date,runtime) values (?,now(),'Synopsis A','Director A','Alpha','Alfa','2020-01-01',98),(?,now(),'Synopsis B','Director B','Beta','Beta','2025-01-01',130)",filmA,filmB);
      jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at) values (?,?,?,now()-interval '1 day'),(?,?,?,now()),(?,?,?,now())",ranking,entryA,filmA,ranking,entryB,filmB,other,outsiderEntry,filmA);
      UUID revealed=UUID.randomUUID(),hidden=UUID.randomUUID(),hiddenB=UUID.randomUUID();
      jdbc.update("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values (?,?,?,1,now(),true),(?,?,?,2,now(),false),(?,?,?,1,now(),false)",ranking,entryA,revealed,ranking,entryA,hidden,ranking,entryB,hiddenB);
      jdbc.update("insert into ranking_movie_rating(ranking_id,round_id,author_id,score,created_at) values (?,?,?,2,now()),(?,?,?,10,now()),(?,?,?,9,now())",ranking,revealed,author,ranking,hidden,author,ranking,hiddenB,author);
      Long genre=jdbc.queryForObject("insert into movie_genre(name,tmdb_id) values ('Synthetic Genre',100) returning id",Long.class);
      jdbc.update("insert into movies_genres(movie_id,genre_id) values (?,?)",filmA,genre);
      var actor=new RankingActor(owner,true);
      jdbc.update("update ranking_movie_entry set added_by_author_id=? where ranking_id=? and entry_id=?",author,ranking,entryA);
      jdbc.update("update movie set url_image='/poster-a.jpg',description_en='English synopsis' where id=?",filmA);
      var statistics = new com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionStatisticsUseCaseImpl(
          new com.moviemux.rankingcontent.adapter.repository.postgres.CollectionStatisticsPostgresAdapter(new NamedParameterJdbcTemplate(ds)),java.time.Clock.systemUTC());
      var stats = tx.execute(st->statistics.execute(actor,ranking));
      assertThat(stats.totalMovies()).isEqualTo(2);
      assertThat(stats.totalRuntime()).isEqualTo(228);
      assertThat(stats.averageRuntime()).isEqualByComparingTo("114.00");
      assertThat(stats.averageRating()).isEqualByComparingTo("2.00");
      assertThat(stats.ratingCount()).isEqualTo(1);
      assertThat(stats.moviesByGenre()).hasSize(1);
      assertThat(stats.moviesByGenre().getFirst().count()).isEqualTo(1);
      assertThat(stats.moviesByMonth()).hasSize(6);
      assertThat(stats.moviesByMonth().stream().mapToLong(x->x.count()).sum()).isEqualTo(2);
      assertThat(stats.personal().ratingCount()).isEqualTo(3);
      assertThat(stats.personal().averageRating()).isEqualByComparingTo("7.00");
      assertThat(stats.personal().ratedMovies()).isEqualTo(2);
      assertThat(stats.personal().totalRuntime()).isEqualTo(228);
      assertThat(stats.personal().moviesAdded()).isEqualTo(1);
      assertThatThrownBy(()->tx.execute(st->statistics.execute(new RankingActor(outsider,true),ranking))).isInstanceOf(RankingEntriesDeniedException.class);
      var directory = new com.moviemux.ranking.adapter.repository.postgres.ListRankingSummariesPostgresAdapter(new NamedParameterJdbcTemplate(ds));
      var directoryEntry=directory.find(owner,null,10).stream().filter(item->item.rankingId().equals(ranking)).findFirst().orElseThrow();
      assertThat(directoryEntry.owned()).isTrue();
      assertThat(directoryEntry.archived()).isFalse();
      assertThat(directoryEntry.movieCount()).isEqualTo(2);
      assertThat(directoryEntry.memberCount()).isEqualTo(2);
      assertThat(directoryEntry.coverImages()).containsExactly("/poster-a.jpg");
      assertThat(directoryEntry.lastActivityAt()).isNotNull();
      assertThat(directoryEntry.createdAt()).isNotNull();
      var picker=new com.moviemux.rankingcontent.adapter.repository.postgres.SearchCatalogMoviesPostgresAdapter(new NamedParameterJdbcTemplate(ds));
      var matching=picker.find(ranking,owner,"Alfa","pt-BR",0,10).getFirst();
      assertThat(matching.entryId()).isEqualTo(entryA);
      assertThat(matching.posterPath()).isEqualTo("/poster-a.jpg");
      assertThat(matching.alreadyAdded()).isTrue();
      var otherMatching=picker.find(other,owner,"Alfa","pt-BR",0,10).getFirst();
      assertThat(otherMatching.entryId()).isEqualTo(outsiderEntry);
      var integration=new com.moviemux.ranking.adapter.repository.postgres.CollectionIntegrationPostgresAdapter(jdbc,"",true);
      var unconfigured=tx.execute(st->integration.diagnostics(ranking,owner));
      assertThat(unconfigured.configured()).isFalse();
      assertThat(unconfigured.pendingCount()).isZero();
      UUID revision=UUID.randomUUID();
      jdbc.update("insert into collection_integration(ranking_id,provider,revision,encrypted_secret) values (?,'DISCORD',?,decode(repeat('ab',32),'hex'))",ranking,revision);
      jdbc.update("insert into collection_integration_refresh(ranking_id,provider,revision,round_id) values (?,'DISCORD',?,?),(?,'DISCORD',?,?)",ranking,revision,revealed,ranking,revision,hidden);
      var configured=tx.execute(st->integration.diagnostics(ranking,owner));
      assertThat(configured.configured()).isTrue();
      // A configured integration without a valid key (and before ACTIVE cutover) cannot dispatch.
      assertThat(configured.dispatchEnabled()).isFalse();
      assertThat(configured.pendingCount()).isEqualTo(1);
      assertThatThrownBy(()->tx.execute(st->integration.diagnostics(ranking,outsider))).isInstanceOf(com.moviemux.ranking.domain.exception.RankingAccessDeniedException.class);
      jdbc.update("delete from collection_integration where ranking_id=?",ranking);
      assertThat(directory.find(outsider,null,10)).isEmpty();
      var otherStats=tx.execute(st->statistics.execute(actor,other));
      assertThat(otherStats.totalMovies()).isEqualTo(1);
      assertThat(otherStats.averageRating()).isNull();
      assertThat(otherStats.ratingCount()).isZero();
      assertThat(otherStats.personal().ratedMovies()).isZero();
      assertThat(otherStats.personal().averageRuntime()).isNull();
      var page=tx.execute(s->service.browse(actor,ranking,new Query("",List.of(),Order.RATING_DESC,1,30,true)));
      assertThat(page.total()).isEqualTo(2);
      assertThat(page.items()).extracting(Card::entryId).containsExactly(entryA,entryB);
      assertThat(page.items().getFirst().ratingTotal()).isEqualTo("2");
      assertThat(page.items().getFirst().ratingVotes()).isEqualTo("1");
      assertThat(page.items().getFirst().partial()).isTrue();
      assertThat(page.items().getLast().ratingVotes()).isEqualTo("0");
      assertThat(page.genres()).hasSize(1);
      var filtered=tx.execute(s->service.browse(actor,ranking,new Query("alpha",List.of(genre),Order.ADDED_DESC,1,30,false)));
      assertThat(filtered.items()).extracting(Card::entryId).containsExactly(entryA);
      jdbc.update("insert into progression_account(account_id,xp_units) values (?,16200)",owner);
      jdbc.update("insert into progression_legacy_badge(account_id,granted,updated_at,updated_by) values (?,true,now(),?)",owner,owner);
      UUID photo=UUID.randomUUID();
      jdbc.update("insert into profile_avatar_object(version,owner_id,staged_at,active,next_attempt_at) values (?,?,now(),true,now())",photo,owner);
      jdbc.update("insert into user_profile_avatar(account_id,version,updated_at) values (?,?,now())",owner,photo);
      var reviews=new ReadCollectionRoundReviewsUseCaseImpl(new CollectionRoundReviewsPostgresAdapter(new NamedParameterJdbcTemplate(ds),()->true));
      var disclosed=reviews.read(actor,ranking,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC);
      assertThat(disclosed.revealed()).isTrue();
      assertThat(disclosed.items()).hasSize(1);
      assertThat(disclosed.items().getFirst().score()).isEqualTo(2);
      assertThat(disclosed.items().getFirst().own()).isTrue();
      assertThat(disclosed.items().getFirst().avatarUrl()).isEqualTo("/avatars/"+photo);
      var off=new CollectionRoundReviewsPostgresAdapter(new NamedParameterJdbcTemplate(ds),()->false);
      assertThat(off.find(ranking,owner,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).orElseThrow().items().getFirst().avatarUrl()).isNull();
      assertThat(disclosed.items().getFirst().progressionBadge()).isEqualTo(new com.moviemux.progression.domain.model.DisplayProgressionBadge(10,true));
      assertThat(disclosed.items().getFirst().publicCode()).isNotEqualTo(owner).isNotEqualTo(author);
      assertThat(reviews.read(actor,ranking,entryA,hidden,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).items()).isEmpty();
      assertThat(reviews.own(actor,ranking,entryA,hidden).present()).isTrue();
      assertThat(reviews.own(actor,ranking,entryA,hidden).score()).isEqualTo(10);
      jdbc.update("insert into ranking_membership_grant(ranking_id,user_id,capability) values (?,?, 'READ')",ranking,outsider);
      var peerActor=new RankingActor(outsider,true);
      var friends=new com.moviemux.friendship.adapter.repository.postgres.FriendshipPostgres(new NamedParameterJdbcTemplate(ds),false,()->true);
      assertThat(friends.candidates(outsider,null,10).items()).singleElement().satisfies(candidate->{
        assertThat(candidate.identity().avatarUrl()).isEqualTo("/avatars/"+photo);
        assertThat(candidate.identity().displayName()).isEqualTo("Synthetic");
      });
      assertThat(reviews.read(peerActor,ranking,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).items().getFirst().avatarUrl()).isEqualTo("/avatars/"+photo);
      jdbc.update("insert into friendship_pair(id,low_id,high_id,state,state_at,low_blocked) values (?,least(?::uuid,?::uuid),greatest(?::uuid,?::uuid),'NONE',now(),true)",UUID.randomUUID(),owner,outsider,owner,outsider);
      assertThat(reviews.read(peerActor,ranking,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).items().getFirst().avatarUrl()).isNull();
      assertThat(tx.execute(st->service.detail(peerActor,ranking,entryA)).addedByAvatarUrl()).isNull();
      assertThat(friends.candidates(outsider,null,10).items()).isEmpty();
      UUID blocker=owner.toString().compareTo(outsider.toString())<0?owner:outsider;
      assertThat(friends.list(blocker,com.moviemux.friendship.domain.FriendshipView.View.BLOCKED,null,10).items())
          .singleElement().satisfies(friend->assertThat(friend.identity().avatarUrl()).isNull());
      jdbc.update("delete from friendship_pair where low_id=least(?::uuid,?::uuid) and high_id=greatest(?::uuid,?::uuid)",owner,outsider,owner,outsider);
      jdbc.update("update user_statistics set consecutive_failed_login_attempts=10 where user_id=?",owner);
      assertThat(reviews.read(peerActor,ranking,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).items().getFirst().avatarUrl()).isNull();
      jdbc.update("update user_statistics set consecutive_failed_login_attempts=0 where user_id=?",owner);
      jdbc.update("update \"user\" set name='redacted@example.invalid' where id=?",owner);
      assertThat(reviews.read(peerActor,ranking,entryA,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).items().getFirst().avatarUrl()).isNull();
      jdbc.update("update \"user\" set name='Synthetic' where id=?",owner);
      var absent=reviews.own(peerActor,ranking,entryA,hidden);
      assertThat(absent.present()).isFalse();assertThat(absent.score()).isNull();
      jdbc.update("delete from ranking_membership_grant where ranking_id=? and user_id=?",ranking,outsider);
      assertThat(reviews.read(actor,ranking,entryA,hidden,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).total()).isZero();
      assertThatThrownBy(()->reviews.read(actor,other,outsiderEntry,revealed,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC)).isInstanceOf(RankingEntriesDeniedException.class);
      var detail=tx.execute(s->service.detail(actor,ranking,entryA));
      assertThat(detail.description()).isEqualTo("Synopsis A");
      assertThat(detail.descriptionEn()).isEqualTo("English synopsis");
      var localized=com.moviemux.rankingcontent.adapter.controller.dto.CollectionLibraryHttpDto.detail(detail);
      assertThat(localized.descriptionPtBr()).isEqualTo("Synopsis A");
      assertThat(localized.descriptionEn()).isEqualTo("English synopsis");
      assertThat(detail.addedByDisplayName()).isEqualTo("Synthetic");
      assertThat(detail.addedByPublicCode()).isNotEqualTo(owner).isNotEqualTo(author);
      assertThat(detail.addedByDeleted()).isFalse();
      assertThat(detail.addedByAvatarUrl()).isEqualTo("/avatars/"+photo);
      assertThat(detail.addedByProgressionBadge()).isEqualTo(new com.moviemux.progression.domain.model.DisplayProgressionBadge(10,true));
      assertThat(detail.latestRound().roundId()).isEqualTo(hidden);
      assertThat(detail.latestRound().number()).isEqualTo(2);
      assertThat(detail.repeatRoundsEnabled()).isFalse();
      var latestPage=tx.execute(s->service.rounds(actor,ranking,entryA,null,1));
      assertThat(latestPage.items().getFirst().roundId()).isEqualTo(hidden);
      assertThat(latestPage.nextCursor()).isEqualTo(2L);
      assertThat(tx.execute(s->service.rounds(actor,ranking,entryA,2L,1)).items().getFirst().roundId()).isEqualTo(revealed);
      assertThat(detail.genres()).hasSize(1);
      var writer = new com.moviemux.rankingcontent.adapter.repository.postgres.WriteOwnRoundRatingPostgresAdapter(
          new NamedParameterJdbcTemplate(ds),new com.moviemux.ranking.adapter.repository.postgres.RankingAuthorIdentityPostgresAdapter(new NamedParameterJdbcTemplate(ds))::getOrCreate,
          new com.moviemux.progression.adapter.repository.postgres.AccountProgressionPostgresAdapter(new NamedParameterJdbcTemplate(ds), new com.moviemux.progression.domain.model.NavigationXpPolicy(100,java.math.BigDecimal.ONE), now -> 1),
          org.mockito.Mockito.mock(com.moviemux.rankingcontent.adapter.realtime.CollectionRealtimeInvalidations.class));
      var serviceWriter=new com.moviemux.rankingcontent.domain.usecase.impl.WriteOwnRoundRatingUseCaseImpl(writer);
      var removed=tx.execute(st->serviceWriter.remove(actor,ranking,revealed));
      assertThat(removed.recoverableUntil()).isAfter(java.time.OffsetDateTime.now());
      assertThat(tx.execute(st->serviceWriter.remove(actor,ranking,revealed)).recoverableUntil()).isEqualTo(removed.recoverableUntil());
      assertThat(reviews.own(actor,ranking,entryA,revealed).present()).isFalse();
      assertThat(reviews.own(actor,ranking,entryA,revealed).recoverableUntil()).isEqualTo(removed.recoverableUntil());
      assertThat(tx.execute(st->statistics.execute(actor,ranking)).ratingCount()).isZero();
      jdbc.update("insert into ranking_membership_grant(ranking_id,user_id,capability) values (?,?,'READ'),(?,?,'RATE_OWN')",ranking,outsider,ranking,outsider);
      jdbc.update("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values (?,?,?,?)",ranking,UUID.randomUUID(),outsider,UUID.randomUUID());
      assertThat(reviews.own(new RankingActor(outsider,true),ranking,entryA,revealed).recoverableUntil()).isNull();
      assertThatThrownBy(()->tx.execute(st->serviceWriter.restore(new RankingActor(outsider,true),ranking,revealed))).isInstanceOf(RankingEntriesDeniedException.class);
      jdbc.update("delete from ranking_membership_grant where ranking_id=? and user_id=?",ranking,outsider);
      assertThat(tx.execute(st->serviceWriter.restore(actor,ranking,revealed)).score()).isEqualTo(2);
      assertThat(reviews.own(actor,ranking,entryA,revealed).present()).isTrue();
      assertThat(tx.execute(st->statistics.execute(actor,ranking)).ratingCount()).isEqualTo(1);
      tx.execute(st->serviceWriter.remove(actor,ranking,hidden));
      assertThat(reviews.read(actor,ranking,entryA,hidden,1,10,com.moviemux.rankingcontent.domain.model.CollectionRoundReviews.Order.NAME_ASC).total()).isZero();
      jdbc.update("update ranking_movie_rating_recovery set removed_at=clock_timestamp()-interval '25 hours' where ranking_id=? and round_id=?",ranking,hidden);
      assertThat(reviews.own(actor,ranking,entryA,hidden).recoverableUntil()).isNull();
      assertThatThrownBy(()->tx.execute(st->serviceWriter.restore(actor,ranking,hidden))).isInstanceOf(RankingEntriesDeniedException.class);
      new com.moviemux.rankingcontent.application.spring.OwnRatingRecoveryCleanupJob(jdbc).cleanup();
      assertThat(jdbc.queryForObject("select count(*) from ranking_movie_rating_recovery where ranking_id=? and round_id=?",Long.class,ranking,hidden)).isZero();
      jdbc.update("insert into user_roles(user_id,roles) values (?,1)",owner);
      UUID peerPhoto=UUID.randomUUID();
      jdbc.update("insert into profile_avatar_object(version,owner_id,staged_at,active,next_attempt_at) values (?,?,now(),true,now())",peerPhoto,outsider);
      jdbc.update("insert into user_profile_avatar(account_id,version,updated_at) values (?,?,now())",outsider,peerPhoto);
      var avatarProjection=new com.moviemux.user.adapter.repository.postgres.UserAvatarProjection(new NamedParameterJdbcTemplate(ds),()->true);
      var adminPrincipal=org.springframework.security.core.userdetails.User.withUsername(owner+"@example.invalid").password("synthetic").roles("ADM").build();
      var authentication=org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(adminPrincipal,"synthetic",adminPrincipal.getAuthorities());
      try{
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(authentication);
        assertThat(avatarProjection.read(List.of(owner,outsider),false)).containsExactlyEntriesOf(java.util.Map.of(owner,"/avatars/"+photo));
        assertThat(avatarProjection.read(List.of(owner,outsider),true)).containsExactlyInAnyOrderEntriesOf(java.util.Map.of(owner,"/avatars/"+photo,outsider,"/avatars/"+peerPhoto));
        jdbc.update("delete from user_roles where user_id=? and roles=1",owner);
        assertThat(avatarProjection.read(List.of(owner,outsider),true)).containsExactlyEntriesOf(java.util.Map.of(owner,"/avatars/"+photo));
        jdbc.update("insert into user_roles(user_id,roles) values (?,1)",owner);
      }finally{
        org.springframework.security.core.context.SecurityContextHolder.clearContext();
      }
      assertThat(avatarProjection.read(List.of(owner,outsider),true)).isEmpty();
      var metadata=new com.moviemux.movie.domain.usecase.impl.ManageCanonicalMovieMetadataImpl(
          new com.moviemux.movie.adapter.repository.postgres.CanonicalMovieMetadataPostgresAdapter(new NamedParameterJdbcTemplate(ds)));
      var globalAdmin=new com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin(owner,true);
      var falseAdmin=new com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin(outsider,true);
      assertThatThrownBy(()->tx.execute(st->metadata.find(falseAdmin,filmA))).isInstanceOf(com.moviemux.movie.domain.exception.ManualCatalogForbiddenException.class);
      var prior=tx.execute(st->metadata.find(globalAdmin,filmA));
      assertThat(prior.englishTitle()).isEqualTo("Alpha");
      var edit=new com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit("Alfa revisado","Revised Alpha",null,"Director A",
          "/poster-a.jpg",null,null,"New Synopsis",java.time.LocalDate.of(2020,1,1),null,null,98,List.of(genre));
      var updated=tx.execute(st->metadata.update(globalAdmin,filmA,edit));
      assertThat(updated.englishTitle()).isEqualTo("Revised Alpha");
      jdbc.update("update ranking_movie_rating set score=null where ranking_id=? and round_id=?",ranking,hiddenB);
      tx.execute(st->serviceWriter.remove(actor,ranking,hiddenB));
      assertThat(tx.execute(st->serviceWriter.restore(actor,ranking,hiddenB)).score()).isNull();
      assertThat(reviews.own(actor,ranking,entryB,hiddenB).present()).isTrue();
      tx.execute(st->serviceWriter.remove(actor,ranking,hiddenB));
      assertThat(tx.execute(st->serviceWriter.create(actor,ranking,hiddenB,0)).score()).isZero();
      assertThat(reviews.own(actor,ranking,entryB,hiddenB).recoverableUntil()).isNull();
      assertThatThrownBy(()->tx.execute(st->serviceWriter.restore(actor,ranking,hiddenB))).isInstanceOf(RankingEntriesDeniedException.class);
      assertThat(tx.execute(st->service.detail(actor,ranking,entryA)).film().englishTitle()).isEqualTo("Revised Alpha");
      assertThat(tx.execute(st->service.detail(actor,other,outsiderEntry)).film().englishTitle()).isEqualTo("Revised Alpha");
      assertThat(tx.execute(st->statistics.execute(actor,ranking)).ratingCount()).isEqualTo(1);

      assertThatThrownBy(()->tx.execute(s->service.detail(actor,ranking,outsiderEntry))).isInstanceOf(RankingEntriesDeniedException.class);
      assertThatThrownBy(()->tx.execute(s->service.browse(new RankingActor(outsider,true,true),ranking,new Query("",List.of(),Order.TITLE_ASC,1,30,true)))).isInstanceOf(RankingEntriesDeniedException.class);
    } finally {
      try(var c=DriverManager.getConnection(url,user,password)){c.createStatement().execute("drop schema "+schema+" cascade");}
    }
  }
}
