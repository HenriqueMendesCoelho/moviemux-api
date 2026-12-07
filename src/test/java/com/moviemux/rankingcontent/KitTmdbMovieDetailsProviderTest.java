package com.moviemux.rankingcontent;

import static org.assertj.core.api.Assertions.*;
import com.moviemux.kronusintegrationtool.domain.model.MovieSummary;
import com.moviemux.rankingcontent.adapter.integration.KitTmdbMovieDetailsProvider;
import org.junit.jupiter.api.Test;

class KitTmdbMovieDetailsProviderTest {
  private static final long ID=1_226_863L;
  @Test void normalizesExactKitPosterPathAndYoutubeIdsToFixedTrustedHosts() {
    var provider=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
        .urlImageEnglish("/b3WeTp42eJSRuE4UZfyPCOJW4c.jpg")
        .portugueseUrlTrailer("HRyy_FdyieU").englishUrlTrailer("En5QZmL5R1s").build());
    var candidate=provider.fetch(ID);
    assertThat(candidate.tmdbId()).isEqualTo(ID);
    assertThat(candidate.urlImage()).isEqualTo("https://image.tmdb.org/t/p/original/b3WeTp42eJSRuE4UZfyPCOJW4c.jpg");
    assertThat(candidate.portugueseUrlTrailer()).isEqualTo("https://www.youtube.com/watch?v=HRyy_FdyieU");
    assertThat(candidate.englishUrlTrailer()).isEqualTo("https://www.youtube.com/watch?v=En5QZmL5R1s");
  }

  @Test void missingLocalizedTrailerAndBlankOptionalMetadataBecomeAbsent() {
    var provider=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
        .imdbId("tt3520418").portugueseTitle("Ainda Estamos Aqui").englishTitle("We Are Still Here")
        .originalTitle("We Are Still Here").director("Ted Geoghegan")
        .urlImageEnglish("/mAczE7FFRa8WWiJBK2l3CPnGW3Q.jpg")
        .portugueseUrlTrailer("").englishUrlTrailer("FDJbCMvv9IU").description(" ").build());
    var candidate=provider.fetch(291272L);
    assertThat(candidate.tmdbId()).isEqualTo(291272L);
    assertThat(candidate.portugueseUrlTrailer()).isNull();
    assertThat(candidate.englishUrlTrailer()).isEqualTo("https://www.youtube.com/watch?v=FDJbCMvv9IU");
    assertThat(candidate.description()).isNull();
    var blank=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
        .imdbId("").portugueseTitle(" ").englishTitle("").originalTitle("").director("")
        .urlImageEnglish("").portugueseUrlTrailer(" ").englishUrlTrailer("").description("").build()).fetch(ID);
    assertThat(blank).isEqualTo(new com.moviemux.rankingcontent.domain.model.TmdbMovieCandidate(
        ID,null,null,null,null,null,null,null,null,null,null,null));
  }

  @Test void localizedDescriptionUsesGenuineEnglishAndOldKitRemainsCompatible() {
    var localized=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
        .description("Legado").descriptionPtBr("Português").descriptionEn("English").build()).fetch(ID);
    assertThat(localized.description()).isEqualTo("Legado");
    assertThat(localized.portugueseDescription()).isEqualTo("Português");
    assertThat(localized.descriptionEn()).isEqualTo("English");
    var older=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
        .description("Somente português").descriptionEn(" ").build()).fetch(ID);
    assertThat(older.portugueseDescription()).isEqualTo("Somente português");
    assertThat(older.descriptionEn()).isNull();
  }

  @Test void absoluteNullAndMalformedMediaAreNotReinterpreted() {
    for(String value:new String[]{null,"https://image.tmdb.org/t/p/original/existing.jpg","https://www.youtube.com/watch?v=HRyy_FdyieU",
        "/../unsafe.jpg","//example.invalid/poster.jpg","/poster.jpg?x=1","relative.jpg","javascript:alert(1)","https://user:pass@example.invalid/x","not-a-video!","x/y?z=12345"}) {
      var provider=new KitTmdbMovieDetailsProvider(id->MovieSummary.builder().tmdbId(id)
          .urlImageEnglish(value).portugueseUrlTrailer(value).englishUrlTrailer(null).build());
      var candidate=provider.fetch(ID);
      assertThat(candidate.urlImage()).isEqualTo(value);
      assertThat(candidate.portugueseUrlTrailer()).isEqualTo(value);
      assertThat(candidate.englishUrlTrailer()).isNull();
    }
  }
}
