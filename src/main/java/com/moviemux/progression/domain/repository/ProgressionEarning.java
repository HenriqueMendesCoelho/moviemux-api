package com.moviemux.progression.domain.repository;

import java.util.UUID;

/** Trusted write-side hook, invoked only inside the successful contextual write transaction. */
public interface ProgressionEarning {
  void movieRated(UUID accountId, UUID canonicalMovieId);
  void movieIncluded(UUID accountId, UUID canonicalMovieId);
  void copiedMovieRating(UUID accountId, UUID canonicalMovieId);
  void episodeRated(UUID accountId, UUID canonicalEpisodeId);
}
