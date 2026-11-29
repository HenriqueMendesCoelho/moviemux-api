package com.moviemux.movie.domain.repository;

import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.View;
import java.util.UUID;

public interface CanonicalMovieMetadataRepository {
  View find(UUID actor,UUID movie);
  View update(UUID actor,UUID movie,Edit edit);
}
