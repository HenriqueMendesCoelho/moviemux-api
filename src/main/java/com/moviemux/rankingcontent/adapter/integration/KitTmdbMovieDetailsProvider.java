package com.moviemux.rankingcontent.adapter.integration;

import com.moviemux.kronusintegrationtool.domain.exception.IntegrationFailure;
import com.moviemux.kronusintegrationtool.domain.usecase.MovieSumaryUseCase;
import com.moviemux.rankingcontent.domain.exception.TmdbProviderFailureException;
import com.moviemux.rankingcontent.domain.model.TmdbMovieCandidate;
import com.moviemux.rankingcontent.domain.model.TmdbPickerMovie;
import java.util.regex.Pattern;
import com.moviemux.rankingcontent.domain.port.TmdbMovieDetailsProvider;
import org.springframework.stereotype.Component;

@Component
public class KitTmdbMovieDetailsProvider implements TmdbMovieDetailsProvider {
  private static final Pattern YOUTUBE_KEY = Pattern.compile("[A-Za-z0-9_-]{11}");
  private final MovieSumaryUseCase summary;

  public KitTmdbMovieDetailsProvider(MovieSumaryUseCase summary) { this.summary = summary; }

  @Override public TmdbMovieCandidate fetch(long tmdbId) {
    try {
      var value = summary.execute(tmdbId);
      if (value == null || value.getTmdbId() == null) throw TmdbProviderFailureException.invalidResponse();
      // The historical KIT adapter puts its PT image in the English field. Reuse
      // that verified image as unlocalized; do not introduce a new legacy mapping.
      return new TmdbMovieCandidate(value.getTmdbId(), absentIfBlank(value.getImdbId()), absentIfBlank(value.getPortugueseTitle()),
          absentIfBlank(value.getEnglishTitle()), absentIfBlank(value.getOriginalTitle()),
          absentIfBlank(value.getDirector()), poster(absentIfBlank(value.getUrlImageEnglish())),
          trailer(absentIfBlank(value.getPortugueseUrlTrailer())), trailer(absentIfBlank(value.getEnglishUrlTrailer())),
          absentIfBlank(value.getDescription()),
          value.getReleaseDate(), value.getRuntime(), absentIfBlank(value.getDescriptionPtBr()),
          absentIfBlank(value.getDescriptionEn()));
    } catch (IntegrationFailure failure) {
      var status = failure.getStatus();
      throw switch (failure.getKind()) {
        case REMOTE_STATUS -> status == null ? TmdbProviderFailureException.transport()
            : TmdbProviderFailureException.remoteStatus(status, failure.getRetryAfter());
        case INVALID_RESPONSE -> TmdbProviderFailureException.invalidResponse();
        case TRANSPORT -> TmdbProviderFailureException.transport();
      };
    }
  }

  private static String absentIfBlank(String value) {
    return value == null || value.isBlank() ? null : value;
  }

  // Only the exact KIT formats are normalized. Leave all other values unchanged
  // for the existing domain validator; do not turn malformed input into a URL.
  private static String poster(String value) {
    return TmdbPickerMovie.isSafePosterPath(value) ? "https://image.tmdb.org/t/p/original" + value : value;
  }

  private static String trailer(String value) {
    return value != null && YOUTUBE_KEY.matcher(value).matches()
        ? "https://www.youtube.com/watch?v=" + value : value;
  }
}
