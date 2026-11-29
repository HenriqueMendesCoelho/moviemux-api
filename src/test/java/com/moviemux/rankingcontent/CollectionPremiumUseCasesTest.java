package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.rankingcontent.domain.exception.InvalidRankingEntriesPageException;
import com.moviemux.rankingcontent.domain.exception.RankingEntriesDeniedException;
import com.moviemux.rankingcontent.domain.model.CatalogMovieSearchPage;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import com.moviemux.rankingcontent.domain.model.CollectionStatistics;
import com.moviemux.rankingcontent.domain.model.OwnRatingRecovery;
import com.moviemux.rankingcontent.domain.port.CollectionLibrary;
import com.moviemux.rankingcontent.domain.port.ReadCollectionRoundReviews;
import com.moviemux.rankingcontent.domain.port.ReadCollectionStatistics;
import com.moviemux.rankingcontent.domain.port.WriteOwnRoundRating;
import com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionLibraryUseCaseImpl;
import com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionRoundReviewsUseCaseImpl;
import com.moviemux.rankingcontent.domain.usecase.impl.ReadCollectionStatisticsUseCaseImpl;
import com.moviemux.rankingcontent.domain.usecase.impl.WriteOwnRoundRatingUseCaseImpl;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CollectionPremiumUseCasesTest {
  private static final UUID ACCOUNT=UUID.randomUUID(), COLLECTION=UUID.randomUUID(), ENTRY=UUID.randomUUID(),
      MOVIE=UUID.randomUUID(), ROUND=UUID.randomUUID(), PUBLIC_CODE=UUID.randomUUID();
  private static final RankingActor ACTOR=new RankingActor(ACCOUNT,true);
  private static final OffsetDateTime NOW=OffsetDateTime.parse("2026-11-29T21:00:00Z");

  @Test void contextualLibraryUsesExactScopeAndKeepsProjectionCollectionsImmutable() {
    var port=mock(CollectionLibrary.class);
    var service=new ReadCollectionLibraryUseCaseImpl(port);
    var suppliedGenres=new ArrayList<>(List.of(1L,2L));
    var query=new Query("cinema",suppliedGenres,Order.RATING_DESC,2,30,true);
    suppliedGenres.clear();
    var movie=new Card(ENTRY,MOVIE,null,"Original","English","Português","/poster.jpg",
        LocalDate.of(2020,1,1),90,NOW,"0","1",true,2);
    var genre=new Genre(1,"Drama",18L);
    var films=new ArrayList<>(List.of(movie));
    var genres=new ArrayList<>(List.of(genre));
    var result=new Page(films,45,genres);
    films.clear();genres.clear();
    when(port.browse(COLLECTION,ACCOUNT,query)).thenReturn(Optional.of(result));
    assertThat(query.genres()).containsExactly(1L,2L);
    assertThat(service.browse(ACTOR,COLLECTION,query).total()).isEqualTo(45);
    assertThat(result.items()).containsExactly(movie);
    assertThat(result.items().getFirst().ratingVotes()).isEqualTo("1");
    assertThat(result.items().getFirst().ratingTotal()).isEqualTo("0");
    assertThat(result.genres()).containsExactly(genre);
    assertThatThrownBy(()->result.items().clear()).isInstanceOf(UnsupportedOperationException.class);
    verify(port).browse(COLLECTION,ACCOUNT,query);

    var latest=new RoundPreview(ROUND,2,"Again",NOW,null,false);
    var detail=new Detail(movie,"Synopsis","Director",null,null,null,List.of(genre),true,latest,"Member",PUBLIC_CODE,false);
    var roundPage=new RoundPage(List.of(latest),2L);
    when(port.detail(COLLECTION,ACCOUNT,ENTRY)).thenReturn(Optional.of(detail));
    when(port.rounds(COLLECTION,ACCOUNT,ENTRY,null,1)).thenReturn(Optional.of(roundPage));
    assertThat(service.detail(ACTOR,COLLECTION,ENTRY).addedByPublicCode()).isEqualTo(PUBLIC_CODE);
    assertThat(service.rounds(ACTOR,COLLECTION,ENTRY,null,1).items().getFirst().revealed()).isFalse();
    assertThat(service.rounds(ACTOR,COLLECTION,ENTRY,null,1).nextCursor()).isEqualTo(2L);
  }

  @Test void invalidLibraryBoundsAndUnavailableScopesNeverBecomeUnscopedReads() {
    var port=mock(CollectionLibrary.class);
    var service=new ReadCollectionLibraryUseCaseImpl(port);
    var invalid=new Query("",List.of(1L,1L),Order.TITLE_ASC,1,30,true);
    assertThatThrownBy(()->service.browse(ACTOR,COLLECTION,invalid)).isInstanceOf(InvalidRankingEntriesPageException.class);
    assertThatThrownBy(()->service.rounds(ACTOR,COLLECTION,ENTRY,0L,1)).isInstanceOf(InvalidRankingEntriesPageException.class);
    assertThatThrownBy(()->service.detail(new RankingActor(ACCOUNT,false),COLLECTION,ENTRY)).isInstanceOf(RankingEntriesDeniedException.class);
    verifyNoInteractions(port);
    when(port.detail(COLLECTION,ACCOUNT,ENTRY)).thenReturn(Optional.empty());
    assertThatThrownBy(()->service.detail(ACTOR,COLLECTION,ENTRY)).isInstanceOf(RankingEntriesDeniedException.class);
  }

  @Test void statisticsKeepZeroDistinctFromMissingAndOnlyRequestActorScopedUtcMonth() {
    var port=mock(ReadCollectionStatistics.class);
    var clock=Clock.fixed(Instant.parse("2026-12-01T01:00:00Z"),ZoneOffset.ofHours(-3));
    var service=new ReadCollectionStatisticsUseCaseImpl(port,clock);
    var personal=new CollectionStatistics.Personal(1,BigDecimal.ZERO,null,0,0,1);
    var stats=new CollectionStatistics(2,0,null,null,0,
        List.of(new CollectionStatistics.GenreCount(1,"Drama",18L,2)),
        List.of(new CollectionStatistics.MonthCount("2026-12",0)),personal);
    when(port.find(COLLECTION,ACCOUNT,YearMonth.of(2026,12))).thenReturn(Optional.of(stats));
    var result=service.execute(ACTOR,COLLECTION);
    assertThat(result.averageRating()).isNull();
    assertThat(result.personal().averageRating()).isEqualByComparingTo(BigDecimal.ZERO);
    assertThat(result.moviesByMonth().getFirst().count()).isZero();
    assertThat(result.moviesByGenre().getFirst().count()).isEqualTo(2);
    verify(port).find(COLLECTION,ACCOUNT,YearMonth.of(2026,12));
    assertThatThrownBy(()->service.execute(new RankingActor(ACCOUNT,false),COLLECTION)).isInstanceOf(RankingEntriesDeniedException.class);
    verifyNoMoreInteractions(port);
    when(port.find(COLLECTION,ACCOUNT,YearMonth.of(2026,12))).thenReturn(Optional.empty());
    assertThatThrownBy(()->service.execute(ACTOR,COLLECTION)).isInstanceOf(RankingEntriesDeniedException.class);
  }

  @Test void reviewScopesAndRecoverableRatingResultsPreserveOwnZeroAndHistoricalNull() {
    var reader=mock(ReadCollectionRoundReviews.class);
    var reviewService=new ReadCollectionRoundReviewsUseCaseImpl(reader);
    var review=new CollectionRoundReviews.Review(PUBLIC_CODE,"Member",false,true,0,NOW,null);
    var rows=new ArrayList<>(List.of(review));
    var revealed=new CollectionRoundReviews(ROUND,true,rows,1);
    rows.clear();
    when(reader.find(COLLECTION,ACCOUNT,ENTRY,ROUND,1,10,CollectionRoundReviews.Order.NAME_ASC))
        .thenReturn(Optional.of(revealed));
    var result=reviewService.read(ACTOR,COLLECTION,ENTRY,ROUND,1,10,CollectionRoundReviews.Order.NAME_ASC);
    assertThat(result.items()).containsExactly(review);
    assertThat(result.items().getFirst().score()).isZero();
    assertThat(result.total()).isEqualTo(1);
    assertThatThrownBy(()->reviewService.read(ACTOR,COLLECTION,ENTRY,ROUND,1,0,CollectionRoundReviews.Order.NAME_ASC))
        .isInstanceOf(InvalidRankingEntriesPageException.class);

    var empty=new CollectionRoundReviews.OwnStatus(ROUND,false,null);
    assertThat(empty.present()).isFalse();
    assertThat(empty.recoverableUntil()).isNull();
    var recovery=new CollectionRoundReviews.OwnStatus(ROUND,false,null,NOW.plusHours(24));
    when(reader.own(COLLECTION,ACCOUNT,ENTRY,ROUND)).thenReturn(Optional.of(recovery));
    assertThat(reviewService.own(ACTOR,COLLECTION,ENTRY,ROUND).recoverableUntil()).isEqualTo(NOW.plusHours(24));

    var writer=mock(WriteOwnRoundRating.class);
    var writeService=new WriteOwnRoundRatingUseCaseImpl(writer);
    when(writer.remove(COLLECTION,ROUND,ACCOUNT)).thenReturn(new OwnRatingRecovery.Removal(ROUND,NOW.plusHours(24)));
    when(writer.restore(COLLECTION,ROUND,ACCOUNT)).thenReturn(new OwnRatingRecovery.Restoration(ROUND,null));
    assertThat(writeService.remove(ACTOR,COLLECTION,ROUND).recoverableUntil()).isEqualTo(NOW.plusHours(24));
    assertThat(writeService.restore(ACTOR,COLLECTION,ROUND).score()).isNull();
    assertThatThrownBy(()->writeService.restore(new RankingActor(ACCOUNT,false),COLLECTION,ROUND))
        .isInstanceOf(RankingEntriesDeniedException.class);
    verify(writer).remove(COLLECTION,ROUND,ACCOUNT);
    verify(writer).restore(COLLECTION,ROUND,ACCOUNT);
    verifyNoMoreInteractions(writer);
  }

  @Test void pickerFlagsOnlyExplicitCurrentCollectionRelationships() {
    var unattached=new CatalogMovieSearchPage.Item(MOVIE,"Cinema",null,"/poster.jpg",null);
    var attached=new CatalogMovieSearchPage.Item(MOVIE,"Cinema",null,"/poster.jpg",ENTRY);
    assertThat(unattached.alreadyAdded()).isFalse();
    assertThat(attached.alreadyAdded()).isTrue();
    assertThat(attached.entryId()).isEqualTo(ENTRY);
    assertThat(attached.posterPath()).isEqualTo("/poster.jpg");
  }
}
