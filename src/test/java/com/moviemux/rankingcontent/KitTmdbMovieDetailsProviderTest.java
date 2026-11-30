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
