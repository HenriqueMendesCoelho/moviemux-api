package com.moviemux.movie;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.moviemux.movie.domain.exception.CanonicalMovieNotFoundException;
import com.moviemux.movie.domain.exception.InvalidManualCatalogMovieException;
import com.moviemux.movie.domain.exception.ManualCatalogForbiddenException;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.*;
import com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin;
import com.moviemux.movie.domain.repository.CanonicalMovieMetadataRepository;
import com.moviemux.movie.domain.usecase.impl.ManageCanonicalMovieMetadataImpl;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CanonicalMovieMetadataUseCaseTest {
  private static final UUID OWNER=UUID.randomUUID(), MOVIE=UUID.randomUUID();
  private static final Admin ADMIN=new Admin(OWNER,true);

  @Test void normalizesExplicitMetadataWithoutTouchingIdentityOrInventingMissingValues() {
    var catalog=mock(CanonicalMovieMetadataRepository.class);
    var service=new ManageCanonicalMovieMetadataImpl(catalog);
    var genre=new Genre(5,"Drama",18L);
    var result=new View(MOVIE,"Cinema",null,"Original",null,"/poster.jpg",null,null,
        null,null,123L,null,90,List.of(genre));
    var raw=new Edit(" Cinema ","  ","Original",null,"/poster.jpg",null,null,
        null,null,123L,null,90,List.of(7L,5L));
    var normalized=new Edit("Cinema",null,"Original",null,"/poster.jpg",null,null,
        null,null,123L,null,90,List.of(5L,7L));
    when(catalog.update(OWNER,MOVIE,normalized)).thenReturn(result);
    assertThat(service.update(ADMIN,MOVIE,raw)).isEqualTo(result);
    assertThat(result.genres()).containsExactly(genre);
    assertThat(result.tmdbId()).isEqualTo(123);
    assertThat(result.description()).isNull();
    verify(catalog).update(OWNER,MOVIE,normalized);
  }

  @Test void rejectsInvalidMetadataAndDisabledActorBeforeRepositoryWrite() {
    var catalog=mock(CanonicalMovieMetadataRepository.class);
    var service=new ManageCanonicalMovieMetadataImpl(catalog);
    var invalidLink=new Edit("Cinema",null,null,null,"javascript:alert(1)",null,null,
        null,null,null,null,90,List.of());
    assertThatThrownBy(()->service.update(ADMIN,MOVIE,invalidLink)).isInstanceOf(InvalidManualCatalogMovieException.class);
    var duplicateGenre=new Edit("Cinema",null,null,null,null,null,null,
        null,LocalDate.of(2020,1,1),null,null,90,List.of(5L,5L));
    assertThatThrownBy(()->service.update(ADMIN,MOVIE,duplicateGenre)).isInstanceOf(InvalidManualCatalogMovieException.class);
    assertThatThrownBy(()->service.find(new Admin(OWNER,false),MOVIE)).isInstanceOf(ManualCatalogForbiddenException.class);
    verifyNoInteractions(catalog);
  }

  @Test void missingCanonicalMovieRemainsAnExplicitDomainFailure() {
    var catalog=mock(CanonicalMovieMetadataRepository.class);
    var service=new ManageCanonicalMovieMetadataImpl(catalog);
    when(catalog.find(OWNER,MOVIE)).thenThrow(new CanonicalMovieNotFoundException());
    assertThatThrownBy(()->service.find(ADMIN,MOVIE)).isInstanceOf(CanonicalMovieNotFoundException.class);
    verify(catalog).find(OWNER,MOVIE);
  }
}
